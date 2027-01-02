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

class ListeningPulseTest {

    @Test
    fun theRingsSwellWithTheVoice() {
        assertTrue(ListeningPulse.outer(1f, 0f) > ListeningPulse.outer(0f, 0f))
        assertTrue(ListeningPulse.inner(1f) > ListeningPulse.inner(0f))
        assertTrue(ListeningPulse.outer(0f, 0f) > ListeningPulse.inner(0f))
        assertEquals(ListeningPulse.OUTER_REST + ListeningPulse.BREATH, ListeningPulse.outer(0f, 1f), 1e-6f)
    }

    @Test
    fun theShownLevelFollowsWithoutJumping() {
        val next = ListeningPulse.follow(0f, 1f)
        assertTrue(next > 0f && next < 1f)
        assertEquals(0.5f, ListeningPulse.follow(0.5f, 0.5f), 0f)
    }

    @Test
    fun theBreathStaysInItsRange() {
        for (ms in 0L..3200L step 100) {
            val b = ListeningPulse.breath(ms)
            assertTrue(b in 0f..1f)
        }
    }

    @Test
    fun theLeftThirdSwitches() {
        assertTrue(ListeningPulse.switchSide(10f, 300f))
        assertFalse(ListeningPulse.switchSide(150f, 300f))
        assertFalse(ListeningPulse.switchSide(10f, 0f))
    }
}
