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

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wind: no gust from a slow stroke, a longer and further one from a fast stroke, the replay, the thinning. */
class WindTest {

    private val out = FloatArray(2)

    /** The offset along the drift's heading (right, lifted), so the waver across it does not count. */
    private fun drift(k: Int, n: Int, p: Float, s: Float): Float {
        Wind.offsetInto(out, k, n, p, s, 1f, 0f, 100f)
        val len = sqrt(1f + Wind.LIFT * Wind.LIFT)
        return (out[0] * 1f + out[1] * -Wind.LIFT) / len
    }

    @Test
    fun aSlowStrokeLeavesNoGustAndAFastOneTheStrongest() {
        assertEquals(0f, Wind.strength(Wind.FLOOR_KW_S), 0f)
        assertEquals(0f, Wind.strength(1f), 0f)
        assertEquals(1f, Wind.strength(Wind.CEILING_KW_S), 0f)
        assertEquals(0.5f, Wind.strength((Wind.FLOOR_KW_S + Wind.CEILING_KW_S) / 2f), 1e-6f)
        assertEquals("a key width a second over a second", 1f, Wind.meanKwS(100f, 1_000, 100f), 1e-6f)
        assertEquals(0f, Wind.meanKwS(100f, 0, 100f), 0f)
    }

    @Test
    fun aStrongerGustLivesLongerAndDriftsFurther() {
        assertTrue(Wind.lifeMs(1f) > Wind.lifeMs(0.2f))
        assertEquals(Wind.BASE_LIFE_MS + Wind.EXTRA_LIFE_MS, Wind.lifeMs(1f))
        assertTrue(drift(0, 10, 1f, 1f) > drift(0, 10, 1f, 0.2f))
    }

    @Test
    fun theDriftGrowsWithAgeAndStartsAtTheStroke() {
        assertEquals(0f, drift(5, 10, 0f, 1f), 1e-4f)
        assertTrue(drift(5, 10, 0.5f, 1f) > drift(5, 10, 0.2f, 1f))
        assertTrue(drift(5, 10, 1f, 1f) > drift(5, 10, 0.5f, 1f))
        assertTrue("the start drifts further, the copy loosens", drift(0, 10, 0.6f, 0.5f) > drift(9, 10, 0.6f, 0.5f))
    }

    @Test
    fun theDriftLeansUpward() {
        Wind.offsetInto(out, 0, 1, 1f, 1f, 1f, 0f, 100f)
        assertTrue("up the screen", out[1] < 0f)
        assertTrue("along the heading", out[0] > 0f)
        Wind.offsetInto(out, 0, 1, 1f, 1f, 0f, 0f, 100f)
        assertTrue("no heading: straight up", out[1] < 0f)
    }

    @Test
    fun theCopyIsDrawnAgainFromItsStartThenThinsAway() {
        assertEquals(1, Wind.shown(40, 0f))
        assertEquals(20, Wind.shown(40, Wind.REPLAY_SHARE / 2f))
        assertEquals(40, Wind.shown(40, Wind.REPLAY_SHARE))
        assertEquals(40, Wind.shown(40, 0.9f))
        assertEquals(1f, Wind.width(0f), 0f)
        assertEquals(0f, Wind.width(1f), 0f)
        assertTrue("fainter before thinner", Wind.alpha(0.5f) < Wind.width(0.5f))
    }

    @Test
    fun aGustLivesItsScaledLifeAndTheNewestTakesTheOldestSlot() {
        val g = WindGusts()
        assertFalse(g.anyAlive(0))
        val a = g.start(1f, 1_000)
        g.put(a, 0f, 0f)
        g.put(a, 10f, 0f)
        g.finish(a)
        assertEquals(1f, g.dirX(a), 0f)
        assertTrue(g.anyAlive(1_000 + Wind.lifeMs(1f) - 1))
        assertFalse(g.anyAlive(1_000 + Wind.lifeMs(1f)))
        val b = g.start(1f, 2_000)
        val c = g.start(1f, 2_000)
        assertEquals("both slots used", setOf(0, 1), setOf(b, c))
        g.timeScale = 0.5f
        val d = g.start(1f, 3_000)
        g.put(d, 0f, 0f)
        g.put(d, 0f, 5f)
        g.finish(d)
        assertEquals(-1f, g.progress(d, 3_000 + Wind.lifeMs(1f) / 2), 0f)
    }

    @Test
    fun aGustOfOnePointIsDroppedAndAFullOneStopsAtItsSize() {
        val g = WindGusts()
        val a = g.start(1f, 1_000)
        g.put(a, 0f, 0f)
        g.finish(a)
        assertEquals(-1f, g.progress(a, 1_001), 0f)
        val b = g.start(1f, 1_000)
        repeat(Wind.MAX_POINTS + 5) { g.put(b, it.toFloat(), 0f) }
        assertEquals(Wind.MAX_POINTS, g.count(b))
    }

    @Test
    fun theStrideKeepsALongRunAndItsLastPointWithinTheGust() {
        for (n in listOf(2, Wind.MAX_POINTS, Wind.MAX_POINTS + 1, 100, 97, 500)) {
            val s = WindGusts.stride(n)
            val taken = (0 until n - 1 step s).count() + 1
            assertTrue("n=$n stride=$s taken=$taken", taken <= Wind.MAX_POINTS)
        }
        assertEquals(1, WindGusts.stride(Wind.MAX_POINTS))
    }

    @Test
    fun theStrengthSliderScalesTheWholeGust() {
        // The gate read the vc153 gust as barely there: it ships at twice that, and gain 1 keeps it.
        assertEquals(1f, Wind.gain(Wind.STRENGTH_AT_GAIN_ONE), 1e-6f)
        assertEquals(2f, Wind.gain(Wind.DEFAULT_STRENGTH), 1e-6f)
        assertEquals(Wind.gain(Wind.MAX_STRENGTH), Wind.gain(500), 0f)
        assertEquals(Wind.gain(Wind.MIN_STRENGTH), Wind.gain(0), 0f)
        assertEquals("gain 1 is the old floor", Wind.strength(9f), Wind.strength(9f, 1f), 0f)
        assertEquals("under the old floor, nothing", 0f, Wind.strength(3f, 1f), 0f)
        assertTrue("at gain 2 a slower stroke blows", Wind.strength(3f, 2f) > 0f)
        assertEquals("the ceiling stays", 1f, Wind.strength(Wind.CEILING_KW_S, 3f), 0f)
        assertTrue(Wind.lifeMs(0.5f, 2f) > Wind.lifeMs(0.5f, 1f))
        assertEquals(Wind.lifeMs(0.5f), Wind.lifeMs(0.5f, 1f))
        assertEquals(0.25f, Wind.alpha(0.5f, 1f), 1e-6f)
        assertEquals(0.5f, Wind.alpha(0.5f, 2f), 1e-6f)
        Wind.offsetInto(out, 0, 1, 1f, 1f, 1f, 0f, 100f, 1f)
        val one = out[0]
        Wind.offsetInto(out, 0, 1, 1f, 1f, 1f, 0f, 100f, 2f)
        assertEquals(2f * one, out[0], 1e-3f)
        val g = WindGusts()
        val slot = g.start(1f, 1_000, 2f)
        assertEquals(2f, g.gain(slot), 0f)
        assertTrue(g.anyAlive(1_000 + Wind.lifeMs(1f, 1f)))
    }

    @Test
    fun aGustKeepsEachPointsColour() {
        // A rainbow stroke blew away in its last point's colour only.
        val g = WindGusts()
        val a = g.start(1f, 1_000)
        g.put(a, 0f, 0f, 0xFFFF0000.toInt())
        g.put(a, 10f, 0f, 0xFF00FF00.toInt())
        g.finish(a)
        assertEquals(0xFFFF0000.toInt(), g.color(a, 0))
        assertEquals(0xFF00FF00.toInt(), g.color(a, 1))
    }

    @Test
    fun aGustTapersTowardTheStrokesStart() {
        assertEquals(Wind.TAIL_WIDTH_SHARE, Wind.along(0, 10), 1e-6f)
        assertEquals(1f, Wind.along(9, 10), 1e-6f)
        assertTrue(Wind.along(4, 10) in Wind.TAIL_WIDTH_SHARE..1f)
        assertEquals(1f, Wind.along(0, 1), 0f)
    }
}
