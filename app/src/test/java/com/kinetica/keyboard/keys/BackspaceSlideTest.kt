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

package com.kinetica.keyboard.keys

import com.kinetica.keyboard.keys.DeleteSpan.Granularity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the backspace slide's steps fall, on a relative anchor with the unit read per step. */
class BackspaceSlideTest {

    private val travel: (Granularity) -> Float = { if (it == Granularity.CHARS) 18f else 40f }

    private class Stack {
        val units = ArrayList<Granularity>()
        val step: (Boolean, Granularity) -> Granularity? = { forward, unit ->
            if (forward) {
                units.add(unit)
                unit
            } else {
                units.removeLastOrNull()
            }
        }
    }

    /** With one unit all along, the steps are the old count from the down point, both ways. */
    @Test
    fun oneUnitIsTheOldCountAtEveryPoint() {
        for (chars in listOf(false, true)) {
            val slide = BackspaceSlide().apply { charMode = chars }
            val stack = Stack()
            val t = if (chars) 18f else 40f
            slide.down(500f)
            val path = (500 downTo 300) + (301..520)
            for (x in path) {
                slide.move(x.toFloat(), travel, stack.step)
                val old = ((500f - x) / t).toInt().coerceAtLeast(0)
                assertEquals("chars= x=", old, stack.units.size)
            }
        }
    }

    @Test
    fun shiftChangesOnlyTheNextStep() {
        val slide = BackspaceSlide()
        val stack = Stack()
        slide.down(500f)
        slide.move(420f, travel, stack.step)
        assertEquals(listOf(Granularity.WORDS, Granularity.WORDS), stack.units)
        slide.flipped = true
        slide.move(403f, travel, stack.step)
        assertEquals(2, stack.units.size)
        slide.move(402f, travel, stack.step)
        assertEquals(Granularity.CHARS, stack.units.last())
        slide.flipped = false
        slide.move(363f, travel, stack.step)
        assertEquals(3, stack.units.size)
        slide.move(362f, travel, stack.step)
        assertEquals(listOf(Granularity.WORDS, Granularity.WORDS, Granularity.CHARS, Granularity.WORDS), stack.units)
    }

    /** A letter back from a staged word costs a letter's travel, not a word's. */
    @Test
    fun theTravelBackIsTheUnitReturned() {
        val slide = BackspaceSlide()
        val steps = StagedSteps("hello world", 0)
        val step: (Boolean, Granularity) -> Granularity? = { f, u -> if (f) { steps.forward(u); u } else steps.back(u) }
        slide.down(500f)
        slide.move(460f, travel, step)
        assertEquals("world", "hello world".substring(11 - steps.tail))
        slide.flipped = true
        slide.move(461f, travel, step)
        assertEquals("orld", "hello world".substring(11 - steps.tail))
        slide.move(478f, travel, step)
        assertEquals(4, steps.tail)
        slide.move(479f, travel, step)
        assertEquals(3, steps.tail)
    }

    @Test
    fun travelRightOfTheStartEarnsNothing() {
        val slide = BackspaceSlide()
        val stack = Stack()
        slide.down(500f)
        slide.move(620f, travel, stack.step)
        slide.move(461f, travel, stack.step)
        assertEquals(0, stack.units.size)
        slide.move(460f, travel, stack.step)
        assertEquals(1, stack.units.size)
    }

    @Test
    fun punctuationStopsFollowTheWordMode() {
        val u = BackspaceSlide()
        u.wordUnit = Granularity.PIECES
        assertEquals(Granularity.PIECES, u.granularity)
        u.flipped = true
        assertEquals(Granularity.CHARS, u.granularity)
        u.charMode = true
        assertEquals("words under shift keep the stops", Granularity.PIECES, u.granularity)
    }

    @Test
    fun everyMarkIsAWordUnitAndCharsStillWin() {
        val u = BackspaceSlide()
        u.wordUnit = Granularity.MARKS
        assertEquals(Granularity.MARKS, u.granularity)
        u.charMode = true
        assertEquals(Granularity.CHARS, u.granularity)
    }
}
