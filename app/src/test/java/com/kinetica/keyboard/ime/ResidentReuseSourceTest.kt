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
 * The resident load needs a Context, so how it reuses residents is read off the source:
 * every resident goes through [ResidentReuse], the installed set is recorded only by an install
 * that went in, and every setting that asks a reload rebuilds all.
 */
class ResidentReuseSourceTest {

    private val residents by lazy { ImeSources.declaring("internal class ResidentDictionaries").text }
    private val ime by lazy { ImeSources.declaring("class KineticaIME : InputMethodService()").text }

    private val scope by lazy {
        val at = residents.indexOf("val scope = ResidentReuse.Scope(")
        assertTrue("the load builds a scope", at >= 0)
        residents.substring(at, residents.indexOf("\n                )", at))
    }

    @Test
    fun everyResidentIsTakenThroughTheReuse() {
        assertEquals(1, Regex("reuse\\.take\\(scope, main\\)").findAll(residents).count())
        assertTrue(residents.contains("reuse.take(scope, inputs) { buildResident(inputs, imports, tails) }"))
        // No list built past the reuse: buildResident is called from take's lambdas only.
        val calls = Regex("buildResident\\(").findAll(residents).count()
        assertEquals("declaration and the two takes", 3, calls)
    }

    @Test
    fun theInstalledSetIsRecordedOnlyAfterTheLanguageCheck() {
        val install = residents.indexOf("val held = heldInstall.offer(wordPending()) install@{")
        val check = residents.indexOf("if (lang != config().language) return@install", install)
        val recorded = residents.indexOf("reuse.installed(scope, residents)")
        assertTrue(install in 0 until check)
        assertTrue("recorded after the language check", recorded > check)
        assertTrue(residents.contains("val residents = listOfNotNull(built.main, built.alt, built.extra)"))
        assertEquals(1, Regex("reuse\\.installed\\(").findAll(residents).count())
    }

    @Test
    fun everySettingThatAsksAReloadIsInTheScope() {
        // The IME's reload in place: each field it compares, the generation aside, must rebuild all.
        val from = ime.indexOf("} else if (config.dictionaryGeneration != previous.dictionaryGeneration ||")
        val to = ime.indexOf("loadDictionaryAsync()", from)
        assertTrue(from >= 0 && to > from)
        val fields = Regex("config\\.(\\w+) != previous\\.\\w+").findAll(ime.substring(from, to))
            .map { it.groupValues[1] }.toSet() - "dictionaryGeneration"
        assertEquals(setOf("languageMode", "enabledLanguages", "learnPhrases", "apostropheStrokes", "britishSpelling"), fields)
        val read = mapOf(
            "languageMode" to "mode = mode.name",
            "enabledLanguages" to "enabled = enabled",
            "learnPhrases" to "phrases = phrases",
            "apostropheStrokes" to "strokes = strokes",
            "britishSpelling" to "british = british",
        )
        for (f in fields) assertTrue("$f not in the scope", scope.contains(read.getValue(f)))
        assertTrue(residents.contains("val enabled = config().enabledLanguages"))
        assertTrue(residents.contains("val british = config().britishSpelling"))
        // A language switch takes its own branch; the scope holds the language too.
        assertTrue(scope.contains("language = lang"))
        assertTrue(scope.contains("lists = listOfNotNull(lang, detectLang, extraLang).associateWith { listStamp(it, it in imports) }"))
    }

    @Test
    fun theScopeNeverReadsTheDictionaryGeneration() {
        // Every Learned-words edit bumps it, an added word too: in the scope it would rebuild all.
        assertFalse(scope.contains("dictionaryGeneration"))
        assertFalse(residents.contains("dictionaryGeneration"))
    }

    @Test
    fun theInputsAreTheLoadsArguments() {
        assertTrue(residents.contains("DictionaryLoader.load(it, inputs.extraWords, inputs.blocked, inputs.swaps, Alphabet.forLanguage(lang), inputs.cases, tails[lang])"))
        // The list's load and the tail's: no list or tail built from anything but its inputs.
        assertTrue(residents.contains("DictionaryLoader.load(it, blocked = inputs.blocked, alphabet = Alphabet.forLanguage(lang))"))
        assertEquals(2, Regex("DictionaryLoader\\.load\\(").findAll(residents).count())
    }

    @Test
    fun aTailIsTakenByItsOwnScopeAndInputsAndRecordedWithTheLists() {
        // ResidentReuseTest prices the scope and inputs; here, that the load takes and records through them.
        assertTrue(residents.contains("val inputs = ResidentReuse.tailInputs(list)"))
        assertTrue(residents.contains("tails.take(ResidentReuse.TAIL_SCOPE, inputs) {"))
        assertEquals(1, Regex("tails\\.take\\(").findAll(residents).count())
        val recorded = residents.indexOf("reuse.installed(scope, residents)")
        val tails = residents.indexOf("tails.installed(ResidentReuse.TAIL_SCOPE, built.tails)")
        assertTrue("recorded with the lists", tails > recorded && residents.substring(recorded, tails).count { it == '\n' } == 1)
        assertEquals(1, Regex("tails\\.installed\\(").findAll(residents).count())
    }

    @Test
    fun everyResidentTakesItsOwnLanguagesTailAndCounts() {
        // A tail ranks with its list's live counts: a word learned once is boosted in either.
        assertTrue(residents.contains("tail = tailOf(lang, counts, pairs),"))
        assertTrue(residents.contains("tail = tailOf(detectLang, altCounts, altPairs),"))
        assertTrue(residents.contains("tail = tailOf(extraLang, xCounts, xPairs),"))
        assertEquals(3, Regex("tail = tailOf\\(").findAll(residents).count())
        assertTrue(residents.contains("d.trie, BigramTable.EMPTY, geometry(), d.forms, counts, pairs, language = l ?: \"\","))
    }
}
