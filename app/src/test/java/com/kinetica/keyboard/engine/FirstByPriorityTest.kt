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

package com.kinetica.keyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.random.Random

/** The beam's kept states are the first of a stable sort, element for element, ties and signed zeros included. */
class FirstByPriorityTest {

    private class State(val priority: Float)

    private fun check(all: List<State>, width: Int) {
        val want = all.sortedBy { it.priority }.take(width)
        val got = firstByPriority(all, width) { it.priority }
        assertEquals("size, n=${all.size} width=$width", want.size, got.size)
        for (i in want.indices) assertSame("index $i, n=${all.size} width=$width", want[i], got[i])
    }

    @Test
    fun keepsTheStableSortsFirstWidthWithTies() {
        val r = Random(7)
        // A small set of values, so ties fall on the cut; signed zeros order apart, as sortedBy orders them.
        val values = floatArrayOf(-0.0f, 0.0f, 0.25f, 0.5f, 0.5f, 1.0f, 1.25f, 2.0f, 3.5f)
        repeat(400) {
            val n = r.nextInt(0, 700)
            val all = List(n) { State(values[r.nextInt(values.size)] + if (r.nextInt(4) == 0) r.nextFloat() else 0f) }
            check(all, r.nextInt(1, 200))
        }
    }

    @Test
    fun selectionFindsTheSortsKthWithManyTies() {
        val r = Random(11)
        repeat(500) {
            val n = r.nextInt(1, 400)
            val a = IntArray(n) { r.nextInt(-5, 6) }
            val k = r.nextInt(n)
            assertEquals(a.sorted()[k], selectNth(a.copyOf(), k))
        }
    }

    @Test
    fun theKeyOrdersAsFloatCompare() {
        val xs = floatArrayOf(Float.NEGATIVE_INFINITY, -3.5f, -1f, -Float.MIN_VALUE, -0.0f, 0.0f, Float.MIN_VALUE, 0.5f, 2f, Float.POSITIVE_INFINITY, Float.NaN)
        for (a in xs) for (b in xs) {
            assertEquals("$a vs $b", Integer.signum(java.lang.Float.compare(a, b)), Integer.signum(floatOrderKey(a).compareTo(floatOrderKey(b))))
        }
    }

    @Test
    fun allEqualKeepsTheFirstInOrder() {
        val all = List(300) { State(1f) }
        check(all, 128)
    }

    @Test
    fun fewerThanWidthIsTheWholeSort() {
        val all = listOf(State(2f), State(1f), State(1f), State(0f))
        check(all, 128)
    }
}
