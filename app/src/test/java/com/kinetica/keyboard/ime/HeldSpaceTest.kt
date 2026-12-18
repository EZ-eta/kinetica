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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A word typed against a closing quote holds its space, so the next word joined it: `"hello|"`,
 * then `world`, gave `"helloworld"`. The hold stays; the space goes in before the next word
 * when it starts right after the held one.
 */
class HeldSpaceTest {

    private fun spaces(
        atHeldCursor: Boolean = true,
        wordBefore: Boolean = true,
        closerAfter: Boolean = true,
        swipe: Boolean = true,
        heldFromTaps: Boolean = false,
        retractWhy: String? = "late",
    ): Boolean = spacesAfterHold(atHeldCursor, wordBefore, closerAfter, swipe, heldFromTaps) { retractWhy }

    @Test
    fun onlyAClosingQuoteOrBracketWaitsForTheNextWord() {
        for (c in listOf("\"", "'", ")", "]", "}", "»", "”", "’")) assertTrue(c, holdWaitsForNextWord("$c "))
        // A hugging mark or whitespace is what should follow the word: no space waits.
        for (c in listOf("!", ":", " x", "\n", "")) assertFalse(c, holdWaitsForNextWord(c))
        assertFalse(holdWaitsForNextWord(null))
    }

    @Test
    fun aSwipeOrAWordNotTappedTakesTheHeldSpace() {
        assertTrue(spaces())
        assertTrue(spaces(swipe = false, heldFromTaps = false))
        assertTrue(spaces(swipe = true, heldFromTaps = true, retractWhy = null))
    }

    @Test
    fun theSpaceWaitsOnlyAtTheHeldWordsEnd() {
        // The user moved, typed the closer, or deleted the word: the mark is spent for nothing.
        assertFalse(spaces(atHeldCursor = false))
        assertFalse(spaces(wordBefore = false))
        assertFalse(spaces(closerAfter = false))
    }

    @Test
    fun aTapAfterATappedWordFollowsTheRetractGate() {
        // `hel`, `lo` in the window: the retract would have taken a written space back, so none.
        assertFalse(spaces(swipe = false, heldFromTaps = true, retractWhy = null))
        for (why in listOf("late", "prefix", "shift", "held")) assertTrue(why, spaces(swipe = false, heldFromTaps = true, retractWhy = why))
        // The gate is asked only for that case.
        var asked = 0
        spacesAfterHold(true, true, true, swipe = true, heldFromTaps = true) { asked++; null }
        spacesAfterHold(true, true, true, swipe = false, heldFromTaps = false) { asked++; null }
        assertEquals(0, asked)
    }

    @Test
    fun theHoldIsMarkedAndSpentWhereTheWordsAre() {
        // The service has no JVM reach: the wiring is read off disk.
        val auto = ImeSources.declaring("internal class Autospace(").text
        assertTrue("the wake marks its hold", auto.contains("DecodeTrace.log { \"  autospace held before=\${after?.firstOrNull()?.code}\" }\n                    noteHeld(after, fromTaps = !hasSwipe)"))
        assertTrue("both share the retract gate", auto.contains("val gate = retractGate(fusedBase, writtenAt, tStart, shiftPressAt, fromTaps && inserted, rejoins)"))
        val pick = ImeSources.declaring("class CommitPath(").text
        assertTrue("a pick marks its hold", pick.contains("ime.autospace.noteHeld(after, fromTaps = false)"))
        val ime = ImeSources.declaring("override fun onTokenFinalized(").text
        val tap = ime.indexOf("autospace.spaceAfterHold(boardAlphabet.charOf(token.code), token.tStart, shiftAt)")
        val letter = ime.indexOf("commitTracked(ch.toString())", tap)
        assertTrue("a tap's space goes before its letter", tap in 0 until letter)
        val swipe = ime.indexOf("autospace.spaceAfterHold(null, token.tStart, shiftAt)")
        assertTrue("a swipe's space goes before its word", swipe in 0 until ime.indexOf("comp.onToken(token)", swipe))
        val commit = ime.substring(ime.indexOf("internal fun commitTracked("))
        assertTrue("other text spends the mark", commit.substring(0, commit.indexOf("\n    }\n")).contains("autospace.forgetHeld()"))
        assertEquals("field start, a user move and every commit", 3, Regex("autospace\\.forgetHeld\\(\\)").findAll(ime).count())
    }
}
