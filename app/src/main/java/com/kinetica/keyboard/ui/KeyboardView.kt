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
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import com.kinetica.keyboard.engine.AccentFolder
import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.GestureEngine
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutTransforms
import com.kinetica.keyboard.layout.SymbolRows
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.BackspaceController
import com.kinetica.keyboard.keys.DeleteSpan
import com.kinetica.keyboard.keys.ChordTrigger
import com.kinetica.keyboard.keys.EdgeSwipeBinding
import com.kinetica.keyboard.keys.EdgeSwipeBindings
import com.kinetica.keyboard.keys.EdgeSwipeDetector
import com.kinetica.keyboard.keys.EditPage
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.keys.HoldRepeat
import com.kinetica.keyboard.keys.SpacebarCursorController
import com.kinetica.keyboard.settings.ShiftSlide
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The keyboard surface: a plain custom View (the framework KeyboardView is
 * deprecated), hardware-accelerated Canvas rendering.
 *
 * Two rendering layers: a static bitmap (key backgrounds and labels,
 * re-rendered only on size/layout/shift changes) plus a dynamic overlay for
 * pressed keys, hue-cycling swipe trails, and key-contact bursts. A single
 * Choreographer callback drives frames only while something animates; at rest
 * there are zero invalidations. Zen mode gates all animation at enqueue time.
 *
 * Touch routing per pointer-down: letter keys stream to the GestureEngine,
 * the spacebar and backspace go to their slide controllers, and everything
 * else dispatches as a tap on lift.
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        /** Tap on a non-letter key (space, enter, shift, modes, punctuation); [repeat] a held key's repeat. */
        fun onKeyTap(key: Key, repeat: Boolean = false)

        /** Letter-key geometry changed (size or layout swap). */
        fun onGeometryChanged(geometry: KeyboardGeometry)

        /** Spacebar slide: one cursor step left (-1) or right (+1), a whole word when [byWord]. */
        fun onCursorMove(direction: Int, byWord: Boolean, select: Boolean = false)

        /** One backspace: [tap] true for a tap, false for a tick of the hold's repeat. */
        fun onDeleteChar(tap: Boolean)

        /**
         * Backspace slide staged one step ([forward]) or returned one, in [unit]: a character, a
         * word or a piece of one. Nothing is deleted yet; the service keeps the steps, computes
         * the span and feeds the preview back via [setDeletePreview]. Answers the unit the step
         * covered, null when nothing was staged.
         */
        fun onStageDelete(forward: Boolean, unit: DeleteSpan.Granularity): DeleteSpan.Granularity?

        /** Backspace slide cancelled: drop what is staged, deleting nothing. */
        fun onStageDeleteCleared()

        /** Backspace slide lifted after staging: commit what is still staged. */
        fun onCommitStagedDelete()

        /** Backspace slide lifted after a step under a selecting shift: what is staged stays selected. */
        fun onKeepStagedSelected()

        /** Edge-swipe shortcut output; "emoji" is a reserved value. */
        fun onEdgeSwipe(output: String)

        /** Alternate chosen from a long-press popup (plain lift = default). */
        fun onKeyAlternate(key: Key, text: String)

        /** Horizontal slide on a mode/enter key requesting a layer switch. */
        fun onModeSlide(target: KeyType)

        /** Gear selected in the ?123 hold popup: open the settings screen. */
        fun onSettingsRequested()

        /** A letter's long-press menu was held still: open its list in settings (#8). */
        fun onEditAlternates(letter: Char) = Unit

        /** Held on a symbol page's key past the edit delay: open that symbol's list. */
        fun onEditSymbolAlternates(symbol: String) = Unit

        /** Another board is on screen, by its layout's name. */
        fun onBoardShown(name: String) = Unit

        /**
         * A cell of the ?123 hold menu was chosen, by its index into [modeMenuCells].
         * The bar's vocabulary, but its own list: the two surfaces hold separate sets.
         */
        fun onMenuAction(index: Int)

        /** Synchronous query: does [key] have a chord under [trigger]? */
        fun hasChord(trigger: ChordTrigger, key: Char): Boolean

        /** A resting finger was dropped at its lift; the word may want its autospace now. */
        fun onRestingFingerDropped() = Unit

        /** What [key] shows of its chord under [trigger] while the trigger is held, or null. */
        fun chordLabel(trigger: ChordTrigger, key: Char): String? = null

        /** [trigger] held [heldMs] and a chord-assigned key tapped: fire it. */
        fun onChordTriggered(trigger: ChordTrigger, key: Char, heldMs: Long)

        /** A chord key typed instead of firing, for the trace: the trigger lifted, or it moved. */
        fun onChordMissed(trigger: ChordTrigger, key: Char, reason: String) = Unit

        /** Any key-down, [key] the one pressed; the service decides whether to vibrate. */
        fun onKeyPressFeedback(key: Key)

        /** A swipe crossed into a new key: the service decides whether to tick. */
        fun onSwipeKeyCrossed() = Unit

        /**
         * Spacebar tapped inside its spaceless zone: end the word, write no space. Its own
         * callback, not a flag on [onKeyTap]: only the service knows what ending a word means.
         */
        fun onSpacelessSpace()

        /** Spacebar tapped twice in quick succession: end the sentence. Sent only while the setting is on. */
        fun onDoubleSpace()
    }

    var listener: Listener? = null
    var engine: GestureEngine? = null

    /** Disables all animation work (trails, bursts) at enqueue time. */
    var zenMode = false

    /** Extra trail gate: also cleared in private (password) fields. Covers the lit keys too. */
    var trailsEnabled = true

    /** The apostrophe key's index in the layout, or -1 when the board has none. */
    private var apostropheKeyIdx = -1
    // The spacebar's index in this layout, for the meter: found once, not per frame.
    private var spaceKeyIdx = -1

    /** The apostrophe in strokes: the engine's board holds the key. A change rebuilds the board at once. */
    var apostropheStrokes = false
        set(value) {
            if (field == value) return
            field = value
            val l = layout ?: return
            if (keyRects.size == l.keys.size) buildGeometry(l)
        }

    /** The trail stays whole until its word ends ([releaseTrail]) instead of fading behind the thumb. */
    var keepTrail = false
        set(value) {
            if (field == value) return
            field = value
            trailRenderer.keeps = value
            if (!value) releaseTrail()
        }

    /** The word the trail was drawn for has ended: what was kept fades from now. */
    fun releaseTrail() {
        if (trailRenderer.release(SystemClock.uptimeMillis())) ensureAnimating()
    }

    /** The trail, the keys a swipe crosses lit, or both. */
    var swipeLook = SwipeLook.TRAIL
        set(value) {
            if (field == value) return
            field = value
            keyWake.clear()
        }

    var trailBaseHue: Float
        get() = trailRenderer.baseHue
        set(value) {
            trailRenderer.baseHue = value
        }

    /** The key borders' own colour, or null for the theme's hint colour. */
    var keyBorderColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            applyThemePaints()
            if (width > 0 && height > 0) renderStaticLayer()
            invalidate()
        }

    /** How the border colour runs across the board ([KeyBorder.colorAt]). */
    var keyBorderStyle = KeyBorder.Style.ONE
        set(value) {
            if (field == value) return
            field = value
            if (width > 0 && height > 0) renderStaticLayer()
            invalidate()
        }

    /** The border gradient's second colour, on the right. */
    var keyBorderColor2 = 0
        set(value) {
            if (field == value) return
            field = value
            if (width > 0 && height > 0) renderStaticLayer()
            invalidate()
        }

    /** The line round each key in dp, 0 = off; drawn in [keyBorderColor]. */
    var keyBorderDp = 0
        set(value) {
            if (field == value) return
            field = value
            updateBorderWidth()
            if (width > 0 && height > 0) renderStaticLayer()
            invalidate()
        }

    /** A fresh trail's width, dp; it tapers with age (TrailLook). */
    var trailWidthDp = TrailLook.WIDTH_DEFAULT
        set(value) {
            if (field == value) return
            field = value
            trailRenderer.fullWidthPx = value * density
        }

    /** The trail's opacity, percent, laid once over the whole trail. */
    var trailAlphaPct = TrailLook.ALPHA_DEFAULT
        set(value) {
            if (field == value) return
            field = value
            trailRenderer.layerAlpha = TrailLook.layerAlpha(value)
        }

    /** Saturation and value of the trail, from a typed colour or the presets'. */
    fun setTrailTone(saturation: Float, value: Float) {
        trailRenderer.saturation = saturation
        trailRenderer.value = value
    }

    /** How the trail turns into [trailGradientColor] along it ([TrailGradient]); a look, not motion. */
    var trailGradient: TrailGradient
        get() = trailRenderer.gradient
        set(value) {
            trailRenderer.gradient = value
        }

    /** The gradient's second colour, opaque ARGB. */
    var trailGradientColor: Int
        get() = trailRenderer.gradientColor
        set(value) {
            trailRenderer.gradientColor = value
        }

    /** How the trail is drawn ([TrailStyle]); a look, not motion. */
    var trailStyle: TrailStyle
        get() = trailRenderer.style
        set(value) {
            trailRenderer.style = value
        }

    /** The trail parts into red and blue copies with speed ([ChannelSplit]); with any style. */
    var trailSplit: Boolean
        get() = trailRenderer.split
        set(value) {
            trailRenderer.split = value
        }

    /** Rainbow trails only: the hue steps per key. */
    var trailCycles: Boolean
        get() = trailRenderer.cycles
        set(value) {
            trailRenderer.cycles = value
        }

    /** Shared rainbow: one hue by distance across both thumbs. */
    var trailShared: Boolean
        get() = trailRenderer.shared
        set(value) {
            trailRenderer.shared = value
        }

    /** Arm delay for backspace hold-repeat. */
    var backspaceHoldArmMs = 500L

    /** Backspace slide stages single characters instead of whole words. */
    var backspaceCharSlide: Boolean
        get() = backspaceController.charMode
        set(value) { backspaceController.charMode = value }

    /** The backspace slide's word unit: words, pieces or marks. */
    var wordSlideUnit: DeleteSpan.Granularity
        get() = backspaceController.wordUnit
        set(value) { backspaceController.wordUnit = value }

    /** Travel per staged word of the backspace slide; lower is faster. */
    var backspaceStepDp: Float
        get() = backspaceController.wordStepDp
        set(value) { backspaceController.wordStepDp = value }

    /** Travel that advances the spacebar's cursor slide by one step; lower is faster. */
    var spacebarStepDp: Float
        get() = spaceController.stepDp
        set(value) { spaceController.stepDp = value }

    /** Spacebar slide moves whole words instead of single characters. */
    var spacebarWordSlide: Boolean
        get() = spaceController.wordMode
        set(value) { spaceController.wordMode = value }

    /**
     * What a held shift does to the space and backspace slides (Prefs.SHIFT_SLIDE): swap their
     * step, or select. Once a step ran under it, the shift is spent: no case menu, and its lift
     * changes no case.
     */
    var shiftSlide = ShiftSlide.OFF
        set(value) {
            field = value
            applySlideFlip()
        }

    /** A second spacebar tap inside the double-tap window ends the sentence. */
    var doubleSpacePeriod: Boolean
        get() = spaceController.doubleSpacePeriod
        set(value) { spaceController.doubleSpacePeriod = value }

    /**
     * The spacebar's spaceless zone, [spacelessWidthPct] of its layout width from the left, ends the
     * word without writing a space.
     */
    var spacelessSpace: Boolean
        get() = spaceController.spacelessZone
        set(value) {
            if (spaceController.spacelessZone != value) {
                spaceController.spacelessZone = value
                renderStaticLayer()
                invalidate()
            }
        }

    /** Active edge-swipe shortcut set; swapped live on preference changes. */
    var edgeSwipeBindings: EdgeSwipeBindings = EdgeSwipeBindings.DEFAULTS
        set(value) {
            field = value
            spaceController.verticalSwipeBound =
                value.outputFor("space", EdgeSwipeBinding.Direction.UP) != null ||
                value.outputFor("space", EdgeSwipeBinding.Direction.DOWN) != null
        }

    /**
     * Cells for the ?123 hold menu, ordered and filtered by the service. Empty falls back to
     * the gear, so the hold is never a dead gesture.
     */
    var modeMenuCells: List<String> = emptyList()

    /** Threshold for long-press alternates on tap-dispatched keys. */
    var longPressMs = 500L

    /**
     * The long-press menu opens at the lift of an armed hold and stays open for a tap
     * ([LiftMenu]); never elevated above the view, since a tap must reach it.
     */
    var holdMenuOnLift = false
        set(value) {
            field = value
            if (!value) liftMenu.clear()
        }

    private val liftMenu = LiftMenu()

    // A menu opened at a lift, waiting for a tap: the route and key its touch takes over.
    private var stickyPopup = false
    private var stickyRoute = ROUTE_NONE
    private var stickyKeyIdx = -1

    /** ?123 lead-in before a letter tap counts as a chord. See the interaction table. */
    var chordArmMs = CHORD_ARM_MS_DEFAULT

    /** The spacebar's own lead-in, longer: it is pressed every word. */
    var spaceChordArmMs = SPACE_CHORD_ARM_MS_DEFAULT

    var layoutMode: LayoutMode = LayoutMode.FULL
        set(value) {
            if (field != value) {
                field = value
                cancelActivePointers()
                if (width > 0 && height > 0) rebuild()
            }
        }

    /**
     * Side inset in dp, from the setting. Applied to the key block only: the background still
     * paints edge to edge, so the inset reads as a margin around the keys, not a smaller keyboard.
     *
     * Declared above the init block because rebuild reads it: InitOrderTest fails a property
     * that a running init block would read as null.
     */
    var sidePadDp: Int = 0
        set(value) {
            val clamped = value.coerceIn(0, LayoutTransforms.MAX_SIDE_PAD_DP)
            if (field == clamped) return
            field = clamped
            if (width > 0 && height > 0) rebuild()
        }

    /** Inset that clears a display cutout meeting the keys; the larger of it and the margin wins. */
    private var cutoutPadPx = 0f
    private val windowXy = IntArray(2)

    /**
     * The landscape arrangement, or null in portrait. Only the full layout mode takes it; the
     * others keep their own projection in both orientations.
     */
    var landscapeArrangement: LandscapeArrangement? = null
        set(value) {
            if (field == value) return
            field = value
            cancelActivePointers()
            if (width > 0 && height > 0) rebuild()
        }

    /**
     * Long-press grid width in cells (#8), or 0 for the strip above the key. The strip holds
     * [STRIP_MAX_CELLS] and wraps into a second row past that.
     */
    var popupColumns: Int = 0

    /** The spaceless zone's share of the spacebar's layout width, in percent; set by the service. */
    var spacelessWidthPct: Int = LayoutTransforms.SPACELESS_DEFAULT_PCT
        set(value) {
            if (field == value) return
            field = value
            if (width > 0 && height > 0) rebuild()
        }

    /** Where each key's spaceless zone ends, in pixels ([LayoutTransforms.Projection.spaceless]). */
    private var spacelessEdges = FloatArray(0)

    /** Landscape split gap, percent of the view width between the halves; set by the service. */
    var landscapeSplitGapPct: Int = 0
        set(value) {
            if (field == value) return
            field = value
            if (width > 0 && height > 0 && landscapeArrangement == LandscapeArrangement.SPLIT) rebuild()
        }

    /** The editing page's Select is on: its key is drawn pressed until it ends. */
    var selectLit = false
        set(value) {
            if (field != value) {
                field = value
                renderStaticLayer()
                invalidate()
            }
        }

    /** Small dot on the spacebar while autospace is enabled. */
    var autospaceDot = false
        set(value) {
            if (field != value) {
                field = value
                renderStaticLayer()
                invalidate()
            }
        }

    /**
     * Status text at the spacebar's bottom-center (active language code, mode
     * markers); null hides it. Drawn at the 40%-alpha hint convention so it
     * reads as ambient state, not a key label. The service owns the content
     * (language is otherwise invisible until cycled).
     */
    var languageLabel: String? = null
        set(value) {
            if (field != value) {
                field = value
                renderStaticLayer()
                invalidate()
            }
        }

    /**
     * Transient text across the spacebar after a shortcut, or null. The service owns the
     * timer and this only draws it: centred at the label size, where the spacebar has no
     * label of its own, so the dot and the language code keep their places.
     */
    var spacebarNotice: String? = null
        set(value) {
            if (field != value) {
                field = value
                renderStaticLayer()
                invalidate()
            }
        }

    /**
     * The action enter runs in this field, as a word on the key (Search, Send), or null for
     * the key's own glyph. The service owns it, per field.
     */
    var enterLabel: String? = null
        set(value) {
            if (field != value) {
                field = value
                renderStaticLayer()
                invalidate()
            }
        }

    /**
     * Words per minute at the spacebar's bottom-right, or null. The overlay draws it, not the
     * static layer, so it changes at every commit without redrawing every key.
     */
    var speedLabel: String? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** True when enter runs an action, so its hold adds [LayoutMutations.NEWLINE_ALTERNATE] as the last cell. */
    var enterNewlineCell = false

    /** Enter's hold runs the field's action, where a tap writes the newline: its cell comes first. */
    var enterActionCell = false

    private var layout: KeyboardLayout? = null

    /** The board as set; [layout] is what is drawn, the numpad and editing page twinned under a landscape split. */
    private var sourceLayout: KeyboardLayout? = null
    private val keyRects = ArrayList<RectF>()
    private val keyInsets = ArrayList<RectF>()
    private var uppercase = false
    private var staticLayer: Bitmap? = null
    private var engineActive = false

    private val density = resources.displayMetrics.density
    /** Set from each page's key width as it is laid out ([KeyGlyphs.gapPx]). */
    private var keyGapPx = KeyGlyphs.GAP_DP * density
    private val cornerPx = 7f * density

    private val trailRenderer = TrailRenderer(density)

    // A touch's samples before it is a swipe, laid into the trail once it is one.
    private val trailLeadIn = TrailLeadIn(MAX_POINTERS, TRAIL_LEAD_IN_POINTS, density)
    private val burstRenderer = BurstRenderer(density)
    private val keyWake = KeyWake()
    private val wakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val wakeRect = RectF()
    private var animating = false

    // The view's one clock: every effect is asked whether it still moves, and the callback is
    // posted again only while one does. Timed only while the DEV trace is on.
    private val frameBurst = FrameBurst()
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            paced = false
            val now = SystemClock.uptimeMillis()
            val traced = DecodeTrace.enabled
            if (traced) frameBurst.frame(frameTimeNanos)
            val moving = movingEffects(now)
            if (traced) frameBurst.ran(moving)
            invalidate()
            // One more host frame after landing, to take the last one away.
            if (moving and FrameBurst.FX_FLIGHT != 0 || flightDrawn) flightHost?.invalidate()
            if (traced && frameBurst.full()) endFrameBurst()
            when {
                moving == 0 -> {
                    animating = false
                    endFrameBurst()
                }
                // The surface's rises overlap, so its frames never end by themselves: with the drift, at the cap.
                FrameBurst.ambientOnly(moving) -> {
                    if (traced) frameBurst.paced()
                    paced = true
                    val wait = KeyBorder.driftDelayMs(SystemClock.uptimeMillis() - now)
                    Choreographer.getInstance().postFrameCallbackDelayed(this, wait)
                }
                else -> Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    /** The `FrameBurst.FX_` bits of every effect still moving at [now]; each prunes what has ended. */
    private fun movingEffects(now: Long): Int {
        var m = 0
        if (trailRenderer.prune(now)) m = m or FrameBurst.FX_TRAIL
        if (burstRenderer.prune(now)) m = m or FrameBurst.FX_BURST
        if (keyWake.anyLit(now)) m = m or FrameBurst.FX_WAKE
        if (tapRings.anyAlive(now)) m = m or FrameBurst.FX_RING
        if (keySprings.anyMoving(now)) m = m or FrameBurst.FX_SPRING
        if (touchPills.anyMoving(now)) m = m or FrameBurst.FX_PILL
        if (trailRenderer.windAlive(now)) m = m or FrameBurst.FX_WIND
        if (wordFlight.alive(now)) m = m or FrameBurst.FX_FLIGHT
        if (rhythm.alive(now)) m = m or FrameBurst.FX_METER
        if (ripples.anyAlive(now)) m = m or FrameBurst.FX_RIPPLE
        if (wordGlow.alive(now)) m = m or FrameBurst.FX_GLOW
        if (surfaceRises.anyAlive(now)) m = m or FrameBurst.FX_SURFACE
        if (driftMoves()) m = m or FrameBurst.FX_DRIFT
        return m
    }

    private fun endFrameBurst() {
        if (DecodeTrace.enabled) frameBurst.line()?.let { line -> DecodeTrace.log { line } }
        frameBurst.reset()
    }

    /** The phone's animator duration scale, read per field and watched: 0 turns every Look > Motion effect off. */
    var animatorScale = 1f
        set(value) {
            field = value
            tapRings.lifeMs = MotionGate.scaled(TapRings.LIFE_MS, value)
            keySprings.timeScale = value
            touchPills.timeScale = value
            trailRenderer.windTimeScale = value
            // The wave's travel is motion: still at scale 0, its shape kept.
            trailRenderer.waveTimeScale = value
            wordFlight.lifeMs = MotionGate.scaled(WordFlight.LIFE_MS, value)
            rhythm.timeScale = value
            ripples.lifeMs = MotionGate.scaled(Ripples.LIFE_MS, value)
            wordGlow.lifeMs = MotionGate.scaled(WordGlow.LIFE_MS, value)
            surfaceRises.lifeMs = MotionGate.scaled(SurfaceRises.RISE_MS, value)
            driftPeriodMs = MotionGate.scaled(KeyBorder.DRIFT_PERIOD_MS, value)
            syncDrift()
        }

    /**
     * The Look > Motion switches and their settings. Set per field after [zenMode] and [trailsEnabled]
     * (`applyViewConfig`), so the surface starts or stops on the field's own gate.
     */
    var motion = Motion()
        set(value) {
            field = value
            trailRenderer.windGain = Wind.gain(value.windStrength)
            ripples.gain = Ripples.gain(value.rippleStrength)
            surfaceRises.tempo = SurfaceRises.tempo(value.surfaceSpeed)
            restartSurface(SURFACE_REST_MS)
            syncDrift()
        }

    private fun motionRuns(switchOn: Boolean): Boolean = MotionGate.runs(switchOn, animatorScale, zenMode, trailsEnabled)

    private val tapRings = TapRings()
    private val ripples = Ripples()

    // The ripple's mesh over the static layer, sized at each rebuild; no columns, no mesh.
    private var meshCols = Ripples.NO_MESH
    private var meshRows = Ripples.NO_MESH
    private var meshPxPerKw = 0f
    private var meshBase = FloatArray(0)
    private var meshWarp = FloatArray(0)
    private val keySprings = KeySprings()
    private val touchPills = TouchPills()
    private val pillBox = FloatArray(4)
    private val pillRect = RectF()
    private val pillEdgePx = PILL_EDGE_DP * density
    private val pillEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }
    private val wordFlight = WordFlight()
    private val flightAt = FloatArray(2)
    private val flightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val flightGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private var flightColor = 0
    private var flightTextPx = 0f
    private var flightDrawn = false

    // Where the last engine touch lifted, the flight's start; NaN before any.
    private var lastLiftX = Float.NaN
    private var lastLiftY = Float.NaN

    /** The parent that draws the flight over the bar and the keys ([drawFlight]); the clock redraws it. */
    var flightHost: View? = null

    /**
     * [written] is in the text and its bar: it flies from the last lift to ([toX], [toY]) in the
     * host's coordinates, landing at [textPx]. Once per word in hand, and only with no thumb down.
     */
    fun flyWord(written: String, toX: Float, toY: Float, textPx: Float) {
        if (!motionRuns(motion.flight) || lastLiftX.isNaN() || flightHost == null) return
        var thumbsDown = false
        for (r in routeByPointer) if (r == ROUTE_ENGINE) thumbsDown = true
        if (!wordFlight.shouldFly(written, thumbsDown)) return
        flightTextPx = textPx
        flightColor = trailRenderer.effectColor(lastLiftStream)
        wordFlight.start(written, left + lastLiftX, top + lastLiftY, toX, toY, SystemClock.uptimeMillis())
        ensureAnimating()
    }

    /** The word in hand ended: the next word flies even when spelled the same. */
    fun flightWordEnded() = wordFlight.wordEnded()

    private val wordGlow = WordGlow()

    private val surfaceRises = SurfaceRises()

    // The keys that may rise, their centres in px, filled at each rebuild.
    private var surfaceXs = FloatArray(0)
    private var surfaceYs = FloatArray(0)
    private var surfaceOk = BooleanArray(0)
    private var surfaceKeys = 0

    // Visible to the user (the view, its parents, the window) and the screen on: the surface's rest.
    private var shownToUser = false
    private var screenOn = true

    // A risen key is the static layer's own pixels for it, scaled: its look exactly, never less.
    private var surfaceShader: BitmapShader? = null
    private val surfaceKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val surfaceMatrix = Matrix()
    private val surfaceShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }
    private val surfaceBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val surfaceRect = RectF()
    private val surfacePath = Path()
    private val surfaceShadowPx = SurfaceRises.SHADOW_DP * density
    private val surfaceSpreadPx = SurfaceRises.SHADOW_SPREAD_DP * density
    private val surfaceLiftPx = SurfaceRises.LIFT_DP * density
    private val surfaceBorderPx = SurfaceRises.BORDER_DP * density

    // A delayed post, not the frame clock. The rises it starts overlap, so the board draws at the
    // ambient effects' cap while the surface runs.
    private val surfaceTick = object : Runnable {
        override fun run() {
            if (!surfaceArmed()) return
            val now = SystemClock.uptimeMillis()
            val rose = surfaceRises.tick(now, surfaceXs, surfaceYs, surfaceOk, width.toFloat(), height.toFloat(), meshPxPerKw)
            if (rose > 0) ensureAnimating()
            holdHandler.postDelayed(this, surfaceRises.nextDelayMs())
        }
    }

    /** The surface may move now: switched on and gated, shown, the screen on, no thumb down, keys to raise. */
    private fun surfaceArmed(): Boolean {
        if (!motionRuns(motion.surface) || !shownToUser || !screenOn || surfaceKeys == 0) return false
        for (r in routeByPointer) if (r != ROUTE_NONE) return false
        return true
    }

    /** The surface's next tick in [delayMs], if it may move; otherwise none. */
    private fun restartSurface(delayMs: Long) {
        holdHandler.removeCallbacks(surfaceTick)
        if (surfaceArmed()) holdHandler.postDelayed(surfaceTick, delayMs)
    }

    /** No more ticks, and every risen key back in the static layer. */
    private fun stopSurface() {
        holdHandler.removeCallbacks(surfaceTick)
        if (surfaceRises.anyAlive(SystemClock.uptimeMillis())) invalidate()
        surfaceRises.clear()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shownToUser = isVisible
        if (isVisible) restartSurface(SURFACE_REST_MS) else stopSurface()
        // Hidden, movingEffects drops the drift's bit and the clock stops; shown, it starts again.
        syncDrift()
    }

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        screenOn = screenState == SCREEN_STATE_ON
        if (screenOn) restartSurface(SURFACE_REST_MS) else stopSurface()
        syncDrift()
    }

    // Border drift: whether the static layer was drawn without borders, so they move on top.
    private var driftDrawn = false
    private var driftPeriodMs = KeyBorder.DRIFT_PERIOD_MS
    // The drift's place this frame, read by every border drawn over the static layer.
    private var borderPhase = 0f
    // A frame posted late for the drift's cap, to bring forward when another effect starts.
    private var paced = false

    /** The borders travel: switched on and gated, a style that varies, a line to draw. */
    private fun bordersDrift(): Boolean =
        motionRuns(motion.drift) && keyBorderStyle != KeyBorder.Style.ONE &&
            keyBorderDp > 0 && borderPaint.strokeWidth > 0f

    /** The drift costs frames now: drawn so, the board shown and the screen on. */
    private fun driftMoves(): Boolean = driftDrawn && shownToUser && screenOn

    /** The static layer redrawn when the drift turns on or off; the clock started while it moves. */
    private fun syncDrift() {
        if (bordersDrift() != driftDrawn && width > 0 && height > 0) {
            renderStaticLayer()
            invalidate()
        } else if (driftMoves()) {
            ensureAnimating()
        }
    }

    /** Every key's line over the static layer, at the drift's place now. */
    private fun drawDrift(canvas: Canvas) {
        if (!driftDrawn) return
        val l = layout ?: return
        for (i in l.keys.indices) {
            if (l.keys[i].chromeless || i !in keyInsets.indices) continue
            drawBorder(canvas, keyInsets[i], borderColorOf(i, borderPhase))
        }
    }

    /** The key slot [i] has up now, or -1: a pressed key draws its own press instead. */
    private fun risenKey(i: Int, now: Long): Int {
        val idx = surfaceRises.key(i)
        return if (surfaceRises.lift(i, now) <= 0f || idx !in keyInsets.indices || idx in pressedKeys) -1 else idx
    }

    /**
     * Over an image the keys are see-through, so a risen key's resting place is left out of the
     * layers under it: its letter and line would show twice.
     */
    private fun clipOutRisen(canvas: Canvas, now: Long) {
        if (!motionRuns(motion.surface) || !surfaceRises.anyAlive(now)) return
        for (i in 0 until SurfaceRises.MAX_RISES) {
            val idx = risenKey(i, now)
            if (idx < 0) continue
            val r = keyInsets[idx]
            // A pixel more for the smoothed edge; between keys there is nothing to lose.
            canvas.clipOutRect(r.left - 1f, r.top - 1f, r.right + 1f, r.bottom + 1f)
        }
    }

    /**
     * Each risen key over the static layer: a soft shadow dropped under it, the key's own pixels scaled
     * up and moved up, a border fading in with the lift. Over an image the shadow stops at the key's
     * edge, or it would darken the key from below.
     */
    private fun drawRisen(canvas: Canvas, now: Long) {
        val shader = surfaceShader
        if (shader == null || !motionRuns(motion.surface) || !surfaceRises.anyAlive(now)) return
        val border = if (keyBorderDp > 0 && borderPaint.strokeWidth > 0f) borderPaint.strokeWidth else surfaceBorderPx
        surfaceBorderPaint.strokeWidth = border
        for (i in 0 until SurfaceRises.MAX_RISES) {
            val lift = surfaceRises.lift(i, now)
            val idx = risenKey(i, now)
            if (idx < 0) continue
            val inset = keyInsets[idx]
            val s = SurfaceRises.scale(lift)
            val cx = inset.centerX()
            val cy = inset.centerY()
            val hw = inset.width() * s / 2f
            val hh = inset.height() * s / 2f
            val r = cornerPx * s
            val drop = surfaceShadowPx * lift
            val top = cy - surfaceLiftPx * lift
            val saved = if (overBackdrop) canvas.save() else -1
            if (saved != -1) {
                surfacePath.rewind()
                surfacePath.addRoundRect(cx - hw, top - hh, cx + hw, top + hh, r, r, Path.Direction.CW)
                canvas.clipOutPath(surfacePath)
            }
            // Stacked from the widest ring in: each adds a share, so the edge fades out without a blur.
            val layers = SurfaceRises.SHADOW_LAYERS
            surfaceShadowPaint.alpha = (255 * SurfaceRises.SHADOW_ALPHA * lift / layers).toInt()
            for (j in 0 until layers) {
                val out = surfaceSpreadPx * lift * (layers - 1 - j) / (layers - 1)
                surfaceRect.set(cx - hw - out, cy - hh + drop - out, cx + hw + out, cy + hh + drop + out)
                canvas.drawRoundRect(surfaceRect, r + out, r + out, surfaceShadowPaint)
            }
            if (saved != -1) canvas.restoreToCount(saved)
            surfaceMatrix.setScale(s, s, cx, cy)
            surfaceMatrix.postTranslate(0f, top - cy)
            shader.setLocalMatrix(surfaceMatrix)
            surfaceRect.set(cx - hw, top - hh, cx + hw, top + hh)
            canvas.drawRoundRect(surfaceRect, r, r, surfaceKeyPaint)
            val d = border / 2f
            surfaceRect.set(cx - hw + d, top - hh + d, cx + hw - d, top + hh - d)
            val line = borderColorOf(idx)
            surfaceBorderPaint.color = line
            // A drifting line is not in the key's pixels, and over an image not under it either: whole here.
            val share = if (overBackdrop && driftDrawn) 1f else SurfaceRises.borderAlpha(lift)
            surfaceBorderPaint.alpha = (Color.alpha(line) * share).toInt()
            canvas.drawRoundRect(surfaceRect, r - d, r - d, surfaceBorderPaint)
        }
    }

    // The word's keys, filled per word; the glow's colour, the thumb's that ended it.
    private val glowKeys = IntArray(WordGlow.MAX_KEYS)
    private var glowColor = 0
    private val glowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowRect = RectF()
    private val glowEdgePx = WordGlow.EDGE_DP * density

    /** [word] was written: its keys light in turn, in the colour of the thumb that ended it. */
    fun glowWord(word: String) {
        val l = layout
        if (!motionRuns(motion.flash) || l == null || word.isEmpty()) return
        // Folded, so an accented letter lights its base key, as the decode reads it.
        val letters = AccentFolder.fold(word.lowercase())
        var n = 0
        for (c in letters) {
            if (n >= glowKeys.size) break
            glowKeys[n++] = keyOfCode.getOrElse(l.alphabet.codeOf(c)) { -1 }
        }
        glowColor = trailRenderer.effectColor(lastLiftStream)
        wordGlow.start(glowKeys, n, SystemClock.uptimeMillis())
        if (wordGlow.count > 0) ensureAnimating()
    }

    /** Each lit key of the last word: a fill the letter shows through, and a brighter edge. */
    private fun drawGlow(canvas: Canvas, now: Long) {
        if (!motionRuns(motion.flash) || !wordGlow.alive(now)) return
        val base = Color.alpha(glowColor) / 255f
        glowFill.color = glowColor
        glowEdge.color = glowColor
        glowEdge.strokeWidth = glowEdgePx
        val d = glowEdgePx / 2f
        val r = (cornerPx - d).coerceAtLeast(0f)
        for (i in 0 until wordGlow.count) {
            val g = wordGlow.glowAt(i, now)
            val idx = wordGlow.key(i)
            if (g <= 0f || idx !in keyInsets.indices) continue
            val inset = keyInsets[idx]
            glowFill.alpha = (255 * base * WordGlow.FILL_ALPHA * g).toInt()
            canvas.drawRoundRect(inset, cornerPx, cornerPx, glowFill)
            glowRect.set(inset.left + d, inset.top + d, inset.right - d, inset.bottom - d)
            glowEdge.alpha = (255 * base * WordGlow.EDGE_ALPHA * g).toInt()
            canvas.drawRoundRect(glowRect, r, r, glowEdge)
        }
    }

    private val rhythm = RhythmMeter()
    private val meterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    // The thumb whose lift came last, and the colour its word ended in: the meter beats in it.
    private var lastLiftStream = StreamId.LEFT
    private var meterColor = 0
    private val meterRect = RectF()

    /** A word ended: the rhythm meter takes its beat. */
    fun meterBeat() {
        if (!motionRuns(motion.meter)) return
        meterColor = trailRenderer.effectColor(lastLiftStream)
        rhythm.beat(SystemClock.uptimeMillis())
        ensureAnimating()
    }

    /**
     * The meter's band along the spacebar's top edge, centred, as wide as the level, with a peak mark
     * either side; in the trail's colour. Not while the spacebar is held.
     */
    private fun drawMeter(canvas: Canvas, l: KeyboardLayout?, now: Long) {
        if (l == null || !motionRuns(motion.meter) || !rhythm.alive(now)) return
        val idx = spaceKeyIdx
        if (idx < 0 || idx !in keyInsets.indices || idx in pressedKeys) return
        val inset = keyInsets[idx]
        val full = inset.width() * METER_WIDTH_SHARE
        val cx = inset.centerX()
        val top = inset.top + METER_GAP_DP * density
        val bottom = top + METER_HEIGHT_DP * density
        val radius = METER_HEIGHT_DP * density / 2f
        meterPaint.color = meterColor
        meterPaint.alpha = METER_ALPHA
        val half = full * rhythm.shown(now) / 2f
        meterRect.set(cx - half, top, cx + half, bottom)
        canvas.drawRoundRect(meterRect, radius, radius, meterPaint)
        val peak = full * rhythm.peak(now) / 2f
        if (peak <= half) return
        // The peak marks round like the band, so the two read as one meter.
        val mark = METER_HEIGHT_DP * density
        meterRect.set(cx - peak, top, cx - peak + mark, bottom)
        canvas.drawRoundRect(meterRect, radius, radius, meterPaint)
        meterRect.set(cx + peak - mark, top, cx + peak, bottom)
        canvas.drawRoundRect(meterRect, radius, radius, meterPaint)
    }

    /** The flight on the host's canvas, after its children: over the bar and the keys alike. */
    fun drawFlight(canvas: Canvas) {
        val p = wordFlight.progress(SystemClock.uptimeMillis())
        flightDrawn = p >= 0f
        if (p < 0f) return
        wordFlight.positionInto(flightAt, p)
        flightPaint.color = labelPaint.color
        flightPaint.alpha = (255 * WordFlight.alpha(p)).toInt()
        flightPaint.textSize = flightTextPx * WordFlight.scale(p)
        val baseline = flightAt[1] - (flightPaint.descent() + flightPaint.ascent()) / 2f
        // A faint glow in the thumb's colour under the word, so it reads as the stroke's word in flight.
        flightGlowPaint.color = flightColor
        flightGlowPaint.alpha = (255 * WordFlight.alpha(p) * WordFlight.GLOW_ALPHA).toInt()
        flightGlowPaint.textSize = flightPaint.textSize
        flightGlowPaint.strokeWidth = flightPaint.textSize * WordFlight.GLOW_STROKE
        canvas.drawText(wordFlight.word, flightAt[0], baseline, flightGlowPaint)
        canvas.drawText(wordFlight.word, flightAt[0], baseline, flightPaint)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringWidthPx = RING_WIDTH_DP * density

    // Sized for the widest alphabet, indexed by the board's own letter codes.
    private val letterCenterX = FloatArray(Alphabet.MAX_SIZE)
    private val letterCenterY = FloatArray(Alphabet.MAX_SIZE)
    private val keyOfCode = IntArray(Alphabet.MAX_SIZE) { -1 }

    private val spaceController = SpacebarCursorController(density) { dir, byWord ->
        val select = shiftSelects()
        spendShift()
        listener?.onCursorMove(dir, byWord, select)
    }
    private val backspaceController = BackspaceController(
        density,
        Handler(Looper.getMainLooper()),
        onDeleteChar = { tap -> listener?.onDeleteChar(tap) },
        onStageStep = { forward, unit ->
            if (shiftSelects()) backspaceSelects = true
            spendShift()
            listener?.onStageDelete(forward, unit)
        },
        onStageCleared = {
            backspaceSelects = false
            listener?.onStageDeleteCleared()
        },
        onCommitStaged = {
            if (backspaceSelects) listener?.onKeepStagedSelected() else listener?.onCommitStagedDelete()
            backspaceSelects = false
        },
    )

    // A step of this backspace slide ran under a selecting shift: its lift keeps the span selected.
    private var backspaceSelects = false
    private var spacePointer = -1
    private var backspacePointer = -1

    // The shift held while a shift slide choice is on, or -1.
    private var shiftPointer = -1

    // A held arrow, word move or Del sends its key again at backspace's pace (EditPage.repeats).
    private var repeatPointer = -1
    private var repeatKey: Key? = null
    private var repeatLeft = false
    private val keyRepeat = HoldRepeat(Handler(Looper.getMainLooper())) { repeatKey?.let { listener?.onKeyTap(it, repeat = true) } }

    private val bgPaint = Paint()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specialKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val borderRect = RectF()
    private var narrowestKeySidePx = 0f

    // The border colour before the style turns it per key, and each key's centre across the board.
    private var borderBase = 0
    private var borderFractions = FloatArray(0)

    /** Resolved color roles; the setter restains every paint and re-renders. */
    var theme: KeyboardTheme = KeyboardTheme.fromResources(context)
        set(value) {
            field = value
            applyThemePaints()
            if (width > 0 && height > 0) renderStaticLayer()
            invalidate()
        }

    /** A background image shows through: no board fill, keys at [keyAlpha]. */
    private var overBackdrop = false
    private var keyAlpha = 255

    /** Draws the board for a background image underneath, or back to its own fill. */
    fun setBackdropLook(on: Boolean, keyAlpha: Int) {
        val alpha = if (on) keyAlpha.coerceIn(0, 255) else 255
        if (on == overBackdrop && alpha == this.keyAlpha) return
        overBackdrop = on
        this.keyAlpha = alpha
        applyThemePaints()
        if (width > 0 && height > 0) renderStaticLayer()
        invalidate()
    }

    private fun applyThemePaints() {
        bgPaint.color = theme.background
        keyPaint.color = theme.key
        specialKeyPaint.color = theme.keySpecial
        // After the colours, which carry their own alpha; the image's opacity scales it.
        keyPaint.alpha = Color.alpha(theme.key) * keyAlpha / 255
        specialKeyPaint.alpha = Color.alpha(theme.keySpecial) * keyAlpha / 255
        pressedPaint.color = theme.keyPressed
        labelPaint.color = theme.keyText
        hintPaint.color = theme.keyHint
        borderBase = KeyBorder.color(keyBorderColor, theme.keyHint)
        popupBgPaint.color = theme.popupBg
        popupSelectedPaint.color = theme.accent
        deletePreviewPaint.color = theme.keyText
        chordFillPaint.color = theme.popupBg
        chordLabelPaint.color = theme.accent
    }

    private val routeByPointer = IntArray(MAX_POINTERS) { ROUTE_NONE }
    private val downKeyByPointer = IntArray(MAX_POINTERS) { -1 }
    private val downXByPointer = FloatArray(MAX_POINTERS)
    private val downYByPointer = FloatArray(MAX_POINTERS)
    // Where each pointer was last seen: a bar pick made mid-stroke lifts the stroke there.
    private val lastXByPointer = FloatArray(MAX_POINTERS)
    private val lastYByPointer = FloatArray(MAX_POINTERS)
    // Displacement at the furthest sample from the down point, per pointer. Read only by
    // EdgeSwipeDetector: a flick off the top row is short and curves back before the lift.
    private val peakDxByPointer = FloatArray(MAX_POINTERS)
    private val peakDyByPointer = FloatArray(MAX_POINTERS)
    // Whether this engine pointer has been over a numbers-row digit. Read only by
    // EdgeSwipeDetector: a glide through the digits and back down is a word, not an up-flick.
    private val overNumberRowByPointer = BooleanArray(MAX_POINTERS)
    private val downTimeByPointer = LongArray(MAX_POINTERS)
    private val pressedKeys = LinkedHashSet<Int>()
    // Whether another stream was down at any time during this pointer's: a resting finger is
    // one held still while the other thumb typed (TouchRules.isRestingFinger).
    private val overlappedByPointer = BooleanArray(MAX_POINTERS)
    // A numbers-row digit pressed while the other thumb was drawing a swipe.
    private val digitDuringSwipe = BooleanArray(MAX_POINTERS)
    // The digit a touch began on before it was handed to the engine, or -1.
    private val handoverFrom = IntArray(MAX_POINTERS) { -1 }
    // Whether the down took the nearest letter (no key under it), so a held letter given back to
    // the engine takes the same one.
    private val snapByPointer = BooleanArray(MAX_POINTERS)
    // A held letter whose menu gave way to the other thumb (TouchRules.holdYieldsToTap): typed
    // at its lift, never dropped as a resting finger.
    private val holdTurnedTap = BooleanArray(MAX_POINTERS)

    // ------------------------------------------------------------ key popups
    //
    // One popup at a time, drawn above its anchor key and owned by one pointer: the ?123 hold
    // menu and long-press alternates. Hold detection runs on a timer so it fires mid-press;
    // 12dp of travel (the swipe threshold) cancels it, so it never steals a tap (a lift under
    // 150 ms beats the timer) or a swipe.
    //
    // A strip that would clamp onto its own row (top row, or a very short keyboard) renders in
    // a non-touchable PopupWindow above the keyboard edge, not under the thumb. Touch stays
    // view-local: PopupState.rect keeps view coordinates, so both paths select the same way.
    // The gear popup needs a lift inside its rect and never elevates (its anchor is on the
    // bottom row); a window failure falls back to the clamped canvas strip.

    private class PopupState(
        val cells: List<String>,
        val rect: RectF,
        val cellW: Float,
        var selected: Int,
        /** True: commit only when the pointer lifts inside the popup rect. */
        val requireInside: Boolean,
        /** Pointer x when the popup appeared; selection follows x only after
         *  the finger slides away from here, so a plain long-press lift
         *  commits the pre-selected default. */
        val originX: Float = 0f,
        var engaged: Boolean = false,
        /** True: the strip renders in the elevated window, not on the canvas. */
        val elevated: Boolean = false,
        /** Cell layout for the long-press grid; null for the one-row strip. */
        val grid: PopupGrid? = null,
        val cellH: Float = 0f,
        val originY: Float = 0f,
        /** True for the `?123` menu, every cell an action; false for a list, whose cells are text. */
        val actionCells: Boolean = false,
    ) {
        /** The action a cell runs, so its icon is drawn: a list's `→` is text and stays a symbol. */
        fun actionOf(cell: String): EditorAction? =
            if (actionCells) GlyphIcons.actionOfSymbol(cell) else ActionRow.actionForGlyph(cell)
    }

    private var popup: PopupState? = null
    private var popupPointer = -1
    private var pendingHoldPid = -1
    private var pendingHoldKeyIdx = -1
    // Another thumb was drawing a swipe at some point of the pending hold. Read when the timer
    // fires, by which time that thumb has usually lifted.
    private var holdBesideSwipe = false
    // The open menu is a letter's, opened from a thumb the engine was tracking.
    private var holdMenuFromLetter = false
    private var popupWindow: PopupWindow? = null
    private var popupStrip: PopupStripView? = null

    /** Render surface for elevated popups: draws the canvas path's strip, translated to the
     *  window's origin, so the two cannot drift apart. */
    private inner class PopupStripView(context: Context) : View(context) {
        override fun onDraw(canvas: Canvas) {
            val p = popup ?: return
            canvas.save()
            canvas.translate(-p.rect.left, -p.rect.top)
            drawPopup(canvas, p)
            canvas.restore()
        }
    }

    // ---------------------------------------------------- ?123 interactions
    //
    // Four gestures share the mode key, told apart by time and travel:
    //  tap        lift before longPressMs, <12dp travel        -> symbols
    //  slide      >=30dp travel, dominant horizontal           -> numpad
    //  hold       >=longPressMs stationary, no other key       -> gear popup
    //  chord      held >=CHORD_ARM_MS and a chord key tapped   -> its chord
    // chordArmMs (150 ms default, settable 0-300) stops a two-thumb typist who brushes ?123
    // with a letter from firing a chord. Every chord pays it as a lead-in and a letter inside
    // it types normally; it is not measured, so it is a setting. A chord consumes both
    // touches: the letter never reaches the engine and the ?123 lift switches no layer. Only
    // assigned keys chord (none by default).
    //
    // The spacebar is a trigger too, held still past spaceChordArmMs; a slide or 12dp of
    // travel ends it as one. Both decide at the chord key's lift: a key that lands while a
    // trigger is armed and has a chord there is a candidate, and fires only if the trigger is
    // still held and unmoved and the key did not travel. Otherwise it types, so a thumb that
    // leaves the trigger first loses nothing; a letter candidate stays on the gesture path for
    // that reason. A fired chord consumes the trigger's lift: no layer switch, no space.
    private var modeHoldPointer = -1
    private var modeHoldDownTime = 0L
    private var modeHoldMoved = false
    private var modeChordFired = false
    private var spaceHoldDownTime = 0L
    private var spaceHoldMoved = false
    private var spaceChordFired = false
    private val chordTriggerByPointer = arrayOfNulls<ChordTrigger>(MAX_POINTERS)
    private val holdHandler = Handler(Looper.getMainLooper())
    private val holdRunnable = Runnable { onHoldTimerFired() }

    /** Keys show their chords while `?123` or the spacebar is held still past its label delay. */
    var chordLabelsEnabled = true

    // Each key's chord label by key index while a trigger is held, built once per change so a
    // frame allocates nothing; null when none are shown.
    private var chordLabels: Array<String?>? = null
    // Whether each trigger has been held still long enough for its labels.
    private var modeLabelsDue = false
    private var spaceLabelsDue = false
    private val modeLabelRunnable = Runnable {
        modeLabelsDue = modeHoldPointer != -1 && !modeHoldMoved
        refreshChordLabels()
    }
    private val spaceLabelRunnable = Runnable {
        spaceLabelsDue = spacePointer != -1 && !spaceHoldMoved
        refreshChordLabels()
    }
    private val icons = GlyphIcons(context)
    private val chordFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chordLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    /**
     * Labels each key from the first due trigger with a chord there, `?123` before the spacebar,
     * the order a chord key fires in. Called whenever a trigger's state changes, so letting go of
     * one leaves the other's labels up.
     */
    private fun refreshChordLabels() {
        val triggers = chordLabelTriggers(chordLabelsEnabled && modeLabelsDue, chordLabelsEnabled && spaceLabelsDue)
        val l = layout
        var labels: Array<String?>? = null
        if (triggers.isNotEmpty() && l != null) {
            val built = arrayOfNulls<String>(l.keys.size)
            var any = false
            for (i in l.keys.indices) {
                val c = l.keys[i].chordChar ?: continue
                for (trigger in triggers) {
                    built[i] = listener?.chordLabel(trigger, c) ?: continue
                    any = true
                    break
                }
            }
            if (any) labels = built
        }
        if (labels == null && chordLabels == null) return
        chordLabels = labels
        invalidate()
    }

    /** [trigger]'s hold ended or moved: its labels go, the other trigger's stay. */
    private fun dropChordLabels(trigger: ChordTrigger) {
        when (trigger) {
            ChordTrigger.MODE -> {
                holdHandler.removeCallbacks(modeLabelRunnable)
                modeLabelsDue = false
            }
            ChordTrigger.SPACE -> {
                holdHandler.removeCallbacks(spaceLabelRunnable)
                spaceLabelsDue = false
            }
        }
        refreshChordLabels()
    }

    /** Each chord's label over its key; the pressed keys draw on top, so a press still shows. */
    private fun drawChordLabels(canvas: Canvas) {
        val labels = chordLabels ?: return
        for (i in labels.indices) {
            val s = labels[i] ?: continue
            if (i !in keyInsets.indices) continue
            val inset = keyInsets[i]
            canvas.drawRoundRect(inset, cornerPx, cornerPx, chordFillPaint)
            val size = KeyGlyphs.iconPx(inset.height())
            val action = ActionRow.actionForGlyph(s)
            if (icons.draw(canvas, action, inset.centerX(), inset.centerY(), size, chordLabelPaint.color)) continue
            chordLabelPaint.textSize = KeyGlyphs.labelPx(s, inset.height())
            val baseline = inset.centerY() - (chordLabelPaint.descent() + chordLabelPaint.ascent()) / 2f
            canvas.drawText(s, inset.centerX(), baseline, chordLabelPaint)
        }
    }

    /** Whether holding a letter's menu still opens its list in settings (#8); off unless chosen. */
    var editFromMenu = false
    private var editPid = -1
    private var editLetter = ' '

    /** The symbol whose list the held menu opens, or null for a letter's. */
    private var editSymbol: String? = null
    private var editX = 0f
    private var editY = 0f
    private val editRunnable = Runnable {
        val pid = editPid
        editPid = -1
        if (pid == -1 || pid != popupPointer) return@Runnable
        dismissPopup()
        // The lift that follows must type nothing.
        routeByPointer[pid] = ROUTE_NONE
        val symbol = editSymbol
        if (symbol != null) listener?.onEditSymbolAlternates(symbol) else listener?.onEditAlternates(editLetter)
    }

    private fun cancelEditHold() {
        if (editPid != -1) {
            holdHandler.removeCallbacks(editRunnable)
            editPid = -1
        }
    }
    private val holdSlopPx = KineticaConstants.TAP_MAX_DISP_DP * density
    private val wiggleSlopPx = KineticaConstants.CHORD_HOLD_WIGGLE_DP * density

    /** Whether the spacebar keeps its labels through the wiggle too; ?123 always does. */
    var spaceWiggle = true

    /** How far a trigger had drifted when it latched as moved, and whether its labels showed. */
    private fun traceTriggerMoved(trigger: ChordTrigger, distSq: Float, labelsUp: Boolean) {
        DecodeTrace.log {
            val dp = kotlin.math.sqrt(distSq) / density
            "  chord trigger moved trigger=${trigger.name.lowercase()} dist=${dp.toInt()}dp labels=${if (labelsUp) "up" else "down"}"
        }
    }

    private val popupBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val popupSelectedPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ------------------------------------------------ staged-delete preview
    //
    // The backspace slide touches the editor only at lift; until then the staged span shows
    // struck through in a chip above the backspace key. Drawn in the IME's own window, not as
    // a composing region, so it renders the same in every app: the text model is commit-only
    // and some editors drop or restyle composing spans.
    private var deletePreview: String? = null
    private val deletePreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        flags = flags or Paint.STRIKE_THRU_TEXT_FLAG
    }

    /** Staged-deletion span to preview; null hides the chip. */
    fun setDeletePreview(text: String?) {
        if (deletePreview != text) {
            deletePreview = text
            invalidate()
        }
    }

    // The tutor's ghost path (GhostPath), drawn over the letters.
    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ghostDot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ghostLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val ghostPath = Path()

    init {
        applyThemePaints()
    }

    /** Whether the board on screen is a letters page: the symbol pages and the numpad have none. */
    val showsLetters: Boolean get() = layout?.keys?.any { it.isLetter } == true

    /** The name of the board on screen, so an edited symbol page can be put up again in place. */
    val shownBoard: String? get() = layout?.name

    fun setKeyboardLayout(l: KeyboardLayout) {
        cancelActivePointers()
        val before = layout?.name
        sourceLayout = l
        layout = l
        if (width > 0 && height > 0) {
            rebuild()
        }
        // After the rebuild: a listener that redraws (Select's light going out) reads the new board's rects.
        if (l.name != before) listener?.onBoardShown(l.name)
    }

    fun setShiftUppercase(value: Boolean) {
        if (uppercase != value) {
            uppercase = value
            renderStaticLayer()
            invalidate()
        }
    }

    /** Swipe path entered a new key: step a rainbow trail's hue, burst the key or light it. */
    fun onEngineKeyTransition(streamId: StreamId, code: Int) {
        // Felt, not drawn: the tick does not wait on the trail, the look or zen.
        listener?.onSwipeKeyCrossed()
        if (zenMode || !trailsEnabled) return
        // Stepped with the trail hidden too: the lit keys take their colour from it.
        trailRenderer.bumpHue(streamId)
        if (code !in letterCenterX.indices) return
        val now = SystemClock.uptimeMillis()
        if (swipeLook.drawsTrail) burstRenderer.spawn(letterCenterX[code], letterCenterY[code], now)
        if (swipeLook.drawsKeys) keyWake.mark(keyOfCode[code], trailRenderer.effectColor(streamId), now)
        rippleAtCross(code, now)
        ensureAnimating()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            cutoutPadPx = readCutoutPad(w, h)
            rebuild()
            claimEdgeGestures(w, h)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // The view's place in the window is known only now; a size change alone may have read it early.
        if (width <= 0 || height <= 0) return
        val pad = readCutoutPad(width, height)
        if (pad != cutoutPadPx) {
            cutoutPadPx = pad
            rebuild()
        }
    }

    /**
     * Inset that keeps the keys off a display cutout the window now reaches into, in pixels.
     * The cutout rects come in window coordinates and are moved into the view's own.
     */
    private fun readCutoutPad(w: Int, h: Int): Float {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return 0f
        val rects = rootWindowInsets?.displayCutout?.boundingRects ?: return 0f
        if (rects.isEmpty()) return 0f
        getLocationInWindow(windowXy)
        val flat = FloatArray(rects.size * 4)
        for ((i, r) in rects.withIndex()) {
            flat[4 * i] = (r.left - windowXy[0]).toFloat()
            flat[4 * i + 1] = (r.top - windowXy[1]).toFloat()
            flat[4 * i + 2] = (r.right - windowXy[0]).toFloat()
            flat[4 * i + 3] = (r.bottom - windowXy[1]).toFloat()
        }
        return LayoutTransforms.cutoutPadPx(flat, w.toFloat(), h.toFloat())
    }

    /**
     * Asks the system not to read a swipe from this view's left or right edge as the back gesture.
     *
     * With gesture navigation on, the bottom row's outer keys otherwise need aiming away from the
     * edges. Unlike the side margin it costs no width, so it is always on and not a setting.
     *
     * Unverified: the platform caps the exclusion per edge (documented as 200dp), so a tall
     * keyboard may be covered only in part, and whether it applies to an IME window has not been
     * observed on a device. Asking for more than the cap is safe: the system clamps it.
     */
    private fun claimEdgeGestures(w: Int, h: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        GhostPath.attach(this)
    }

    override fun onDetachedFromWindow() {
        shownToUser = false
        cancelActivePointers()
        GhostPath.detach(this)
        super.onDetachedFromWindow()
    }

    private fun rebuild() {
        val src = sourceLayout ?: return
        keyRects.clear()
        keyInsets.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        val sidePad = maxOf(LayoutTransforms.sidePadPx(sidePadDp, density, w), cutoutPadPx)
        val p = LayoutTransforms.project(
            src, layoutMode, landscapeArrangement, w, h, sidePad, landscapeSplitGapPct, density, spacelessWidthPct,
        )
        val l = p.layout
        layout = l
        spacelessEdges = p.spaceless
        val e = p.edges
        keyGapPx = KeyGlyphs.gapPx(density, p.unitPx)
        trailRenderer.pxPerKw = p.unitPx
        for (i in l.keys.indices) {
            val rect = RectF(e[4 * i], e[4 * i + 1], e[4 * i + 2], e[4 * i + 3])
            keyRects.add(rect)
            keyInsets.add(insetRect(rect))
        }
        keyWake.resize(l.keys.size)
        keySprings.resize(l.keys.size)
        sizeMesh(w, h, p.unitPx)
        placeSurface(l)
        apostropheKeyIdx = l.keys.indexOfFirst { it.id == LayoutMutations.APOSTROPHE_KEY_ID }
        spaceKeyIdx = l.keys.indexOfFirst { it.type == KeyType.SPACE }
        narrowestKeySidePx = 0f
        for (i in l.keys.indices) {
            if (l.keys[i].chromeless) continue
            val side = minOf(keyInsets[i].width(), keyInsets[i].height())
            if (side > 0f && (narrowestKeySidePx == 0f || side < narrowestKeySidePx)) narrowestKeySidePx = side
        }
        updateBorderWidth()
        placeBorderColors(l)
        buildGeometry(l)
        renderStaticLayer()
        invalidate()
    }

    /** Each key's centre across the span of every key, so a split's halves share one run of colour. */
    private fun placeBorderColors(l: KeyboardLayout) {
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        for (i in l.keys.indices) {
            left = minOf(left, keyInsets[i].left)
            right = maxOf(right, keyInsets[i].right)
        }
        borderFractions = FloatArray(l.keys.size) { KeyBorder.fractionOf(keyInsets[it].centerX(), left, right) }
    }

    /** Key [idx]'s line colour under the style, moved [phase] board widths by the drift. */
    private fun borderColorOf(idx: Int, phase: Float = borderPhase): Int {
        val at = KeyBorder.shifted(keyBorderStyle, borderFractions.getOrElse(idx) { 0.5f }, phase)
        return KeyBorder.colorAt(keyBorderStyle, at, borderBase, keyBorderColor2)
    }

    /** The keys that may rise: the character keys with a face, at their centres. */
    private fun placeSurface(l: KeyboardLayout) {
        surfaceRises.clear()
        val n = l.keys.size
        if (surfaceXs.size != n) {
            surfaceXs = FloatArray(n)
            surfaceYs = FloatArray(n)
            surfaceOk = BooleanArray(n)
        }
        surfaceKeys = 0
        for (i in 0 until n) {
            val k = l.keys[i]
            surfaceOk[i] = k.type == KeyType.CHAR && !k.chromeless
            surfaceXs[i] = keyInsets[i].centerX()
            surfaceYs[i] = keyInsets[i].centerY()
            if (surfaceOk[i]) surfaceKeys++
        }
        restartSurface(SURFACE_REST_MS)
    }

    /** The ripple's grid over the whole view, a vertex about every [Ripples.MESH_STEP_KW]. */
    private fun sizeMesh(w: Float, h: Float, pxPerKw: Float) {
        ripples.clear()
        meshPxPerKw = pxPerKw
        meshCols = Ripples.meshCols(w, pxPerKw)
        meshRows = Ripples.meshRows(h, pxPerKw)
        if (meshCols == Ripples.NO_MESH || meshRows == Ripples.NO_MESH) {
            meshCols = Ripples.NO_MESH
            return
        }
        val n = Ripples.meshFloats(meshCols, meshRows)
        if (meshBase.size != n) {
            meshBase = FloatArray(n)
            meshWarp = FloatArray(n)
        }
        Ripples.fillGrid(meshBase, meshCols, meshRows, w, h)
    }

    private fun buildGeometry(l: KeyboardLayout) {
        val rects = ArrayList<FloatArray>()
        val codes = ArrayList<Int>()
        var minLetterW = Float.MAX_VALUE
        keyOfCode.fill(-1)
        for (i in l.keys.indices) {
            val k = l.keys[i]
            if (!k.isLetter) continue
            val r = keyRects[i]
            rects.add(floatArrayOf(r.left, r.top, r.right, r.bottom))
            val code = k.letterCode
            codes.add(code)
            letterCenterX[code] = r.centerX()
            letterCenterY[code] = r.centerY()
            keyOfCode[code] = i
            if (r.width() < minLetterW) minLetterW = r.width()
        }
        engineActive = rects.isNotEmpty()
        if (!engineActive || minLetterW <= 0f) return
        // The stream-split line is the centre of the letter block, not of the view: with a side
        // inset, half the view width would put the divider off centre and misassign a thumb.
        var blockLeft = Float.MAX_VALUE
        var blockRight = 0f
        for (r in rects) {
            if (r[0] < blockLeft) blockLeft = r[0]
            if (r[2] > blockRight) blockRight = r[2]
        }
        val letters = KeyboardGeometry.fromPx(
            minLetterW, (blockLeft + blockRight) / 2f, rects, codes.toIntArray(), l.alphabet,
        )
        // The apostrophe key, with strokes on, is a place a stroke can spell `'`; it stays no touch's key.
        val ak = apostropheKeyIdx
        val keyKw = if (ak >= 0 && l.alphabet.apostrophe >= 0) {
            val r = keyRects[ak]
            floatArrayOf(r.left / minLetterW, r.top / minLetterW, r.right / minLetterW, r.bottom / minLetterW)
        } else {
            null
        }
        val g = TouchRules.engineBoard(letters, keyKw, apostropheStrokes)
        engine?.setGeometry(g, KineticaConstants.TAP_MAX_DISP_DP * density)
        listener?.onGeometryChanged(g)
    }

    private fun renderStaticLayer() {
        if (width <= 0 || height <= 0) return
        val l = layout ?: return
        // Rects of another board, mid-switch: the rebuild draws this one.
        if (keyInsets.size != l.keys.size) return
        val bmp = staticLayer?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                staticLayer = it
                val shader = BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                surfaceShader = shader
                surfaceKeyPaint.shader = shader
            }
        val c = Canvas(bmp)
        val drift = bordersDrift()
        driftDrawn = drift
        if (overBackdrop) {
            bmp.eraseColor(Color.TRANSPARENT)
        } else {
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }
        for (i in l.keys.indices) {
            drawKey(c, l.keys[i], keyInsets[i], spacelessEdges.getOrElse(i) { Float.NaN }, if (drift) null else borderColorOf(i, 0f))
        }
        if (driftMoves()) ensureAnimating()
    }

    /** [borderColor] null: the line is drawn over the layer instead, by the drift. */
    private fun drawKey(c: Canvas, key: Key, inset: RectF, zoneEdge: Float, borderColor: Int?) {
        // Chromeless keys (apostrophe) paint no background, only the glyph, so they blend in
        // Nintype-style.
        if (!key.chromeless) {
            val paint = when {
                selectLit && key.output == EditorAction.SELECT_MODE.output -> pressedPaint
                key.type == KeyType.CHAR -> keyPaint
                else -> specialKeyPaint
            }
            c.drawRoundRect(inset, cornerPx, cornerPx, paint)
            if (borderColor != null) drawBorder(c, inset, borderColor)
        }

        val action = if (key.type == KeyType.ENTER) enterLabel else null
        if (action != null) {
            // Shrunk to fit like the spacebar notice: an app's own label has no length bound.
            drawSpacebarNotice(c, action, inset)
        }
        val label = when {
            key.type == KeyType.SPACE -> ""
            action != null -> ""
            key.isLetter && uppercase -> key.label.uppercase()
            else -> key.label
        }
        // A key the settings turned into an action (paste, select all) shows that action's icon.
        val keyAction = EditorAction.of(key.output)
        val iconSize = KeyGlyphs.iconPx(inset.height())
        if (label.isNotEmpty() &&
            !icons.draw(c, keyAction, inset.centerX(), inset.centerY(), iconSize, labelPaint.color)
        ) {
            labelPaint.textSize = KeyGlyphs.labelPx(label, inset.height())
            val baseline = inset.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
            c.drawText(label, inset.centerX(), baseline, labelPaint)
        }
        key.hintChar?.let {
            hintPaint.alpha = KeyboardTheme.HINT_ALPHA
            hintPaint.textSize = KeyGlyphs.hintPx(inset.height())
            c.drawText(it, inset.right - 3f * density, inset.top + hintPaint.textSize + 2f * density, hintPaint)
        }
        // A line at the spaceless zone's edge, since the zone has no other visible boundary.
        // Ambient alpha, not the dot's: it is a standing affordance, not a state.
        if (key.type == KeyType.SPACE && spaceController.spacelessZone && !zoneEdge.isNaN()) {
            hintPaint.alpha = KeyboardTheme.HINT_ALPHA
            val edge = zoneEdge.coerceIn(inset.left, inset.right)
            c.drawLine(edge, inset.top + inset.height() * 0.30f, edge, inset.bottom - inset.height() * 0.30f, hintPaint)
        }
        if (key.type == KeyType.SPACE && autospaceDot) {
            hintPaint.alpha = 255
            c.drawCircle(inset.centerX(), inset.top + inset.height() * 0.22f, 2.5f * density, hintPaint)
        }
        if (key.type == KeyType.SPACE) {
            spacebarNotice?.let { drawSpacebarNotice(c, it, inset) }
            languageLabel?.let {
                // Bottom-center so it coexists with the autospace dot (top) and
                // never collides with the cursor-slide affordance.
                hintPaint.alpha = KeyboardTheme.HINT_ALPHA
                hintPaint.textSize = KeyGlyphs.hintPx(inset.height())
                hintPaint.textAlign = Paint.Align.CENTER
                c.drawText(it, inset.centerX(), inset.bottom - 4f * density, hintPaint)
                hintPaint.textAlign = Paint.Align.RIGHT
            }
        }
    }

    /**
     * [text] centred on the spacebar, shrunk to fit its width. Measured, unlike the key labels:
     * a notice can be a language name or a layout mode, which nothing bounds at three characters.
     */
    private fun drawSpacebarNotice(c: Canvas, text: String, inset: RectF) {
        labelPaint.textSize = inset.height() * KeyGlyphs.WORD_OVER_KEY
        val maxW = inset.width() * 0.9f
        val w = labelPaint.measureText(text)
        if (w > maxW) labelPaint.textSize *= maxW / w
        val baseline = inset.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
        c.drawText(text, inset.centerX(), baseline, labelPaint)
    }

    /** Each lit key's edge, in the hue it was crossed in, narrowing and fading as it ages. */
    private fun drawWake(canvas: Canvas, now: Long) {
        if (!keyWake.anyLit(now)) return
        for (i in 0 until minOf(keyWake.size, keyInsets.size)) {
            val b = keyWake.lightAt(i, now)
            if (b <= 0f) continue
            val w = KeyWake.widthDp(b) * density
            val d = w / 2f
            val inset = keyInsets[i]
            wakeRect.set(inset.left + d, inset.top + d, inset.right - d, inset.bottom - d)
            wakePaint.strokeWidth = w
            wakePaint.color = keyWake.colorOf(i)
            wakePaint.alpha = (255 * b).toInt()
            val r = (cornerPx - d).coerceAtLeast(0f)
            canvas.drawRoundRect(wakeRect, r, r, wakePaint)
        }
    }

    /**
     * Each tap circle in its thumb's hue: a wide faint stroke under a narrow one reads as a glow
     * without a blur, which a hardware canvas ignores. A filled ring lays its inner circle first.
     */
    private fun drawRings(canvas: Canvas, now: Long) {
        if (!tapRings.anyAlive(now)) return
        for (i in 0 until tapRings.capacity) {
            val p = tapRings.progress(i, now)
            if (p < 0f) continue
            val a = TapRings.alpha(p)
            val r = tapRings.diameter(i, p) / 2f
            val line = ringWidthPx * TapRings.lineShare(p)
            val color = tapRings.color(i)
            if (tapRings.fills(i)) {
                ringFillPaint.color = color
                ringFillPaint.alpha = (255 * TapRings.fillAlpha(p) * RING_FILL_ALPHA).toInt()
                canvas.drawCircle(tapRings.x(i), tapRings.y(i), r * TapRings.INNER_SHARE, ringFillPaint)
            }
            ringPaint.color = color
            ringPaint.strokeWidth = line * RING_GLOW_WIDTHS
            ringPaint.alpha = (255 * a * RING_GLOW_ALPHA).toInt()
            canvas.drawCircle(tapRings.x(i), tapRings.y(i), r, ringPaint)
            ringPaint.strokeWidth = line
            ringPaint.alpha = (255 * a).toInt()
            canvas.drawCircle(tapRings.x(i), tapRings.y(i), r, ringPaint)
        }
    }

    /** A swipe's lift blows its trail away, with the trail drawn and wind on. */
    private fun windAtLift(token: InputToken?, t: Long) {
        if (token !is SwipeToken || !swipeLook.drawsTrail || !motionRuns(motion.wind)) return
        if (trailRenderer.gust(token.streamId, t)) ensureAnimating()
    }

    /** [pid]'s pill fades from now; nothing when it has none. */
    private fun liftPill(pid: Int) {
        if (!touchPills.up(pid, SystemClock.uptimeMillis())) return
        invalidate()
        ensureAnimating()
    }

    /** The pill follows [pid]; a letter key under it swaps in, any other key leaves the last letter. */
    private fun pillMove(pid: Int, x: Float, y: Float, t: Long) {
        if (!motionRuns(motion.pill)) return
        val l = layout ?: return
        val idx = keyIndexAt(x, y)
        val letter = if (idx in l.keys.indices && l.keys[idx].isLetter) idx else TouchPills.NONE
        if (touchPills.move(pid, letter, x, y, t)) {
            invalidate()
            if (touchPills.anyMoving(SystemClock.uptimeMillis())) ensureAnimating()
        }
    }

    /**
     * Each thumb's pill: the letter under it on the popup's background, magnified, over the key or
     * beside it on the top row. A swap draws the old letter fading under the new.
     */
    private fun drawPills(canvas: Canvas, l: KeyboardLayout?, now: Long) {
        if (l == null || !motionRuns(motion.pill)) return
        val bgAlpha = popupBgPaint.alpha
        val textAlpha = labelPaint.alpha
        for (i in 0 until TouchPills.SLOTS) {
            if (!touchPills.shown(i, now)) continue
            val idx = touchPills.key(i)
            if (idx !in l.keys.indices || idx !in keyRects.indices) continue
            val key = keyRects[idx]
            TouchPills.place(pillBox, touchPills.x(i), key.top, key.width(), key.height(), width.toFloat(), keyGapPx)
            pillRect.set(pillBox[0], pillBox[1], pillBox[2], pillBox[3])
            val shrink = (1f - touchPills.scale(i, now)) / 2f
            pillRect.inset(pillRect.width() * shrink, pillRect.height() * shrink)
            val a = touchPills.alpha(i, now)
            // A darker edge a dp below: the pill reads as lifted off the keys, with no blur.
            pillRect.offset(0f, pillEdgePx)
            pillEdgePaint.alpha = (PILL_EDGE_ALPHA * a).toInt()
            canvas.drawRoundRect(pillRect, cornerPx, cornerPx, pillEdgePaint)
            pillRect.offset(0f, -pillEdgePx)
            popupBgPaint.alpha = (bgAlpha * a).toInt()
            canvas.drawRoundRect(pillRect, cornerPx, cornerPx, popupBgPaint)
            val swap = touchPills.swap(i, now)
            val prior = touchPills.priorKey(i)
            if (swap < 1f && prior in l.keys.indices) drawPillLetter(canvas, l.keys[prior], a * (1f - swap), textAlpha)
            drawPillLetter(canvas, l.keys[idx], a * swap, textAlpha)
        }
        popupBgPaint.alpha = bgAlpha
        labelPaint.alpha = textAlpha
    }

    private fun drawPillLetter(canvas: Canvas, key: Key, share: Float, fullAlpha: Int) {
        if (share <= 0f) return
        val label = if (key.isLetter && uppercase) key.label.uppercase() else key.label
        labelPaint.alpha = (fullAlpha * share).toInt()
        labelPaint.textSize = KeyGlyphs.labelPx(label, pillRect.height())
        val baseline = pillRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(label, pillRect.centerX(), baseline, labelPaint)
    }

    /**
     * A tap circle for an engine lift, after the engine took it: where the thumb lifted, or with
     * [Motion.ringsOnKey] a tap from its key's centre, so a second tap on the key lands inside the
     * first; a swipe where it lifted. The second tap fills by key either way.
     */
    private fun ringAtLift(token: InputToken?, pid: Int, x: Float, y: Float, t: Long) {
        if (token == null || !motionRuns(motion.rings)) return
        val keyIdx = downKeyByPointer[pid]
        val keyWidth = keyRects.getOrNull(keyIdx)?.width() ?: return
        val color = trailRenderer.effectColor(token.streamId)
        when (token) {
            is TapToken -> if (motion.ringsOnKey) {
                val inset = keyInsets.getOrNull(keyIdx) ?: return
                tapRings.spawn(keyIdx, inset.centerX(), inset.centerY(), keyWidth, color, t)
            } else {
                tapRings.spawn(keyIdx, x, y, keyWidth, color, t)
            }
            is SwipeToken -> tapRings.spawn(TapRings.NO_KEY, x, y, keyWidth, color, t)
        }
        ensureAnimating()
    }

    /** A smaller ripple from each key a swipe crosses, at the key's centre: the board moves under the stroke. */
    private fun rippleAtCross(code: Int, t: Long) {
        if (!motionRuns(motion.ripple) || meshCols == Ripples.NO_MESH) return
        ripples.spawn(letterCenterX[code], letterCenterY[code], t, Ripples.CROSS_STRENGTH)
    }

    /** A ripple from an engine lift, after the engine took it: the text first, then the motion. */
    private fun rippleAtLift(token: InputToken?, x: Float, y: Float, t: Long) {
        if (token == null || !motionRuns(motion.ripple) || meshCols == Ripples.NO_MESH) return
        ripples.spawn(x, y, t)
        ensureAnimating()
    }

    private fun updateBorderWidth() {
        borderPaint.strokeWidth = KeyBorder.widthPx(keyBorderDp, density, narrowestKeySidePx)
    }

    /** The key's line in [color], inside its fill so the gap between keys is unchanged. */
    private fun drawBorder(c: Canvas, inset: RectF, color: Int) {
        val w = borderPaint.strokeWidth
        if (keyBorderDp <= 0 || w <= 0f) return
        borderPaint.color = color
        val d = KeyBorder.inset(w)
        borderRect.set(inset.left + d, inset.top + d, inset.right - d, inset.bottom - d)
        val r = (cornerPx - d).coerceAtLeast(0f)
        c.drawRoundRect(borderRect, r, r, borderPaint)
    }

    private fun insetRect(rect: RectF): RectF = RectF(
        rect.left + keyGapPx, rect.top + keyGapPx,
        rect.right - keyGapPx, rect.bottom - keyGapPx,
    )

    /**
     * Key [idx] drawn pressed at [scale] of its size round its centre, its fill at [share] of the
     * pressed alpha: a released spring key fades back into the static layer as it sinks.
     */
    private fun drawPressed(canvas: Canvas, l: KeyboardLayout, idx: Int, scale: Float, share: Float) {
        if (idx !in l.keys.indices || idx !in keyInsets.indices) return
        val key = l.keys[idx]
        if (key.chromeless) return
        // Insets are immutable between rebuilds; reusing them avoids a
        // RectF allocation on every animation frame while a key is held.
        val inset = keyInsets[idx]
        val saved = if (scale != 1f) canvas.save() else -1
        if (saved != -1) canvas.scale(scale, scale, inset.centerX(), inset.centerY())
        val fillAlpha = pressedPaint.alpha
        val textAlpha = labelPaint.alpha
        if (share < 1f) {
            pressedPaint.alpha = (fillAlpha * share).toInt()
            labelPaint.alpha = (textAlpha * share).toInt()
        }
        canvas.drawRoundRect(inset, cornerPx, cornerPx, pressedPaint)
        if (share >= 1f) drawBorder(canvas, inset, borderColorOf(idx))
        val label = if (key.isLetter && uppercase) key.label.uppercase() else key.label
        if (label.isNotEmpty() && key.type == KeyType.CHAR) {
            labelPaint.textSize = KeyGlyphs.labelPx(label, inset.height())
            val baseline = inset.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText(label, inset.centerX(), baseline, labelPaint)
        }
        pressedPaint.alpha = fillAlpha
        labelPaint.alpha = textAlpha
        if (saved != -1) canvas.restoreToCount(saved)
    }

    override fun onDraw(canvas: Canvas) {
        val drawFrom = if (animating && DecodeTrace.enabled) System.nanoTime() else 0L
        drawLayers(canvas)
        if (drawFrom != 0L) frameBurst.drew(System.nanoTime() - drawFrom)
    }

    private fun drawLayers(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        borderPhase = if (driftDrawn) KeyBorder.phaseAt(now, driftPeriodMs) else 0f
        val saved = if (overBackdrop) canvas.save() else -1
        if (saved != -1) clipOutRisen(canvas, now)
        drawStatic(canvas, now)
        drawDrift(canvas)
        if (saved != -1) canvas.restoreToCount(saved)
        drawRisen(canvas, now)
        drawChordLabels(canvas)
        val l = layout
        val springs = motionRuns(motion.spring)
        if (pressedKeys.isNotEmpty() && l != null) {
            for (idx in pressedKeys) drawPressed(canvas, l, idx, if (springs) keySprings.scale(idx, now) else 1f, 1f)
        }
        if (springs && l != null && keySprings.anyMoving(now)) {
            for (idx in 0 until minOf(keySprings.size, l.keys.size)) {
                if (idx in pressedKeys || !keySprings.settling(idx, now)) continue
                drawPressed(canvas, l, idx, keySprings.scale(idx, now), keySprings.held(idx, now))
            }
        }
        if (!zenMode) {
            drawGlow(canvas, now)
            drawWake(canvas, now)
            if (swipeLook.drawsTrail) {
                trailRenderer.draw(canvas, now)
                burstRenderer.draw(canvas, now)
            }
            drawRings(canvas, now)
            drawPills(canvas, l, now)
            drawMeter(canvas, l, now)
        }
        drawSpeed(canvas)
        drawGhost(canvas)
        popup?.let { if (!it.elevated) drawPopup(canvas, it) }
        deletePreview?.let { drawDeletePreview(canvas, it) }
    }

    /**
     * The keys' layer: through the mesh while a ripple lives, plain otherwise, so a board at rest
     * costs one bitmap as before.
     */
    private fun drawStatic(canvas: Canvas, now: Long) {
        val bmp = staticLayer ?: return
        if (meshCols != Ripples.NO_MESH && !zenMode && motionRuns(motion.ripple) && ripples.anyAlive(now)) {
            ripples.warpInto(meshBase, meshWarp, meshCols, meshRows, now, meshPxPerKw)
            canvas.drawBitmapMesh(bmp, meshCols, meshRows, meshWarp, 0, null, 0, null)
            return
        }
        canvas.drawBitmap(bmp, 0f, 0f, null)
    }

    /** The speed in the spacebar's free corner; not while it is held or a notice covers it. */
    private fun drawSpeed(canvas: Canvas) {
        val text = speedLabel ?: return
        if (spacebarNotice != null) return
        val l = layout ?: return
        val idx = l.keys.indexOfFirst { it.type == KeyType.SPACE }
        if (idx < 0 || idx !in keyInsets.indices || idx in pressedKeys) return
        val inset = keyInsets[idx]
        hintPaint.alpha = KeyboardTheme.HINT_ALPHA
        hintPaint.textSize = inset.height() * 0.22f
        hintPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(text, inset.right - 6f * density, inset.bottom - 4f * density, hintPaint)
    }

    /**
     * The tutor's word drawn over the letters, one colour per thumb and numbered in writing
     * order, a tap as a ring; only while the letters are on screen.
     */
    private fun drawGhost(canvas: Canvas) {
        val strokes = GhostPath.strokes
        // The tutor's words are English, so its ghost is drawn on a Latin board only.
        if (strokes.isEmpty() || !engineActive || layout?.alphabet != Alphabet.LATIN) return
        ghostPaint.strokeWidth = 5f * density
        ghostLabel.textSize = 9f * density
        for ((i, s) in strokes.withIndex()) {
            val pts = s.letters.mapNotNull { c ->
                val code = Alphabet.LATIN.codeOf(c)
                if (code in 0 until Alphabet.LETTERS) letterCenterX[code] to letterCenterY[code] else null
            }
            if (pts.isEmpty()) continue
            val color = if (s.left) theme.accent else theme.suggestionPrimary
            ghostPaint.color = color
            // Faint, so the letter reads through it.
            ghostPaint.alpha = 90
            if (pts.size == 1) {
                canvas.drawCircle(pts[0].first, pts[0].second, 9f * density, ghostPaint)
            } else {
                ghostPath.reset()
                ghostPath.moveTo(pts[0].first, pts[0].second)
                for (p in pts.drop(1)) ghostPath.lineTo(p.first, p.second)
                canvas.drawPath(ghostPath, ghostPaint)
            }
            // The order badge beside the first key, up and left, never on its letter.
            val bx = pts[0].first - 12f * density
            val by = pts[0].second - 12f * density
            ghostDot.color = color
            canvas.drawCircle(bx, by, 6f * density, ghostDot)
            ghostLabel.color = theme.background
            val base = by - (ghostLabel.descent() + ghostLabel.ascent()) / 2f
            canvas.drawText("${i + 1}", bx, base, ghostLabel)
        }
    }


    private fun drawDeletePreview(canvas: Canvas, text: String) {
        val l = layout ?: return
        var anchor: RectF? = null
        for (i in l.keys.indices) {
            if (l.keys[i].type == KeyType.BACKSPACE) {
                anchor = keyRects[i]
                break
            }
        }
        val a = anchor ?: return
        val margin = 4f * density
        val pad = 10f * density
        val h = maxOf(a.height() * 0.8f, 40f * density)
        deletePreviewPaint.textSize = h * 0.42f
        // Newlines flatten so the chip stays one line; the head ellipsizes
        // because the words nearest the cursor (span tail) matter most.
        var shown = text.replace('\n', '⏎')
        val maxW = width - 2f * margin - 2f * pad
        if (deletePreviewPaint.measureText(shown) > maxW) {
            while (shown.length > 1 && deletePreviewPaint.measureText("…$shown") > maxW) {
                shown = shown.substring(1)
            }
            shown = "…$shown"
        }
        val w = deletePreviewPaint.measureText(shown) + 2f * pad
        val right = minOf(a.right, width - margin)
        val left = maxOf(margin, right - w)
        val top = maxOf(margin, a.top - h - 8f * density)
        val rect = RectF(left, top, left + w, top + h)
        canvas.drawRoundRect(rect, cornerPx, cornerPx, popupBgPaint)
        val baseline = rect.centerY() - (deletePreviewPaint.descent() + deletePreviewPaint.ascent()) / 2f
        canvas.drawText(shown, rect.centerX(), baseline, deletePreviewPaint)
    }

    private fun drawPopup(canvas: Canvas, p: PopupState) {
        val g = p.grid
        if (g != null) {
            drawPopupGrid(canvas, p, g)
            return
        }
        canvas.drawRoundRect(p.rect, cornerPx, cornerPx, popupBgPaint)
        labelPaint.textSize = p.rect.height() * 0.45f
        val baseline = p.rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
        val size = labelPaint.textSize * GlyphIcons.SIZE_OVER_TEXT
        for (i in p.cells.indices) {
            val cx = p.rect.left + p.cellW * (i + 0.5f)
            if (i == p.selected) {
                val inset = 2f * density
                canvas.drawRoundRect(
                    p.rect.left + p.cellW * i + inset, p.rect.top + inset,
                    p.rect.left + p.cellW * (i + 1) - inset, p.rect.bottom - inset,
                    cornerPx, cornerPx, popupSelectedPaint,
                )
            }
            if (!icons.draw(canvas, p.actionOf(p.cells[i]), cx, p.rect.centerY(), size, labelPaint.color)) {
                canvas.drawText(p.cells[i], cx, baseline, labelPaint)
            }
        }
    }

    /** Each filled cell on its own background, so a partial row reads as a shape, not a hole. */
    private fun drawPopupGrid(canvas: Canvas, p: PopupState, g: PopupGrid) {
        labelPaint.textSize = p.cellH * 0.45f
        val inset = 2f * density
        val gap = 1f * density
        for (i in p.cells.indices) {
            val l = p.rect.left + p.cellW * g.colOf(i)
            val t = p.rect.top + p.cellH * g.rowOf(i)
            canvas.drawRoundRect(
                l + gap, t + gap, l + p.cellW - gap, t + p.cellH - gap,
                cornerPx, cornerPx, popupBgPaint,
            )
            if (i == p.selected) {
                canvas.drawRoundRect(
                    l + inset, t + inset, l + p.cellW - inset, t + p.cellH - inset,
                    cornerPx, cornerPx, popupSelectedPaint,
                )
            }
            val baseline = t + p.cellH / 2f - (labelPaint.descent() + labelPaint.ascent()) / 2f
            val size = labelPaint.textSize * GlyphIcons.SIZE_OVER_TEXT
            if (!icons.draw(canvas, p.actionOf(p.cells[i]), l + p.cellW / 2f, t + p.cellH / 2f, size, labelPaint.color)) {
                canvas.drawText(p.cells[i], l + p.cellW / 2f, baseline, labelPaint)
            }
        }
    }

    private fun ensureAnimating() {
        if (zenMode || (animating && !paced)) return
        // A drift frame waiting out its cap: brought forward, so the new effect starts on the next vsync.
        if (paced) Choreographer.getInstance().removeFrameCallback(frameCallback)
        paced = false
        animating = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    // ------------------------------------------------------------- touch

    /** The letter right below [x] of [from] (the suggestion bar), or -1: a digit of the numbers row is none. */
    fun letterBelow(from: View, x: Float): Int {
        if (!engineActive) return -1
        val i = BarEdgeKey.keyBelow(xFrom(from, x), keyRects.map { floatArrayOf(it.left, it.top, it.right, it.bottom) })
        return if (layout?.keys?.getOrNull(i)?.isLetter == true) i else -1
    }

    private fun xFrom(from: View, x: Float): Float {
        val there = IntArray(2).also { from.getLocationOnScreen(it) }
        val here = IntArray(2).also { getLocationOnScreen(it) }
        return x + there[0] - here[0]
    }

    /**
     * A tap that came down on [from] (the suggestion bar) at [x], typed here on the letter [key] below it
     * ([letterBelow]) with its own down and up times for the merge. On the key's top edge: above the letters the
     * nearest one takes no touch, and the tap was lost.
     */
    fun tapFromBar(from: View, x: Float, key: Int, downTime: Long, upTime: Long) {
        val kx = xFrom(from, x)
        val ky = keyRects.getOrNull(key)?.top ?: return
        handleDown(BAR_POINTER_ID, kx, ky, downTime)
        handleUp(BAR_POINTER_ID, kx, ky, upTime)
        // The down stopped the surface, and no touch of this view's own follows to start it again.
        restartSurface(SURFACE_REST_MS)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = ev.actionIndex
                val pid = ev.getPointerId(idx)
                if (pid in 0 until MAX_POINTERS) {
                    handleDown(pid, ev.getX(idx), ev.getY(idx), ev.eventTime)
                }
            }
            MotionEvent.ACTION_MOVE -> handleMove(ev)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = ev.actionIndex
                val pid = ev.getPointerId(idx)
                if (pid in 0 until MAX_POINTERS) {
                    handleUp(pid, ev.getX(idx), ev.getY(idx), ev.eventTime)
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelActivePointers()
        }
        // The last thumb up: the surface waits for the board to rest.
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            restartSurface(SURFACE_REST_MS)
        }
        return true
    }

    private fun handleDown(pid: Int, x: Float, y: Float, t: Long) {
        stopSurface()
        lastXByPointer[pid] = x
        lastYByPointer[pid] = y
        val l = layout ?: return
        if (stickyPopup && takeStickyTouch(pid, x, y)) return
        // A touch on no key (the split gap, a row's open end) goes to the nearest letter; a key of
        // the view's own always wins first.
        val hit = keyIndexAt(x, y)
        val snap = hit == -1 && engineActive
        val keyIdx = if (snap) engine?.letterNear(x, y)?.let { keyOfCode.getOrElse(it) { -1 } } ?: -1 else hit
        downKeyByPointer[pid] = keyIdx
        downXByPointer[pid] = x
        downYByPointer[pid] = y
        peakDxByPointer[pid] = 0f
        peakDyByPointer[pid] = 0f
        overNumberRowByPointer[pid] = false
        downTimeByPointer[pid] = t
        val key = if (keyIdx != -1) l.keys[keyIdx] else null
        overlappedByPointer[pid] = false
        handoverFrom[pid] = -1
        snapByPointer[pid] = snap
        holdTurnedTap[pid] = false
        // Before this touch is routed: the held letter goes back to the engine first, so its
        // stream keeps its slot and its down time leads the word.
        yieldHoldToTap(otherOnLetter = key?.isLetter == true)
        val fromNumberRow = key != null && LayoutMutations.isNumberRowKey(key)
        digitDuringSwipe[pid] = fromNumberRow && engine?.otherSwipeCommitted(pid) == true

        if (TouchRules.ignoresExtraFinger(key?.isLetter == true, engineActive && engine?.atCapacity() == true)) {
            routeByPointer[pid] = ROUTE_NONE
            downKeyByPointer[pid] = -1
            DecodeTrace.log { "  touch ignored reason=extra-finger key=${key?.output}" }
            return
        }

        if (key != null) listener?.onKeyPressFeedback(key)

        // The symbol pages arm from their page key, as the letters do from ?123.
        if ((key?.type == KeyType.MODE_SYMBOLS || key?.type == KeyType.MODE_SYMBOLS2) && modeHoldPointer == -1) {
            modeHoldPointer = pid
            modeHoldDownTime = t
            modeHoldMoved = false
            modeChordFired = false
            if (chordLabelsEnabled) {
                holdHandler.postDelayed(modeLabelRunnable, maxOf(chordArmMs, CHORD_LABEL_MIN_DELAY_MS))
            }
        }

        // Decided here, fired or typed at the lift: see the interaction table.
        val chord = key?.chordChar?.let { c ->
            armedTriggers(t).firstOrNull { listener?.hasChord(it, c) == true }
        }
        chordTriggerByPointer[pid] = chord
        routeByPointer[pid] = when {
            // The engine never takes a symbol or a digit, so those wait for their lift here.
            chord != null && key?.isLetter != true -> ROUTE_CHORD
            engineActive && engine?.onPointerDown(pid, x, y, t, snap) == true -> {
                markOverlap(pid)
                val stream = engine?.streamIdOf(pid)
                if (stream != null && !zenMode && trailsEnabled && chord == null) {
                    trailRenderer.startStream(stream)
                    trailLeadIn.begin(pid, x, y, t)
                    // The board's own letter code: a Cyrillic key's char minus 'a' runs past the array.
                    val code = key?.letterCode?.takeIf { it in letterCenterX.indices }
                    if (code != null) {
                        if (swipeLook.drawsTrail) burstRenderer.spawn(letterCenterX[code], letterCenterY[code], t)
                        if (swipeLook.drawsKeys) keyWake.mark(keyOfCode[code], trailRenderer.effectColor(stream), t)
                        ensureAnimating()
                    }
                }
                if (key?.isLetter == true && motionRuns(motion.pill) && touchPills.down(pid, keyIdx, x, y, t)) invalidate()
                ROUTE_ENGINE
            }
            chord != null -> ROUTE_CHORD
            key?.type == KeyType.SPACE && spacePointer == -1 -> {
                spacePointer = pid
                spaceHoldDownTime = t
                spaceHoldMoved = false
                spaceChordFired = false
                spaceController.onDown(x, spacelessEdges.getOrElse(keyIdx) { Float.NaN }, y)
                if (chordLabelsEnabled) {
                    holdHandler.postDelayed(spaceLabelRunnable, maxOf(spaceChordArmMs, SPACE_LABEL_MIN_DELAY_MS))
                }
                ROUTE_SPACE
            }
            key?.type == KeyType.BACKSPACE && backspacePointer == -1 -> {
                backspacePointer = pid
                backspaceSelects = false
                backspaceController.onDown(x, backspaceHoldArmMs)
                ROUTE_BACKSPACE
            }
            key?.type == KeyType.CHAR && EditPage.repeats(key.output) && repeatPointer == -1 -> {
                repeatPointer = pid
                repeatKey = key
                repeatLeft = false
                keyRepeat.onDown(backspaceHoldArmMs)
                ROUTE_REPEAT
            }
            else -> ROUTE_SPECIAL
        }
        if (shiftSlide != ShiftSlide.OFF && key?.type == KeyType.SHIFT && routeByPointer[pid] == ROUTE_SPECIAL && shiftPointer == -1) {
            shiftPointer = pid
            applySlideFlip()
        }
        val holdCapable = key != null &&
            (key.type == KeyType.MODE_SYMBOLS || key.alternates.isNotEmpty())
        // A chord candidate's own menu would open mid-chord and cancel the key.
        if (holdCapable && chord == null && popup == null && pendingHoldPid == -1) {
            scheduleHold(pid, keyIdx)
        }
        if (keyIdx != -1) {
            pressKey(keyIdx)
            invalidate()
        }
    }

    /** [idx] is down: drawn pressed, and with the spring on it pops. */
    private fun pressKey(idx: Int) {
        if (!pressedKeys.add(idx) || !motionRuns(motion.spring)) return
        keySprings.press(idx, SystemClock.uptimeMillis())
        ensureAnimating()
    }

    /** [idx] is up: a springing key sinks back from where it was. */
    private fun releaseKey(idx: Int) {
        if (!pressedKeys.remove(idx)) return
        keySprings.release(idx, SystemClock.uptimeMillis())
        if (keySprings.settling(idx, SystemClock.uptimeMillis())) ensureAnimating()
    }

    /** Marks [pid] and every other stream as having shared the keys, when another is down. */
    private fun markOverlap(pid: Int) {
        if (engine?.otherTracking(pid) != true) return
        overlappedByPointer[pid] = true
        for (q in 0 until MAX_POINTERS) if (routeByPointer[q] == ROUTE_ENGINE) overlappedByPointer[q] = true
    }

    /**
     * A touch that began on a numbers-row digit and has slid onto a letter starts its swipe
     * there, as if it had landed on that letter.
     */
    private fun maybeHandOverDigit(pid: Int, x: Float, y: Float, t: Long) {
        if (routeByPointer[pid] != ROUTE_SPECIAL || !engineActive) return
        val from = keyAtDown(pid) ?: return
        if (!LayoutMutations.isNumberRowKey(from)) return
        // A swipe down bound on the digit is the user's, and the handover would take it.
        if (edgeSwipeBindings.outputFor(from, EdgeSwipeBinding.Direction.DOWN) != null) return
        val l = layout ?: return
        val idx = keyIndexAt(x, y)
        val onLetter = idx in l.keys.indices && l.keys[idx].isLetter
        val dx = x - downXByPointer[pid]
        val dy = y - downYByPointer[pid]
        if (!TouchRules.handsOverToSwipe(LayoutMutations.isNumberRowKey(from), dx * dx + dy * dy, holdSlopPx * holdSlopPx, onLetter)) return
        if (engine?.onPointerDown(pid, x, y, t) != true) return
        if (pid == pendingHoldPid) cancelHold()
        releaseKey(downKeyByPointer[pid])
        pressKey(idx)
        invalidate()
        DecodeTrace.log { "  touch handover from=${from.output} to=${l.keys[idx].output}" }
        routeByPointer[pid] = ROUTE_ENGINE
        handoverFrom[pid] = downKeyByPointer[pid]
        downKeyByPointer[pid] = idx
        downXByPointer[pid] = x
        downYByPointer[pid] = y
        peakDxByPointer[pid] = 0f
        peakDyByPointer[pid] = 0f
        overNumberRowByPointer[pid] = false
        downTimeByPointer[pid] = t
        digitDuringSwipe[pid] = false
        markOverlap(pid)
        engine?.streamIdOf(pid)?.let {
            if (!zenMode && trailsEnabled) {
                trailRenderer.startStream(it)
                trailLeadIn.begin(pid, x, y, t)
            }
        }
    }

    /** The triggers armed at [t], `?123` first: each rests in place past its own lead-in. */
    private fun armedTriggers(t: Long): List<ChordTrigger> = armedChordTriggers(
        modeArmed = chordArms(modeHoldPointer != -1, modeHoldMoved, t - modeHoldDownTime, chordArmMs),
        spaceArmed = chordArms(spacePointer != -1, spaceHoldMoved, t - spaceHoldDownTime, spaceChordArmMs),
    )

    private fun triggerHeld(trigger: ChordTrigger): Boolean = when (trigger) {
        ChordTrigger.MODE -> modeHoldPointer != -1
        ChordTrigger.SPACE -> spacePointer != -1
    }

    private fun triggerMoved(trigger: ChordTrigger): Boolean = when (trigger) {
        ChordTrigger.MODE -> modeHoldMoved
        ChordTrigger.SPACE -> spaceHoldMoved
    }

    /** What a chord candidate's lift does, and the trace line when it types instead. */
    private fun chordLift(pid: Int, dx: Float, dy: Float): ChordLift? {
        val trigger = chordTriggerByPointer[pid] ?: return null
        val c = keyAtDown(pid)?.chordChar ?: return null
        val lift = chordAtLift(triggerHeld(trigger), triggerMoved(trigger), dx * dx + dy * dy, holdSlopPx * holdSlopPx)
        if (lift != ChordLift.FIRE) listener?.onChordMissed(trigger, c, lift.name.lowercase())
        return lift
    }

    private fun fireChord(pid: Int, t: Long) {
        val trigger = chordTriggerByPointer[pid] ?: return
        val c = keyAtDown(pid)?.chordChar ?: return
        when (trigger) {
            ChordTrigger.MODE -> {
                modeChordFired = true
                // The gear popup (if it already appeared) yields to the chord; further keys
                // can chord in this hold.
                cancelHold()
                dismissPopup()
                listener?.onChordTriggered(trigger, c, t - modeHoldDownTime)
            }
            ChordTrigger.SPACE -> {
                spaceChordFired = true
                listener?.onChordTriggered(trigger, c, t - spaceHoldDownTime)
            }
        }
    }

    /**
     * A held letter's menu, open or armed for the lift, closes when another thumb lands on a letter
     * before the held one moved: the hold is typed as a tap, from its own down point and time.
     */
    private fun yieldHoldToTap(otherOnLetter: Boolean) {
        val armed = liftMenu.armedPid
        if (armed != -1) {
            if (!TouchRules.holdYieldsToTap(routeByPointer[armed] == ROUTE_ENGINE, false, otherOnLetter)) return
            liftMenu.clear()
            holdTurnedTap[armed] = true
            DecodeTrace.log { "  touch hold closed reason=other-thumb key=${keyAtDown(armed)?.output}" }
            return
        }
        val p = popup ?: return
        val held = popupPointer
        if (held == -1 || stickyPopup) return
        if (!TouchRules.holdYieldsToTap(holdMenuFromLetter, p.engaged, otherOnLetter)) return
        dismissPopup()
        val back = engine?.onPointerDown(
            held, downXByPointer[held], downYByPointer[held], downTimeByPointer[held], snapByPointer[held],
        ) == true
        routeByPointer[held] = if (back) ROUTE_ENGINE else ROUTE_NONE
        if (!back) return
        holdTurnedTap[held] = true
        engine?.streamIdOf(held)?.let {
            if (!zenMode && trailsEnabled) {
                trailRenderer.startStream(it)
                trailLeadIn.begin(held, downXByPointer[held], downYByPointer[held], downTimeByPointer[held])
            }
        }
        DecodeTrace.log { "  touch hold closed reason=other-thumb key=${keyAtDown(held)?.output}" }
    }

    private fun scheduleHold(pid: Int, keyIdx: Int) {
        pendingHoldPid = pid
        pendingHoldKeyIdx = keyIdx
        holdBesideSwipe = engine?.otherSwipeCommitted(pid) == true
        // A hold that sends is worse than a stray accent: the long-press setting goes down to
        // 25 ms, where an ordinary enter tap would open the popup on its pre-selected action.
        val sends = enterActionCell && layout?.keys?.getOrNull(keyIdx)?.type == KeyType.ENTER
        holdHandler.postDelayed(holdRunnable, if (sends) maxOf(longPressMs, ENTER_SEND_HOLD_MIN_MS) else longPressMs)
    }

    private fun cancelHold() {
        if (pendingHoldPid != -1) {
            holdHandler.removeCallbacks(holdRunnable)
            pendingHoldPid = -1
            pendingHoldKeyIdx = -1
        }
    }

    private fun onHoldTimerFired() {
        val pid = pendingHoldPid
        val keyIdx = pendingHoldKeyIdx
        val beside = holdBesideSwipe
        cancelHold()
        if (pid == -1 || keyIdx == -1) return
        val l = layout ?: return
        if (keyIdx !in l.keys.indices) return
        val key = l.keys[keyIdx]
        val route = routeByPointer[pid]
        val other = engine?.otherTracking(pid) == true
        if (route == ROUTE_ENGINE && !TouchRules.holdOpensMenu(otherOnLetters = other, swipeBeside = beside)) {
            DecodeTrace.log { "  touch hold refused reason=${if (other) "other-thumb" else "swipe-beside"} key=${key.output}" }
            return
        }
        if (holdMenuOnLift) {
            liftMenu.arm(pid, keyIdx, downXByPointer[pid], downYByPointer[pid])
            DecodeTrace.log { "  touch hold armed key=${key.output}" }
            return
        }
        openHoldMenu(pid, keyIdx)
    }

    /**
     * An armed hold lifted: its menu opens and stays for a tap. False when nothing opened (a
     * swipe after all), and the lift goes on as one.
     */
    private fun openAtLift(pid: Int, keyIdx: Int): Boolean {
        openHoldMenu(pid, keyIdx)
        val p = popup
        if (p == null || popupPointer != pid) return false
        // The thumb is up: no cell is chosen until a tap, and the hold that edits a list cannot run.
        cancelEditHold()
        p.selected = -1
        stickyPopup = true
        stickyRoute = routeByPointer[pid]
        stickyKeyIdx = keyIdx
        popupPointer = -1
        routeByPointer[pid] = ROUTE_NONE
        DecodeTrace.log { "  touch hold opened on lift key=${layout?.keys?.getOrNull(keyIdx)?.output}" }
        invalidate()
        return true
    }

    /**
     * A touch while a menu opened at a lift is up. Inside it, the touch picks as a slide does: its
     * lift sends the cell. Outside, the menu closes and the touch does nothing else.
     */
    private fun takeStickyTouch(pid: Int, x: Float, y: Float): Boolean {
        val p = popup
        stickyPopup = false
        if (p == null) return false
        if (!p.rect.contains(x, y)) {
            dismissPopup()
            routeByPointer[pid] = ROUTE_NONE
            downKeyByPointer[pid] = -1
            DecodeTrace.log { "  touch hold menu closed by a touch outside" }
            return true
        }
        routeByPointer[pid] = stickyRoute
        popupPointer = pid
        downKeyByPointer[pid] = stickyKeyIdx
        downXByPointer[pid] = x
        downYByPointer[pid] = y
        updatePopupSelection(x, y)
        return true
    }

    private fun openHoldMenu(pid: Int, keyIdx: Int) {
        val l = layout ?: return
        if (keyIdx !in l.keys.indices) return
        val key = l.keys[keyIdx]
        val route = routeByPointer[pid]
        when {
            key.type == KeyType.MODE_SYMBOLS && route == ROUTE_SPECIAL -> {
                routeByPointer[pid] = ROUTE_MODE_HOLD
                popupPointer = pid
                // requireInside stays: the finger has to travel into the strip, so a hold that
                // lifts without moving does nothing and a menu of several cells is safe. With chord
                // labels on it sits on the spacebar: above ?123 it would hide the bottom letter row's.
                val space = if (chordLabelsEnabled) l.keys.indexOfFirst { it.type == KeyType.SPACE } else -1
                showPopup(
                    keyIdx, modeMenuCells.ifEmpty { listOf(GEAR_GLYPH) },
                    selected = -1, requireInside = true, overIdx = space, actionCells = true,
                )
            }
            key.type == KeyType.ENTER && key.alternates.isNotEmpty() && route == ROUTE_SPECIAL -> {
                // Enter's popup shows only its alternates: the base glyph would commit "⏎"
                // through onKeyAlternate. The primary (first alternate) sits over the key as
                // the rightmost cell, pre-selected, so a plain hold-and-lift commits it and
                // sliding left reaches the others.
                routeByPointer[pid] = ROUTE_ALT_POPUP
                popupPointer = pid
                val cells = enterCells(key, hold = true)
                showPopup(
                    keyIdx, cells, selected = cells.lastIndex,
                    requireInside = false, originX = downXByPointer[pid],
                    anchorRightCell = true,
                )
            }
            key.type == KeyType.SHIFT && key.alternates.isNotEmpty() && route == ROUTE_SPECIAL -> {
                // Shift's popup shows only its cells, like enter's: the base glyph would be a
                // fourth cell committing "⇧" as text. Centred, not right-anchored: shift is the
                // leftmost key and a strip hung off its right edge clamps against the screen.
                // Nothing is pre-selected: the cells re-case text that already exists, so a hold
                // that lifts without sliding leaves the word alone. Enter pre-selects because
                // its popup has a primary the key already advertises.
                routeByPointer[pid] = ROUTE_ALT_POPUP
                popupPointer = pid
                showPopup(
                    keyIdx, key.alternates, selected = -1,
                    requireInside = false, originX = downXByPointer[pid],
                )
            }
            key.alternates.isNotEmpty() && (route == ROUTE_ENGINE || route == ROUTE_SPECIAL) -> {
                if (route == ROUTE_ENGINE) {
                    // Travel past the tap threshold cancels the hold timer, so a committed swipe
                    // cannot get here; the check guards against event-order races.
                    if (engine?.isSwipeCommitted(pid) == true) return
                    engine?.cancelPointer(pid)
                }
                routeByPointer[pid] = ROUTE_ALT_POPUP
                holdMenuFromLetter = route == ROUTE_ENGINE
                popupPointer = pid
                // The menu shows the letter and its choices where the pill sits: the pill fades now.
                liftPill(pid)
                val base = if (uppercase && key.isLetter) key.label.uppercase() else key.label
                val alts = if (uppercase && key.isLetter) {
                    key.alternates.map(ActionRow::shifted)
                } else {
                    key.alternates
                }
                // Base char first, then the alternates; the first alternate is
                // pre-selected so a plain lift commits it immediately.
                val cells = listOf(base) + alts
                // Any letter has a list to edit, in any script, and so does a numbers-row digit
                // and a symbol page's key.
                val symbolList = SymbolRows.carriesList(layout?.name, key)
                if ((key.isLetter || LayoutMutations.isNumberRowKey(key) || symbolList) && editFromMenu) {
                    cancelEditHold()
                    editPid = pid
                    editLetter = key.output[0]
                    editSymbol = key.output.takeIf { symbolList }
                    editX = downXByPointer[pid]
                    editY = downYByPointer[pid]
                    holdHandler.postDelayed(editRunnable, EDIT_HOLD_MS)
                }
                when {
                    popupColumns > 0 -> showGridPopup(
                        keyIdx, cells, selected = 1,
                        originX = downXByPointer[pid], originY = downYByPointer[pid],
                        columns = popupColumns,
                    )
                    cells.size > STRIP_MAX_CELLS -> showGridPopup(
                        keyIdx, cells, selected = 1,
                        originX = downXByPointer[pid], originY = downYByPointer[pid],
                        columns = 0,
                    )
                    else -> showPopup(
                        keyIdx, cells, selected = 1,
                        requireInside = false, originX = downXByPointer[pid],
                    )
                }
            }
        }
    }

    private fun showPopup(
        anchorIdx: Int,
        cells: List<String>,
        selected: Int,
        requireInside: Boolean,
        originX: Float = 0f,
        anchorRightCell: Boolean = false,
        overIdx: Int = -1,
        actionCells: Boolean = false,
    ) {
        if (anchorIdx !in keyRects.indices || cells.isEmpty()) return
        val anchor = keyRects[anchorIdx]
        val margin = 4f * density
        // Drawn on another key instead of above the anchor, in that key's row and at its height.
        keyRects.getOrNull(overIdx)?.let { over ->
            val cell = stripCellOver(over.width(), cells.size, 48f * density, width.toFloat(), margin)
            val left = popupLeft(over.left, cell * cells.size, width.toFloat(), margin)
            popup = PopupState(
                cells, RectF(left, over.top, left + cell * cells.size, over.bottom), cell, selected,
                requireInside, originX, actionCells = actionCells,
            )
            invalidate()
            return
        }
        val cellW = maxOf(anchor.width(), 48f * density)
            .coerceAtMost((width - 8f * density) / cells.size)
        val w = cellW * cells.size
        val h = maxOf(anchor.height(), 48f * density)
        // anchorRightCell puts the last cell over the anchor and extends the strip left, so
        // enter's primary sits on the key and the alternates are a slide left. Otherwise it centres.
        val rawLeft = if (anchorRightCell) {
            anchor.centerX() - w + cellW / 2f
        } else {
            anchor.centerX() - w / 2f
        }
        val left = popupLeft(rawLeft, w, width.toFloat(), margin)
        // Above the key when there is room. Otherwise (top row, or a very short keyboard) the
        // strip would clamp onto its own row under the thumb, so an alternates popup renders in
        // the elevated window at the unclamped position. The state rect stays clamped and
        // view-local, because selection reads it. Gear popups (requireInside) never elevate:
        // their commit test is a lift inside this rect.
        val desiredTop = anchor.top - h - 8f * density
        val top = desiredTop.coerceAtLeast(margin)
        val elevated = desiredTop < margin && !requireInside && !holdMenuOnLift &&
            showElevatedPopup(left, desiredTop, w, h)
        popup = PopupState(
            cells, RectF(left, top, left + w, top + h), cellW, selected,
            requireInside, originX, elevated = elevated, actionCells = actionCells,
        )
        popupStrip?.invalidate()
        invalidate()
    }

    /**
     * A long-press grid. With [columns] it rises from the pressed key, the letter's cell over the
     * key so the thumb starts on it; with 0 it is the strip wrapped into rows, placed where the
     * strip is. Its rect is where it is drawn, on the canvas or in the elevated window, because
     * selection reads both axes and a finger may leave the view upward to reach the top row.
     */
    private fun showGridPopup(
        anchorIdx: Int,
        cells: List<String>,
        selected: Int,
        originX: Float,
        originY: Float,
        columns: Int,
    ) {
        if (anchorIdx !in keyRects.indices || cells.isEmpty()) return
        val anchor = keyRects[anchorIdx]
        val margin = 4f * density
        val wide = if (columns > 0) columns else minOf(cells.size, STRIP_MAX_CELLS)
        val cell = maxOf(anchor.width(), 48f * density).coerceAtMost((width - 2f * margin) / wide)
        val grid = if (columns > 0) {
            val col = PopupGrid.letterColumn(columns, anchor.centerX(), cell, width.toFloat(), margin)
            PopupGrid.rising(cells.size, columns, col)
        } else {
            PopupGrid.wrapped(cells.size, STRIP_MAX_CELLS)
        }
        val w = cell * grid.cols
        val h = cell * grid.rows
        val rawLeft: Float
        val rawTop: Float
        if (columns > 0) {
            rawLeft = anchor.centerX() - cell * (grid.colOf(0) + 0.5f)
            rawTop = anchor.centerY() - cell * (grid.rowOf(0) + 0.5f)
        } else {
            rawLeft = anchor.centerX() - w / 2f
            rawTop = anchor.top - h - 8f * density
        }
        // Held inside the view on the sides and the bottom, which the IME window ends at; only
        // the top may leave it, into the elevated window.
        val left = rawLeft.coerceIn(margin, (width - w - margin).coerceAtLeast(margin))
        val desiredTop = rawTop.coerceAtMost(height - h - margin)
        val elevated = desiredTop < margin && !holdMenuOnLift && showElevatedPopup(left, desiredTop, w, h)
        val top = if (elevated) desiredTop else desiredTop.coerceAtLeast(margin)
        popup = PopupState(
            cells, RectF(left, top, left + w, top + h), cell, selected,
            requireInside = false, originX = originX, elevated = elevated,
            grid = grid, cellH = cell, originY = originY,
        )
        popupStrip?.invalidate()
        invalidate()
    }

    /**
     * Shows the render-only window for a strip whose unclamped position extends above the view.
     * Non-touchable and non-focusable, so all input stays on this view; clipping disabled so it
     * may leave the IME window; placed in window coordinates so a negative top is legal. Returns
     * false, for the canvas fallback, when the window cannot be shown (a detached view or dead
     * token, both seen in IME teardown races).
     */
    private fun showElevatedPopup(left: Float, top: Float, w: Float, h: Float): Boolean {
        if (windowToken == null) return false
        return try {
            popupWindow?.dismiss()
            val strip = popupStrip ?: PopupStripView(context).also { popupStrip = it }
            val win = PopupWindow(strip, w.toInt(), h.toInt()).apply {
                isTouchable = false
                isFocusable = false
                isClippingEnabled = false
                inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            }
            val loc = IntArray(2)
            getLocationInWindow(loc)
            win.showAtLocation(
                this, Gravity.NO_GRAVITY,
                loc[0] + left.toInt(), loc[1] + top.toInt(),
            )
            popupWindow = win
            true
        } catch (e: RuntimeException) {
            popupWindow = null
            false
        }
    }

    private fun dismissPopup() {
        stickyPopup = false
        cancelEditHold()
        popupWindow?.dismiss()
        popupWindow = null
        holdMenuFromLetter = false
        if (popup != null) {
            popup = null
            popupPointer = -1
            invalidate()
        }
    }

    private fun updatePopupSelection(x: Float, y: Float) {
        val p = popup ?: return
        val g = p.grid
        if (g != null) {
            // Engaged by travel in any direction: the grid's cells lie on both axes.
            if (!p.engaged) {
                if (hypot(x - p.originX, y - p.originY) < holdSlopPx) return
                p.engaged = true
            }
            val sel = g.itemUnder(x, y, p.rect.left, p.rect.top, p.cellW, p.cellH)
            if (sel != p.selected) {
                p.selected = sel
                if (p.elevated) popupStrip?.invalidate()
                invalidate()
            }
            return
        }
        if (!p.requireInside && !p.engaged) {
            if (abs(x - p.originX) < holdSlopPx) return
            p.engaged = true
        }
        val idx = ((x - p.rect.left) / p.cellW).toInt().coerceIn(0, p.cells.size - 1)
        val newSel = if (p.requireInside && !p.rect.contains(x, y)) -1 else idx
        if (newSel != p.selected) {
            p.selected = newSel
            if (p.elevated) popupStrip?.invalidate()
            invalidate()
        }
    }

    private fun handleMove(ev: MotionEvent) {
        val e = engine
        for (h in 0 until ev.historySize) {
            for (p in 0 until ev.pointerCount) {
                val pid = ev.getPointerId(p)
                if (pid !in 0 until MAX_POINTERS) continue
                if (routeByPointer[pid] == ROUTE_ENGINE && e != null) {
                    val hx = ev.getHistoricalX(p, h)
                    val hy = ev.getHistoricalY(p, h)
                    val ht = ev.getHistoricalEventTime(h)
                    trackNumberRow(pid, hx, hy)
                    e.onPointerMove(pid, hx, hy, ht)
                    addTrailPoint(e, pid, hx, hy, ht)
                }
            }
        }
        for (p in 0 until ev.pointerCount) {
            val pid = ev.getPointerId(p)
            if (pid !in 0 until MAX_POINTERS) continue
            val x = ev.getX(p)
            val y = ev.getY(p)
            lastXByPointer[pid] = x
            lastYByPointer[pid] = y
            trackPeak(pid, x, y)
            if (pid == pendingHoldPid || (pid == modeHoldPointer && !modeHoldMoved) ||
                (pid == spacePointer && !spaceHoldMoved)
            ) {
                val dx = x - downXByPointer[pid]
                val dy = y - downYByPointer[pid]
                val distSq = dx * dx + dy * dy
                if (pid == pendingHoldPid && distSq > holdSlopPx * holdSlopPx) cancelHold()
                if (pid == modeHoldPointer && !modeHoldMoved) {
                    val slop = triggerSlopPx(modeLabelsDue, true, holdSlopPx, wiggleSlopPx)
                    if (distSq > slop * slop) {
                        traceTriggerMoved(ChordTrigger.MODE, distSq, modeLabelsDue)
                        modeHoldMoved = true
                        dropChordLabels(ChordTrigger.MODE)
                    }
                }
                if (pid == spacePointer && !spaceHoldMoved) {
                    val slop = triggerSlopPx(spaceLabelsDue, spaceWiggle, holdSlopPx, wiggleSlopPx)
                    if (distSq > slop * slop) {
                        traceTriggerMoved(ChordTrigger.SPACE, distSq, spaceLabelsDue)
                        spaceHoldMoved = true
                        dropChordLabels(ChordTrigger.SPACE)
                    }
                }
            }
            if (liftMenu.onMove(pid, x, y, holdSlopPx)) DecodeTrace.log { "  touch hold disarmed, slid off" }
            maybeHandOverDigit(pid, x, y, ev.eventTime)
            when (routeByPointer[pid]) {
                ROUTE_ENGINE -> if (e != null) {
                    e.onPointerMove(pid, x, y, ev.eventTime)
                    addTrailPoint(e, pid, x, y, ev.eventTime)
                    pillMove(pid, x, y, ev.eventTime)
                }
                // After a spacebar chord the touch is spent: it neither slides nor arms again.
                ROUTE_SPACE -> if (!spaceChordFired && spaceSlideAllowed(spaceLabelsDue, spaceWiggle)) {
                    spaceController.onMove(x, y)
                    if (spaceController.sliding && !spaceHoldMoved) {
                        spaceHoldMoved = true
                        dropChordLabels(ChordTrigger.SPACE)
                    }
                }
                ROUTE_BACKSPACE -> backspaceController.onMove(x)
                // Off the key, the hold stops and the lift sends nothing, as a press slid away.
                ROUTE_REPEAT -> if (!repeatLeft && keyRects.getOrNull(downKeyByPointer[pid])?.contains(x, y) == false) {
                    repeatLeft = true
                    keyRepeat.cancel()
                }
                ROUTE_SPECIAL -> maybeArmEnterPopup(pid, x, y)
                ROUTE_MODE_HOLD, ROUTE_ALT_POPUP -> if (pid == popupPointer) {
                    // Choosing a cell is not holding still.
                    if (pid == editPid) {
                        val ex = x - editX
                        val ey = y - editY
                        if (ex * ex + ey * ey > holdSlopPx * holdSlopPx) cancelEditHold()
                    }
                    updatePopupSelection(x, y)
                }
            }
        }
        if (pendingHoldPid != -1 && engine?.otherSwipeCommitted(pendingHoldPid) == true) holdBesideSwipe = true
    }

    /**
     * Keeps the displacement at this pointer's furthest sample from its down point. Radial, so
     * one pair of values serves all four directions; compared squared, so the move path takes no roots.
     */
    private fun trackPeak(pid: Int, x: Float, y: Float) {
        trackNumberRow(pid, x, y)
        val dx = x - downXByPointer[pid]
        val dy = y - downYByPointer[pid]
        val px = peakDxByPointer[pid]
        val py = peakDyByPointer[pid]
        if (dx * dx + dy * dy > px * px + py * py) {
            peakDxByPointer[pid] = dx
            peakDyByPointer[pid] = dy
        }
    }

    private fun trackNumberRow(pid: Int, x: Float, y: Float) {
        if (overNumberRowByPointer[pid] || routeByPointer[pid] != ROUTE_ENGINE) return
        // The digits are above the letter the pointer went down on; most samples stop here.
        val down = keyRects.getOrNull(downKeyByPointer[pid]) ?: return
        if (y >= down.top) return
        val idx = keyIndexAt(x, y)
        val l = layout ?: return
        overNumberRowByPointer[pid] = idx in l.keys.indices && LayoutMutations.isNumberRowKey(l.keys[idx])
    }

    private fun addTrailPoint(e: GestureEngine, pid: Int, x: Float, y: Float, t: Long) {
        if (zenMode || !trailsEnabled || !swipeLook.drawsTrail) return
        if (!e.isSwipeCommitted(pid)) {
            // Not a swipe yet, and it may stay a tap: held, drawn from touch-down once it is one.
            trailLeadIn.hold(pid, x, y, t)
            return
        }
        val stream = e.streamIdOf(pid) ?: return
        trailLeadIn.drain(pid) { hx, hy, ht -> trailRenderer.addPoint(stream, hx, hy, ht) }
        trailRenderer.addPoint(stream, x, y, t)
        ensureAnimating()
    }

    /** The lift of an engine touch: a tap leaves a dot, a swipe recognised only at the lift its points. */
    private fun trailAtLift(token: InputToken?, pid: Int, x: Float, y: Float, t: Long) {
        if (token == null || zenMode || !trailsEnabled || !swipeLook.drawsTrail) return
        when (token) {
            is TapToken -> trailRenderer.addDot(token.streamId, downXByPointer[pid], downYByPointer[pid], t)
            is SwipeToken -> {
                if (trailLeadIn.heldCount(pid) == 0) return
                trailLeadIn.drain(pid) { hx, hy, ht -> trailRenderer.addPoint(token.streamId, hx, hy, ht) }
                trailRenderer.addPoint(token.streamId, x, y, t)
            }
        }
        ensureAnimating()
    }

    private fun handleUp(pid: Int, x: Float, y: Float, t: Long) {
        if (pid == pendingHoldPid) cancelHold()
        val key = keyAtDown(pid)
        val dx = x - downXByPointer[pid]
        val dy = y - downYByPointer[pid]
        trackPeak(pid, x, y)
        // Back below the digits, read from the down key's top so a lift in a key gap counts.
        val returnedFromNumberRow = overNumberRowByPointer[pid] &&
            keyRects.getOrNull(downKeyByPointer[pid])?.let { y >= it.top } == true
        if (returnedFromNumberRow && routeByPointer[pid] == ROUTE_ENGINE) {
            // The lift sample can reach one more letter, and the detector counts letters. The
            // engine drops the repeat of this sample in onPointerUp.
            engine?.onPointerMove(pid, x, y, t)
        }
        val shortcut = key?.let {
            // Read before the stream is cancelled or finished below; after that the engine no
            // longer knows where this pointer has been.
            EdgeSwipeDetector.detect(
                it, dx, dy, peakDxByPointer[pid], peakDyByPointer[pid], density,
                edgeSwipeBindings, engine?.contactCount(pid) ?: 1, returnedFromNumberRow,
            )
        }
        // An armed hold's lift opens its menu instead of typing; the route is then spent, so the
        // switch below runs nothing and the clean-up after it still does.
        liftMenu.takeAtLift(pid).takeIf { it != -1 }?.let { openAtLift(pid, it) }

        when (routeByPointer[pid]) {
            ROUTE_ENGINE -> {
                if (handoverFrom[pid] != -1 && engine?.isSwipeCommitted(pid) == false) {
                    // Handed over from a digit and lifted without drawing a swipe: a digit tap
                    // that drifted onto a letter, so the digit it began on is what it types.
                    engine?.cancelPointer(pid)
                    releaseKey(downKeyByPointer[pid])
                    downKeyByPointer[pid] = handoverFrom[pid]
                    DecodeTrace.log { "  touch handover undone, a digit tap" }
                    dispatchTap(pid, t)
                } else if (chordLift(pid, dx, dy) == ChordLift.FIRE) {
                    // The letter was a chord after all: it never becomes a token.
                    engine?.cancelPointer(pid)
                    fireChord(pid, t)
                } else if (shortcut != null) {
                    // A designated edge swipe wins over gesture decoding.
                    engine?.cancelPointer(pid)
                    listener?.onEdgeSwipe(shortcut)
                } else if (!holdTurnedTap[pid] && TouchRules.isRestingFinger(
                        stationary = engine?.isSwipeCommitted(pid) == false,
                        heldMs = t - downTimeByPointer[pid],
                        overlapped = overlappedByPointer[pid],
                    )
                ) {
                    engine?.cancelPointer(pid)
                    DecodeTrace.log { "  touch ignored reason=resting held=${t - downTimeByPointer[pid]}ms key=${key?.output}" }
                    listener?.onRestingFingerDropped()
                } else {
                    val token = engine?.onPointerUp(pid, x, y, t)
                    trailAtLift(token, pid, x, y, t)
                    ringAtLift(token, pid, x, y, t)
                    rippleAtLift(token, x, y, t)
                    windAtLift(token, t)
                    lastLiftX = x
                    lastLiftY = y
                    token?.let { lastLiftStream = it.streamId }
                }
                trailLeadIn.drop(pid)
            }
            ROUTE_SPACE -> {
                if (spaceChordFired) {
                    spaceController.consume()
                } else if (shortcut != null && !spaceController.sliding) {
                    // A bound swipe up or down on the spacebar: no space, no double-space
                    // window. A slide already moved the cursor, so a sideways binding never fires.
                    spaceController.consume()
                    listener?.onEdgeSwipe(shortcut)
                } else when (spaceController.onUp(t)) {
                    SpacebarCursorController.Lift.SPACE -> {
                        traceSpaceTap(pid)
                        dispatchTap(pid, t)
                    }
                    SpacebarCursorController.Lift.SPACELESS -> listener?.onSpacelessSpace()
                    SpacebarCursorController.Lift.DOUBLE -> listener?.onDoubleSpace()
                    SpacebarCursorController.Lift.SLIDE -> Unit
                }
                spacePointer = -1
                spaceHoldMoved = false
                spaceChordFired = false
                dropChordLabels(ChordTrigger.SPACE)
            }
            ROUTE_BACKSPACE -> {
                if (shortcut != null) {
                    backspaceController.cancel()
                    listener?.onEdgeSwipe(shortcut)
                } else {
                    backspaceController.onUp()
                }
                backspacePointer = -1
            }
            ROUTE_REPEAT -> {
                if (!keyRepeat.onUp() && !repeatLeft) dispatchTap(pid, t)
                repeatPointer = -1
                repeatKey = null
            }
            ROUTE_SPECIAL -> {
                val modeSlide = detectModeSlide(key, dx, dy)
                when {
                    // A fired chord consumes the ?123 lift entirely.
                    modeChordFired && (key?.type == KeyType.MODE_SYMBOLS || key?.type == KeyType.MODE_SYMBOLS2) -> Unit
                    shortcut != null -> listener?.onEdgeSwipe(shortcut)
                    modeSlide != null -> listener?.onModeSlide(modeSlide)
                    TouchRules.dropsDigitTap(
                        fromNumberRow = key != null && LayoutMutations.isNumberRowKey(key),
                        otherSwiping = digitDuringSwipe[pid],
                        plainTap = true,
                    ) -> DecodeTrace.log { "  touch ignored reason=digit-mid-swipe key=${key?.output}" }
                    else -> dispatchTap(pid, t)
                }
            }
            ROUTE_MODE_HOLD -> {
                // Snapshot before dismissing, as the alternates branch does: dismissPopup nulls
                // the state this reads.
                val p = popup
                dismissPopup()
                if (p != null && p.selected in p.cells.indices && !modeChordFired) {
                    if (modeMenuCells.isEmpty()) {
                        listener?.onSettingsRequested()
                    } else {
                        listener?.onMenuAction(p.selected)
                    }
                }
            }
            ROUTE_ALT_POPUP -> {
                val p = popup
                dismissPopup()
                if (p != null && p.selected in p.cells.indices) {
                    keyAtDown(pid)?.let { listener?.onKeyAlternate(it, p.cells[p.selected]) }
                }
            }
            ROUTE_CHORD -> {
                // A trigger let go first means the key was typed, not chorded: it types now.
                if (chordLift(pid, dx, dy) == ChordLift.FIRE) fireChord(pid, t) else dispatchTap(pid, t)
            }
        }
        // Every route: a hold's menu moved the pointer off the engine, and its lift still ends the pill.
        liftPill(pid)
        val keyIdx = downKeyByPointer[pid]
        if (keyIdx != -1) {
            releaseKey(keyIdx)
            invalidate()
        }
        if (pid == modeHoldPointer) {
            modeHoldPointer = -1
            modeHoldMoved = false
            modeChordFired = false
            dropChordLabels(ChordTrigger.MODE)
        }
        if (pid == shiftPointer) {
            shiftPointer = -1
            applySlideFlip()
        }
        routeByPointer[pid] = ROUTE_NONE
        chordTriggerByPointer[pid] = null
        downKeyByPointer[pid] = -1
        holdTurnedTap[pid] = false
    }

    /**
     * A decisive up-slide on enter, before the hold timer, opens its alternates with "?"
     * pre-selected; a sideways slide then picks "!" or "," through [updatePopupSelection], and a
     * straight-up lift keeps "?". Skipped when enter-up is rebound to anything but "?", so that
     * edge swipe still fires on lift. The 30dp vertical gate mirrors [detectModeSlide]'s
     * horizontal one; dominance keeps it clear of enter's slide-left mode switch.
     */
    private fun maybeArmEnterPopup(pid: Int, x: Float, y: Float) {
        if (popup != null) return
        val key = keyAtDown(pid) ?: return
        if (key.type != KeyType.ENTER || key.alternates.isEmpty()) return
        val up = edgeSwipeBindings.outputFor("enter", EdgeSwipeBinding.Direction.UP)
        if (up != null && up != "?") return
        val dx = x - downXByPointer[pid]
        val dy = y - downYByPointer[pid]
        val minTravel = 30f * density
        if (-dy < minTravel || -dy < 1.5f * abs(dx)) return
        cancelHold()
        routeByPointer[pid] = ROUTE_ALT_POPUP
        popupPointer = pid
        // Primary on top of the key, alternates to the left (see onHoldTimerFired).
        val cells = enterCells(key, hold = false)
        showPopup(
            downKeyByPointer[pid], cells, selected = cells.lastIndex,
            requireInside = false, originX = downXByPointer[pid],
            anchorRightCell = true,
        )
    }

    /**
     * Enter's popup cells, primary last so it sits on the key. The newline goes furthest
     * from it: the primary stays what the user set, and the newline is one slide away. Where the
     * hold runs the field's action, a [hold] puts the action on the key, so a hold and lift
     * sends; the quick up-slide keeps the symbol and offers the action furthest away.
     */
    private fun enterCells(key: Key, hold: Boolean): List<String> {
        val action = LayoutMutations.ACTION_ALTERNATE
        val cells = when {
            enterActionCell && hold -> listOf(action) + key.alternates
            enterActionCell -> key.alternates + action
            enterNewlineCell -> key.alternates + LayoutMutations.NEWLINE_ALTERNATE
            else -> key.alternates
        }
        return cells.reversed()
    }

    /**
     * Slide right on a symbols key (`?123`, `=\<`) opens the numpad; slide left on enter returns
     * to alpha. Both page keys, because the symbol pages carry no numpad key of their own.
     */
    private fun detectModeSlide(key: Key?, dx: Float, dy: Float): KeyType? {
        if (key == null) return null
        val minTravel = 30f * density
        if (abs(dx) < minTravel || abs(dx) < 1.5f * abs(dy)) return null
        return when {
            (key.type == KeyType.MODE_SYMBOLS || key.type == KeyType.MODE_SYMBOLS2) && dx > 0 ->
                KeyType.MODE_NUMPAD
            key.type == KeyType.ENTER && dx < 0 -> KeyType.MODE_ALPHA
            else -> null
        }
    }

    private fun keyAtDown(pid: Int): Key? {
        val l = layout ?: return null
        val keyIdx = downKeyByPointer[pid]
        return if (keyIdx in l.keys.indices) l.keys[keyIdx] else null
    }

    // A letter meant and the spacebar hit is decided here, before any decode: the trace keeps
    // where the tap landed so a capture can show it.
    private fun traceSpaceTap(pid: Int) {
        if (!DecodeTrace.enabled) return
        val r = keyRects.getOrNull(downKeyByPointer[pid]) ?: return
        engine?.traceSpaceTap(downXByPointer[pid], downYByPointer[pid], r.left, r.top, r.right, r.bottom)
    }

    private fun dispatchTap(pid: Int, @Suppress("UNUSED_PARAMETER") upTime: Long) {
        // Long presses are consumed by the hold timer before the lift, so
        // everything arriving here is a plain tap.
        val key = keyAtDown(pid) ?: return
        listener?.onKeyTap(key)
    }

    /**
     * Lifts every stroke still down where it was last seen, through the lift a thumb makes: a bar pick made
     * mid-stroke ends the stroke there. Its route is spent, so the thumb's own lift does nothing. True when
     * one was lifted.
     */
    fun liftStrokesNow(t: Long): Boolean {
        val e = engine ?: return false
        var lifted = false
        for (pid in 0 until MAX_POINTERS) {
            if (routeByPointer[pid] != ROUTE_ENGINE || !e.isSwipeCommitted(pid)) continue
            handleUp(pid, lastXByPointer[pid], lastYByPointer[pid], t)
            lifted = true
        }
        return lifted
    }

    private fun cancelActivePointers() {
        liftMenu.clear()
        engine?.cancelAll()
        backspaceController.cancel()
        keyRepeat.cancel()
        repeatPointer = -1
        repeatKey = null
        cancelHold()
        dismissPopup()
        modeHoldPointer = -1
        modeHoldMoved = false
        modeChordFired = false
        holdHandler.removeCallbacks(modeLabelRunnable)
        holdHandler.removeCallbacks(spaceLabelRunnable)
        modeLabelsDue = false
        spaceLabelsDue = false
        refreshChordLabels()
        spacePointer = -1
        spaceHoldMoved = false
        spaceChordFired = false
        backspacePointer = -1
        shiftPointer = -1
        applySlideFlip()
        java.util.Arrays.fill(routeByPointer, ROUTE_NONE)
        java.util.Arrays.fill(chordTriggerByPointer, null)
        java.util.Arrays.fill(downKeyByPointer, -1)
        java.util.Arrays.fill(holdTurnedTap, false)
        pressedKeys.clear()
        trailRenderer.clear()
        for (pid in 0 until MAX_POINTERS) trailLeadIn.drop(pid)
        burstRenderer.clear()
        keyWake.clear()
        tapRings.clear()
        ripples.clear()
        wordGlow.clear()
        stopSurface()
        keySprings.clear()
        touchPills.clear()
        wordFlight.clear()
        invalidate()
    }

    /** Both slides step the other way while the shift slot is held, when that is the choice. */
    private fun applySlideFlip() {
        val flipped = shiftSlide == ShiftSlide.STEP && shiftPointer != -1
        spaceController.flipped = flipped
        backspaceController.flipped = flipped
    }

    /** The shift slot is held and the choice is to select. */
    private fun shiftSelects(): Boolean = shiftSlide == ShiftSlide.SELECT && shiftPointer != -1

    /**
     * A slide stepped while shift was held: the shift was a modifier, not a case key. Its case
     * menu is cancelled or closed and its lift does nothing.
     */
    private fun spendShift() {
        val pid = shiftPointer
        if (pid == -1 || routeByPointer[pid] == ROUTE_NONE) return
        if (pid == pendingHoldPid) cancelHold()
        if (pid == popupPointer) dismissPopup()
        routeByPointer[pid] = ROUTE_NONE
    }

    private fun keyIndexAt(x: Float, y: Float): Int {

        for (i in keyRects.indices) {
            if (keyRects[i].contains(x, y)) return i
        }
        return -1
    }

    private companion object {
        /** The strip's width in cells; it wraps into a second row past this (#8). */
        const val STRIP_MAX_CELLS = 9
        const val MAX_POINTERS = 64

        /** The pointer id a bar-edge tap is typed under; the last id, which no screen touch reaches in practice. */
        const val BAR_POINTER_ID = MAX_POINTERS - 1

        // Samples held before a touch is a swipe; one per dp moved, so far more than that slop needs.
        const val TRAIL_LEAD_IN_POINTS = 64

        /** The board rests this long after the last lift before a key rises. Set by eye. */
        const val SURFACE_REST_MS = 2_000L

        // A tap circle's line, and its glow three lines wide at 30%: faint enough to read as light.
        const val RING_WIDTH_DP = 2f

        /** The pill's edge: how far below it, and how dark at full alpha (of 255). Set by eye. */
        const val PILL_EDGE_DP = 1f
        const val PILL_EDGE_ALPHA = 64

        // The rhythm meter: a thin band inside the spacebar's top edge, 80% of its width at full.
        const val METER_HEIGHT_DP = 3f
        const val METER_GAP_DP = 3f
        const val METER_WIDTH_SHARE = 0.8f
        const val METER_ALPHA = 200
        const val RING_GLOW_WIDTHS = 3f
        const val RING_GLOW_ALPHA = 0.3f

        // The inner circle at half the ring's alpha, so the ring stays the edge.
        const val RING_FILL_ALPHA = 0.5f
        const val ROUTE_NONE = 0
        const val ROUTE_ENGINE = 1
        const val ROUTE_SPECIAL = 2
        const val ROUTE_SPACE = 3
        const val ROUTE_BACKSPACE = 4
        const val ROUTE_MODE_HOLD = 5
        const val ROUTE_ALT_POPUP = 6
        const val ROUTE_CHORD = 7
        const val ROUTE_REPEAT = 8
        const val GEAR_GLYPH = "⚙"

        /** How long a letter's menu rests still before it opens for editing: well past a slow pick. */
        const val EDIT_HOLD_MS = 1200L

        /**
         * The chord labels never appear sooner than this, whatever the lead-in: a tap on ?123 to
         * change page is shorter, and a lead-in set to 0 would flash them on every one.
         */
        const val CHORD_LABEL_MIN_DELAY_MS = 150L

        /**
         * The spacebar's labels wait longer: it is pressed after every word and its tap lasts
         * about a ?123 tap, so its own 50 ms lead-in would flash them during ordinary typing.
         * Reasoned, not measured.
         */
        const val SPACE_LABEL_MIN_DELAY_MS = 300L

        /** The shortest hold that sends from enter, whatever the long-press setting. */
        const val ENTER_SEND_HOLD_MIN_MS = 300L

    }
}

/**
 * Default `?123` lead-in, in ms. Mirrors `Prefs.DEFAULT_CHORD_ARM_MS`, the fresh-install value;
 * `ChordArmTest` keeps the two equal.
 */
internal const val CHORD_ARM_MS_DEFAULT = 150L

/** Default spacebar lead-in, in ms; mirrors `Prefs.DEFAULT_SPACE_CHORD_ARM_MS` (`ChordArmTest`). */
internal const val SPACE_CHORD_ARM_MS_DEFAULT = 50L

/**
 * A popup's left edge: [rawLeft] kept inside the view's margins. When the strip's cells are capped
 * to fit the width, `viewW - w - margin` equals `margin` in exact arithmetic and float rounding can
 * put it a hair below, an empty range that `coerceIn` throws on, so the bound never drops under
 * the margin.
 */
internal fun popupLeft(rawLeft: Float, w: Float, viewW: Float, margin: Float): Float =
    rawLeft.coerceIn(margin, (viewW - w - margin).coerceAtLeast(margin))

/**
 * A cell of a strip drawn on a key of width [keyW]: the key shared out, never under [minCell], a
 * thumb's width, and never so wide that [cells] of them leave the view.
 */
internal fun stripCellOver(keyW: Float, cells: Int, minCell: Float, viewW: Float, margin: Float): Float =
    maxOf(keyW / cells, minCell).coerceAtMost((viewW - 2f * margin) / cells)

/** The triggers whose labels show, in the order a chord key fires them: `?123` first. */
internal fun chordLabelTriggers(modeDue: Boolean, spaceDue: Boolean): List<ChordTrigger> =
    listOfNotNull(ChordTrigger.MODE.takeIf { modeDue }, ChordTrigger.SPACE.takeIf { spaceDue })

/** The triggers armed, in the order a chord key asks them: `?123` first. */
internal fun armedChordTriggers(modeArmed: Boolean, spaceArmed: Boolean): List<ChordTrigger> = when {
    modeArmed && spaceArmed -> listOf(ChordTrigger.MODE, ChordTrigger.SPACE)
    modeArmed -> listOf(ChordTrigger.MODE)
    spaceArmed -> listOf(ChordTrigger.SPACE)
    else -> emptyList()
}

/** What a chord candidate's lift does: fire, or type for the reason named. */
internal enum class ChordLift { FIRE, LIFTED, MOVED, SWIPED }

/**
 * A candidate fires only while its trigger is still held and unmoved and the key itself was a
 * tap. That settles rollover: a thumb that leaves the trigger before the other lifts was typing,
 * not chording.
 */
internal fun chordAtLift(triggerHeld: Boolean, triggerMoved: Boolean, travelSq: Float, slopSq: Float): ChordLift = when {
    !triggerHeld -> ChordLift.LIFTED
    triggerMoved -> ChordLift.MOVED
    travelSq > slopSq -> ChordLift.SWIPED
    else -> ChordLift.FIRE
}

/**
 * Whether a trigger is armed: held, unmoved, and down for at least [armMs]. A free function
 * because the view has no JVM test harness.
 *
 * Evaluated once at the chord key's down, so a key that lands early is never promoted later
 * however long it is held. [heldMs] is how long the trigger has been down; [modeMoved] latches
 * once it travels past the slop, so a slide cannot also fire a chord.
 */
internal fun chordArms(
    modeHeld: Boolean,
    modeMoved: Boolean,
    heldMs: Long,
    armMs: Long,
): Boolean = modeHeld && !modeMoved && heldMs >= armMs

/**
 * The travel past which a held trigger counts as moved: the tap slop until its chord labels
 * show, then the wiggle. Before the labels a quick slide or page tap reads as it always did;
 * after them a resting thumb's drift keeps the labels and the arm together.
 */
internal fun triggerSlopPx(labelsUp: Boolean, wiggleOn: Boolean, tapSlopPx: Float, wiggleSlopPx: Float): Float =
    if (labelsUp && wiggleOn) maxOf(tapSlopPx, wiggleSlopPx) else tapSlopPx

/**
 * Whether the spacebar's cursor slide may read this move. Not while its labels show inside the
 * wiggle: a drift past it drops the labels first, and the slide then starts from that point.
 */
internal fun spaceSlideAllowed(labelsUp: Boolean, wiggleOn: Boolean): Boolean = !(labelsUp && wiggleOn)
