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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The calculator's offer and pick run on the editor and the bar, which have no JVM reach: the
 * source is read. The arithmetic is [Calculator]'s, pinned in [CalculatorTest].
 */
class CalcWiringSourceTest {

    private fun source(rel: String): String {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/$rel")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/$rel")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun body(text: String, head: String): String {
        val from = text.indexOf(head)
        assertTrue("$head not found", from >= 0)
        return text.substring(from, text.indexOf("\n    }\n", from))
    }

    @Test
    fun theOfferIsGatedByTheSwitchAndNeverInAPrivateOrRawField() {
        val bar = source("ime/BarContents.kt")
        val offer = body(bar, "private fun offerCalc(")
        assertTrue(offer.contains("quiet && ime.wordState.tentativeLength == 0 && ime.composer?.hasPendingWord != true"))
        assertTrue(calcOffered(on = true, privateMode = false, raw = false, selected = 0))
        assertFalse(calcOffered(on = false, privateMode = false, raw = false, selected = 0))
        assertFalse(calcOffered(on = true, privateMode = true, raw = false, selected = 0))
        assertFalse(calcOffered(on = true, privateMode = false, raw = true, selected = 0))
        // An ended offer takes its own zone down, only its own.
        assertTrue(offer.contains("if (bar.showsWords(listOf(shown.text))) bar.clearSuggestions()"))
        val refresh = body(bar, "fun refreshPredictions(")
        assertTrue("ahead of the next words", refresh.indexOf("if (offerCalc(bar, quiet)) return") in 0 until refresh.indexOf("if (!idle)"))
        assertTrue(body(bar, "fun readCalc(").contains("Calculator.offer(before, ime.config.calcFormat)"))
    }

    /** `4+8 hello` with `hello` selected: the pick deletes the sum, then its text takes the selection's place. */
    @Test
    fun aSelectionAfterTheSumIsNeverReplacedWithIt() {
        assertFalse(calcOffered(on = true, privateMode = false, raw = false, selected = 5))
        // The offer and the pick both read the sum here, so the rule holds for either.
        val read = body(source("ime/BarContents.kt"), "fun readCalc(")
        val rule = read.indexOf("if (!calcOffered(ime.config.barCalculator, ime.editorState.privateMode, ime.editorState.raw, ime.selectionLength())) return null")
        assertTrue(rule in 0 until read.indexOf("textBeforeCursor("))
    }

    @Test
    fun thePickReadsTheSumAgainAndWritesInItsPlace() {
        val commit = source("ime/CommitPath.kt")
        val picked = body(commit, "fun onSuggestionPicked(")
        assertTrue(picked.contains("if (offer.text == word && ime.suggestionBar?.showsWords(listOf(word)) == true)"))
        assertTrue("before the expansions", picked.indexOf("pickCalc(offer)") in 0 until picked.indexOf("val choice = ime.expansions.choice"))
        val pick = body(commit, "private fun pickCalc(")
        assertTrue(pick.contains("if (ime.barContents.readCalc() != offer)"))
        assertTrue(pick.contains("ime.ich.replaceBeforeCursor(offer.span, offer.written)"))
        assertTrue(pick.contains("ime.expectAfter(offer.span, offer.written.length)"))
        assertTrue("nothing learned", !pick.contains("learn"))
    }

    @Test
    fun aResultReadsAsAnAnswerAndHasNoWeight() {
        val view = source("ui/SuggestionBarView.kt")
        assertTrue(body(view, "private fun drawWords(").contains("vis[i].mark.result -> besidePaint"))
        assertTrue(view.contains("wordAt(zone)?.takeIf { it.word == downWord && !it.mark.result }"))
    }

    @Test
    fun anEdgeOutputEndingASumRefreshesTheBarOnlyUnderTheSwitch() {
        val ime = body(source("ime/KineticaIME.kt"), "private fun finalizeThenCommitText(")
        assertTrue(ime.contains("if (config.barCalculator) barContents.refreshPredictions()"))
    }
}
