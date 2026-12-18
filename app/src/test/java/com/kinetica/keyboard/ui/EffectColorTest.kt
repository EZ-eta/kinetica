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

class EffectColorTest {

    private val red = 0xFFFF0000.toInt()
    private val pink = 0xFFFF4FA3.toInt()

    private fun of(gradient: TrailGradient, speed: Float, right: Boolean) =
        EffectColor.of(0f, 1f, 1f, gradient, pink, speed, right)

    @Test
    fun offAndLengthGiveTheTrailsOwnColour() {
        // Length mode: the head is the trail's colour, and an effect sits at the head.
        assertEquals(red, of(TrailGradient.OFF, 20f, right = true))
        assertEquals(red, of(TrailGradient.LENGTH, 20f, right = true))
    }

    @Test
    fun thumbsModeGivesTheRightThumbTheSecondColour() {
        assertEquals(red, of(TrailGradient.THUMBS, 0f, right = false))
        assertEquals(pink, of(TrailGradient.THUMBS, 0f, right = true))
    }

    @Test
    fun speedModeFollowsTheThumbsSpeed() {
        assertEquals(red, of(TrailGradient.SPEED, TrailGradient.SLOW_KW_S, right = false))
        assertEquals(pink, of(TrailGradient.SPEED, TrailGradient.FAST_KW_S, right = false))
        val mid = of(TrailGradient.SPEED, (TrailGradient.SLOW_KW_S + TrailGradient.FAST_KW_S) / 2f, right = false)
        assertEquals(0xFF, mid ushr 24)
        assertEquals(0xFF, (mid shr 16) and 0xFF)
        assertEquals(0x28, (mid shr 8) and 0xFF)
    }

    @Test
    fun aRainbowHueTurnsTheColour() {
        // Under rainbow every tap ring was red or yellow; a stepped hue is a new colour.
        assertEquals(0xFFFF8000.toInt(), EffectColor.of(30f, 1f, 1f, TrailGradient.OFF, pink, 0f, false))
    }
}
