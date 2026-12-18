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

/** Tap circles: growth to one key width, the fade, the inner circle on a second tap, the pool. */
class TapRingsTest {

    private val life = TapRings.LIFE_MS

    @Test
    fun aRingGrowsToOneKeyWidthAsItFades() {
        val r = TapRings()
        r.spawn(key = 3, x = 10f, y = 20f, keyWidth = 100f, color = 30, now = 1_000)
        assertEquals("born a ring, not a dot", 30f, r.diameter(0, r.progress(0, 1_000)), 1e-3f)
        assertEquals(1f, TapRings.alpha(r.progress(0, 1_000)), 0f)
        val mid = r.progress(0, 1_000 + life / 2)
        assertTrue("eases out: past half its size at half its life", r.diameter(0, mid) > 65f)
        assertTrue(r.diameter(0, mid) < 100f)
        assertEquals(100f, r.diameter(0, 1f), 1e-3f)
        assertEquals(-1f, r.progress(0, 1_000 + life), 0f)
        assertEquals(0f, TapRings.alpha(1f), 0f)
    }

    @Test
    fun aSecondTapOnTheKeyFillsItsRing() {
        // `ll`: the second l's ring fills, so a double letter reads as two taps.
        val r = TapRings()
        assertFalse(r.spawn(7, 0f, 0f, 100f, 0, 1_000))
        assertTrue(r.spawn(7, 0f, 0f, 100f, 0, 1_000 + life - 1))
        assertTrue(r.fills(1))
        assertFalse(r.fills(0))
    }

    @Test
    fun anotherKeyOrALateTapDoesNotFill() {
        val r = TapRings()
        r.spawn(7, 0f, 0f, 100f, 0, 1_000)
        assertFalse("another key", r.spawn(8, 0f, 0f, 100f, 0, 1_050))
        assertFalse("the first ring is gone", r.spawn(7, 0f, 0f, 100f, 0, 1_000 + life))
    }

    @Test
    fun aSwipesEndRingNeverFills() {
        val r = TapRings()
        r.spawn(TapRings.NO_KEY, 0f, 0f, 100f, 0, 1_000)
        assertFalse(r.spawn(TapRings.NO_KEY, 0f, 0f, 100f, 0, 1_010))
    }

    @Test
    fun theOldestRingGivesWayWhenThePoolIsFull() {
        val r = TapRings(capacity = 2)
        r.spawn(1, 1f, 0f, 100f, 0, 1_000)
        r.spawn(2, 2f, 0f, 100f, 0, 1_001)
        r.spawn(3, 3f, 0f, 100f, 0, 1_002)
        assertEquals(3f, r.x(0), 0f)
        assertEquals(2f, r.x(1), 0f)
    }

    @Test
    fun anyAliveUntilTheNewestRingEnds() {
        val r = TapRings()
        assertFalse(r.anyAlive(1_000))
        r.spawn(1, 0f, 0f, 100f, 0, 1_000)
        r.spawn(2, 0f, 0f, 100f, 0, 1_100)
        assertTrue(r.anyAlive(1_000 + life))
        assertFalse(r.anyAlive(1_100 + life))
        r.clear()
        assertFalse(r.anyAlive(1_100))
    }

    @Test
    fun theAnimatorScaleSetsTheLife() {
        val r = TapRings()
        r.lifeMs = MotionGate.scaled(TapRings.LIFE_MS, 0.5f)
        r.spawn(1, 0f, 0f, 100f, 0, 1_000)
        assertEquals(-1f, r.progress(0, 1_000 + life / 2), 0f)
    }

    @Test
    fun theRingHoldsBrightThenThinsAndFades() {
        // A linear fade and a fixed line read as a flat stamp.
        assertTrue("brighter than linear while it grows", TapRings.alpha(0.5f) > 0.7f && TapRings.alpha(0.25f) > 0.9f)
        assertTrue("and gone at the end", TapRings.alpha(0.9f) < 0.2f)
        assertEquals(1f, TapRings.lineShare(0f), 0f)
        assertEquals(TapRings.LINE_END_SHARE, TapRings.lineShare(1f), 1e-6f)
        assertTrue(TapRings.lineShare(0.5f) < 0.6f)
    }

    @Test
    fun theFillIsGoneBeforeTheRing() {
        assertEquals(1f, TapRings.fillAlpha(0f), 0f)
        assertEquals(0f, TapRings.fillAlpha(TapRings.FILL_END), 0f)
        assertTrue(TapRings.alpha(TapRings.FILL_END) > 0f)
    }
}
