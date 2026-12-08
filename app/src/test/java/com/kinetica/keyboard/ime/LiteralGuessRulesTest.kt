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

import com.kinetica.keyboard.engine.KineticaConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a swipe that decodes nothing writes its keys, and what a guess does at commit, pause and backspace. */
class LiteralGuessRulesTest {

    @Test
    fun aBufferWithNoCandidateWritesItsGuess() {
        assertTrue(writesGuess(candidates = 0, guess = "o'clock", pointerDown = false, waitsForS = false))
    }

    @Test
    fun aBarWithWordsKeepsItsTextAndPicks() {
        // No-native, rescue pick-only and a blocked lead: words to pick, so no guess.
        assertFalse(writesGuess(candidates = 3, guess = "o'clock", pointerDown = false, waitsForS = false))
    }

    @Test
    fun aWordStillComingWritesNoGuess() {
        assertFalse(writesGuess(candidates = 0, guess = "spd", pointerDown = true, waitsForS = false))
        assertFalse(writesGuess(candidates = 0, guess = "peter'", pointerDown = false, waitsForS = true))
    }

    @Test
    fun noGuessIsEmptyOrPastTheLearnLimit() {
        assertFalse(writesGuess(candidates = 0, guess = "", pointerDown = false, waitsForS = false))
        val longest = "a".repeat(KineticaConstants.MAX_WORD_LEN)
        assertTrue(writesGuess(candidates = 0, guess = longest, pointerDown = false, waitsForS = false))
        assertFalse(writesGuess(candidates = 0, guess = longest + "b", pointerDown = false, waitsForS = false))
    }

    @Test
    fun aGuessIsLearnedAndStaleTextIsNot() {
        assertTrue(learnsAtCommit(swipeDecodeEmpty = false, guess = null))
        assertTrue(learnsAtCommit(swipeDecodeEmpty = true, guess = "o'clock"))
        assertFalse(learnsAtCommit(swipeDecodeEmpty = true, guess = null))
    }

    @Test
    fun theStalePauseLeavesAGuessOpen() {
        assertEquals(StaleStep.OPEN, staleStep(guess = true, barHasWords = false))
        assertEquals(StaleStep.KEEP_BAR, staleStep(guess = false, barHasWords = true))
        assertEquals(StaleStep.ABANDON, staleStep(guess = false, barHasWords = false))
    }

    @Test
    fun backspaceTakesAGuessBackUnlessTextIsSelected() {
        assertTrue(removesGuess("o'clock", selection = 0))
        assertFalse(removesGuess("o'clock", selection = 4))
        assertFalse(removesGuess(null, selection = 0))
    }
}
