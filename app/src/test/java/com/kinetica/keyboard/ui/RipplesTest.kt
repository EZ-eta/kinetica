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

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ripple: the wave along each vertex's radius, the pinned edge, the fade, the pool, the cap, the mesh's size. */
class RipplesTest {

    private val px = 100f

    // A 2 x 2 mesh over 200 x 200 px: one free vertex, at (100, 100).
    private fun grid(): FloatArray {
        val g = FloatArray(Ripples.meshFloats(2, 2))
        Ripples.fillGrid(g, 2, 2, 200f, 200f)
        return g
    }

    private fun warped(r: Ripples, now: Long): FloatArray {
        val base = grid()
        val out = FloatArray(base.size)
        r.warpInto(base, out, 2, 2, now, px)
        return out
    }

    private val centre = 2 * (1 * 3 + 1)

    @Test
    fun noRippleLeavesTheMeshAsLaid() {
        assertArrayEquals(grid(), warped(Ripples(), 1_000), 0f)
    }

    @Test
    fun aVertexNearTheFrontMovesAlongItsRadius() {
        // A quarter into the life the front is 0.8 kw out; a quarter wave past it pushes outward.
        val r = Ripples()
        r.spawn(100f - 102.5f, 100f, 1_000)
        val out = warped(r, 1_000 + Ripples.LIFE_MS / 4)
        assertTrue("outward, about 5 px: ${out[centre]}", out[centre] > 104f && out[centre] < 106f)
        assertEquals("along the radius only", 100f, out[centre + 1], 1e-4f)
    }

    @Test
    fun aVertexFarPastTheFrontStaysPut() {
        val r = Ripples()
        r.spawn(100f - 330f, 100f, 1_000)
        val out = warped(r, 1_000 + Ripples.LIFE_MS / 4)
        assertEquals(100f, out[centre], 0.01f)
    }

    @Test
    fun theEdgeNeverMoves() {
        val r = Ripples()
        r.spawn(100f - 102.5f, 100f, 1_000)
        val base = grid()
        val out = warped(r, 1_000 + Ripples.LIFE_MS / 4)
        for (k in base.indices) if (k != centre && k != centre + 1) assertEquals("float $k", base[k], out[k], 0f)
    }

    @Test
    fun theWaveFadesToNothingByTheEndOfItsLife() {
        assertEquals(1f, Ripples.envelope(0f), 0f)
        assertEquals(0f, Ripples.envelope(1f), 0f)
        val r = Ripples()
        r.spawn(100f - 330f, 100f, 1_000)
        // At the end the front is 3.2 kw out, the vertex 3.3 kw: right on it, and still.
        val late = warped(r, 1_000 + Ripples.LIFE_MS - 1)
        assertEquals(100f, late[centre], 0.01f)
        assertTrue(r.anyAlive(1_000 + Ripples.LIFE_MS - 1))
        assertFalse(r.anyAlive(1_000 + Ripples.LIFE_MS))
        assertArrayEquals(grid(), warped(r, 1_000 + Ripples.LIFE_MS), 0f)
    }

    @Test
    fun theOldestRippleGivesWay() {
        val r = Ripples()
        r.spawn(100f - 102.5f, 100f, 1_000)
        // Four far ripples, none reaching the vertex: the first is overwritten by the last.
        for (k in 1..Ripples.CAPACITY) r.spawn(10_000f, 10_000f, 1_000L + k)
        assertEquals(100f, warped(r, 1_000 + Ripples.LIFE_MS / 4)[centre], 0.01f)
    }

    @Test
    fun aCrossedKeysWaveIsSmallerAndNearer() {
        // The lift's push at its front's peak against a crossing's at its own.
        var lift = 0f
        var cross = 0f
        for (k in 0..400) {
            val r = k / 100f
            lift = maxOf(lift, kotlin.math.abs(Ripples.offsetKw(r, 0.25f)))
            cross = maxOf(cross, kotlin.math.abs(Ripples.offsetKw(r, 0.25f, Ripples.CROSS_STRENGTH)))
        }
        assertEquals(Ripples.CROSS_STRENGTH, cross / lift, 0.02f)
        // At the end of its life a crossing's front is 1.9 kw out: a vertex 3.3 kw away never moves.
        val r = Ripples()
        r.spawn(100f - 330f, 100f, 1_000, Ripples.CROSS_STRENGTH)
        for (t in 0 until Ripples.LIFE_MS.toInt() step 20) assertEquals(100f, warped(r, 1_000L + t)[centre], 0.01f)
    }

    @Test
    fun wavesThatMeetNeverPushPastTheCap() {
        // Sixteen waves, all a quarter wave behind the vertex at once: summed, they would push 16 times one.
        val r = Ripples()
        repeat(Ripples.CAPACITY) { r.spawn(100f - 102.5f, 100f, 1_000) }
        val out = warped(r, 1_000 + Ripples.LIFE_MS / 4)
        val push = out[centre] - 100f
        assertEquals("held to the cap", Ripples.MAX_PUSH_KW * px, push, 1e-3f)
        assertEquals("still along the radius", 100f, out[centre + 1], 1e-4f)
        // One wave alone keeps its own push.
        val one = Ripples()
        one.spawn(100f - 102.5f, 100f, 1_000)
        assertTrue(warped(one, 1_000 + Ripples.LIFE_MS / 4)[centre] - 100f < Ripples.MAX_PUSH_KW * px)
    }

    // One wave from the left edge over a 40 kw strip sampled every 0.1 kw: its largest push and its farthest moved vertex.
    private fun pushAndReach(gain: Float): Pair<Float, Float> {
        val cols = 400
        val base = FloatArray(Ripples.meshFloats(cols, 2))
        Ripples.fillGrid(base, cols, 2, 4_000f, 200f)
        val out = FloatArray(base.size)
        val r = Ripples()
        r.gain = gain
        r.spawn(0f, 100f, 1_000)
        r.warpInto(base, out, cols, 2, 1_000 + Ripples.LIFE_MS / 2, px)
        var push = 0f
        var reach = 0f
        for (c in 1 until cols) {
            val k = 2 * (1 * (cols + 1) + c)
            val d = kotlin.math.abs(out[k] - base[k])
            push = maxOf(push, d)
            if (d > 0.01f) reach = maxOf(reach, base[k])
        }
        return push to reach
    }

    @Test
    fun theStrengthScalesEveryWavesPushAndReach() {
        // One slider for how strong and how wide the wave runs.
        val (push, reach) = pushAndReach(1f)
        for (gain in listOf(0.25f, 0.5f, 2f)) {
            val (p, far) = pushAndReach(gain)
            assertEquals("push at $gain", gain, p / push, 0.03f)
            assertTrue("reach at $gain: $far against $reach", if (gain > 1f) far > reach * 1.5f else far < reach)
        }
        assertEquals(push, pushAndReach(Ripples.gain(Ripples.DEFAULT_STRENGTH)).first, 0f)
    }

    @Test
    fun theMeetingCapFollowsTheStrength() {
        for (gain in listOf(0.5f, 2f)) {
            val r = Ripples()
            r.gain = gain
            // A quarter wave past the front, which a quarter into the life is 0.8 kw x gain out.
            repeat(Ripples.CAPACITY) { r.spawn(100f - (80f * gain + 22.5f), 100f, 1_000) }
            val push = warped(r, 1_000 + Ripples.LIFE_MS / 4)[centre] - 100f
            assertEquals("held to the cap at $gain", Ripples.maxPushKw(gain) * px, push, 1e-3f)
        }
        assertTrue("a letter stays on its key at the top", Ripples.maxPushKw(Ripples.gain(Ripples.MAX_STRENGTH)) <= 0.3f)
    }

    @Test
    fun theStrengthInPercentIsHeldToItsRange() {
        assertEquals(1f, Ripples.gain(100), 0f)
        assertEquals(0.25f, Ripples.gain(1), 0f)
        assertEquals(2f, Ripples.gain(900), 0f)
        assertEquals(Ripples.MIN_STRENGTH / 100f, Ripples.gain(Ripples.MIN_STRENGTH), 0f)
    }

    @Test
    fun theRingHoldsTwoThumbsOfCrossingsWithinALife() {
        // Two fast strokes, a key every 40 ms each, for a whole life: none overwritten before it ends.
        val perThumb = (Ripples.LIFE_MS / 40L).toInt()
        assertTrue("${Ripples.CAPACITY} slots for ${2 * perThumb}", Ripples.CAPACITY >= perThumb + perThumb / 2 + 1)
    }

    @Test
    fun animationsOffEndEveryRipple() {
        val r = Ripples()
        r.lifeMs = MotionGate.scaled(Ripples.LIFE_MS, 0f)
        r.spawn(0f, 0f, 1_000)
        assertFalse(r.anyAlive(1_000))
        r.lifeMs = Ripples.LIFE_MS
        r.spawn(0f, 0f, 1_000)
        r.clear()
        assertFalse(r.anyAlive(1_000))
    }

    @Test
    fun theMeshIsCoarseAndBounded() {
        assertEquals("a vertex every 0.4 kw", 25, Ripples.meshCols(1_000f, px))
        assertEquals(13, Ripples.meshRows(500f, px))
        assertEquals(Ripples.MIN_COLS, Ripples.meshCols(100f, px))
        assertEquals(Ripples.MAX_COLS, Ripples.meshCols(100_000f, px))
        assertEquals(Ripples.MAX_ROWS, Ripples.meshRows(100_000f, px))
        assertEquals(Ripples.NO_MESH, Ripples.meshRows(0f, px))
        assertEquals(Ripples.NO_MESH, Ripples.meshCols(1_000f, 0f))
    }
}
