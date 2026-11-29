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

package com.kinetica.keyboard.layout

/**
 * Whether the keyboard takes its landscape sizes. An unfolded book foldable reports portrait held
 * upright, yet its near-square inner screen is as wide as a turned phone is.
 */
object ScreenShape {

    /**
     * Height over width, in percent, at or below which a wide screen counts as square. Integer
     * percent so the boundary is exact.
     *
     * 130: unfolded foldables run 1.1 to 1.2 once the system bars are taken off (2184 x 1968 and
     * 2176 x 1812 panels), a 16:10 tablet upright 1.54. A 4:3 tablet upright, 1.25, counts too.
     */
    const val SQUARE_SCREEN_MAX_PCT = 130

    /**
     * Landscape when the phone says so, or when [squareToo] is on and the screen is at least
     * [LandscapeArrangement.WIDE_SCREEN_DP] on its short side and square by
     * [SQUARE_SCREEN_MAX_PCT]. A size Android has not filled in (0) leaves the phone's word.
     */
    fun landscape(
        orientationLandscape: Boolean,
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        squareToo: Boolean,
    ): Boolean {
        if (orientationLandscape) return true
        if (!squareToo || widthDp <= 0 || heightDp <= 0) return false
        return smallestWidthDp >= LandscapeArrangement.WIDE_SCREEN_DP &&
            heightDp * 100 <= widthDp * SQUARE_SCREEN_MAX_PCT
    }
}
