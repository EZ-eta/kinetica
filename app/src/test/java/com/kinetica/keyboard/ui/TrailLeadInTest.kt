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
import org.junit.Test

/**
 * The samples a touch gives before it is a swipe: the trail drew from where the swipe was
 * recognised, a few millimetres after the thumb went down.
 */
class TrailLeadInTest {

    private fun held(lead: TrailLeadIn, pid: Int): List<Triple<Float, Float, Long>> {
        val out = ArrayList<Triple<Float, Float, Long>>()
        lead.drain(pid) { x, y, t -> out.add(Triple(x, y, t)) }
        return out
    }

    @Test
    fun theDownPointComesFirst() {
        val lead = TrailLeadIn(4, 16, 2f)
        lead.begin(1, 10f, 20f, 100L)
        lead.hold(1, 15f, 20f, 108L)
        lead.hold(1, 20f, 20f, 116L)
        assertEquals(listOf(Triple(10f, 20f, 100L), Triple(15f, 20f, 108L), Triple(20f, 20f, 116L)), held(lead, 1))
        // Drained: nothing twice.
        assertEquals(0, lead.heldCount(1))
    }

    @Test
    fun aRestingThumbHoldsOnePoint() {
        val lead = TrailLeadIn(4, 16, 2f)
        lead.begin(0, 10f, 10f, 0L)
        for (i in 1..200) lead.hold(0, 10f + (i % 2) * 0.5f, 10f, i * 4L)
        assertEquals(listOf(Triple(10f, 10f, 0L)), held(lead, 0))
    }

    @Test
    fun aSlowStartMovesItsLastPointUntilItIsAStepAway() {
        val lead = TrailLeadIn(4, 16, 2f)
        lead.begin(0, 0f, 0f, 0L)
        lead.hold(0, 3f, 0f, 8L)
        lead.hold(0, 4f, 0f, 16L)
        lead.hold(0, 6f, 0f, 24L)
        assertEquals(listOf(Triple(0f, 0f, 0L), Triple(4f, 0f, 16L), Triple(6f, 0f, 24L)), held(lead, 0))
    }

    @Test
    fun aFullBufferMovesItsLastPoint() {
        val lead = TrailLeadIn(1, 3, 1f)
        lead.begin(0, 0f, 0f, 0L)
        for (i in 1..10) lead.hold(0, i * 5f, 0f, i * 8L)
        assertEquals(listOf(Triple(0f, 0f, 0L), Triple(5f, 0f, 8L), Triple(50f, 0f, 80L)), held(lead, 0))
    }

    @Test
    fun aSampleWithNoTouchBegunIsDropped() {
        val lead = TrailLeadIn(2, 8, 1f)
        lead.hold(0, 5f, 5f, 0L)
        lead.begin(1, 0f, 0f, 0L)
        lead.drop(1)
        lead.hold(1, 9f, 9f, 8L)
        assertEquals(0, lead.heldCount(0))
        assertEquals(0, lead.heldCount(1))
        // Out of range: ignored, not thrown.
        lead.begin(7, 0f, 0f, 0L)
        assertEquals(0, lead.heldCount(7))
    }
}
