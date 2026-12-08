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
import org.junit.Assert.assertNull
import org.junit.Test

/** The backspace slide's staged steps: each keeps its unit, and a step back in letters splits a word. */
class StagedStepsTest {

    private fun staged(s: StagedSteps, before: String): String = before.substring(before.length - s.tail)

    /** A user's ask: words staged, shift held, back a little to keep half a word; shift off, the rest goes. */
    @Test
    fun lettersComeBackFromAStagedWord() {
        val before = "hello world again"
        val s = StagedSteps(before, 0)
        repeat(3) { s.forward(Granularity.WORDS) }
        assertEquals("hello world again", staged(s, before))
        assertEquals(Granularity.CHARS, s.back(Granularity.CHARS))
        assertEquals(Granularity.CHARS, s.back(Granularity.CHARS))
        assertEquals("llo world again", staged(s, before))
        assertEquals(3, s.depth)
        assertEquals(Granularity.WORDS, s.back(Granularity.WORDS))
        assertEquals("world again", staged(s, before))
    }

    @Test
    fun theUnitOfEachStepIsItsOwn() {
        val before = "one two three"
        val s = StagedSteps(before, 0)
        s.forward(Granularity.WORDS)
        s.forward(Granularity.CHARS)
        s.forward(Granularity.CHARS)
        assertEquals("o three", staged(s, before))
        // Letters back first, one each, then the word.
        assertEquals(Granularity.CHARS, s.back(Granularity.WORDS))
        assertEquals(" three", staged(s, before))
        assertEquals(Granularity.CHARS, s.back(Granularity.WORDS))
        assertEquals(Granularity.WORDS, s.back(Granularity.WORDS))
        assertEquals(0, s.span)
        assertNull(s.back(Granularity.WORDS))
    }

    @Test
    fun aSelectionIsTheFirstStepAndComesBackWhole() {
        val s = StagedSteps("abc def", 3)
        assertEquals(3, s.forward(Granularity.WORDS))
        s.forward(Granularity.CHARS)
        assertEquals(4, s.span)
        assertEquals("fxyz", s.text("xyz"))
        assertEquals(Granularity.CHARS, s.back(Granularity.CHARS))
        // In letters too the selection comes back whole, measured in the unit it went in.
        assertEquals(Granularity.WORDS, s.back(Granularity.CHARS))
        assertEquals(0, s.span)
        assertEquals(0, s.depth)
        // Staged again, the selection is the first step again.
        assertEquals(3, s.forward(Granularity.CHARS))
    }

    @Test
    fun anEmojiAndAFlagComeBackWhole() {
        val thumb = "hi 👍🏽"
        val s = StagedSteps(thumb, 0)
        s.forward(Granularity.WORDS)
        assertEquals(4, s.span)
        s.back(Granularity.CHARS)
        assertEquals(0, s.depth)
        val flags = "go 🇮🇹🇫🇷"
        val f = StagedSteps(flags, 0)
        f.forward(Granularity.WORDS)
        assertEquals(8, f.span)
        f.back(Granularity.CHARS)
        assertEquals("🇫🇷", staged(f, flags))
    }

    @Test
    fun stepsPastTheStartStageNothingAndComeBack() {
        val s = StagedSteps("ab", 0)
        repeat(3) { s.forward(Granularity.WORDS) }
        assertEquals(2, s.span)
        assertEquals(3, s.depth)
        repeat(3) { assertEquals(Granularity.WORDS, s.back(Granularity.WORDS)) }
        assertNull(s.back(Granularity.WORDS))
    }

    @Test
    fun aLineBreakStaysAStepOfItsOwn() {
        val before = "alpha\n\nbravo"
        val s = StagedSteps(before, 0)
        s.forward(Granularity.WORDS)
        s.forward(Granularity.WORDS)
        assertEquals("\nbravo", staged(s, before))
        s.back(Granularity.CHARS)
        assertEquals("bravo", staged(s, before))
    }

    @Test
    fun theFirstCharacterIsCutAsTheBackWalkCutsIt() {
        val t = "a\r\nb👩‍💻"
        assertEquals(1, DeleteSpan.firstGrapheme(t, 0, t.length))
        assertEquals(2, DeleteSpan.firstGrapheme(t, 1, t.length))
        assertEquals(5, DeleteSpan.firstGrapheme(t, 4, t.length))
        assertEquals(0, DeleteSpan.firstGrapheme(t, 3, 3))
    }
}
