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

/**
 * Suggestion-bar ornament sizes as a function of the bar's own height.
 *
 * The text scales with the bar (`textSize = h * TEXT_FRACTION`), and so do the correction
 * chip, the personal-weight badge and the page dots, authored in dp against a 44dp bar. The
 * reason is proportion, not collision: the dots reach the word only below a 16.7dp bar, but at
 * 24dp a fixed badge spans 11.6px against 25px of text where at 44dp it spans 11.6 against 46.
 * [scale] is 1.0 at [REFERENCE_DP], so the 44dp rendering is unchanged to the pixel.
 *
 * Touch thresholds stay out: the weight slide travels up out of the bar and the page swipe is
 * horizontal, so shrinking them with the bar would only make the gestures harder.
 *
 * Pure, so both claims are testable (BarMetricsTest); the view supplies its measured height.
 */
object BarMetrics {

    /** The height every ornament dp value was chosen against. */
    const val REFERENCE_DP = 44f

    /**
     * Floor for the height setting. At 24dp the text is 9.6dp and the badge ring plus its dots
     * span 3.5dp, which still reads; below it the bar is thinner than its word.
     */
    const val MIN_DP = 24f

    /**
     * Floor for the landscape bar. A landscape key row is about 26dp, so a 24dp bar is nearly
     * another row. At 16dp the default text is 9.6dp; every ornament scales with the bar, so the
     * dots still clear the word.
     */
    const val MIN_LANDSCAPE_DP = 16f

    /** The height setting's floor in [landscape] or portrait. */
    fun minDp(landscape: Boolean): Float = if (landscape) MIN_LANDSCAPE_DP else MIN_DP

    /** Ceiling, roughly two default bars; past that it is wasted screen. */
    const val MAX_DP = 72f

    /**
     * A large screen's ceiling: 72 dp is 17.5% of a 411 dp phone's short side, 96 dp is 16% of a
     * 600 dp one. A tablet user asked for larger recent words, and their text follows the bar.
     */
    const val MAX_LARGE_DP = 96f

    /** The height setting's ceiling on a large screen ([inner]) or a phone's. */
    fun maxDp(inner: Boolean): Float = if (inner) MAX_LARGE_DP else MAX_DP

    /** Word text height as a fraction of the bar. */
    const val TEXT_FRACTION = 0.40f

    fun textSize(heightPx: Float, scale: Float = 1f): Float = heightPx * TEXT_FRACTION * scale

    /**
     * The text size setting, as a percentage of [TEXT_FRACTION]. 150 by default, 60% of the bar,
     * which reads at arm's length. 180 is the ceiling: a middle word's descenders reach the page
     * dots near 177, and the dots' own clearance runs out at 193. 60 is the floor, for those who
     * want small text.
     */
    const val TEXT_PCT_MIN = 60
    const val TEXT_PCT_MAX = 180
    const val TEXT_PCT_DEFAULT = 150

    /** The setting's percentage as a multiplier, clamped to the settable range. */
    fun textScale(pct: Int): Float = pct.coerceIn(TEXT_PCT_MIN, TEXT_PCT_MAX) / 100f

    /**
     * The recent-word columns' own text size setting, as a percentage like [TEXT_PCT_DEFAULT].
     * 150 by default, the size they had under the default bar text. 180 is the ceiling: three
     * rows to a column, and near 181 the bottom row's descenders reach the bar's edge.
     */
    const val RECENT_PCT_MIN = 60
    const val RECENT_PCT_MAX = 180
    const val RECENT_PCT_DEFAULT = 150

    fun recentTextScale(pct: Int): Float = pct.coerceIn(RECENT_PCT_MIN, RECENT_PCT_MAX) / 100f

    /** A third of the bar is small for text; a recent row draws this much larger. */
    const val RECENT_TEXT_SCALE = 1.25f

    /** Bar width each recent-word column takes at most: two leave three fifths to the live words. */
    const val RECENT_COLUMN_FRACTION = 0.2f

    /**
     * A recent column's width at most, in text sizes: a 12-letter word with its badge and the
     * chip's padding. On a phone held upright a fifth of the bar is narrower; on a tablet a fifth
     * was mostly empty space.
     */
    const val RECENT_COLUMN_EMS = 8f

    /**
     * A recent column's width at least: one letter and its badge, still a target. At 40 `we` was
     * held to nearly the width of `morning`.
     */
    const val RECENT_COLUMN_MIN_DP = 28f

    /**
     * A recent column's width at least, compact off: past the 48 dp of a touch target. Two of them
     * at 45 dp were tight under a thumb.
     */
    const val RECENT_COLUMN_ROOMY_MIN_DP = 56f

    /** What a column adds to its word's own width, compact off: 6 dp a side. */
    const val RECENT_COLUMN_ROOMY_PAD_DP = 12f

    /** The most one recent column takes on a [barW] bar whose recent rows draw [textPx] text. */
    fun recentColumnPx(barW: Float, textPx: Float): Float =
        minOf(barW * RECENT_COLUMN_FRACTION, textPx * RECENT_COLUMN_EMS)

    /** One recent column's width: its own widest word's [wordPx], between [minPx] and the most. */
    fun recentColumnPx(barW: Float, textPx: Float, wordPx: Float, minPx: Float): Float {
        val most = recentColumnPx(barW, textPx)
        return wordPx.coerceIn(minOf(minPx, most), most)
    }

    /** The column under [x], px from the first one's left edge; past the last, the last. */
    fun recentColumnAt(x: Float, widths: FloatArray): Int {
        var right = 0f
        for (i in widths.indices) {
            right += widths[i]
            if (x < right) return i
        }
        return (widths.size - 1).coerceAtLeast(0)
    }

    /**
     * The gap a page of compact words is filled at, as a fraction of the text size; the page's free
     * room is then shared. At 0.75 a page held a word fewer than fitted.
     */
    const val COMPACT_GAP_FRACTION = 0.5f

    /**
     * Multiplier turning a dp ornament size into its size on a bar of [heightPx]; 1.0 when the
     * bar is [REFERENCE_DP] tall.
     */
    fun scale(heightPx: Float, density: Float): Float {
        val reference = REFERENCE_DP * density
        if (reference <= 0f) return 1f
        return heightPx / reference
    }

    /** An ornament authored as [dp] at [REFERENCE_DP], in pixels for this bar. */
    fun ornament(dp: Float, heightPx: Float, density: Float): Float =
        dp * density * scale(heightPx, density)

    /**
     * Retype button width, in dp. A thumb target, so not scaled with the bar; it lives here
     * as the one bar dimension a user can set, beside the other bounds and their test.
     *
     * - [RETYPE_DEFAULT_DP]: small, as the button was first asked for; the slider serves users
     *   who need a target they can hit with a case on.
     * - [RETYPE_MIN_DP]: below about 24dp the glyph is no reliable target at any bar height.
     * - [RETYPE_MAX_DP]: the view's quarter-width cap; wider would crowd the page-flip zone.
     */
    const val RETYPE_DEFAULT_DP = 34
    const val RETYPE_MIN_DP = 24
    const val RETYPE_MAX_DP = 72

    /** [dp] clamped to the settable range. */
    fun retypeDp(dp: Int): Int = dp.coerceIn(RETYPE_MIN_DP, RETYPE_MAX_DP)

    /** One emoji cell after the words: an emoji is about a letter wide, with a thumb's margin. */
    const val EMOJI_CELL_DP = 40f

    /** Width [cells] emoji take after the words, at most a quarter of a [barPx] bar, as the retype button. */
    fun emojiStripPx(cells: Int, cellPx: Float, barPx: Float): Float =
        if (cells <= 0) 0f else (cells * cellPx).coerceAtMost(barPx / 4f)

    /** The cell of [cells] under [x] in a strip from [left], [stripPx] wide; -1 outside it. */
    fun emojiCellAt(x: Float, left: Float, stripPx: Float, cells: Int): Int {
        if (cells <= 0 || stripPx <= 0f || x < left || x >= left + stripPx) return -1
        return ((x - left) / (stripPx / cells)).toInt().coerceIn(0, cells - 1)
    }
}
