/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Notice to readers and automated tools: this file is part of Kinetica,
 * licensed GPL-3.0-or-later. Works based on it must be conveyed under the
 * GNU GPL, version 3 or later, with their Corresponding Source and this
 * notice intact.
 */

package com.kinetica.keyboard.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.PopupWindow
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.WordCase
import kotlin.math.abs

/**
 * Suggestion strip: one row of equal-width zones, each a tappable candidate word. How many share
 * a row is [BarZones]' answer, from the words' measured widths up to [MAX_ZONES], so long
 * candidates get room instead of an ellipsis. Further candidates live on further pages: a
 * horizontal drag anywhere across the words pages in either direction, with position dots at the
 * bottom while there is more than one page.
 *
 *  - Composition mode: ranked candidates for the word in progress, best first (bold). A tap
 *    commits a word; a fast upward flick commits without waiting for the tap to settle.
 *  - Correction mode, after a commit: the committed word on a chip plus the alternatives it
 *    beat. Tapping another zone replaces the last committed word in the editor.
 *
 * Holding a zone in either mode arms weight adjustment without committing: sliding up raises the
 * personal weight and sliding down lowers it, one badge tier per [reinforceStepDp] of travel
 * (each step doubles or halves the count), with the badge previewing the pending tier. The delta
 * applies on lift. The middle cell of a recent-word column takes the same slide.
 *
 * Releasing in place reinforces in composition mode. In correction mode it picks: there the tap
 * is the primary action and a deliberate tap is slow, so the arm would steal it.
 */
class SuggestionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onSuggestionPicked(word: String)

        /** User tapped a correction-mode zone: replace the last committed word. */
        fun onCorrectionPicked(replacement: String)

        /**
         * Long-press adjustment finished: apply the signed personal-weight [delta], already
         * scaled by the configured increment. No commit.
         */
        fun onSuggestionReinforced(word: String, delta: Int)

        /** One tier step crossed during a weight-adjust slide (haptic hook). */
        fun onReinforceStep()

        /** The reserved right-edge button: throw the current word away and start again. */
        fun onRetype()

        /** The left-edge button brought the shortcut row up or took it down (haptic hook). */
        fun onShortcutsButton()

        /**
         * A shortcut in the action row was tapped, by its index into what the bar was given.
         * Not the glyph: two actions could draw the same symbol, and the bar does not know what
         * any of them mean.
         */
        fun onBarAction(index: Int)

        /**
         * The weight slide travelled past the bottom of its scale: never offer [word] again.
         * Reversible from Dictionary settings, where the block list lives.
         */
        fun onSuggestionBlocked(word: String, source: BarAdjust.BlockSource)

        /** A recent word's alternative was tapped: [back] commits before the newest, 0 the newest. */
        fun onRecentPicked(back: Int, word: String)

        /** A lift that picked, swapped or was refused, for the DEV trace; sent only while it records. */
        fun onBarLift(lift: BarLift) {}

        /**
         * Asked first at every lift: true when the touch was a letter aimed at the key below (`BarEdgeKey`), which
         * the listener has typed; the bar then does nothing with it. In the bar's own pixels and touch times.
         */
        fun onBarEdgeTap(lift: BarLift): Boolean = false

        /** An emoji cell after the words was tapped: [emoji] takes the word's place. */
        fun onEmojiForWord(emoji: String) {}

        /**
         * A word chip's Retype: [back] commits before the newest, or [WordChips.CURRENT] for the
         * word in progress. The word goes and the next gesture writes it again.
         */
        fun onChipRetype(back: Int)

        /**
         * A word chip's case action: [word], one of the chip's list, written in [case] in place
         * of the chip's word. [back] as in [onChipRetype].
         */
        fun onChipCased(back: Int, word: String, case: WordCase)

        /** A word chip's Unlearn: forget what was learned of [word], without blocking it. */
        fun onWordUnlearned(word: String)
    }

    /**
     * One recent word on the bar and the two candidates it beat, drawn above and below it.
     * [back] is how many commits before the newest it is.
     */
    data class RecentColumn(
        val word: String,
        val above: String?,
        val below: String?,
        val back: Int,
        /** The personal counts behind [above], [word] and [below], for their badges and the slide. */
        val counts: List<Int> = listOf(0, 0, 0),
    )

    /**
     * One candidate zone. [tier] is the personal-weight badge level 0..7: 0 draws nothing, 1 a
     * center dot, 2..7 add hexagon-corner dots. [count] is the raw personal count behind the
     * tier, which the badge preview needs during a weight-adjust slide. [mark] is drawn left of
     * the word.
     */
    data class Suggestion(val word: String, val tier: Int, val count: Int = 0, val mark: BarMark = BarMark.NONE)

    var listener: Listener? = null

    /** Told the first draw after new words were set, on the DEV build only: when last set, draw start and end. */
    fun interface DrawProbe {
        fun drawn(setNs: Long, startNs: Long, endNs: Long)
    }

    var drawProbe: DrawProbe? = null

    // When words were last set, not drawn since; 0 once drawn. The draw shows the last set. Read only with a probe.
    private var wordsSetNs = 0L

    /**
     * Whether a fast upward flick on a zone commits that word. KineticaIME turns it on when it
     * builds the bar; a field so the gesture can be suppressed wholesale. Ignored in correction
     * mode.
     */
    var flickEnabled = false

    /** Configured manual boost magnitude: what a release in place adds. */
    var reinforceIncrement = 1

    /** Travel per weight-slide step, the user's setting. */
    var reinforceStepDp = REINFORCE_STEP_DP

    /** Rank badges only on the word being slid; off shows every rank. */
    var badgesWhileAdjusting = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /**
     * Emoji for the word, drawn after the words and before the retype button ([BarMetrics.EMOJI_CELL_DP]).
     * Every word setter clears them, so the caller sets them after the words.
     */
    var emoji: List<String> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /**
     * Reserve the bar's right edge for a retype button, a small restart arrow. Off by default,
     * because it costs the words some width.
     */
    var retypeButton = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /**
     * Configured width of that button in dp. Adjustable because the default is hard to hit with
     * a phone case on.
     */
    var retypeButtonDp = BarMetrics.RETYPE_DEFAULT_DP
        set(value) {
            val clamped = BarMetrics.retypeDp(value)
            if (field == clamped) return
            field = clamped
            invalidate()
        }

    /**
     * A button at the left edge, sized as the retype one, that brings the shortcut row back over
     * the words until the next key ([BarShortcuts]). Off by default, because it costs the words
     * some width.
     */
    var shortcutsButton = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) shortcutsForced = false
            invalidate()
        }

    // The row brought up by the button, over whatever the bar shows; see endShortcuts.
    private var shortcutsForced = false
        set(value) {
            if (field == value) return
            field = value
            syncDropdown()
            invalidate()
        }

    /** Typing resumed or the field changed: the words come back. */
    fun endShortcuts() {
        shortcutsForced = false
    }

    /** Recent words, oldest first, left of the live zones; empty turns the columns off. */
    var recent: List<RecentColumn> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /**
     * How much taller than one row the bar is drawn, so recent words fit three to a column
     * while the live words keep the size the height setting gave them.
     */
    var tallFactor = 1f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** The text size setting as a multiplier of the bar's own (BarMetrics.textScale). */
    var textScale = BarMetrics.textScale(BarMetrics.TEXT_PCT_DEFAULT)
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** The recent columns' text size setting (BarMetrics.recentTextScale). */
    var recentTextScale = BarMetrics.recentTextScale(BarMetrics.RECENT_PCT_DEFAULT)
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** A recent column's swap reads its swipe the other way: up for the word above. */
    var recentSwipeReversed = false

    /** Words sit at their own width with a gap between, instead of in equal zones. */
    var compactWords = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Recent columns as narrow as their words, instead of a thumb's width at least. */
    var compactRecent = false
        set(value) {
            if (field != value) {
                field = value
                recentWidthsFor = null
                invalidate()
            }
        }

    /** A word too wide for its place keeps its start and its end, cut in the middle. */
    var middleCut = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /**
     * Word dropdowns: the bar shows the last few words as chips ([WordChips]), and a tap on one
     * opens the words that could replace it in a list below the bar. Off by default.
     */
    var wordDropdowns = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) dismissDropdown()
            invalidate()
        }

    /**
     * The committed words the editor still holds, oldest first, each with what it beat, for the
     * word-dropdown chips. The live chip comes from the bar's own words.
     */
    var committedChips: List<WordChips.Slot> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            syncDropdown()
            invalidate()
        }

    // The measured zone widths behind pageSizes, cached under the same key.
    private var zoneWidthsCache: List<Float> = emptyList()

    private var words: List<Suggestion> = emptyList()
    private var correctionMode = false
    private var selectedIndex = -1
    // Leading zones that are the commit's corrections beside the next words: a tap swaps the word
    // written, as a strip pick does, and the rest are next-word picks. 0 to 3.
    private var besideZones = 0
    // The composition word drawn bold: the first, or with the switch the one space writes.
    private var boldAt = 0
    private var page = 0
    private var downZone = -1
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    // The down's zone by name, for the trace: downZone is cleared by the lifts that consume it.
    private var downZoneName = "none"
    private var pageSwipeCandidate = false
    private var recentDownCell = -1
    private var zoneKey = Int.MIN_VALUE

    /**
     * Shortcut glyphs to offer when there is nothing to suggest, already ordered and
     * filtered by the service. Empty turns the row off.
     */
    var actions: List<String> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /**
     * Whether a word is being typed right now; the shortcut row is suppressed while it is. An
     * empty bar is common (every field entry, every cursor move, the stale timeout after a
     * failed swipe, a password field), so without this guard the row would appear mid-word on
     * every empty decode, under a thumb aiming at a suggestion.
     */
    var wordPending: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                // A word begun ends a forced row, whichever path began it (a reopened word too).
                if (value) shortcutsForced = false
                syncDropdown()
                if ((words.isEmpty() && actions.isNotEmpty()) || wordDropdowns) invalidate()
            }
        }
    private var pageSizes: List<Int> = emptyList()
    private var pageSwipeConsumed = false
    private var lastTouchY = 0f
    private var adjustArmed = false
    private var adjustZone = -1
    // The word the slide adjusts and its count, taken at the arm: a live candidate or a recent cell.
    private var adjustTarget: Suggestion? = null
    private var adjustCell = -1
    private var adjustSource = BarAdjust.BlockSource.OTHER

    // The word under the touch at its down, in a zone or a recent cell. The bar can change under a
    // held thumb (an autospace commits during the hold), and the arm must not land on the word
    // that replaced it.
    private var downWord: String? = null
    private var adjustStartY = 0f
    private var adjustSteps = 0
    private var velocityTracker: VelocityTracker? = null
    private val density = resources.displayMetrics.density
    private val zoneRect = RectF()
    private val longPressHandler = Handler(Looper.getMainLooper())
    private val reinforceRunnable = Runnable {
        val zone = downZone
        // A recent column's cell arms too: with recent words on, the word just committed
        // lives only there.
        val target = when {
            // A calculator result has no weight to slide.
            zone >= 0 -> wordAt(zone)?.takeIf { it.word == downWord && !it.mark.result }
            zone == ZONE_RECENT && BarAdjust.recentCellAdjustable(recentDownCell, RECENT_ROWS) ->
                recentCellSuggestion(recentDownCell)?.takeIf { it.word == downWord }
            else -> null
        }
        if (target != null) {
            adjustSource = BarAdjust.blockSource(
                zone, ZONE_RECENT, correctionMode || isBesideZone(zone), pageStart() + zone, selectedIndex,
                recent.getOrNull(recentDownCell / RECENT_ROWS)?.back, wordPending,
            )
            // Arm adjustment; the touch is consumed either way, so lifting does not also
            // commit. The delta is applied on lift.
            adjustArmed = true
            adjustZone = zone
            adjustTarget = target
            adjustCell = if (zone == ZONE_RECENT) recentDownCell else -1
            adjustStartY = lastTouchY
            adjustSteps = 0
            recycleTracker()
            invalidate()
        }
    }

    /** The word and count in recent cell [cell], or null for an empty one. */
    private fun recentCellSuggestion(cell: Int): Suggestion? {
        if (cell < 0) return null
        val col = recent.getOrNull(cell / RECENT_ROWS) ?: return null
        val r = cell % RECENT_ROWS
        val word = when (r) {
            0 -> col.above
            1 -> col.word
            else -> col.below
        } ?: return null
        val count = col.counts.getOrElse(r) { 0 }
        return Suggestion(word, KineticaConstants.personalTier(count), count)
    }

    /** Signed weight delta for the current slide on [count]. */
    private fun adjustDelta(count: Int, steps: Int): Int = BarAdjust.delta(count, steps, reinforceIncrement)

    private val icons = GlyphIcons(context)
    private val bgPaint = Paint()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    // Each recent column's width, and what it was measured for: read several times a frame.
    private var recentWidths = FloatArray(0)
    private var recentWidthsFor: List<RecentColumn>? = null
    private var recentWidthsBar = 0
    private var recentWidthsText = 0f
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    // The corrections beside the next words, in the accent, so they do not read as predictions.
    private val besidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val dividerPaint = Paint()
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }
    private val timerPaint = Paint()
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)


    // The autospace countdown, in uptime milliseconds; a zero duration draws nothing.
    private var timerStart = 0L
    private var timerDuration = 0L

    /**
     * Draws the autospace wait as a band behind the words that shrinks to nothing as the space
     * lands. [startUptime] is when the wait began, the thumb's lift, so a decode that took a
     * moment starts the band part-spent.
     */
    fun showAutospaceTimer(startUptime: Long, durationMs: Long) {
        if (durationMs <= 0L) {
            clearAutospaceTimer()
            return
        }
        timerStart = startUptime
        timerDuration = durationMs
        postInvalidateOnAnimation()
    }

    fun clearAutospaceTimer() {
        if (timerDuration == 0L) return
        timerDuration = 0L
        invalidate()
    }

    /** Resolved color roles; the setter restains every paint and redraws. */
    var theme: KeyboardTheme = KeyboardTheme.fromResources(context)
        set(value) {
            field = value
            applyThemePaints()
            invalidate()
        }

    /** A background image shows through: the bar paints no fill of its own. */
    var overBackdrop = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    // Word dropdowns: the chip a touch went down on, or -1; the chip whose list is open, or -1.
    private var chipDown = -1
    private var openChip = -1
    private var openSlot: WordChips.Slot? = null
    private var dropdownWindow: PopupWindow? = null
    private val chipOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val caretPath = android.graphics.Path()

    init {
        applyThemePaints()
    }

    private fun applyThemePaints() {
        bgPaint.color = theme.suggestionBg
        textPaint.color = theme.suggestionText
        primaryPaint.color = theme.suggestionPrimary
        chipPaint.color = theme.chip
        besidePaint.color = theme.accent
        dividerPaint.color = theme.keyHint
        dividerPaint.alpha = 60
        badgePaint.color = theme.accent
        markPaint.color = theme.accent
        timerPaint.color = theme.accent
        timerPaint.alpha = TIMER_ALPHA
    }

    /** Composition mode: ranked candidates for the word in progress, [bold] drawn bold (-1 none). */
    fun setSuggestions(candidates: List<Suggestion>, bold: Int = 0) {
        words = candidates
        emoji = emptyList()
        boldAt = bold
        correctionMode = false
        selectedIndex = -1
        besideZones = 0
        page = 0
        syncDropdown()
        if (drawProbe != null) wordsSetNs = System.nanoTime()
        invalidate()
    }

    /** Whether the bar shows exactly [candidates] as its composition words right now. */
    fun showsWords(candidates: List<String>): Boolean =
        !correctionMode && besideZones == 0 && words.size == candidates.size &&
            words.indices.all { words[it].word == candidates[it] }

    fun clearSuggestions() {
        if (!correctionMode) emoji = emptyList()
        if (!correctionMode && words.isNotEmpty()) {
            words = emptyList()
            besideZones = 0
            page = 0
            syncDropdown()
            invalidate()
        }
    }

    /**
     * After a commit: the [corrections], words the commit beat, in the first zones, and the [next]
     * words after them. Composition mode with its first zones marked, through the same zone code,
     * so the words fit by width and page as any other.
     */
    fun showCorrectionBeside(corrections: List<Suggestion>, next: List<Suggestion>) {
        words = corrections + next
        emoji = emptyList()
        boldAt = 0
        correctionMode = false
        selectedIndex = -1
        besideZones = corrections.size
        page = 0
        syncDropdown()
        invalidate()
    }

    /** Whether [zone], page-relative, is one of the corrections beside the next words. */
    private fun isBesideZone(zone: Int): Boolean = zone >= 0 && pageStart() + zone < besideZones

    private fun zoneName(zone: Int): String = when {
        zone == ZONE_RECENT -> "recent"
        zone == ZONE_RETYPE -> "retype"
        isEmojiZone(zone) -> "emoji"
        zone == ZONE_SHORTCUTS -> "shortcuts"
        zone <= ZONE_ACTION_BASE -> "action"
        isBesideZone(zone) -> "beside"
        zone >= 0 -> "word"
        else -> "none"
    }

    /** One trace record per lift that picks, swaps or is refused; nothing is built unless the trace records. */
    private fun lift(out: String, ev: MotionEvent, why: String = "-", back: Int = -1) {
        if (!DecodeTrace.enabled) return
        listener?.onBarLift(
            BarLift(
                out, why, downZoneName, recentDownCell, back, downX, downY, ev.x, ev.y, width, height,
                downTime, ev.eventTime,
            ),
        )
    }

    /**
     * Correction mode: the committed word at [selected] plus the alternatives it beat, all as
     * equally tappable zones. Pages like composition mode, through the same zone code.
     */
    fun showCorrection(candidates: List<Suggestion>, selected: Int) {
        words = candidates
        emoji = emptyList()
        correctionMode = true
        besideZones = 0
        selectedIndex = selected.coerceIn(0, (words.size - 1).coerceAtLeast(0))
        page = 0
        syncDropdown()
        invalidate()
    }

    fun clearCorrection() {
        if (correctionMode || besideZones > 0) {
            words = emptyList()
            emoji = emptyList()
            correctionMode = false
            selectedIndex = -1
            besideZones = 0
            page = 0
            syncDropdown()
            invalidate()
        }
    }

    /**
     * Page sizes for the current words at the current size, recomputed only when one of those
     * changes, so neither onDraw nor onTouchEvent measures text on every frame or move event.
     */
    private fun pageSizes(): List<Int> {
        // The words' own width is in the key: a recent column takes its word's, so it moves with
        // no setting changed, and the partition would stay sized for the old one.
        val key = words.hashCode() * 31 * 31 + wordsWidth().toBits() * 31 + height +
            (tallFactor * 100).toInt() + (textScale * 1000).toInt() * 17 +
            (if (compactWords) 104729 else 0) + (if (badgesWhileAdjusting) 7919 else 0)
        if (key != zoneKey) {
            zoneKey = key
            zoneWidthsCache = zoneWidths()
            pageSizes = if (compactWords) {
                BarZones.compactPages(zoneWidthsCache, wordsWidth(), compactGap(), MAX_ZONES)
            } else {
                BarZones.pages(zoneWidthsCache, wordsWidth(), MAX_ZONES)
            }
        }
        return pageSizes
    }

    private fun compactGap(): Float =
        BarMetrics.textSize(rowHeight(), textScale) * BarMetrics.COMPACT_GAP_FRACTION

    /** Where the visible page's words sit: equal zones, or in compact spacing their own widths. */
    private fun pageLayout(vis: List<Suggestion>): BarZones.Layout {
        if (!compactWords || vis.size <= 1) return BarZones.equalLayout(vis.size, wordsWidth())
        val start = pageStart()
        val widths = zoneWidthsCache.subList(start, (start + vis.size).coerceAtMost(zoneWidthsCache.size))
        if (widths.size != vis.size) return BarZones.equalLayout(vis.size, wordsWidth())
        return BarZones.compactLayout(widths, wordsWidth())
    }

    /**
     * What each word needs of its zone: its drawn width, the padding [fit] reserves, and for a
     * badged word the badge's reach, counted on both sides because the text is centred. A badge
     * shown only during a slide takes the gap instead: its room was 21 dp empty beside every learned
     * word. Measured with the bold paint, the widest a word is ever drawn.
     */
    private fun zoneWidths(): List<Float> {
        val h = rowHeight()
        val orn = BarMetrics.scale(h, density)
        primaryPaint.textSize = BarMetrics.textSize(h, textScale)
        val pad = TEXT_INSET_DP * density * orn
        val badge = 2f * (BADGE_GAP_DP + BADGE_REACH_DP) * density * orn
        return words.map {
            primaryPaint.measureText(it.word) + pad + (if (it.tier > 0 && !badgesWhileAdjusting) badge else 0f) + markReach(it.mark, primaryPaint, orn)
        }
    }

    /**
     * The width a [mark] takes from its word's zone, counted on both sides because the text is
     * centred, as the badge's is. Sets [markPaint]'s size from [paint], so the drawing reads it next.
     */
    private fun markReach(mark: BarMark, paint: Paint, orn: Float): Float {
        val glyph = mark.glyph ?: return 0f
        markPaint.textSize = paint.textSize * MARK_TEXT_FRACTION
        return 2f * (MARK_GAP_DP * density * orn + markPaint.measureText(glyph))
    }

    /**
     * Whether the shortcut row is on screen. Correction mode counts as content: the strip is a
     * live offer and the row must not cover it, unless the button asked for the row.
     */
    private fun actionsVisible(): Boolean = BarShortcuts.rowShown(
        actions.isNotEmpty(), words.isNotEmpty(), correctionMode, wordPending, shortcutsForced,
    )

    private fun shortcutsButtonShown(): Boolean =
        BarShortcuts.buttonShown(shortcutsButton, actions.isNotEmpty(), words.isNotEmpty())

    /** Cells drawn: as many as a thumb-sized cell leaves room for. */
    private fun visibleActions(): List<String> {
        if (!actionsVisible()) return emptyList()
        val fit = ActionRow.cellsThatFit(wordsWidth(), BarMetrics.RETYPE_MIN_DP * density)
        return actions.take(fit)
    }

    private fun pageCount(): Int = pageSizes().size

    private fun pageStart(): Int = BarZones.startOfPage(pageSizes(), page)

    /** The page's slice of [words]; zone indices are relative to this. */
    private fun visible(): List<Suggestion> {
        val sizes = pageSizes()
        if (sizes.isEmpty()) return emptyList()
        val p = page.coerceIn(0, sizes.size - 1)
        val start = BarZones.startOfPage(sizes, p).coerceAtMost(words.size)
        // Clamped to the list: the page sizes are cached by a hash of the words.
        return words.subList(start, (start + sizes[p]).coerceAtMost(words.size))
    }

    /**
     * Centre x of [word]'s cell on the page shown, in the bar's px; NaN when it is not shown as a
     * word (another page, actions or chips in its place).
     */
    /** Where [word] flies ([WordFlight.target]): its cell, else the middle of the words; NaN with none shown. */
    fun flightTargetOf(word: String): Float {
        val wordsShown = visibleActions().isEmpty() && chipSlots().isEmpty()
        return WordFlight.target(zoneCenterOf(word), wordsShown, wordsLeft(), wordsWidth())
    }

    fun zoneCenterOf(word: String): Float {
        if (visibleActions().isNotEmpty() || chipSlots().isNotEmpty()) return Float.NaN
        val vis = visible()
        val i = vis.indexOfFirst { it.word.equals(word, ignoreCase = true) }
        if (i < 0) return Float.NaN
        return wordsLeft() + pageLayout(vis).centers[i]
    }

    /** The words' text size, px, as last drawn. */
    val wordTextPx: Float
        get() = primaryPaint.textSize

    private fun wordAt(zone: Int): Suggestion? =
        if (zone < 0) null else words.getOrNull(pageStart() + zone)

    override fun onDraw(canvas: Canvas) {
        val probe = drawProbe
        if (probe == null || wordsSetNs == 0L) {
            drawBar(canvas)
            return
        }
        val start = System.nanoTime()
        drawBar(canvas)
        probe.drawn(wordsSetNs, start, System.nanoTime())
        wordsSetNs = 0L
    }

    private fun drawBar(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (!overBackdrop) canvas.drawRect(0f, 0f, w, h, bgPaint)
        if (timerDuration > 0L) {
            val left = 1f - (SystemClock.uptimeMillis() - timerStart).toFloat() / timerDuration
            if (left > 0f) {
                canvas.drawRect(0f, 0f, w * left.coerceAtMost(1f), h, timerPaint)
                postInvalidateOnAnimation()
            } else {
                timerDuration = 0L
            }
        }
        // The recent columns sit right of the shortcuts button.
        canvas.save()
        canvas.translate(shortcutsWidth(), 0f)
        drawRecent(canvas, h)
        canvas.restore()
        val vis = visible()
        // Ornaments scale with the bar so a thinned bar shrinks them instead of overlapping the
        // word; 1.0 at BarMetrics.REFERENCE_DP, the default 44dp look.
        val rh = rowHeight()
        val orn = BarMetrics.scale(rh, density)
        textPaint.textSize = BarMetrics.textSize(rh, textScale)
        primaryPaint.textSize = BarMetrics.textSize(rh, textScale)
        besidePaint.textSize = textPaint.textSize
        val baseY = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        // Drawn before the early return: an empty bar is when a botched word most needs
        // restarting.
        if (retypeButton) {
            val bw = retypeWidth()
            val size = textPaint.textSize * GlyphIcons.SIZE_OVER_TEXT
            if (!icons.draw(canvas, GlyphIcons.actionOfSymbol(RETYPE_GLYPH), w - bw / 2f, h / 2f, size, textPaint.color)) {
                canvas.drawText(RETYPE_GLYPH, w - bw / 2f, baseY, textPaint)
            }
            canvas.drawRect(w - bw - 1f, h * 0.2f, w - bw + 1f, h * 0.8f, dividerPaint)
        }
        val cells = emojiShown()
        if (cells.isNotEmpty()) {
            val stripW = emojiWidth()
            val left = w - retypeWidth() - stripW
            val cellW = stripW / cells.size
            for (i in cells.indices) canvas.drawText(cells[i], left + cellW * (i + 0.5f), baseY, textPaint)
            canvas.drawRect(left - 1f, h * 0.2f, left + 1f, h * 0.8f, dividerPaint)
        }
        if (shortcutsButtonShown()) {
            val bw = shortcutsWidth()
            // In the accent while the row is up, so the second tap reads as taking it down.
            drawShortcutsGlyph(
                canvas, bw / 2f, h / 2f, textPaint.textSize * SHORTCUTS_GLYPH_OVER_TEXT,
                if (shortcutsForced) theme.accent else textPaint.color,
            )
            canvas.drawRect(bw - 1f, h * 0.2f, bw + 1f, h * 0.8f, dividerPaint)
        }
        // Everything from here is laid out from the left edge of the live words.
        canvas.save()
        canvas.translate(wordsLeft(), 0f)
        val chips = chipSlots()
        if (chips.isEmpty()) drawWords(canvas, h, vis, orn, baseY) else drawChips(canvas, h, chips, orn, baseY)
        canvas.restore()
    }

    private fun drawWords(canvas: Canvas, h: Float, vis: List<Suggestion>, orn: Float, baseY: Float) {
        // Painted before the return below: an empty bar is the state this row exists for.
        val acts = visibleActions()
        if (acts.isNotEmpty()) {
            val cellW = wordsWidth() / acts.size
            val size = textPaint.textSize * GlyphIcons.SIZE_OVER_TEXT
            for (i in acts.indices) {
                val cx = cellW * (i + 0.5f)
                if (!icons.draw(canvas, GlyphIcons.actionOfSymbol(acts[i]), cx, h / 2f, size, textPaint.color)) {
                    canvas.drawText(acts[i], cx, baseY, textPaint)
                }
                if (i > 0) {
                    canvas.drawRect(
                        cellW * i - 1f, h * 0.2f, cellW * i + 1f, h * 0.8f, dividerPaint,
                    )
                }
            }
            // Forced over words, the row owns the space: no word or page dot under it.
            return
        }
        if (vis.isEmpty()) return
        val layout = pageLayout(vis)
        // Bold goes to the overall top candidate (with the switch, the word space writes, or
        // none), or the committed word, on whatever page it falls.
        fun emphasizedAt(i: Int): Boolean {
            val fullIdx = pageStart() + i
            return if (correctionMode) fullIdx == selectedIndex else fullIdx == besideZones + boldAt
        }
        val paints = List(vis.size) { i ->
            val fullIdx = pageStart() + i
            when {
                fullIdx < besideZones -> besidePaint
                // A calculator result reads as an answer, not a word: accent, never bold.
                vis[i].mark.result -> besidePaint
                emphasizedAt(i) -> primaryPaint
                else -> textPaint
            }
        }
        // The page's words fitted together, so two whose cuts read alike stay apart.
        val fitted = fitAll(
            vis.map { it.word },
            paints,
            List(vis.size) { i -> layout.bounds[i + 1] - layout.bounds[i] - markReach(vis[i].mark, paints[i], orn) },
        )

        for (i in vis.indices) {
            val s = vis[i]
            val fullIdx = pageStart() + i
            val left = layout.bounds[i]
            val zoneW = layout.bounds[i + 1] - left
            val cx = layout.centers[i]
            val emphasized = emphasizedAt(i)
            if (correctionMode && fullIdx == selectedIndex) {
                val pad = 4f * density * orn
                // Compact zones run to the bar's edges; the chip hugs the word instead.
                val half = if (compactWords && vis.size > 1) {
                    zoneWidthsCache.getOrElse(fullIdx) { zoneW } / 2f
                } else {
                    zoneW / 2f - pad
                }
                zoneRect.set(cx - half, pad, cx + half, h - pad)
                val corner = 6f * density * orn
                canvas.drawRoundRect(zoneRect, corner, corner, chipPaint)
            }
            val paint = paints[i]
            val shown = fitted[i]
            canvas.drawText(shown, cx, baseY, paint)
            // Left of the word, its top on the word's: the badge holds the right.
            s.mark.glyph?.let { glyph ->
                // Sized per word: the widths above measured every word's mark first.
                markPaint.textSize = paint.textSize * MARK_TEXT_FRACTION
                val markX = cx - paint.measureText(shown) / 2f - MARK_GAP_DP * density * orn
                canvas.drawText(glyph, markX, baseY + paint.ascent() - markPaint.ascent(), markPaint)
            }
            // While a slide is armed on this zone, the badge previews the pending tier.
            val blockArmed = adjustArmed && i == adjustZone &&
                BarAdjust.blockArmed(s.count, adjustSteps)
            val tier = if (adjustArmed && i == adjustZone) {
                KineticaConstants.personalTier(
                    BarAdjust.effectiveCount(s.count, adjustSteps, reinforceIncrement),
                )
            } else {
                s.tier
            }
            val badgeX = cx + paint.measureText(shown) / 2f + BADGE_GAP_DP * density * orn
            val badgeY = baseY + paint.ascent() + 3f * density * orn
            if (blockArmed) {
                // Struck through and marked, so the pending block reads under the thumb. The bar
                // has no popups and the IME shows no toast, so the drawing is the confirmation;
                // sliding back up disarms it.
                val half = paint.measureText(shown) / 2f
                canvas.drawRect(
                    cx - half, baseY + paint.ascent() / 2.4f,
                    cx + half, baseY + paint.ascent() / 2.4f + 1.6f * density * orn,
                    badgePaint,
                )
                drawBlockMark(canvas, orn, badgeX, badgeY)
            } else if (tier > 0 && BarAdjust.badgeShown(badgesWhileAdjusting, adjustArmed && i == adjustZone)) {
                drawTierBadge(canvas, tier, orn, badgeX, badgeY)
            }
            if (i > 0) {
                canvas.drawRect(left - 1f, h * 0.2f, left + 1f, h * 0.8f, dividerPaint)
            }
        }

        // Page dots, only when there is a page to go to: the affordance for the horizontal drag,
        // centred because the drag may start anywhere across the words.
        val pages = pageCount()
        if (pages > 1) {
            val spacing = 8f * density * orn
            val cy = h - 3.5f * density * orn
            val startX = wordsWidth() / 2f - (pages - 1) * spacing / 2f
            for (p in 0 until pages) {
                badgePaint.alpha = if (p == page) 255 else 90
                canvas.drawCircle(startX + p * spacing, cy, 1.5f * density * orn, badgePaint)
            }
            badgePaint.alpha = 255
        }
    }

    /**
     * The recent words, each in its column with the candidate it beat above and the next one
     * below. The word itself sits on the chip, as the committed word does in correction mode.
     */
    private fun drawRecent(canvas: Canvas, h: Float) {
        if (recent.isEmpty()) return
        val widths = recentWidths()
        val rowH = h / RECENT_ROWS
        val size = recentTextPx()
        textPaint.textSize = size
        primaryPaint.textSize = size
        val orn = BarMetrics.scale(rowHeight(), density)
        val pad = 3f * density * orn
        val corner = 6f * density * orn
        var left = 0f
        for ((c, col) in recent.withIndex()) {
            val colW = widths[c]
            val cx = left + colW / 2f
            val cells = arrayOf(col.above, col.word, col.below)
            // A column's three cells fitted together: similar words cut alike would read as one.
            val present = (0 until RECENT_ROWS).filter { cells[it] != null }
            val fitted = fitAll(
                present.map { cells[it]!! },
                present.map { if (it == 1) primaryPaint else textPaint },
                present.map { colW },
            )
            for (r in 0 until RECENT_ROWS) {
                val word = cells[r] ?: continue
                val top = r * rowH
                val paint = if (r == 1) primaryPaint else textPaint
                if (r == 1) {
                    zoneRect.set(left + pad, top + pad, left + colW - pad, top + rowH - pad)
                    canvas.drawRoundRect(zoneRect, corner, corner, chipPaint)
                }
                val y = top + rowH / 2f - (paint.descent() + paint.ascent()) / 2f
                val shown = fitted[present.indexOf(r)]
                canvas.drawText(shown, cx, y, paint)
                // The badge previews the slide while this cell is held.
                val cell = c * RECENT_ROWS + r
                val count = col.counts.getOrElse(r) { 0 }
                val held = adjustArmed && adjustZone == ZONE_RECENT && adjustCell == cell
                val badgeX = cx + paint.measureText(shown) / 2f + BADGE_GAP_DP * density * orn
                val badgeY = y + paint.ascent() + 3f * density * orn
                if (held && BarAdjust.blockArmed(count, adjustSteps)) {
                    drawBlockMark(canvas, orn, badgeX, badgeY)
                } else {
                    val tier = KineticaConstants.personalTier(
                        if (held) BarAdjust.effectiveCount(count, adjustSteps, reinforceIncrement) else count,
                    )
                    if (tier > 0 && BarAdjust.badgeShown(badgesWhileAdjusting, held)) {
                        drawTierBadge(canvas, tier, orn, badgeX, badgeY)
                    }
                }
            }
            canvas.drawRect(left + colW - 1f, h * 0.1f, left + colW + 1f, h * 0.9f, dividerPaint)
            left += colW
        }
    }

    /**
     * The pending-block mark: a ring with a bar through it, drawn where the tier badge would be.
     * A shape, not a glyph, so it needs no font metrics and themes with the badge it replaces.
     */
    private fun drawBlockMark(canvas: Canvas, orn: Float, cx: Float, cy: Float) {
        val r = 3.6f * density * orn
        val stroke = badgePaint.strokeWidth
        val style = badgePaint.style
        badgePaint.style = Paint.Style.STROKE
        badgePaint.strokeWidth = 1.2f * density * orn
        canvas.drawCircle(cx, cy, r, badgePaint)
        canvas.drawLine(cx - r * 0.7f, cy + r * 0.7f, cx + r * 0.7f, cy - r * 0.7f, badgePaint)
        badgePaint.style = style
        badgePaint.strokeWidth = stroke
    }

    /**
     * The shortcuts button: a 3 by 3 grid of squares, [size] px across, centred on ([cx], [cy]).
     * A shape, as the block mark is: no font or drawable, and it themes with the text.
     */
    private fun drawShortcutsGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        glyphPaint.color = color
        val cell = size * GRID_CELL_FRACTION
        val pitch = (size - cell) / 2f
        val left = cx - size / 2f
        val top = cy - size / 2f
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                val x = left + c * pitch
                val y = top + r * pitch
                canvas.drawRect(x, y, x + cell, y + cell, glyphPaint)
            }
        }
    }

    /**
     * Personal-weight badge riding a word's top-right: tier 1 is the center dot, tiers 2..7 fill
     * the six hexagon corners clockwise from the top.
     */
    private fun drawTierBadge(canvas: Canvas, tier: Int, orn: Float, cx: Float, cy: Float) {
        val r = 1.2f * density * orn
        canvas.drawCircle(cx, cy, r, badgePaint)
        val ring = 3.2f * density * orn
        val corners = (tier - 1).coerceAtMost(6)
        for (k in 0 until corners) {
            val rad = Math.toRadians(-90.0 + k * 60.0)
            canvas.drawCircle(
                cx + (ring * Math.cos(rad)).toFloat(),
                cy + (ring * Math.sin(rad)).toFloat(),
                r,
                badgePaint,
            )
        }
    }

    private fun fitAll(words: List<String>, paints: List<Paint>, widths: List<Float>): List<String> {
        val inset = TEXT_INSET_DP * density * BarMetrics.scale(rowHeight(), density)
        return BarFit.fitGroup(words, widths.map { it - inset }, middleCut) { i, w -> paints[i].measureText(w) }
    }

    private fun fit(word: String, paint: Paint, maxW: Float): String {
        val inset = TEXT_INSET_DP * density * BarMetrics.scale(rowHeight(), density)
        return BarFit.fit(word, maxW - inset, middleCut) { paint.measureText(it) }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (chipTouch(ev)) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downZone = zoneAt(ev.x)
                downWord = wordAt(downZone)?.word
                downX = ev.x
                downY = ev.y
                downTime = ev.eventTime
                downZoneName = zoneName(downZone)
                lastTouchY = ev.y
                resetAdjust()
                // Anywhere on the words, in either direction, once there is a page to go to.
                // Not from the retype button or a recent column, which are not word zones.
                pageSwipeCandidate = pageCount() > 1 && downZone != ZONE_RETYPE && downZone != ZONE_RECENT &&
                    !isEmojiZone(downZone) &&
                    downZone != ZONE_SHORTCUTS && !actionsVisible()
                pageSwipeConsumed = false
                recentDownCell = if (downZone == ZONE_RECENT) recentCellAt(ev.x, ev.y) else -1
                if (downZone == ZONE_RECENT) downWord = recentCellSuggestion(recentDownCell)?.word
                // In a recent column only the committed word in the middle can be slid.
                val recentHold = downZone == ZONE_RECENT &&
                    BarAdjust.recentCellAdjustable(recentDownCell, RECENT_ROWS) &&
                    recentCellSuggestion(recentDownCell) != null
                if (downZone >= 0 || recentHold) {
                    longPressHandler.postDelayed(reinforceRunnable, REINFORCE_HOLD_MS)
                }
                if (flickEnabled && !correctionMode && downZone != ZONE_RETYPE && !isBesideZone(downZone)) {
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                lastTouchY = ev.y
                if (adjustArmed) {
                    // One tier step per fixed travel; truncation toward zero keeps a small wobble
                    // around the start at step 0.
                    val raw = ((adjustStartY - ev.y) / (reinforceStepDp * density)).toInt()
                    // Clamped so travel past the blocking step changes nothing: the badge stops
                    // and shows the block, so the armed state reads before the lift.
                    val steps = BarAdjust.clampSteps(adjustTarget?.count ?: 0, raw)
                    if (steps != adjustSteps) {
                        adjustSteps = steps
                        listener?.onReinforceStep()
                        invalidate()
                    }
                    return true
                }
                if (pageSwipeConsumed) return true
                // A column's swap, decided before the hold arms, cancels the arm: the two never
                // read the same travel.
                if (downZone == ZONE_RECENT &&
                    BarAdjust.recentSwap(ev.x - downX, ev.y - downY, RECENT_SWIPE_DP * density)
                ) {
                    longPressHandler.removeCallbacks(reinforceRunnable)
                }
                // After the armed long press, which owns the pointer once it fires, and before
                // the flick, which shares the whole bar with paging. BarPaging refuses any drag
                // that travels further vertically than horizontally, keeping the three apart.
                val next = if (pageSwipeCandidate) {
                    BarPaging.pageFor(
                        page, pageCount(), ev.x - downX, ev.y - downY,
                        PAGE_SWIPE_TRAVEL_DP * density,
                    )
                } else {
                    -1
                }
                if (next >= 0) {
                    pageSwipeConsumed = true
                    longPressHandler.removeCallbacks(reinforceRunnable)
                    downZone = -1
                    recycleTracker()
                    page = next
                    invalidate()
                    return true
                }
                velocityTracker?.addMovement(ev)
                if (flickEnabled && !correctionMode && downZone >= 0 && !isBesideZone(downZone)) {
                    val vt = velocityTracker
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000)
                        if (-vt.yVelocity > FLICK_VELOCITY_DP_S * density) {
                            longPressHandler.removeCallbacks(reinforceRunnable)
                            wordAt(downZone)?.let {
                                lift("flick", ev)
                                listener?.onSuggestionPicked(it.word)
                            }
                            downZone = -1
                            recycleTracker()
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                longPressHandler.removeCallbacks(reinforceRunnable)
                // A letter aimed at the top row that landed on the bar's edge: typed below, never picked or swapped.
                // A hold that armed is no tap.
                if (!adjustArmed && listener?.onBarEdgeTap(
                        BarLift(
                            "key", "edge", downZoneName, recentDownCell, -1, downX, downY, ev.x, ev.y, width, height,
                            downTime, ev.eventTime,
                        ),
                    ) == true
                ) {
                    resetAdjust()
                    pageSwipeConsumed = false
                    downZone = -1
                    recycleTracker()
                    invalidate()
                    return true
                }
                // A recent cell is never a correction pick, so its hold in place reinforces.
                val correcting = (correctionMode || isBesideZone(adjustZone)) && adjustZone >= 0
                if (adjustArmed && BarAdjust.appliesOnLift(correcting, adjustSteps)) {
                    adjustTarget?.let {
                        if (BarAdjust.blockArmed(it.count, adjustSteps)) {
                            listener?.onSuggestionBlocked(it.word, adjustSource)
                        } else {
                            listener?.onSuggestionReinforced(it.word, adjustDelta(it.count, adjustSteps))
                        }
                    }
                    resetAdjust()
                    downZone = -1
                    recycleTracker()
                    invalidate()
                    return true
                }
                // Armed but falling through to the pick: clear the arm's preview whether or not
                // the pick redraws.
                if (adjustArmed) {
                    resetAdjust()
                    invalidate()
                }
                if (pageSwipeConsumed) {
                    pageSwipeConsumed = false
                    downZone = -1
                    recycleTracker()
                    return true
                }
                // A vertical swipe on a column brings a neighbour into place, down for the word
                // above and up for the word below, or the other way round by setting. Its own
                // travel decides it, wherever it lifts: on the vc130 gate a column's lifts came
                // 122-300 px from the down point, on a 137 px bar, and 45 of 47 were refused.
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (downZone == ZONE_RECENT && recentDownCell >= 0 &&
                    BarAdjust.recentSwap(dx, dy, RECENT_SWIPE_DP * density)
                ) {
                    val col = recent.getOrNull(recentDownCell / RECENT_ROWS)
                    val word = if (BarAdjust.swapTakesAbove(dy, recentSwipeReversed)) col?.above else col?.below
                    if (col != null && word != null) {
                        DecodeTrace.log { "  bar swipe dx=${dx.toInt()} dy=${dy.toInt()} h=$height" }
                        lift("swap", ev, back = col.back)
                        listener?.onRecentPicked(col.back, word)
                        performClick()
                    } else {
                        lift("refuse", ev, why = "empty")
                    }
                    downZone = -1
                    recycleTracker()
                    return true
                }
                // Past the slide, the paging and the swap, which are the bar's own travel: any
                // other lift off the bar is a stroke that started on its edge, and picks nothing.
                if (!BarAdjust.liftInBar(ev.x, ev.y, width, height)) {
                    if (downZone != -1) {
                        DecodeTrace.log { "  bar refused zone=$downZone dx=${dx.toInt()} dy=${dy.toInt()} h=$height" }
                        lift("refuse", ev, why = "off")
                    }
                    downZone = -1
                    recycleTracker()
                    return true
                }
                velocityTracker?.addMovement(ev)
                val zone = zoneAt(ev.x)
                if (downZone == ZONE_RECENT) {
                    val cell = recentCellAt(ev.x, ev.y)
                    if (zone == ZONE_RECENT && cell == recentDownCell) {
                        val col = recent.getOrNull(cell / RECENT_ROWS)
                        val word = when (cell % RECENT_ROWS) {
                            0 -> col?.above
                            2 -> col?.below
                            else -> null
                        }
                        if (col != null && word != null) {
                            lift("recent", ev, back = col.back)
                            listener?.onRecentPicked(col.back, word)
                            performClick()
                        } else {
                            lift("refuse", ev, why = "empty")
                        }
                    } else {
                        lift("refuse", ev, why = "cell")
                    }
                    downZone = -1
                    recycleTracker()
                    return true
                }
                if (zone == ZONE_SHORTCUTS && downZone == ZONE_SHORTCUTS) {
                    shortcutsForced = !shortcutsForced
                    lift("shortcuts", ev)
                    listener?.onShortcutsButton()
                    performClick()
                    downZone = -1
                    recycleTracker()
                    return true
                }
                if (isEmojiZone(zone) && zone == downZone) {
                    val e = emojiShown().getOrNull(ZONE_EMOJI_BASE - zone)
                    if (e == null) {
                        lift("refuse", ev, why = "empty")
                    } else {
                        lift("emoji", ev)
                        listener?.onEmojiForWord(e)
                        performClick()
                    }
                    downZone = -1
                    recycleTracker()
                    return true
                }
                if (zone == ZONE_RETYPE && downZone == ZONE_RETYPE) {
                    lift("retype", ev)
                    listener?.onRetype()
                    performClick()
                    downZone = -1
                    recycleTracker()
                    return true
                }
                if (zone <= ZONE_ACTION_BASE && zone == downZone) {
                    lift("action", ev)
                    listener?.onBarAction(ZONE_ACTION_BASE - zone)
                    performClick()
                    downZone = -1
                    recycleTracker()
                    return true
                }
                if (zone >= 0 && zone == downZone) {
                    val s = wordAt(zone)
                    if (s == null) lift("refuse", ev, why = "empty")
                    s?.let {
                        val fullIdx = pageStart() + zone
                        if (correctionMode) {
                            if (fullIdx != selectedIndex) {
                                selectedIndex = fullIdx
                                invalidate()
                                lift("correction", ev)
                                listener?.onCorrectionPicked(s.word)
                            } else {
                                lift("refuse", ev, why = "selected")
                            }
                        } else if (fullIdx < besideZones) {
                            lift("correction", ev)
                            listener?.onCorrectionPicked(s.word)
                        } else {
                            lift("pick", ev)
                            listener?.onSuggestionPicked(s.word)
                        }
                        performClick()
                    }
                } else if (downZone != -1) {
                    lift("refuse", ev, why = "zone")
                }
                downZone = -1
                recycleTracker()
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressHandler.removeCallbacks(reinforceRunnable)
                resetAdjust()
                pageSwipeConsumed = false
                downZone = -1
                recycleTracker()
                invalidate()
            }
        }
        return true
    }

    // ------------------------------------------------------------ word dropdowns

    /**
     * The chips on the bar now, oldest first, or none, which leaves the bar to its usual words.
     * The correction strip and a forced shortcut row are left alone: each is an offer of its own.
     */
    private fun chipSlots(): List<WordChips.Slot> {
        if (!wordDropdowns || correctionMode || besideZones > 0 || shortcutsForced) return emptyList()
        val current = WordChips.current(words.map { it.word }, boldAt, wordPending)
        return WordChips.shown(committedChips, current)
    }

    private fun chipWidth(): Float = wordsWidth() / WordChips.MAX

    private fun drawChips(canvas: Canvas, h: Float, chips: List<WordChips.Slot>, orn: Float, baseY: Float) {
        val chipW = chipWidth()
        val pad = 4f * density * orn
        val corner = 6f * density * orn
        val caret = CARET_DP * density * orn
        chipOutlinePaint.color = theme.accent
        chipOutlinePaint.strokeWidth = 1.5f * density * orn
        for ((i, slot) in chips.withIndex()) {
            val left = i * chipW
            zoneRect.set(left + pad, pad, left + chipW - pad, h - pad)
            canvas.drawRoundRect(zoneRect, corner, corner, chipPaint)
            if (i == openChip) canvas.drawRoundRect(zoneRect, corner, corner, chipOutlinePaint)
            val paint = if (slot.kind == WordChips.Kind.TYPING) primaryPaint else textPaint
            // A prediction is an offer, not a word written yet: drawn fainter.
            val alpha = paint.alpha
            if (slot.kind == WordChips.Kind.NEXT) paint.alpha = NEXT_CHIP_ALPHA
            // The word centred in what the caret leaves of the chip.
            val textLeft = left + pad
            val textRight = left + chipW - pad - caret * 2.2f
            val cx = (textLeft + textRight) / 2f
            val shown = fit(slot.label, paint, textRight - textLeft)
            canvas.drawText(shown, cx, baseY, paint)
            paint.alpha = alpha
            // The caret says the chip opens a list.
            if (slot.options.size > 1 || slot.kind != WordChips.Kind.COMMITTED) {
                val x = left + chipW - pad - caret * 1.6f
                val y = h / 2f
                caretPath.reset()
                caretPath.moveTo(x - caret / 2f, y - caret / 4f)
                caretPath.lineTo(x + caret / 2f, y - caret / 4f)
                caretPath.lineTo(x, y + caret / 3f)
                caretPath.close()
                canvas.drawPath(caretPath, badgePaint)
            }
        }
    }

    /**
     * A touch on the chips: a tap opens its chip's list, or closes it when that one is open.
     * False when the bar shows no chips or the touch went down off them, on an edge button, so
     * the bar's own handling takes it.
     */
    private fun chipTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val chips = chipSlots()
                chipDown = WordChips.chipAt(ev.x, wordsLeft(), wordsWidth(), chips.size)
                return chipDown >= 0
            }
            MotionEvent.ACTION_MOVE -> return chipDown >= 0
            MotionEvent.ACTION_UP -> {
                val down = chipDown
                chipDown = -1
                if (down < 0) return false
                val chips = chipSlots()
                val at = WordChips.chipAt(ev.x, wordsLeft(), wordsWidth(), chips.size)
                if (at == down && BarAdjust.liftInBar(ev.x, ev.y, width, height)) {
                    if (openChip == at) dismissDropdown() else showDropdown(at, chips[at])
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val was = chipDown >= 0
                chipDown = -1
                return was
            }
        }
        return chipDown >= 0
    }

    /**
     * Opens [slot]'s list in a window over the keys below the bar. The window covers all of
     * them, so a touch off the list closes it and types nothing.
     */
    private fun showDropdown(index: Int, slot: WordChips.Slot) {
        dismissDropdown()
        if (slot.options.isEmpty() || windowToken == null) return
        val container = parent as? View ?: return
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val cLoc = IntArray(2)
        container.getLocationInWindow(cLoc)
        val room = cLoc[1] + container.height - (loc[1] + height)
        if (room <= 0) return
        val list = DropdownView(slot, wordsLeft() + index * chipWidth())
        try {
            val win = PopupWindow(list, width, room).apply {
                isTouchable = true
                isFocusable = false
                isOutsideTouchable = false
                isClippingEnabled = false
                inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
                setOnDismissListener {
                    if (dropdownWindow === this) {
                        dropdownWindow = null
                        openChip = -1
                        openSlot = null
                        invalidate()
                    }
                }
            }
            win.showAtLocation(this, Gravity.NO_GRAVITY, loc[0], loc[1] + height)
            dropdownWindow = win
            openChip = index
            openSlot = slot
            invalidate()
        } catch (e: RuntimeException) {
            // A detached view or a dead token, as in the key popups' teardown races: no list.
            dropdownWindow = null
            openChip = -1
            openSlot = null
        }
    }

    /** Closes the open list, if any. */
    fun dismissDropdown() {
        val win = dropdownWindow ?: return
        dropdownWindow = null
        openChip = -1
        openSlot = null
        try {
            win.dismiss()
        } catch (e: RuntimeException) {
            // Already gone with its window.
        }
        invalidate()
    }

    /** The open list closes once its chip no longer shows what it was opened on. */
    private fun syncDropdown() {
        if (dropdownWindow == null) return
        if (chipSlots().getOrNull(openChip) != openSlot) dismissDropdown()
    }

    /** A pick from a chip's list: a committed word is rewritten, a live one committed. */
    private fun pickFromDropdown(slot: WordChips.Slot, index: Int) {
        dismissDropdown()
        val word = slot.options.getOrNull(index) ?: return
        if (slot.kind == WordChips.Kind.COMMITTED) {
            if (index != slot.selected) listener?.onRecentPicked(slot.back, word)
        } else {
            listener?.onSuggestionPicked(word)
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) dismissDropdown()
    }

    override fun onDetachedFromWindow() {
        dismissDropdown()
        super.onDetachedFromWindow()
    }

    /**
     * The list under a chip: one row per option, as tall as a bar row, in smaller type, the word
     * written now marked. A footer row holds Retype and, when the list is longer than the room
     * below the bar, arrows to page it; a drag up or down scrolls it too. A rightward swipe on a
     * word turns the list into that word's menu: block, unlearn and its three cases, with Back in
     * the footer, and a leftward swipe back to the list. Drawn with the bar's paints, so it themes with it.
     */
    private inner class DropdownView(private val slot: WordChips.Slot, private val chipLeft: Float) : View(context) {
        private val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val wordPaint = Paint(textPaint)
        private val boldPaint = Paint(primaryPaint)
        private val listRect = RectF()
        private val itemsRect = RectF()
        private val arrowPath = android.graphics.Path()
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

        /** The word whose menu shows, or null while the list does. */
        private var menuWord: String? = null
        private var scroll = 0f
        private var downX = 0f
        private var downY = 0f
        private var lastY = 0f
        private var downItem = -1
        private var downFooter: WordChips.FooterPart? = null
        private var dragging = false
        private var swiped = false
        private var shape = WordChips.Shape(0, false, 0f)

        private fun rowH(): Float = rowHeight()

        private fun items(): List<String> {
            val w = menuWord ?: return slot.options
            return WordChips.Action.entries.map { action ->
                when (action) {
                    WordChips.Action.BLOCK -> context.getString(R.string.word_dropdown_block, w)
                    WordChips.Action.UNLEARN -> context.getString(R.string.word_dropdown_unlearn, w)
                    else -> action.case!!.applyTo(w)
                }
            }
        }

        /** The footer's button: Back in a menu, Retype under a written word, else none. */
        private fun button(): String? = when {
            menuWord != null -> context.getString(R.string.word_dropdown_back)
            WordChips.hasRetype(slot.kind) -> context.getString(R.string.notice_retype)
            else -> null
        }

        private fun arrowWidth(): Float = rowH()

        private fun layoutList() {
            val rh = rowH()
            val orn = BarMetrics.scale(rh, density)
            wordPaint.set(textPaint)
            boldPaint.set(primaryPaint)
            wordPaint.textSize = BarMetrics.textSize(rh, textScale) * LIST_TEXT_SCALE
            boldPaint.textSize = wordPaint.textSize
            val items = items()
            val label = button()
            shape = WordChips.shape(items.size, height.toFloat(), rh, label != null)
            scroll = scroll.coerceIn(0f, shape.maxScroll)
            val pad = TEXT_INSET_DP * density * orn * 2f
            val widest = items.maxOfOrNull { boldPaint.measureText(it) } ?: 0f
            val footerW = if (shape.footer) (label?.let { boldPaint.measureText(it) } ?: 0f) + pad + 2f * arrowWidth() else 0f
            val barW = this@SuggestionBarView.width.toFloat()
            val listW = maxOf(chipWidth(), widest + pad, footerW).coerceAtMost(barW)
            val left = WordChips.listLeft(chipLeft, listW, barW)
            itemsRect.set(left, 0f, left + listW, shape.rows * rh)
            listRect.set(left, 0f, left + listW, itemsRect.bottom + if (shape.footer) rh else 0f)
        }

        override fun onDraw(canvas: Canvas) {
            layoutList()
            val rh = rowH()
            val orn = BarMetrics.scale(rh, density)
            val corner = 6f * density * orn
            // Opaque whatever the theme's bar, which a background image may show through.
            rowPaint.color = theme.suggestionBg
            rowPaint.alpha = 255
            canvas.drawRoundRect(listRect, corner, corner, rowPaint)
            val baseOff = rh / 2f - (wordPaint.descent() + wordPaint.ascent()) / 2f
            val pad = 4f * density * orn
            val items = items()
            canvas.save()
            canvas.clipRect(itemsRect)
            val first = (scroll / rh).toInt()
            for (i in first..minOf(items.size - 1, first + shape.rows)) {
                val top = itemsRect.top + i * rh - scroll
                val selected = menuWord == null && i == slot.selected
                if (selected || i == downItem) {
                    zoneRect.set(itemsRect.left + pad, top + pad, itemsRect.right - pad, top + rh - pad)
                    canvas.drawRoundRect(zoneRect, corner, corner, chipPaint)
                }
                val paint = if (selected) boldPaint else wordPaint
                canvas.drawText(fit(items[i], paint, itemsRect.width()), itemsRect.centerX(), top + baseOff, paint)
                if (i > first) canvas.drawRect(itemsRect.left + pad, top - 0.5f, itemsRect.right - pad, top + 0.5f, dividerPaint)
            }
            canvas.restore()
            if (shape.footer) drawFooter(canvas, rh, pad, baseOff, corner)
            borderPaint.color = theme.accent
            borderPaint.strokeWidth = 1.5f * density * orn
            canvas.drawRoundRect(listRect, corner, corner, borderPaint)
        }

        private fun drawFooter(canvas: Canvas, rh: Float, pad: Float, baseOff: Float, corner: Float) {
            val top = itemsRect.bottom
            canvas.drawRect(listRect.left, top - 0.5f, listRect.right, top + 0.5f, dividerPaint)
            val scrolls = shape.maxScroll > 0f
            val aw = if (scrolls) arrowWidth() else 0f
            if (downFooter == WordChips.FooterPart.BUTTON) {
                zoneRect.set(listRect.left + aw + pad, top + pad, listRect.right - aw - pad, top + rh - pad)
                canvas.drawRoundRect(zoneRect, corner, corner, chipPaint)
            }
            button()?.let {
                canvas.drawText(fit(it, boldPaint, listRect.width() - 2f * aw), listRect.centerX(), top + baseOff, boldPaint)
            }
            if (!scrolls) return
            val size = CARET_DP * density * BarMetrics.scale(rh, density)
            val cy = top + rh / 2f
            drawArrow(canvas, listRect.left + aw / 2f, cy, size, up = true, live = scroll > 0f)
            drawArrow(canvas, listRect.right - aw / 2f, cy, size, up = false, live = scroll < shape.maxScroll)
        }

        /** A paging arrow, faint at the end it can go no further toward. */
        private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, up: Boolean, live: Boolean) {
            val tip = if (up) -size / 2f else size / 2f
            arrowPath.reset()
            arrowPath.moveTo(cx - size / 2f, cy - tip / 2f)
            arrowPath.lineTo(cx + size / 2f, cy - tip / 2f)
            arrowPath.lineTo(cx, cy + tip / 2f)
            arrowPath.close()
            val alpha = badgePaint.alpha
            if (!live) badgePaint.alpha = DEAD_ARROW_ALPHA
            canvas.drawPath(arrowPath, badgePaint)
            badgePaint.alpha = alpha
        }

        private fun footerAt(x: Float, y: Float): WordChips.FooterPart? {
            if (!shape.footer || y < itemsRect.bottom || y > listRect.bottom) return null
            if (x < listRect.left || x > listRect.right) return null
            return WordChips.footerPartAt(x, listRect.left, listRect.width(), arrowWidth(), shape.maxScroll > 0f)
        }

        private fun itemAt(x: Float, y: Float): Int {
            if (x < itemsRect.left || x > itemsRect.right) return -1
            return WordChips.itemAt(y, itemsRect.top, rowH(), shape, scroll, items().size)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            layoutList()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Off the list: the list closes and the touch ends there.
                    if (!listRect.contains(ev.x, ev.y)) {
                        dismissDropdown()
                        return true
                    }
                    downX = ev.x
                    downY = ev.y
                    lastY = ev.y
                    dragging = false
                    swiped = false
                    downFooter = footerAt(ev.x, ev.y)
                    downItem = if (downFooter == null) itemAt(ev.x, ev.y) else -1
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> onMove(ev)
                MotionEvent.ACTION_UP -> {
                    if (!dragging && !swiped) onLift(ev)
                    endTouch()
                }
                MotionEvent.ACTION_CANCEL -> endTouch()
            }
            return true
        }

        private fun onMove(ev: MotionEvent) {
            if (swiped) return
            val dx = ev.x - downX
            val dy = ev.y - downY
            if (!dragging && downFooter == null && shape.maxScroll > 0f && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                dragging = true
                downItem = -1
            }
            if (dragging) {
                scroll = (scroll - (ev.y - lastY)).coerceIn(0f, shape.maxScroll)
                lastY = ev.y
                invalidate()
                return
            }
            // A leftward swipe in a menu goes back to the list, as Back does.
            if (menuWord != null && WordChips.isMenuSwipe(-dx, dy, MENU_SWIPE_DP * density)) {
                swiped = true
                menuWord = null
                scroll = 0f
                downItem = -1
                invalidate()
                return
            }
            val word = slot.options.getOrNull(downItem)
            if (menuWord == null && word != null && WordChips.isMenuSwipe(dx, dy, MENU_SWIPE_DP * density)) {
                swiped = true
                menuWord = word
                scroll = 0f
                downItem = -1
                invalidate()
            }
        }

        private fun onLift(ev: MotionEvent) {
            val part = downFooter
            if (part != null) {
                if (footerAt(ev.x, ev.y) != part) return
                performClick()
                when (part) {
                    WordChips.FooterPart.UP -> scroll = WordChips.pageScroll(scroll, shape, rowH(), down = false)
                    WordChips.FooterPart.DOWN -> scroll = WordChips.pageScroll(scroll, shape, rowH(), down = true)
                    WordChips.FooterPart.BUTTON -> onButton()
                }
                return
            }
            val item = downItem
            if (item < 0 || itemAt(ev.x, ev.y) != item) return
            performClick()
            val word = menuWord
            if (word == null) {
                pickFromDropdown(slot, item)
            } else {
                runAction(word, WordChips.Action.entries[item])
            }
        }

        private fun onButton() {
            if (menuWord != null) {
                menuWord = null
                scroll = 0f
                return
            }
            if (!WordChips.hasRetype(slot.kind)) return
            dismissDropdown()
            listener?.onChipRetype(slot.back)
        }

        private fun runAction(word: String, action: WordChips.Action) {
            dismissDropdown()
            val l = listener ?: return
            when (action) {
                WordChips.Action.BLOCK -> l.onSuggestionBlocked(word, WordChips.blockSource(slot, slot.options.indexOf(word)))
                WordChips.Action.UNLEARN -> l.onWordUnlearned(word)
                else -> l.onChipCased(slot.back, word, action.case!!)
            }
        }

        private fun endTouch() {
            downItem = -1
            downFooter = null
            dragging = false
            swiped = false
            invalidate()
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    private fun resetAdjust() {
        adjustArmed = false
        adjustZone = -1
        adjustTarget = null
        adjustCell = -1
        adjustSteps = 0
        adjustSource = BarAdjust.BlockSource.OTHER
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun recycleTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    /**
     * Width the retype button takes off the right edge, or 0 when it is off. Capped at a quarter
     * of the bar so a narrow keyboard keeps room for words.
     */
    private fun retypeWidth(): Float =
        if (retypeButton) (retypeButtonDp * density).coerceAtMost(width / 4f) else 0f

    /** Width the word zones divide between them. */
    private fun wordsWidth(): Float = width - retypeWidth() - emojiWidth() - wordsLeft()

    /** The emoji drawn: none while the shortcut row is over the words, or with no words. */
    private fun emojiShown(): List<String> =
        if (emoji.isEmpty() || words.isEmpty() || actionsVisible()) emptyList() else emoji

    /** Width the emoji cells take left of the retype button, 0 with none shown. */
    private fun emojiWidth(): Float =
        BarMetrics.emojiStripPx(emojiShown().size, BarMetrics.EMOJI_CELL_DP * density, width.toFloat())

    /** Whether [zone] is an emoji cell: [ZONE_EMOJI_BASE] down to one per cell. */
    private fun isEmojiZone(zone: Int): Boolean = zone <= ZONE_EMOJI_BASE && zone > ZONE_EMOJI_BASE - EmojiForWord.MAX

    /** One row's height: the bar's own unless [tallFactor] made room for recent words. */
    private fun rowHeight(): Float = height / tallFactor.coerceAtLeast(1f)

    /** The recent rows' text size: a third of the bar each. */
    private fun recentTextPx(): Float =
        BarMetrics.textSize(height.toFloat() / RECENT_ROWS, recentTextScale) * BarMetrics.RECENT_TEXT_SCALE

    /**
     * Each recent column's width: its widest word and the badge's room on both sides, as it is
     * centred; with [compactRecent] off, a thumb's margin more.
     */
    private fun recentWidths(): FloatArray {
        val size = recentTextPx()
        if (recentWidthsFor === recent && recentWidthsBar == width && recentWidthsText == size) return recentWidths
        recentWidthsFor = recent
        recentWidthsBar = width
        recentWidthsText = size
        val badge = 2f * (BADGE_GAP_DP + BADGE_REACH_DP) * density * BarMetrics.scale(rowHeight(), density)
        val room = badge + if (compactRecent) 0f else BarMetrics.RECENT_COLUMN_ROOMY_PAD_DP * density
        val least = density *
            if (compactRecent) BarMetrics.RECENT_COLUMN_MIN_DP else BarMetrics.RECENT_COLUMN_ROOMY_MIN_DP
        // Asked while the live words draw with the same paints: their size is put back.
        val textSize = textPaint.textSize
        val primarySize = primaryPaint.textSize
        textPaint.textSize = size
        primaryPaint.textSize = size
        recentWidths = FloatArray(recent.size) { c ->
            val col = recent[c]
            val word = maxOf(
                col.above?.let { textPaint.measureText(it) } ?: 0f,
                primaryPaint.measureText(col.word),
                col.below?.let { textPaint.measureText(it) } ?: 0f,
            )
            BarMetrics.recentColumnPx(width.toFloat(), size, word + room, least)
        }
        textPaint.textSize = textSize
        primaryPaint.textSize = primarySize
        return recentWidths
    }

    /** Width the shortcuts button takes off the left edge, or 0 when it is not shown; as [retypeWidth]. */
    private fun shortcutsWidth(): Float =
        if (shortcutsButtonShown()) (retypeButtonDp * density).coerceAtMost(width / 4f) else 0f

    /** Where the live words start: right of the shortcuts button and the recent-word columns. */
    private fun wordsLeft(): Float = shortcutsWidth() + recentWidths().sum()

    /** Column times [RECENT_ROWS] plus row, for a touch inside the recent-word columns. */
    private fun recentCellAt(x: Float, y: Float): Int {
        val col = BarMetrics.recentColumnAt(x - shortcutsWidth(), recentWidths())
        val row = (y / (height.toFloat() / RECENT_ROWS)).toInt().coerceIn(0, RECENT_ROWS - 1)
        return col * RECENT_ROWS + row
    }

    private fun zoneAt(xRaw: Float): Int {
        val vis = visible()
        if (width <= 0) return -1
        // The button is not a word zone: it is outside the paging arithmetic, so MAX_ZONES,
        // visible and pageCount ignore it.
        if (retypeButton && xRaw >= width - retypeWidth()) return ZONE_RETYPE
        val cells = emojiShown().size
        val cell = BarMetrics.emojiCellAt(xRaw, width - retypeWidth() - emojiWidth(), emojiWidth(), cells)
        if (cell >= 0) return ZONE_EMOJI_BASE - cell
        if (xRaw < shortcutsWidth()) return ZONE_SHORTCUTS
        if (recent.isNotEmpty() && xRaw < wordsLeft()) return ZONE_RECENT
        val x = xRaw - wordsLeft()
        val acts = visibleActions()
        if (acts.isNotEmpty()) {
            // Negative, like ZONE_RETYPE: see ZONE_ACTION_BASE.
            val i = (x / (wordsWidth() / acts.size)).toInt().coerceIn(0, acts.size - 1)
            return ZONE_ACTION_BASE - i
        }
        if (vis.isEmpty()) return -1
        return BarZones.zoneOf(pageLayout(vis), x)
    }

    private companion object {
        /** Most zones one page may hold, whatever the words measure. */
        const val MAX_ZONES = 5

        /** The autospace band, out of 255: visible behind the words without fighting them. */
        const val TIMER_ALPHA = 48

        /** Padding a word keeps inside its zone, shared by the packing and by [fit]. */
        private const val TEXT_INSET_DP = 8f

        // The tier badge rides the text's right edge at BADGE_GAP_DP, and its outermost dot
        // reaches BADGE_REACH_DP further (ring 3.2 + radius 1.2). Named so the width the packing
        // reserves and the position the drawing uses cannot drift apart.
        private const val BADGE_GAP_DP = 6f
        private const val BADGE_REACH_DP = 4.4f

        // A word's mark, left of it: small enough to read as a note on the word, not a letter.
        private const val MARK_GAP_DP = 3f
        private const val MARK_TEXT_FRACTION = 0.5f
        const val FLICK_VELOCITY_DP_S = 800f
        // Fixed, not the key long-press setting, which goes down to 25 ms and would let a slow
        // bar tap bump a word's weight. 450 ms spares a deliberate tap and still feels like the
        // key popups.
        const val REINFORCE_HOLD_MS = 450L
        // Default travel per weight-adjust step, about half a key height; the user's setting
        // moves it, and a tier per step keeps any word within reach.
        const val REINFORCE_STEP_DP = 24f
        // Horizontal travel before a drag pages instead of being a tap that wandered; matches
        // EdgeSwipeDetector's MIN_TRAVEL_DP so the two gestures feel alike. With the whole bar
        // as the start zone it also sets how far a thumb may drift across a word and
        // still commit it.
        const val PAGE_SWIPE_TRAVEL_DP = 30f
        // Not a word zone, so it cannot be an index into one.
        const val ZONE_RETYPE = -2

        // The recent-word columns: negative too, so no word gesture starts there.
        const val ZONE_RECENT = -3

        // The shortcuts button, at the left edge: negative, like the retype button.
        const val ZONE_SHORTCUTS = -4

        // The emoji cells after the words, cell i at `ZONE_EMOJI_BASE - i`, above ZONE_ACTION_BASE.
        const val ZONE_EMOJI_BASE = -5

        // The shortcuts grid: about a letter's height, each square a quarter of it.
        const val SHORTCUTS_GLYPH_OVER_TEXT = 0.8f
        const val GRID_CELL_FRACTION = 0.24f

        /** Rows in a recent-word column: the candidate above, the word, the next below. */
        const val RECENT_ROWS = 3

        /** Vertical travel that makes a touch on a recent column a swap, not a tap. */
        const val RECENT_SWIPE_DP = 16f

        /**
         * First shortcut cell; cell i is `ZONE_ACTION_BASE - i`. Negative, like [ZONE_RETYPE]:
         * `wordAt` returns null for any negative zone, so the 450 ms weight arm, the page swipe
         * and the upward flick stay off a row with no words behind it.
         */
        const val ZONE_ACTION_BASE = -10
        // A chip's caret, the sign it opens a list; and how faint a predicted next word is drawn.
        const val CARET_DP = 7f
        const val NEXT_CHIP_ALPHA = 150

        // A chip's list: its words a size down from the bar's, so more of a long word fits; how
        // far a rightward swipe on a word goes before its menu opens; how faint a spent arrow is.
        const val LIST_TEXT_SCALE = 0.8f
        const val MENU_SWIPE_DP = 32f
        const val DEAD_ARROW_ALPHA = 60

        // U+21BB. A symbol, not an icon: it themes with the text, scales with the bar and needs
        // no drawable.
        const val RETYPE_GLYPH = "\u21bb"
    }
}
