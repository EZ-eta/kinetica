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

import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.PrefsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trail gradient: each mode's share, the mix, the speed ramp, and the rows that set it. */
class TrailGradientTest {

    @Test
    fun offKeepsTheTrailsOwnColour() {
        assertEquals(0f, TrailGradient.OFF.share(0, 10, 99f, right = true), 0f)
    }

    @Test
    fun alongItsLengthTheHeadKeepsItsColourAndTheTailTakesTheSecond() {
        val g = TrailGradient.LENGTH
        assertEquals("oldest", 1f, g.share(0, 5, 0f, false), 0f)
        assertEquals(0.5f, g.share(2, 5, 0f, false), 1e-6f)
        assertEquals("head", 0f, g.share(4, 5, 0f, false), 0f)
        assertEquals("a lone point", 0f, g.share(0, 1, 0f, false), 0f)
    }

    @Test
    fun bySpeedASlowStrokeKeepsItsColourAndAFastOneTakesTheSecond() {
        val g = TrailGradient.SPEED
        assertEquals(0f, g.share(0, 2, TrailGradient.SLOW_KW_S, false), 0f)
        assertEquals(1f, g.share(0, 2, TrailGradient.FAST_KW_S, false), 0f)
        assertEquals(0.5f, g.share(0, 2, (TrailGradient.SLOW_KW_S + TrailGradient.FAST_KW_S) / 2f, false), 1e-6f)
        assertEquals(1f, g.share(0, 2, 1_000f, false), 0f)
    }

    @Test
    fun perThumbTheRightThumbDrawsInTheSecondColour() {
        assertEquals(0f, TrailGradient.THUMBS.share(3, 9, 50f, right = false), 0f)
        assertEquals(1f, TrailGradient.THUMBS.share(3, 9, 0f, right = true), 0f)
    }

    @Test
    fun theMixEndsExactlyOnEachColour() {
        val a = 0xFF102030.toInt()
        val b = 0x80F0E0D0.toInt()
        assertEquals(a, TrailGradient.mix(a, b, 0f))
        assertEquals(b, TrailGradient.mix(a, b, 1f))
        assertEquals(0xC0808080.toInt(), TrailGradient.mix(a, b, 0.5f))
        assertEquals(b, TrailGradient.mix(a, b, 7f))
    }

    @Test
    fun theDrawnSpeedFollowsSamplesWithoutJumping() {
        val s = TrailGradient.smooth(0f, 10f)
        assertEquals(10f * TrailGradient.SMOOTHING, s, 1e-6f)
        var v = 0f
        repeat(40) { v = TrailGradient.smooth(v, 10f) }
        assertEquals(10f, v, 1e-3f)
    }

    @Test
    fun anUpgradeDrawsOneColourAndEachModeIsRead() {
        val c = KeyboardConfig.from(MapPrefs(emptyMap()))
        assertEquals(TrailGradient.OFF, c.trailGradient)
        assertEquals(0xFFFF4FA3.toInt(), c.trailGradientColor)
        for (g in TrailGradient.values()) {
            assertEquals(g, KeyboardConfig.from(MapPrefs(mapOf(Prefs.TRAIL_GRADIENT to g.pref))).trailGradient)
        }
        assertEquals(TrailGradient.OFF, TrailGradient.fromPref("junk"))
        assertEquals(0xFF00FF00.toInt(), KeyboardConfig.from(MapPrefs(mapOf(Prefs.TRAIL_GRADIENT_HEX to "#00FF00"))).trailGradientColor)
    }

    @Test
    fun theRowsDefaultsAndValuesMatchTheCode() {
        val xml = PrefsXml.read()
        assertTrue(PrefsXml.openTag(xml, Prefs.TRAIL_GRADIENT).contains("android:defaultValue=\"${Prefs.DEFAULT_TRAIL_GRADIENT}\""))
        assertEquals(Prefs.DEFAULT_TRAIL_GRADIENT, TrailGradient.OFF.pref)
        assertEquals(Prefs.DEFAULT_TRAIL_GRADIENT_HEX, Prefs.colorHexDefault(Prefs.nightTwin(Prefs.TRAIL_GRADIENT_HEX)))
        assertTrue(Prefs.TRAIL_GRADIENT in Prefs.NIGHT_TWINS && Prefs.TRAIL_GRADIENT_HEX in Prefs.NIGHT_TWINS)
    }
}
