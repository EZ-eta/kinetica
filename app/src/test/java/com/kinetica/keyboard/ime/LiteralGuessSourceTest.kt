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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guess's calls into the editor path, which need a live editor: the rules are
 * [LiteralGuessRulesTest]'s, the literal `LiteralGuessTest`'s. Read off disk ([ImeSources]), so a
 * fail-first check here needs `--rerun-tasks`.
 */
class LiteralGuessSourceTest {

    private fun body(declaration: String, end: String = "\n    }\n"): String {
        val src = ImeSources.declaring(declaration).text
        val start = src.indexOf(declaration)
        return src.substring(start, src.indexOf(end, start))
    }

    @Test
    fun anEmptyDecodeWritesTheGuessItAsks() {
        val b = body("private fun onCandidatesRanked(")
        val ask = b.indexOf("if (writesGuess(candidates.size, guess, engine.hasActivePointers(), waits))")
        assertTrue("the empty branch never asks writesGuess", ask >= 0)
        val write = b.indexOf("replaceTentative(displayWord(guess))", ask)
        assertTrue("the guess is never written", write > ask && b.indexOf("wordState.literalGuess = guess", write) > write)
        assertTrue("the stale text keeps its guess", b.indexOf("wordState.literalGuess = null", write) > write)
    }

    @Test
    fun theCommitLearnsAGuess() {
        val b = body("private fun commitWordInternal(")
        assertTrue(
            "the learn guard does not read the guess",
            b.contains("val learns = learnsAtCommit(ime.wordState.swipeDecodeEmpty, ime.wordState.literalGuess) &&"),
        )
        assertTrue("the learn does not ask the guard", b.contains("if (learns && !typedSlip) {"))
    }

    @Test
    fun backspaceAsksForTheGuessBeforeTheGestureUndo() {
        val b = body("fun onKey(tap: Boolean = false)")
        val guess = b.indexOf("if (removesGuess(ime.wordState.literalGuess, ime.selectionLength()))")
        assertTrue("onKey never asks removesGuess", guess >= 0)
        assertTrue("the guess is asked after the gesture undo", guess < b.indexOf("if (undoesGesture("))
        assertTrue(
            "a dropped guess deletes a letter too",
            b.indexOf("dropGuess(\"backspace\")\n            return\n        }", guess) > guess,
        )
    }

    @Test
    fun aGestureAfterThePauseDropsTheGuessFirst() {
        val b = body("override fun onTokenFinalized(token: InputToken)")
        val drop = b.indexOf("if (wordState.guessOpen) backspace.dropGuess(\"gesture\")")
        assertTrue("an open guess is never dropped", drop >= 0)
        assertTrue("the guess is dropped after the word's touch began", drop < b.indexOf("commit.noteTouch(token)"))
        assertTrue("the guess is dropped after the token joined", drop < b.indexOf("when (token)"))
    }

    @Test
    fun theStalePauseOpensTheGuess() {
        val b = body("private val staleBufferRunnable", "\n    }\n")
        assertTrue(
            "the stale timeout never asks staleStep",
            b.contains("when (staleStep(ime.wordState.literalGuess != null, ime.wordState.lastCandidates.isNotEmpty()))"),
        )
        assertTrue(
            "the open step never opens the guess",
            Regex("""StaleStep\.OPEN -> \{\s*ime\.wordState\.guessOpen = true""").containsMatchIn(b),
        )
    }

    /** Each place that clears the empty flag clears the guess, or a later commit learns stale text. */
    @Test
    fun everyClearOfTheEmptyFlagClearsTheGuess() {
        var clears = 0
        for (s in ImeSources.all()) {
            val lines = s.text.lines()
            for ((i, l) in lines.withIndex()) {
                if (!l.trim().matches(Regex("""(ime\.)?wordState\.swipeDecodeEmpty = (false|state\.noWords)"""))) continue
                clears++
                val near = lines.subList(i, minOf(lines.size, i + 5)).joinToString("\n")
                assertTrue("${s.name}:${i + 1} clears the flag, not the guess", near.contains("literalGuess = null"))
            }
        }
        assertEquals(5, clears)
    }
}
