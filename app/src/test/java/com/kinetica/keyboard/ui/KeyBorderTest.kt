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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line round each key: off, scaled by density, and kept off a narrow key's label. */
class KeyBorderTest {

    @Test
    fun theLineTakesItsOwnColourOverTheThemes() {
        assertEquals(0xFF26B7FF.toInt(), KeyBorder.color(0xFF26B7FF.toInt(), 0xFF808080.toInt()))
        assertEquals(0xFF808080.toInt(), KeyBorder.color(null, 0xFF808080.toInt()))
    }

    @Test
    fun oneColourIsTheSameOnEveryKey() {
        val from = 0xFF26B7FF.toInt()
        for (f in listOf(0f, 0.3f, 1f)) assertEquals(from, KeyBorder.colorAt(KeyBorder.Style.ONE, f, from, 0xFFFF4FA3.toInt()))
    }

    @Test
    fun theGradientRunsFromTheBorderColourToTheSecond() {
        val from = 0xFF000000.toInt()
        val to = 0xFFFFFFFF.toInt()
        assertEquals(from, KeyBorder.colorAt(KeyBorder.Style.GRADIENT, 0f, from, to))
        assertEquals(to, KeyBorder.colorAt(KeyBorder.Style.GRADIENT, 1f, from, to))
        assertEquals(0xFF808080.toInt(), KeyBorder.colorAt(KeyBorder.Style.GRADIENT, 0.5f, from, to))
        // Outside the board clamps to its ends; alpha blends with the rest.
        assertEquals(to, KeyBorder.colorAt(KeyBorder.Style.GRADIENT, 1.4f, from, to))
        assertEquals(0x80FFFFFF.toInt(), KeyBorder.colorAt(KeyBorder.Style.GRADIENT, 0.5f, 0x00FFFFFF, to))
    }

    @Test
    fun theRainbowTurnsTheHueOnceAndKeepsValueAndAlpha() {
        val from = Hsv.toColor(200f, 0.8f, 0.9f)
        val start = KeyBorder.colorAt(KeyBorder.Style.RAINBOW, 0f, from, 0)
        assertEquals(from, start)
        assertEquals("one turn ends where it began", start, KeyBorder.colorAt(KeyBorder.Style.RAINBOW, 1f, from, 0))
        val half = KeyBorder.colorAt(KeyBorder.Style.RAINBOW, 0.5f, from, 0)
        assertEquals(20f, Hsv.hueOf(half), 1.5f)
        assertEquals(0.8f, Hsv.saturationOf(half), 0.01f)
        assertEquals(0.9f, Hsv.valueOf(half), 0.01f)
        // A translucent border stays as translucent.
        val faint = (from and 0x00FFFFFF) or 0x66000000
        assertEquals(0x66, KeyBorder.colorAt(KeyBorder.Style.RAINBOW, 0.25f, faint, 0) ushr 24)
    }

    @Test
    fun theRainbowLiftsAGreyBorderToColour() {
        // A theme's border is its hint grey: the rainbow would otherwise be grey on every key.
        val grey = 0xFF8F92A8.toInt()
        val c = KeyBorder.colorAt(KeyBorder.Style.RAINBOW, 0.3f, grey, 0)
        assertEquals(KeyBorder.RAINBOW_MIN_SAT, Hsv.saturationOf(c), 0.01f)
        assertEquals(Hsv.valueOf(grey), Hsv.valueOf(c), 0.01f)
        // A colour above the floor keeps its own saturation.
        val vivid = Hsv.toColor(120f, 0.95f, 1f)
        assertEquals(0.95f, Hsv.saturationOf(KeyBorder.colorAt(KeyBorder.Style.RAINBOW, 0.3f, vivid, 0)), 0.01f)
    }

    @Test
    fun aKeysPlaceRunsAcrossTheWholeBoardSplitHalvesIncluded() {
        // Two halves 0-400 and 600-1000: the right half's first key is past the middle, not at 0.
        assertEquals(0f, KeyBorder.fractionOf(0f, 0f, 1000f), 0f)
        assertEquals(0.65f, KeyBorder.fractionOf(650f, 0f, 1000f), 1e-6f)
        assertEquals(1f, KeyBorder.fractionOf(1200f, 0f, 1000f), 0f)
        assertEquals(0f, KeyBorder.fractionOf(-5f, 0f, 1000f), 0f)
        assertEquals("no span yet", 0.5f, KeyBorder.fractionOf(3f, 10f, 10f), 0f)
        // A board inset from the view's edge: the first key's centre is near 0, not at its x.
        assertEquals(0.55f, KeyBorder.fractionOf(650f, 100f, 1100f), 1e-6f)
    }

    @Test
    fun noDriftIsTheStaticPlace() {
        for (style in KeyBorder.Style.entries) {
            for (f in listOf(0f, 0.25f, 0.5f, 0.99f)) assertEquals("$style at $f", f, KeyBorder.shifted(style, f, 0f), 1e-6f)
        }
        assertEquals(1f, KeyBorder.shifted(KeyBorder.Style.GRADIENT, 1f, 0f), 0f)
        // The rainbow's right edge is its left edge's hue: one turn.
        assertEquals(0f, KeyBorder.shifted(KeyBorder.Style.RAINBOW, 1f, 0f), 0f)
        // One colour never moves.
        assertEquals(0.3f, KeyBorder.shifted(KeyBorder.Style.ONE, 0.3f, 0.7f), 0f)
    }

    @Test
    fun theDriftCarriesTheColoursToTheRight() {
        // After a quarter board, the key at 0.5 shows what the key at 0.25 showed.
        assertEquals(0.25f, KeyBorder.shifted(KeyBorder.Style.RAINBOW, 0.5f, 0.25f), 1e-6f)
        assertEquals(0.25f, KeyBorder.shifted(KeyBorder.Style.GRADIENT, 0.5f, 0.25f), 1e-6f)
        // The rainbow wraps: the left edge takes the right edge's hue.
        assertEquals(0.75f, KeyBorder.shifted(KeyBorder.Style.RAINBOW, 0f, 0.25f), 1e-6f)
    }

    @Test
    fun theGradientRunsBackAndForthWithNoSeam() {
        // At the left edge it reflects: 0.25 behind the start reads 0.25, not 0.75.
        assertEquals(0.25f, KeyBorder.shifted(KeyBorder.Style.GRADIENT, 0f, 0.25f), 1e-6f)
        // Across the board, neighbours never jump: the largest step stays the step itself.
        for (phase in listOf(0.1f, 0.37f, 0.5f, 0.93f)) {
            var prev = KeyBorder.shifted(KeyBorder.Style.GRADIENT, 0f, phase)
            for (k in 1..100) {
                val now = KeyBorder.shifted(KeyBorder.Style.GRADIENT, k / 100f, phase)
                assertTrue("phase $phase at ${k / 100f}", kotlin.math.abs(now - prev) <= 0.0101f)
                assertTrue(now in 0f..1f)
                prev = now
            }
        }
    }

    @Test
    fun theDriftGoesOneBoardInEightSeconds() {
        assertEquals(8_000L, KeyBorder.DRIFT_PERIOD_MS)
        assertEquals(0f, KeyBorder.phaseAt(0L), 0f)
        assertEquals(0.5f, KeyBorder.phaseAt(4_000L), 1e-6f)
        assertEquals(0.25f, KeyBorder.phaseAt(8_000L * 7 + 2_000L), 1e-6f)
        // Slower under a longer animator scale.
        assertEquals(0.25f, KeyBorder.phaseAt(4_000L, 16_000L), 1e-6f)
        assertEquals(0f, KeyBorder.phaseAt(4_000L, 0L), 0f)
    }

    @Test
    fun theDriftWaitsOutItsThirtyFramesASecond() {
        assertEquals(33L, KeyBorder.DRIFT_FRAME_MS)
        assertEquals(30L, KeyBorder.driftDelayMs(3L))
        assertEquals(0L, KeyBorder.driftDelayMs(50L))
    }

    @Test
    fun anUnknownStyleIsOneColour() {
        assertEquals(KeyBorder.Style.ONE, KeyBorder.Style.of(null))
        assertEquals(KeyBorder.Style.ONE, KeyBorder.Style.of("plaid"))
        assertEquals(KeyBorder.Style.RAINBOW, KeyBorder.Style.of("rainbow"))
        assertEquals(KeyBorder.Style.GRADIENT, KeyBorder.Style.of("gradient"))
    }

    @Test
    fun offIsNoLine() {
        assertEquals(0f, KeyBorder.widthPx(0, 2.75f, 80f), 0f)
    }

    @Test
    fun theWidthScalesWithDensity() {
        // A 29 dp portrait key at 2.75 px/dp: 4 dp is under the cap.
        assertEquals(11f, KeyBorder.widthPx(4, 2.75f, 29f * 2.75f), 1e-4f)
        assertEquals(2.75f, KeyBorder.widthPx(1, 2.75f, 29f * 2.75f), 1e-4f)
    }

    @Test
    fun aNarrowKeyCapsTheLine() {
        // The 19 dp landscape key: 4 dp asked, under 3 dp drawn.
        val side = 19f * 2.75f
        val w = KeyBorder.widthPx(4, 2.75f, side)
        assertEquals(side * KeyBorder.MAX_SHARE, w, 1e-4f)
        assert(w < 3f * 2.75f)
    }

    @Test
    fun beforeLayoutTheWidthIsUncapped() {
        assertEquals(8f, KeyBorder.widthPx(4, 2f, 0f), 0f)
    }

    @Test
    fun theLineSitsInsideTheKey() {
        assertEquals(1.5f, KeyBorder.inset(3f), 0f)
    }
}
