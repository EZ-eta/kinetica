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

package com.kinetica.keyboard.ime

import com.kinetica.keyboard.keys.WordCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Re-casing the word the cursor is parked inside.
 *
 * These rules decide how much text either side of the cursor is replaced. A wrong count eats
 * text, so every span is read from the text handed in and nothing else.
 */
class RecaseAroundCursorTest {

    private val max = 24

    @Test
    fun theWholeWordIsSplitAtTheCursor() {
        assertEquals(WordAround("hel", "lo"), wordAroundCursor("hel", "lo", max))
        assertEquals(WordAround("hel", "lo"), wordAroundCursor("say hel", "lo world", max))
    }

    @Test
    fun aHyphenIsABoundaryOnBothSides() {
        // The same word run the commit case's fixture pins.
        assertEquals(WordAround("hear", "ted"), wordAroundCursor("half-hear", "ted", max))
        assertEquals(WordAround("half", "x"), wordAroundCursor("half", "x-hearted", max))
    }

    @Test
    fun anApostropheBelongsToTheWord() {
        assertEquals(WordAround("don", "'t"), wordAroundCursor("don", "'t", max))
        assertTrue(cursorInsideWord("don", "'t"))
    }

    @Test
    fun theStartOrEndOfAWordIsNotInsideIt() {
        // `big |cats` is the start of the next word and keeps the old refusal.
        assertFalse(cursorInsideWord("big ", "cats"))
        assertNull(wordAroundCursor("big ", "cats", max))
        assertFalse(cursorInsideWord("", "cats"))
        assertNull(wordAroundCursor("", "cats", max))
        assertFalse(cursorInsideWord("hello", ""))
        assertNull(wordAroundCursor("hello", " there", max))
    }

    // A user on v3.2.0: shift did nothing on `␣|something`, the word the cursor touches.
    @Test
    fun theWordTheCursorTouchesFromTheLeft() {
        assertEquals("something", wordAfterCursor(" ", "something", max))
        assertEquals("something", wordAfterCursor("", "something else", max))
        assertEquals("cats", wordAfterCursor("big\n", "cats", max))
        assertEquals("he", wordAfterCursor("(", "he said", max))
        assertEquals("don't", wordAfterCursor(" ", "don't go", max))
        assertEquals("half", wordAfterCursor(" ", "half-hearted", max))
        // Inside a word, after a mark, or before no word: none.
        assertNull(wordAfterCursor("a", "word", max))
        assertNull(wordAfterCursor("done.", "Next", max))
        assertNull(wordAfterCursor(" ", " word", max))
        assertNull(wordAfterCursor(" ", "'quoted'", max))
        assertNull(wordAfterCursor(" ", "42 cats", max))
        assertNull(wordAfterCursor(" ", "", max))
        assertNull(wordAfterCursor(" ", "a".repeat(max + 1), max))
        assertEquals("a".repeat(max), wordAfterCursor(" ", "a".repeat(max) + " ", max))
    }

    @Test
    fun aWordRunningPastTheReadIsRefusedNotHalfRecased() {
        // The caller reads max + 1 each side, so an unbroken run that fills the read has no
        // visible end.
        val longHead = "a".repeat(max + 1)
        assertNull(wordAroundCursor(longHead, "b", max))
        assertNull(wordAroundCursor("b", "a".repeat(max + 1), max))
        assertNull(wordAroundCursor("a".repeat(13), "a".repeat(12), max))
        assertEquals(WordAround("a".repeat(12), "a".repeat(12)), wordAroundCursor("a".repeat(12), "a".repeat(12), max))
    }

    @Test
    fun theHalvesRecaseLikeTheWholeWord() {
        for (want in WordCase.entries) {
            val (h, t) = want.applyAround("hEL", "Lo")
            assertEquals(want.name, want.applyTo("hELLo"), h + t)
        }
        assertEquals("Hel" to "lo", WordCase.TITLE.applyAround("hEL", "LO"))
        assertEquals("STRA" to "SSE", WordCase.UPPER.applyAround("Stra", "ße"))
    }

    // A user: shift cycled the case at `|word`, but not after a letter was typed in front of it.
    @Test
    fun aLetterTypedInFrontOfAWordJoinsItForTheShiftTap() {
        // The letter in hand, glued to the word after it: the tap re-cases the whole.
        assertEquals(ShiftTapAct.INSIDE, shiftTapAct(1, "x", "word"))
        assertEquals(ShiftTapAct.INSIDE, shiftTapAct(1, "say x", "word else"))
        assertEquals(ShiftTapAct.INSIDE, shiftTapAct(2, "line\nxy", "word"))
        // A word in hand with nothing glued after keeps shift's own tap, the next letter's case.
        assertEquals(ShiftTapAct.SHIFT, shiftTapAct(3, "say hel", ""))
        assertEquals(ShiftTapAct.SHIFT, shiftTapAct(3, "say hel", " word"))
        // The closing quote an editor adds by itself is not the word going on.
        assertEquals(ShiftTapAct.SHIFT, shiftTapAct(3, "'hel", "'"))
        assertEquals(ShiftTapAct.SHIFT, shiftTapAct(3, "'hel", "' else"))
        assertEquals(ShiftTapAct.INSIDE, shiftTapAct(1, "l", "'altro"))
        // No word in hand: inside a word, else the word the cursor touches from the left.
        assertEquals(ShiftTapAct.INSIDE, shiftTapAct(0, "wo", "rd"))
        assertEquals(ShiftTapAct.AFTER, shiftTapAct(0, "", "word"))
        assertEquals(ShiftTapAct.AFTER, shiftTapAct(0, "line\n", "word"))
    }
}
