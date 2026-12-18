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

package com.kinetica.keyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The posture is read from the short side and the phone's orientation, and copies its nearest. */
class PostureTest {

    @Test
    fun theShortSideDecidesTheScreen() {
        assertEquals(Posture.OUTER_UPRIGHT, Posture.of(orientationLandscape = false, smallestWidthDp = 411))
        assertEquals(Posture.OUTER_SIDEWAYS, Posture.of(orientationLandscape = true, smallestWidthDp = 411))
        assertEquals(Posture.OUTER_UPRIGHT, Posture.of(orientationLandscape = false, smallestWidthDp = 599))
        assertEquals(Posture.INNER_UPRIGHT, Posture.of(orientationLandscape = false, smallestWidthDp = 600))
        assertEquals(Posture.INNER_SIDEWAYS, Posture.of(orientationLandscape = true, smallestWidthDp = 700))
    }

    @Test
    fun aSizeNotFilledInReadsTheOuterScreen() {
        assertEquals(Posture.OUTER_UPRIGHT, Posture.of(orientationLandscape = false, smallestWidthDp = 0))
        assertEquals(Posture.OUTER_SIDEWAYS, Posture.of(orientationLandscape = true, smallestWidthDp = 0))
    }

    @Test
    fun theOuterKeysAreTheOnesEveryPhoneHad() {
        assertEquals("", Posture.OUTER_UPRIGHT.suffix)
        assertEquals("_landscape", Posture.OUTER_SIDEWAYS.suffix)
        assertEquals(Posture.values().size, Posture.values().map { it.suffix }.toSet().size)
    }

    @Test
    fun theOuterPosturesCopyNothing() {
        assertNull(Posture.nearest(Posture.OUTER_UPRIGHT, { true }, landscapeTreated = true))
        assertNull(Posture.nearest(Posture.OUTER_SIDEWAYS, { true }, landscapeTreated = false))
    }

    @Test
    fun aLargeScreenCopiesItsOwnOtherWayFirst() {
        val seen = setOf(Posture.OUTER_UPRIGHT, Posture.OUTER_SIDEWAYS, Posture.INNER_UPRIGHT, Posture.INNER_SIDEWAYS)
        assertEquals(Posture.INNER_UPRIGHT, Posture.nearest(Posture.INNER_SIDEWAYS, { it in seen }, landscapeTreated = true))
        assertEquals(Posture.INNER_SIDEWAYS, Posture.nearest(Posture.INNER_UPRIGHT, { it in seen }, landscapeTreated = false))
    }

    @Test
    fun elseItCopiesWhatItReadBeforePosturesExisted() {
        val outer = setOf(Posture.OUTER_UPRIGHT, Posture.OUTER_SIDEWAYS)
        assertEquals(Posture.OUTER_SIDEWAYS, Posture.nearest(Posture.INNER_SIDEWAYS, { it in outer }, landscapeTreated = true))
        // A square screen upright read landscape's sizes; a 16:10 tablet upright portrait's.
        assertEquals(Posture.OUTER_SIDEWAYS, Posture.nearest(Posture.INNER_UPRIGHT, { it in outer }, landscapeTreated = true))
        assertEquals(Posture.OUTER_UPRIGHT, Posture.nearest(Posture.INNER_UPRIGHT, { it in outer }, landscapeTreated = false))
    }
}
