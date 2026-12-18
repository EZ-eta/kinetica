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

/** A Look > Motion effect: its switch, the phone's animations, zen mode and private fields. */
class MotionGateTest {

    @Test
    fun anEffectRunsOnlyWithEverythingAllowingIt() {
        assertTrue(MotionGate.runs(switchOn = true, animatorScale = 1f, zen = false, trailsEnabled = true))
        assertFalse(MotionGate.runs(switchOn = false, animatorScale = 1f, zen = false, trailsEnabled = true))
        assertFalse(MotionGate.runs(switchOn = true, animatorScale = 1f, zen = true, trailsEnabled = true))
        assertFalse("a private field", MotionGate.runs(switchOn = true, animatorScale = 1f, zen = false, trailsEnabled = false))
    }

    @Test
    fun animationsOffTurnsEveryEffectOff() {
        assertFalse(MotionGate.runs(switchOn = true, animatorScale = 0f, zen = false, trailsEnabled = true))
        assertEquals(0L, MotionGate.scaled(300L, 0f))
    }

    @Test
    fun anEffectsTimeFollowsTheAnimatorScale() {
        assertEquals(300L, MotionGate.scaled(300L, 1f))
        assertEquals(150L, MotionGate.scaled(300L, 0.5f))
        assertEquals(3_000L, MotionGate.scaled(300L, 10f))
        assertEquals("a life still ends", 1L, MotionGate.scaled(1L, 0.1f))
    }
}
