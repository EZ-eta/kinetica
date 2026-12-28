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

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The navigation bar under the keyboard: a white picture over a light theme showed a grey bar,
 * the theme's background, under a white board.
 */
class BarShadeTest {

    private val grey = 0xFFE6E6EA.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    @Test
    fun withNoImageTheBarIsTheBackground() {
        assertEquals(grey, BarShade.of(grey, null, 255))
        assertEquals(black, BarShade.of(0x00000000, null, 255))
    }

    @Test
    fun aPlainImageAtFullOpacityGivesItsOwnColour() {
        assertEquals(white, BarShade.of(grey, white, 255))
        assertEquals(black, BarShade.of(grey, black, 255))
    }

    @Test
    fun aFadedImageMeetsTheBackgroundAsDrawn() {
        // White at 50% over #E6E6EA: halfway, as the container composites it.
        assertEquals(0xFFF3F3F5.toInt(), BarShade.of(grey, white, 128))
        assertEquals(grey, BarShade.of(grey, white, 0))
    }

    @Test
    fun theEdgeIsTheMeanOfItsSamples() {
        val px = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0x00FF0000, 0xFF0000FF.toInt())
        assertEquals(0xFF804080.toInt(), BarShade.mean(px))
        assertEquals(0xFF808080.toInt(), BarShade.mean(px, 2))
        assertEquals(black, BarShade.mean(IntArray(0)))
    }
}
