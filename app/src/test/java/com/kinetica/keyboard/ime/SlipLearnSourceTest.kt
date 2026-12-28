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
 * A slip row written as typed is not learned; a bar pick of it is (`LearnOnCommitTest`). The commit
 * path has no JVM reach, so the wiring is read off the source: the literal read before it clears, the
 * learn behind the rule, a pick marked, and the slip test asked of the lists, never the tails.
 */
class SlipLearnSourceTest {

    private val commit by lazy { ImeSources.declaring("internal class CommitPath(").text }
    private val residents by lazy { ImeSources.declaring("internal class ResidentDictionaries(").text }

    private fun body(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("$signature not found", start >= 0)
        val next = text.indexOf("\n    fun ", start + 1).let { if (it < 0) text.length else it }
        val nextPrivate = text.indexOf("\n    private fun ", start + 1).let { if (it < 0) text.length else it }
        return text.substring(start, minOf(next, nextPrivate))
    }

    @Test
    fun theLearnAsksTheRuleWithTheLiteralReadBeforeItClears() {
        val internal = body(commit, "private fun commitWordInternal(word: String, picked: Boolean")
        val read = internal.indexOf("val literal = ime.wordState.lastLiteral")
        val cleared = internal.indexOf("ime.wordState.lastLiteral = \"\"")
        assertTrue("literal read at $read, cleared at $cleared", read in 0 until cleared)
        val rule = internal.indexOf("learnsTyped(spelled, literal, picked, ime.residents::spellsSlipRow)")
        val learn = internal.indexOf("lesson = learnOne(")
        assertTrue("rule at $rule, learn at $learn", rule in 0 until learn)
        assertTrue(internal.contains("if (learns && !typedSlip) {"))
        assertTrue(internal.contains("learn refused word=\$word slip"))
    }

    @Test
    fun aBarPickIsMarkedAndNoOtherCommitIs() {
        assertEquals(1, Regex("""commitWordInternal\(word, picked = true\)""").findAll(commit).count())
        assertTrue(body(commit, "fun onSuggestionPicked(word: String)").contains("commitWordInternal(word, picked = true)"))
        assertEquals(1, Regex("""commitWordInternal\(finalWord\)""").findAll(commit).count())
    }

    @Test
    fun theSlipTestAsksEveryListAndNoTail() {
        val slip = body(residents, "fun spellsSlipRow(word: String)")
        assertTrue(slip.contains("listOfNotNull(predictor, secondaryPredictor, extraPredictor)"))
        assertTrue("a tail in $slip", !slip.contains("tail", ignoreCase = true))
    }
}
