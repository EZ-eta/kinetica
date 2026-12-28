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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One burst of the frame clock, as the DEV trace's `frame` line reads it. */
class FrameBurstTest {

    @Test
    fun aBurstCountsItsFramesAndItsWorstGapAndDraw() {
        val b = FrameBurst()
        b.frame(1_000_000_000L)
        b.frame(1_034_000_000L)
        b.frame(1_050_000_000L)
        b.drew(2_100_000L)
        b.drew(900_000L)
        b.ran(FrameBurst.FX_TRAIL or FrameBurst.FX_RING)
        assertEquals("frame n=3 worst=34.0ms slow=1 draw=2.1ms drawSlow=0 fx=trail,ring", b.line())
    }

    @Test
    fun aBurstThatDrewNoFrameWritesNothing() {
        assertNull(FrameBurst().line())
    }

    @Test
    fun aResetStartsTheNextBurstClean() {
        val b = FrameBurst()
        b.frame(0L)
        b.frame(40_000_000L)
        b.ran(FrameBurst.FX_WIND)
        b.reset()
        assertNull(b.line())
        b.frame(100_000_000L)
        assertEquals("frame n=1 worst=0.0ms slow=0 draw=0.0ms drawSlow=0 fx=none", b.line())
    }

    @Test
    fun everyEffectHasItsNameInBitOrder() {
        val b = FrameBurst()
        b.frame(0L)
        b.ran(-1)
        assertEquals("trail,burst,wake,ring,spring,pill,wind,flight,meter,ripple,glow,surface,drift", b.line()!!.substringAfter("fx="))
        assertEquals(FrameBurst.FX_DRIFT, 1 shl (FrameBurst.FX_NAMES.size - 1))
    }

    @Test
    fun aPacedFrameIsNotCountedAsAStall() {
        // Drift alone waits 33 ms for its cap; only a real gap reads as jank.
        val b = FrameBurst()
        b.frame(0L)
        b.paced()
        b.frame(33_400_000L)
        b.frame(44_500_000L)
        b.ran(FrameBurst.FX_DRIFT)
        assertEquals("frame n=3 worst=11.1ms slow=0 draw=0.0ms drawSlow=0 fx=drift", b.line())
        // The pace covers one gap, not the next.
        b.frame(144_500_000L)
        assertTrue(b.line()!!.contains("slow=1"))
    }

    /** The surface's rises overlap for as long as the keyboard is up: at every vsync it never rested. */
    @Test
    fun theDriftAndTheSurfaceAreThePacedEffects() {
        assertTrue(FrameBurst.ambientOnly(FrameBurst.FX_DRIFT))
        assertTrue(FrameBurst.ambientOnly(FrameBurst.FX_SURFACE))
        assertTrue(FrameBurst.ambientOnly(FrameBurst.FX_DRIFT or FrameBurst.FX_SURFACE))
        assertTrue(!FrameBurst.ambientOnly(0))
        for (bit in FrameBurst.FX_NAMES.indices.map { 1 shl it } - FrameBurst.FX_DRIFT - FrameBurst.FX_SURFACE) {
            assertTrue(!FrameBurst.ambientOnly(bit))
            assertTrue(!FrameBurst.ambientOnly(bit or FrameBurst.FX_SURFACE))
        }
    }

    @Test
    fun aLongBurstIsFullAtTenSecondsOfDrift() {
        val b = FrameBurst()
        for (k in 0 until FrameBurst.MAX_FRAMES - 1) b.frame(k * 33_000_000L)
        assertTrue(!b.full())
        b.frame(FrameBurst.MAX_FRAMES * 33_000_000L)
        assertTrue(b.full())
        assertEquals(300, FrameBurst.MAX_FRAMES)
        b.reset()
        assertTrue(!b.full())
    }

    @Test
    fun aBurstCountsItsSlowGapsAndDraws() {
        // One stall among smooth frames, and two heavy draws: the line tells them from steady jank.
        val b = FrameBurst()
        var t = 0L
        for (k in 0 until 10) {
            b.frame(t)
            t += if (k == 4) 100_000_000L else 11_100_000L
        }
        b.drew(4_500_000L)
        b.drew(9_800_000L)
        b.drew(1_000_000L)
        val line = b.line()!!
        assertTrue(line, line.contains(" slow=1 "))
        assertTrue(line, line.contains(" drawSlow=2 "))
    }
}
