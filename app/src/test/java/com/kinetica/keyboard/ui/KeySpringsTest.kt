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

/** The key press spring: the pop overshoots once and settles; the release never dips below rest. */
class KeySpringsTest {

    private fun springs() = KeySprings().apply { resize(30) }

    @Test
    fun thePressPopsPastItsSizeOnceThenSettles() {
        var peak = 0f
        var t = 0f
        while (t <= KeySprings.PRESS_MS) {
            peak = maxOf(peak, KeySprings.pressCurve(t))
            t += 1f
        }
        assertEquals(1f, KeySprings.pressCurve(0f), 0f)
        assertTrue("overshoots the pop: $peak", peak > 1f + KeySprings.POP * 1.1f)
        assertTrue("one modest overshoot: $peak", peak < 1f + KeySprings.POP * 1.25f)
        assertEquals("settled by its time", 1f + KeySprings.POP, KeySprings.pressCurve(KeySprings.PRESS_MS), KeySprings.POP * 0.03f)
    }

    @Test
    fun theReleaseFallsSteadilyAndNeverBelowRest() {
        var prev = KeySprings.releaseCurve(0f)
        assertEquals(1f, prev, 0f)
        var t = 1f
        while (t <= KeySprings.RELEASE_MS * 2) {
            val v = KeySprings.releaseCurve(t)
            assertTrue("monotone at $t", v <= prev)
            assertTrue("never below rest at $t", v >= 0f)
            prev = v
            t += 1f
        }
        assertTrue("gone by its time", KeySprings.releaseCurve(KeySprings.RELEASE_MS) < 0.02f)
    }

    @Test
    fun aReleasedKeySinksFromWhereItWas() {
        val s = springs()
        s.press(4, 1_000)
        val atLift = s.scale(4, 1_040)
        s.release(4, 1_040)
        assertEquals(atLift, s.scale(4, 1_040), 1e-5f)
        assertTrue(s.settling(4, 1_100))
        assertTrue(s.scale(4, 1_100) in 1f..atLift)
        assertEquals(1f, s.scale(4, 1_040 + KeySprings.RELEASE_MS.toLong()), 0.01f)
        assertFalse(s.settling(4, 1_040 + KeySprings.RELEASE_MS.toLong()))
        assertEquals(0f, s.held(4, 1_040 + KeySprings.RELEASE_MS.toLong()), 0f)
    }

    @Test
    fun aKeyHeldPastItsSettleNeedsNoFrames() {
        val s = springs()
        assertFalse(s.anyMoving(1_000))
        s.press(2, 1_000)
        assertTrue(s.anyMoving(1_100))
        assertFalse(s.anyMoving(1_000 + KeySprings.PRESS_MS.toLong()))
        assertEquals("still held", 1f, s.held(2, 2_000), 0f)
        s.release(2, 2_000)
        assertTrue(s.anyMoving(2_100))
    }

    @Test
    fun anUnpressedKeyRestsAndALateReleaseIsIgnored() {
        val s = springs()
        assertEquals(1f, s.scale(9, 1_000), 0f)
        s.release(9, 1_000)
        assertFalse(s.settling(9, 1_010))
        assertEquals(1f, s.scale(99, 1_000), 0f)
    }

    @Test
    fun theAnimatorScaleStretchesTheSpring() {
        val s = springs()
        s.timeScale = 2f
        s.press(1, 0)
        assertEquals(KeySprings.pressCurve(50f), s.scale(1, 100), 1e-6f)
        assertTrue(s.anyMoving(KeySprings.PRESS_MS.toLong()))
    }
}
