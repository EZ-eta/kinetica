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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Surface: the rise never under rest, two patches with their floor and cap, the walk and the swap, the speed. */
class SurfaceRisesTest {

    private val px = 100f
    private val w = 1_000f
    private val h = 400f
    private val life = SurfaceRises.RISE_MS

    // A 10 x 4 board of 1 kw keys, every one able to rise.
    private val xs = FloatArray(40) { 50f + 100f * (it % 10) }
    private val ys = FloatArray(40) { 50f + 100f * (it / 10) }
    private val all = BooleanArray(40) { true }

    private fun SurfaceRises.step(now: Long, ok: BooleanArray = all) = tick(now, xs, ys, ok, w, h, px)

    @Test
    fun aKeyRisesAndSettlesNeverBelowRest() {
        assertEquals(0f, SurfaceRises.liftAt(0f), 0f)
        assertEquals(1f, SurfaceRises.liftAt((SurfaceRises.RISE_END + SurfaceRises.HOLD_END) / 2f), 0f)
        assertEquals(0f, SurfaceRises.liftAt(1f), 0f)
        var last = 1f
        for (k in 0..1_000) {
            val p = k / 1_000f
            val lift = SurfaceRises.liftAt(p)
            assertTrue("p $p lift $lift", lift in 0f..1f)
            assertTrue(SurfaceRises.scale(lift) >= 1f)
            if (p >= SurfaceRises.HOLD_END) {
                assertTrue("settles without a bounce at $p", lift <= last)
                last = lift
            }
        }
        assertTrue("nearly home just before the end", SurfaceRises.liftAt(0.99f) < 0.01f)
    }

    @Test
    fun theBorderFadesInWithTheLiftAndOutAsItSettles() {
        val early = SurfaceRises.borderAlpha(SurfaceRises.liftAt(0.05f))
        val up = SurfaceRises.borderAlpha(SurfaceRises.liftAt(0.4f))
        val late = SurfaceRises.borderAlpha(SurfaceRises.liftAt(0.95f))
        assertTrue(early in 0.01f..0.99f)
        assertEquals(1f, up, 0f)
        assertTrue(late < early)
        assertEquals(0f, SurfaceRises.borderAlpha(SurfaceRises.liftAt(1f)), 0f)
    }

    private fun SurfaceRises.patchKeys(p: Int, now: Long): List<Int> =
        (0 until SurfaceRises.MAX_RISES).filter { patch(it) == p && progress(it, now) >= 0f }.map { key(it) }

    private fun nearestTo(x: Float, y: Float, skip: Set<Int> = emptySet()): Int =
        xs.indices.filter { it !in skip }.minByOrNull { (xs[it] - x) * (xs[it] - x) + (ys[it] - y) * (ys[it] - y) }!!

    @Test
    fun neverMoreThanTheCapAtOnce() {
        repeat(20) { seed ->
            val s = SurfaceRises(seed = seed.toLong())
            for (k in 0 until 20) {
                s.step(1_000L + k)
                for (p in 0 until SurfaceRises.PATCHES) {
                    assertTrue("seed $seed patch $p", s.alive(1_000L + k, p) <= SurfaceRises.MAX_PER_PATCH)
                }
            }
            for (p in 0 until SurfaceRises.PATCHES) assertEquals(SurfaceRises.MAX_PER_PATCH, s.alive(1_020, p))
            assertEquals(SurfaceRises.MAX_RISES, s.alive(1_020))
            assertEquals("a full board raises nothing more", 0, s.step(1_021))
        }
    }

    @Test
    fun aTickFromRestRaisesAGroupOfThreeNeighboursOnEachSide() {
        // One key at a time read as nothing moving, and one area as half a board.
        repeat(20) { seed ->
            val s = SurfaceRises(seed = seed.toLong())
            s.step(1_000)
            for (p in 0 until SurfaceRises.PATCHES) {
                val up = s.patchKeys(p, 1_000)
                assertTrue("seed $seed patch $p raised ${up.size}", up.size in SurfaceRises.MIN_UP..SurfaceRises.MAX_PER_TICK)
                for (k in up.drop(1)) {
                    val d = Math.hypot((xs[up[0]] - xs[k]).toDouble(), (ys[up[0]] - ys[k]).toDouble()) / px
                    assertTrue("a neighbour within reach: $d kw", d <= SurfaceRises.NEIGHBOUR_KW)
                }
            }
            assertTrue("one patch left, one right", xs[s.patchKeys(0, 1_000)[0]] < w / 2 && xs[s.patchKeys(1, 1_000)[0]] > w / 2)
        }
    }

    @Test
    fun atTheTicksOwnPaceEachPatchHasThreeKeysUpMostOfTheTime() {
        val s = SurfaceRises(seed = 7)
        var next = 1_000L
        var samples = 0
        var both = 0
        var sum = 0
        var t = 1_000L
        while (t < 61_000L) {
            if (t >= next) {
                s.step(t)
                next = t + s.nextDelayMs()
            }
            val up = s.alive(t)
            assertTrue(up <= SurfaceRises.MAX_RISES)
            if (t >= 3_000L) {
                samples++
                sum += up
                if (s.alive(t, 0) >= SurfaceRises.MIN_UP && s.alive(t, 1) >= SurfaceRises.MIN_UP) both++
            }
            t += 20L
        }
        val mean = sum.toFloat() / samples
        val share = both.toFloat() / samples
        assertTrue("mean $mean keys up", mean >= 8f)
        assertTrue("three or more up on both sides $share of the time", share >= 0.85f)
    }

    @Test
    fun theKeyNearestEachWandererRisesAndNoKeyTwice() {
        val s = SurfaceRises(seed = 11)
        assertTrue(s.step(1_000) >= 2)
        assertEquals(nearestTo(s.wanderX(0), s.wanderY(0)), s.key(0))
        val firstOfOne = (0 until SurfaceRises.MAX_RISES).first { s.patch(it) == 1 }
        assertEquals(nearestTo(s.wanderX(1), s.wanderY(1), s.patchKeys(0, 1_000).toSet()), s.key(firstOfOne))
        s.step(1_001)
        s.step(1_002)
        val up = (0 until SurfaceRises.MAX_RISES).filter { s.progress(it, 1_002) >= 0f }.map { s.key(it) }
        assertEquals("distinct keys $up", up.size, up.toSet().size)
    }

    @Test
    fun onlyTheKeysThatMayRiseRise() {
        val s = SurfaceRises()
        val one = BooleanArray(40) { it == 23 }
        assertEquals(1, s.step(1_000, one))
        assertEquals(23, s.key(0))
        assertEquals("the only key is up already", 0, s.step(1_001, one))
        assertEquals(0, SurfaceRises().step(1_000, BooleanArray(40)))
        assertEquals("no board", 0, SurfaceRises().tick(1_000, xs, ys, all, 0f, h, px))
    }

    @Test
    fun eachWandererKeepsToItsHalfUntilBothCrossAndSwap() {
        val s = SurfaceRises(seed = 3)
        val seen = HashSet<Int>()
        var now = 1_000L
        var swaps = 0
        var crossTicks = 0
        var homes = listOf(0, 1)
        repeat(1_200) {
            s.step(now)
            for (p in 0 until SurfaceRises.PATCHES) {
                val x = s.wanderX(p)
                assertTrue(x in 0f..w && s.wanderY(p) in 0f..h)
                if (!s.crossing(p)) {
                    val lo = s.home(p) * w / 2
                    assertTrue("patch $p at $x keeps to its half", x in lo..lo + w / 2)
                }
            }
            if (s.crossing(0) || s.crossing(1)) {
                crossTicks++
            } else {
                assertTrue("settled, one patch a side", s.home(0) != s.home(1))
                val now2 = listOf(s.home(0), s.home(1))
                if (now2 != homes) {
                    swaps++
                    homes = now2
                }
            }
            for (i in 0 until SurfaceRises.MAX_RISES) if (s.progress(i, now) >= 0f) seen.add(s.key(i))
            now += life
        }
        assertTrue("they swap now and then: $swaps in 1 200 ticks", swaps in 20..120)
        // Half a board apart, 0.8-1.6 kw a step: a crossing that steers arrives in about four ticks.
        assertTrue("a crossing is short: $crossTicks ticks for $swaps swaps", crossTicks <= swaps * 7)
        assertTrue("the patches wander: ${seen.size} keys", seen.size > 30)
    }

    @Test
    fun aCrossingPassesThroughTheMiddle() {
        val s = SurfaceRises(seed = 9)
        var now = 1_000L
        var middle = 0
        repeat(1_200) {
            s.step(now)
            for (p in 0 until SurfaceRises.PATCHES) {
                if (s.crossing(p) && kotlin.math.abs(s.wanderX(p) - w / 2) < 2f * px) middle++
            }
            now += life
        }
        assertTrue("crossings seen in the middle: $middle", middle > 10)
    }

    @Test
    fun theSameSeedWalksTheSameWay() {
        val a = SurfaceRises(seed = 5)
        val b = SurfaceRises(seed = 5)
        var now = 1_000L
        repeat(30) {
            a.step(now)
            b.step(now)
            assertEquals(a.key(0), b.key(0))
            assertEquals(a.wanderX(1), b.wanderX(1), 0f)
            now += life
        }
    }

    @Test
    fun theTicksComeIrregularlyTwiceASecondOrSo() {
        val s = SurfaceRises()
        val seen = HashSet<Long>()
        repeat(1_000) {
            val d = s.nextDelayMs()
            assertTrue("$d", d in SurfaceRises.MIN_DELAY_MS..SurfaceRises.MAX_DELAY_MS)
            seen.add(d)
        }
        assertTrue(seen.size > 100)
    }

    @Test
    fun theSpeedRunsTicksAndRisesFasterOrSlower() {
        assertEquals(1f, SurfaceRises.tempo(SurfaceRises.DEFAULT_SPEED), 0f)
        assertEquals(SurfaceRises.MIN_SPEED / 100f, SurfaceRises.tempo(0), 0f)
        assertEquals(SurfaceRises.MAX_SPEED / 100f, SurfaceRises.tempo(1_000), 0f)
        val fast = SurfaceRises()
        fast.tempo = 2f
        repeat(500) {
            val d = fast.nextDelayMs()
            assertTrue("$d", d in SurfaceRises.MIN_DELAY_MS / 2..SurfaceRises.MAX_DELAY_MS / 2)
        }
        fast.step(1_000)
        assertTrue(fast.anyAlive(1_000 + life / 2 - 1))
        assertFalse("half the life at twice the speed", fast.anyAlive(1_000 + life / 2))
        val slow = SurfaceRises()
        slow.tempo = 0.5f
        slow.step(1_000)
        assertTrue("twice the life at half the speed", slow.anyAlive(1_000 + 2 * life - 1))
        assertEquals(0.5f, slow.progress(0, 1_000 + life), 1e-3f)
    }

    @Test
    fun aRiseEndsWithItsLifeAndAClearEndsEveryRise() {
        val s = SurfaceRises()
        s.step(1_000)
        assertTrue(s.anyAlive(1_000 + life - 1))
        assertFalse(s.anyAlive(1_000 + life))
        assertEquals(0f, s.lift(0, 1_000 + life), 0f)
        s.step(5_000)
        s.clear()
        assertFalse(s.anyAlive(5_000))
        assertEquals(0, s.alive(5_000))
        s.lifeMs = MotionGate.scaled(SurfaceRises.RISE_MS, 0f)
        s.step(6_000)
        assertFalse("animations off", s.anyAlive(6_000))
    }
}
