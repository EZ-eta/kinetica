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

import kotlin.math.E
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phosphor beam: the decay, the afterglow, the dwell to brightness map. */
class PhosphorTest {

    @Test
    fun bothDecayByEEachTimeConstant() {
        assertEquals(1f, Phosphor.core(0L), 0f)
        assertEquals(1f, Phosphor.glow(-5L), 0f)
        assertEquals(1f / E.toFloat(), Phosphor.core(Phosphor.CORE_TAU_MS.toLong()), 1e-4f)
        assertEquals(1f / E.toFloat(), Phosphor.glow(Phosphor.GLOW_TAU_MS.toLong()), 1e-4f)
        assertEquals(Phosphor.glow(100L) * Phosphor.glow(100L), Phosphor.glow(200L), 1e-5f)
    }

    @Test
    fun theGlowOutlastsTheCore() {
        for (age in listOf(20L, 80L, 200L)) assertTrue("at $age", Phosphor.glow(age) > Phosphor.core(age))
        // An aged point is its afterglow: the core has cooled into the glow's colour and alpha.
        assertEquals(Phosphor.glowAlpha(400L, 1f), Phosphor.coreAlpha(400L, 1f), 1e-6f)
        assertTrue(Phosphor.coreWhite(400L) < 0.01f)
        assertEquals(Phosphor.CORE_WHITE, Phosphor.coreWhite(0L), 0f)
    }

    @Test
    fun theCoreIsNeverFainterThanTheGlowUnderIt() {
        for (age in 0L..800L step 10) for (gain in listOf(1f, 1.4f, Phosphor.MAX_GAIN)) {
            assertTrue("$age $gain", Phosphor.coreAlpha(age, gain) >= Phosphor.glowAlpha(age, gain))
        }
    }

    @Test
    fun theLifeEndsWhenTheBrightestGlowDropsBelowOneStep() {
        assertTrue(Phosphor.glowAlpha(Phosphor.LIFE_MS, Phosphor.MAX_GAIN) * 255f < 1f)
        assertTrue(Phosphor.glowAlpha(Phosphor.LIFE_MS - 40, Phosphor.MAX_GAIN) * 255f >= 1f)
    }

    @Test
    fun theBeamBurnsBrighterWhereTheThumbDwells() {
        val run = Phosphor.dwell(Phosphor.FAST_KW_S, 0f)
        assertEquals("a straight fast run", 1f, run, 0f)
        assertEquals("held still", Phosphor.MAX_GAIN, Phosphor.dwell(0f, 0f), 1e-6f)
        assertEquals("a quarter turn at speed", Phosphor.MAX_GAIN, Phosphor.dwell(50f, (PI / 2).toFloat()), 1e-6f)
        assertTrue(Phosphor.dwell(5f, 0f) in 1f..Phosphor.MAX_GAIN)
        assertTrue("slower is brighter", Phosphor.dwell(4f, 0f) > Phosphor.dwell(8f, 0f))
        assertTrue("sharper is brighter", Phosphor.dwell(50f, 1f) > Phosphor.dwell(50f, 0.3f))
        assertEquals("a turn back is capped", Phosphor.MAX_GAIN, Phosphor.dwell(50f, PI.toFloat()), 1e-6f)
        assertTrue(Phosphor.glowAlpha(0L, Phosphor.MAX_GAIN) > Phosphor.glowAlpha(0L, 1f))
        assertTrue(Phosphor.coreWidthPx(10f, Phosphor.MAX_GAIN) > Phosphor.coreWidthPx(10f, 1f))
        assertTrue(Phosphor.glowWidthPx(10f, 1f) > Phosphor.coreWidthPx(10f, Phosphor.MAX_GAIN))
        assertEquals(Phosphor.glowWidthPx(10f, Phosphor.MAX_GAIN), Phosphor.widestPx(10f), 0f)
    }

    @Test
    fun oneJitterySampleMovesTheBeamAQuarter() {
        // The core's width stepped from piece to piece on a raw turn.
        assertEquals(1f, Phosphor.blend(1f, 1f, 1f), 0f)
        assertEquals(1.2f, Phosphor.blend(1f, 1.4f, 1f), 1e-6f)
        assertEquals(1.1f, Phosphor.blend(1.4f, 1f, 1f), 1e-6f)
    }
}
