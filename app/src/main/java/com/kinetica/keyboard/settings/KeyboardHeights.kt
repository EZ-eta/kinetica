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

package com.kinetica.keyboard.settings

import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.layout.LayoutMutations

/**
 * Keyboard height bounds in pixels: the percentage the user chose, the absolute
 * dp floor, and the screen-percentage ceiling.
 *
 * Pure and separate from the service so it can be tested: an inverted `coerceIn` range here, the
 * dp floor above the percentage ceiling on a short screen, crashes the keyboard process the moment
 * it opens. [minPx] is the guard.
 */
object KeyboardHeights {

    /**
     * Absolute floor for the keyboard's own height, chrome excluded.
     *
     * 96dp = four key rows (every row is `h: 0.25`) at 24dp, and 24dp is 2 x
     * [KineticaConstants.TAP_MAX_DISP_DP]: a tap may drift 12dp, so at a 24dp row a tap from a
     * key's centre reaches its row edge and no further. Below that a legal tap can leave its row,
     * and tap classification and row discrimination lose their margin.
     *
     * 180dp was too tall on an unfolded foldable. Cost: `kw` comes from key width alone, so row
     * pitch in kw falls with this value, to ~0.3 kw on a wide screen at this floor against the
     * 1.5 the geometric constants were tuned on. No single-thumb decode flips,
     * but the margin to the nearest wrong word shrinks about 3x.
     */
    const val MIN_KEYBOARD_DP = 96f

    /**
     * Widest the resize handle may be. 20dp is the original size; the strip is pure chrome and
     * its pill is a quarter of its height, so a narrower strip still shows a grip.
     */
    const val MAX_HANDLE_DP = 20

    /**
     * The handle's height in dp.
     *
     * [storedDp] is null until the height setting is first written, as on an upgrade from the
     * old on/off switch. Those users keep what they had: full height when the switch was on,
     * zero (no strip) when it was off. Zero as the off state, not a separate flag, keeps the
     * strip a child of the container, so it resizes live without rebuilding the input view.
     */
    fun handleDp(storedDp: Int?, legacyHandleOn: Boolean): Int =
        (storedDp ?: if (legacyHandleOn) MAX_HANDLE_DP else 0).coerceIn(0, MAX_HANDLE_DP)

    fun maxPx(screenHeightPx: Int): Int = screenHeightPx * Prefs.MAX_HEIGHT_PCT / 100

    /**
     * The larger of the two floors, held under [maxPx]: on short screens (landscape phones,
     * split-screen) half the screen is less than the dp floor, and the ceiling has to win or the
     * range inverts.
     */
    fun minPx(screenHeightPx: Int, density: Float): Int = minOf(
        maxOf(
            (MIN_KEYBOARD_DP * density).toInt(),
            screenHeightPx * Prefs.MIN_HEIGHT_PCT / 100,
        ),
        maxPx(screenHeightPx),
    )

    /** The user's percentage, held inside the bounds. */
    fun targetPx(screenHeightPx: Int, density: Float, pct: Int): Int =
        ((screenHeightPx * pct) / 100)
            .coerceIn(minPx(screenHeightPx, density), maxPx(screenHeightPx))

    /** Inverse of [targetPx] for persisting a dragged height. */
    fun pctFor(px: Int, screenHeightPx: Int): Int {
        if (screenHeightPx <= 0) return Prefs.DEFAULT_HEIGHT_PCT
        return (px * 100f / screenHeightPx).toInt()
            .coerceIn(Prefs.MIN_HEIGHT_PCT, Prefs.MAX_HEIGHT_PCT)
    }

    /** How much taller the bar is while recent words share it: a column of three at half size. */
    const val RECENT_BAR_TALL = 1.5f

    /** The board for a letter area of [letterPx]: a row taller with the numbers row. */
    fun boardPx(letterPx: Int, numberRow: Boolean): Int =
        if (numberRow) (letterPx * LayoutMutations.NUMBER_ROW_GROWTH).toInt() else letterPx

    /** The letter area a dragged board of [boardPx] stands for; the setting stores this. */
    fun letterPx(boardPx: Int, numberRow: Boolean): Int =
        if (numberRow) (boardPx / LayoutMutations.NUMBER_ROW_GROWTH).toInt() else boardPx

    /** The emoji search panel's row of emoji, under a query row as tall as a one-row bar. */
    const val EMOJI_SEARCH_ROW_DP = 52f

    /** The emoji search panel in dp: the query on a bar's row, the emoji on their own. */
    fun emojiSearchDp(settingDp: Int): Float = settingDp + EMOJI_SEARCH_ROW_DP

    /** The suggestion bar's height in dp: one row, or taller with recent words on. */
    fun barDp(settingDp: Int, recentWords: Boolean): Float =
        settingDp * if (recentWords) RECENT_BAR_TALL else 1f

    /** Space above, below and between autofill pills, so two pills never read as one. */
    const val AUTOFILL_PILL_GAP_DP = 4f

    /** A pill's floor: an icon and one line of text; the bar's slider stops at 24 too. */
    const val AUTOFILL_PILL_MIN_DP = 24f

    /** A pill's ceiling: a 48 dp touch target. A 72 dp bar would otherwise draw 64 dp pills. */
    const val AUTOFILL_PILL_MAX_DP = 48f

    /** The narrowest pill: a manager's icon alone, still a 48 dp target. */
    const val AUTOFILL_PILL_MIN_WIDTH_DP = 48f

    /**
     * The pills' height in dp, from the bar's one-row setting: the tall recent-words bar keeps
     * one-row pills. The floor never passes the bar, and it stays under the ceiling, so the range
     * cannot invert.
     */
    fun autofillPillDp(settingDp: Int): Float =
        (settingDp - 2 * AUTOFILL_PILL_GAP_DP)
            .coerceIn(minOf(AUTOFILL_PILL_MIN_DP, settingDp.toFloat()), AUTOFILL_PILL_MAX_DP)

    /** The size range a password manager draws its pills in, in px. */
    data class PillSize(val minWidth: Int, val maxWidth: Int, val height: Int)

    /**
     * One height for every pill; any width from an icon alone to the screen less its gaps. A
     * screen narrower than one pill keeps the minimum: max below min is refused by the renderer.
     */
    fun autofillPillPx(settingDp: Int, screenWidthPx: Int, density: Float): PillSize {
        val gap = (AUTOFILL_PILL_GAP_DP * density).toInt()
        val minWidth = (AUTOFILL_PILL_MIN_WIDTH_DP * density).toInt()
        return PillSize(
            minWidth = minWidth,
            maxWidth = maxOf(screenWidthPx - 2 * gap, minWidth),
            height = (autofillPillDp(settingDp) * density).toInt().coerceAtLeast(1),
        )
    }
}
