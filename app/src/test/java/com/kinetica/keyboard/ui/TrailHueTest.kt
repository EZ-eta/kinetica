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

import com.kinetica.keyboard.engine.models.StreamId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The trail's hue per colour setting.
 *
 * With the step on for every choice, a red or a custom trail read as rainbow by the
 * third key.
 */
class TrailHueTest {

    /** The hues one stream is drawn in over a swipe through [keys] keys. */
    private fun swipe(base: Float, stream: StreamId, cycles: Boolean, keys: Int): List<Float> {
        var hue = TrailHue.start(base, stream, cycles)
        val out = mutableListOf(hue)
        repeat(keys) {
            hue = TrailHue.next(hue, cycles)
            out += hue
        }
        return out
    }

    @Test
    fun aChosenColourKeepsItsHueThroughASwipe() {
        // Green, nine keys: `keyboards` drawn edge to edge.
        assertEquals(List(10) { 120f }, swipe(120f, StreamId.LEFT, cycles = false, keys = 9))
    }

    @Test
    fun aChosenColourIsTheSameForBothThumbs() {
        assertEquals(275f, TrailHue.start(275f, StreamId.RIGHT, cycles = false), 0f)
        assertEquals(275f, TrailHue.start(275f, StreamId.LEFT, cycles = false), 0f)
    }

    @Test
    fun rainbowStepsPerKeyAndWraps() {
        assertEquals(
            listOf(0f, 30f, 60f, 90f, 120f, 150f, 180f, 210f, 240f, 270f, 300f, 330f, 0f),
            swipe(0f, StreamId.LEFT, cycles = true, keys = 12),
        )
    }

    @Test
    fun rainbowStartsTheRightThumbApart() {
        // Two trails at once stay told apart by colour as well as by side.
        assertEquals(60f, TrailHue.start(0f, StreamId.RIGHT, cycles = true), 0f)
        assertEquals(0f, TrailHue.start(0f, StreamId.LEFT, cycles = true), 0f)
    }

    /** The hues [downs] touch-downs on [stream] draw in, the first fresh. */
    private fun touches(base: Float, stream: StreamId, cycles: Boolean, downs: Int): List<Float> {
        var hue = 0f
        return List(downs) { k -> TrailHue.down(hue, k == 0, base, stream, cycles).also { hue = it } }
    }

    @Test
    fun rainbowTapsRunOnTheWheel() {
        // Ten taps on one thumb were all red. Each tap now steps one colour.
        assertEquals(List(10) { it * 30f }, touches(0f, StreamId.LEFT, cycles = true, downs = 10))
        assertEquals(List(10) { (60f + it * 30f) % 360f }, touches(0f, StreamId.RIGHT, cycles = true, downs = 10))
    }

    @Test
    fun aSwipeAfterATapPicksUpWhereTheThumbLeftOff() {
        var hue = TrailHue.down(0f, true, 0f, StreamId.LEFT, cycles = true)
        hue = TrailHue.down(hue, false, 0f, StreamId.LEFT, cycles = true)
        assertEquals(30f, hue, 0f)
        hue = TrailHue.next(hue, cycles = true)
        hue = TrailHue.next(hue, cycles = true)
        assertEquals(90f, hue, 0f)
        assertEquals(120f, TrailHue.down(hue, false, 0f, StreamId.LEFT, cycles = true), 0f)
    }

    @Test
    fun aChosenColourNeverMovesWithTouches() {
        assertEquals(List(6) { 200f }, touches(200f, StreamId.RIGHT, cycles = false, downs = 6))
    }

    @Test
    fun aFreshThumbStartsOverWhateverItHeld() {
        assertEquals(60f, TrailHue.down(270f, true, 0f, StreamId.RIGHT, cycles = true), 0f)
    }

    // Shared rainbow: px per key width 100, so 100 px drawn is one rainbow step.
    private val kw = 100f

    @Test
    fun theSharedHueRunsOnAcrossBothThumbs() {
        val h = SharedHue()
        h.move(0, 0f, 0f, fresh = true, pxPerKw = kw)
        h.move(0, 100f, 0f, fresh = false, pxPerKw = kw)
        assertEquals(30f, h.hue(0f), 1e-3f)
        // The right thumb comes down: no jump counted, then its own ground adds to the same hue.
        h.move(1, 900f, 300f, fresh = true, pxPerKw = kw)
        assertEquals(30f, h.hue(0f), 1e-3f)
        h.move(1, 900f, 400f, fresh = false, pxPerKw = kw)
        assertEquals(60f, h.hue(0f), 1e-3f)
        h.move(0, 150f, 0f, fresh = false, pxPerKw = kw)
        assertEquals(75f, h.hue(0f), 1e-3f)
    }

    @Test
    fun aNewStrokeAddsNothingForTheJumpToIt() {
        val h = SharedHue()
        h.move(0, 0f, 0f, fresh = true, pxPerKw = kw)
        h.move(0, 200f, 0f, fresh = false, pxPerKw = kw)
        h.move(0, 800f, 0f, fresh = true, pxPerKw = kw)
        assertEquals(60f, h.hue(0f), 1e-3f)
    }

    @Test
    fun aTapIsOneKeyStepAndStartsARunOfItsOwn() {
        val h = SharedHue()
        h.move(0, 0f, 0f, fresh = true, pxPerKw = kw)
        h.tap(0)
        assertEquals(TrailHue.STEP, h.hue(0f), 1e-3f)
        // The point after a tap counts no ground back to the tap.
        h.move(0, 500f, 0f, fresh = false, pxPerKw = kw)
        assertEquals(TrailHue.STEP, h.hue(0f), 1e-3f)
    }

    @Test
    fun theSharedHueWrapsAndResets() {
        val h = SharedHue()
        repeat(13) { h.tap(0) }
        assertEquals(30f, h.hue(0f), 1e-3f)
        assertEquals(330f, h.hue(300f), 1e-3f)
        h.reset()
        assertEquals(120f, h.hue(120f), 1e-3f)
    }
}
