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

/** The long-press menu opened at the lift: armed by the hold, cancelled by a slide, opened once. */
class LiftMenuTest {

    @Test
    fun anArmedHoldOpensAtItsLift() {
        val m = LiftMenu()
        m.arm(pid = 2, keyIdx = 7, x = 100f, y = 50f)
        assertFalse(m.onMove(2, 103f, 52f, slopPx = 10f))
        assertEquals(7, m.takeAtLift(2))
        // Once: a second lift opens nothing.
        assertEquals(-1, m.takeAtLift(2))
    }

    @Test
    fun aSlideOffCancels() {
        val m = LiftMenu()
        m.arm(0, 3, 0f, 0f)
        assertTrue(m.onMove(0, 11f, 0f, slopPx = 10f))
        assertEquals(-1, m.takeAtLift(0))
    }

    @Test
    fun anotherPointerNeitherCancelsNorOpens() {
        val m = LiftMenu()
        m.arm(0, 3, 0f, 0f)
        assertFalse(m.onMove(1, 500f, 0f, slopPx = 10f))
        assertEquals(-1, m.takeAtLift(1))
        assertEquals(3, m.takeAtLift(0))
    }

    @Test
    fun aHoldNeverArmedOpensNothing() {
        assertEquals(-1, LiftMenu().takeAtLift(0))
    }
}
