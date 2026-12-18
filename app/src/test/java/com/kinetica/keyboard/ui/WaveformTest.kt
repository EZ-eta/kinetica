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
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wave: speed to amplitude, curvature to frequency, an oscillator per thumb, its travel. */
class WaveformTest {

    @Test
    fun speedSetsTheSwing() {
        assertEquals(10f * Waveform.AMP_MIN, Waveform.amplitudePx(0f, 10f), 1e-6f)
        assertEquals(10f * Waveform.AMP_MAX, Waveform.amplitudePx(Waveform.FAST_KW_S, 10f), 1e-6f)
        assertEquals(10f * Waveform.AMP_MAX, Waveform.amplitudePx(1_000f, 10f), 1e-6f)
        assertTrue(Waveform.amplitudePx(8f, 10f) > Waveform.amplitudePx(4f, 10f))
        assertEquals(Waveform.amplitudePx(1_000f, 10f), Waveform.widestPx(10f), 0f)
    }

    @Test
    fun aCurveRipplesTighterThanAStraightRun() {
        val straight = Waveform.phaseStep(10f, 0f, 100f, StreamId.LEFT)
        val bent = Waveform.phaseStep(10f, 0.8f, 100f, StreamId.LEFT)
        val quarter = Waveform.phaseStep(10f, (PI / 2).toFloat(), 100f, StreamId.LEFT)
        assertTrue(bent > straight)
        assertEquals(straight * (1f + Waveform.CURVE_GAIN), quarter, 1e-4f)
        assertEquals("capped past a quarter turn", quarter, Waveform.phaseStep(10f, PI.toFloat(), 100f, StreamId.LEFT), 1e-4f)
        // One wavelength of straight path is one turn of phase.
        val wl = Waveform.WAVELENGTH_LEFT_KW * 100f
        assertEquals((2 * PI).toFloat(), Waveform.phaseStep(wl, 0f, 100f, StreamId.LEFT), 1e-4f)
        assertEquals(0f, Waveform.phaseStep(10f, 0f, 0f, StreamId.LEFT), 0f)
        assertEquals(0f, Waveform.phaseStep(0f, 0f, 100f, StreamId.LEFT), 0f)
    }

    @Test
    fun eachThumbHasItsOwnOscillator() {
        assertNotEquals(Waveform.phaseStep(10f, 0f, 100f, StreamId.LEFT), Waveform.phaseStep(10f, 0f, 100f, StreamId.RIGHT))
        assertNotEquals(Waveform.startPhase(StreamId.LEFT), Waveform.startPhase(StreamId.RIGHT))
        assertNotEquals(Waveform.offset(0f, 1f, 250L, StreamId.LEFT), Waveform.offset(0f, 1f, 250L, StreamId.RIGHT), 1e-3f)
        assertTrue(Waveform.RIGHT_HUE_SHIFT % 360f != 0f)
    }

    @Test
    fun theWaveSwingsWithinItsAmplitudeAndTravels() {
        assertEquals(3f, Waveform.offset((PI / 2).toFloat(), 3f, 0L, StreamId.LEFT), 1e-5f)
        for (t in 0L..2_000L step 37) assertTrue(abs(Waveform.offset(1f, 3f, t, StreamId.RIGHT)) <= 3f + 1e-5f)
        assertNotEquals("it moves in time", Waveform.offset(1f, 3f, 0L, StreamId.LEFT), Waveform.offset(1f, 3f, 100L, StreamId.LEFT), 1e-3f)
        // Held still (animator scale 0) the renderer passes time 0: the shape stays.
        assertEquals(Waveform.offset(1f, 3f, 0L, StreamId.LEFT), Waveform.offset(1f, 3f, (0 * 5_000f).toLong(), StreamId.LEFT), 0f)
    }

    @Test
    fun aPieceIsDrawnAtAFixedSpacingWhateverTheSamples() {
        // A fast stroke's samples sat a third of a wavelength apart and drew a zigzag.
        assertEquals(1, Waveform.steps(0f, 3f))
        assertEquals(10, Waveform.steps(30f, 3f))
        assertEquals(Waveform.MAX_STEPS, Waveform.steps(1000f, 3f))
    }

    @Test
    fun neighbouringPiecesMeetWhereTheirEndsMeet() {
        // Two pieces of a straight run sharing the midpoint (50, 0), phase 1.5 and swing 4 there.
        val a = FloatArray(2 * (Waveform.MAX_STEPS + 1))
        val b = FloatArray(2 * (Waveform.MAX_STEPS + 1))
        Waveform.pieceInto(a, 0f, 0f, 25f, 0f, 50f, 0f, 1f, 1.25f, 1.5f, 4f, 4f, 4f, 0L, StreamId.LEFT, 0f, 8)
        Waveform.pieceInto(b, 50f, 0f, 75f, 0f, 100f, 0f, 1.5f, 1.75f, 2f, 4f, 4f, 4f, 0L, StreamId.LEFT, 0f, 8)
        assertEquals(a[16], b[0], 1e-4f)
        assertEquals(a[17], b[1], 1e-4f)
    }

    @Test
    fun aPieceSwingsAlongItsNormalAndTakesTheShift() {
        val out = FloatArray(4)
        // Straight along x: the swing and the shift go along y only.
        Waveform.pieceInto(out, 0f, 0f, 5f, 0f, 10f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0L, StreamId.LEFT, 3f, 1)
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(3f, out[1], 1e-6f)
        assertEquals(10f, out[2], 1e-6f)
        assertEquals(3f, out[3], 1e-6f)
    }

    @Test
    fun aKeptWaveTravelsThenSlowsToStill() {
        // A kept wave froze mid-swing. It runs in step, then settles.
        assertEquals(500f, Waveform.travelMs(500), 0f)
        assertEquals(Waveform.TRAVEL_HOLD_MS, Waveform.travelMs(Waveform.TRAVEL_HOLD_MS.toLong()), 0f)
        val still = Waveform.travelMs(Waveform.STILL_MS)
        assertEquals(still, Waveform.travelMs(Waveform.STILL_MS + 5_000), 0f)
        assertTrue(still < Waveform.STILL_MS.toFloat())
        assertTrue(Waveform.travelMs(Waveform.STILL_MS - 50) < still)
    }
}
