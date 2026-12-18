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
 * A tail word counts as a word only where a word typed out does: autospace and a reopened word, and
 * files by its tail under Follow when no list holds it. Every other question in the IME stays the
 * list's (momentum, possessives, apostrophe joins, the case vote), so the callers are read off the source.
 */
class TailWordSourceTest {

    private val sources by lazy { ImeSources.all() }

    private fun callers(): Map<String, Int> = sources
        .associate { s -> s.name to Regex("holdsInTail\\(").findAll(s.text).count() }
        .filterValues { it > 0 }

    @Test
    fun theTailIsAskedByAutospaceTheReopenAndFollowsFilingOnly() {
        assertEquals(mapOf("AutospaceRules.kt" to 1, "WordReopen.kt" to 1), callers())
        val bytes = sources.associate { s -> s.name to Regex("tailFrequencyByte\\(").findAll(s.text).count() }.filterValues { it > 0 }
        assertEquals(mapOf("ResidentDictionaries.kt" to 1), bytes)
        // The rule lives in heldByResidents, tested in TailFilingTest.
        val residents = ImeSources.declaring("internal class ResidentDictionaries").text
        assertTrue(residents.contains("return heldByResidents(word, residents, listsOnly)"))
    }

    @Test
    fun autospaceReadsTheTailAsItReadsTheList() {
        val rules = ImeSources.declaring("internal fun typedWordInAnyList(").text
        assertTrue(rules.contains("lists.any { it.isWord(literal) || it.holdsInTail(literal, ignoringCase = false) }"))
        // Both tapped-word sites through the one helper, over every resident list.
        val auto = ImeSources.declaring("internal class Autospace(").text
        assertEquals(2, Regex("literalIsWord = typedWordInAnyList\\(ime\\.residents\\.lists\\(\\), ").findAll(auto).count())
        assertEquals(0, Regex("literalIsWord = ime\\.residents\\.predictor").findAll(auto).count())
    }

    @Test
    fun aTailLeftOutUnderAnImportIsNamedInTheTrace() {
        // The vc153 gate's three-language steps ran with no German tail and nothing said why.
        val residents = ImeSources.declaring("internal class ResidentDictionaries").text
        assertTrue(residents.contains("val untailed = lists.map { it.lang }.filter { it in open && \"\$it\$TAIL_SUFFIX\" in shippedTails }"))
        assertTrue(residents.contains("lists.filter { it.lang !in open }.mapNotNull(::loadTail)"))
        assertTrue(residents.contains("(if (built.untailed.isEmpty()) \"\" else \" import=\${built.untailed.joinToString(\",\")}\")"))
    }

    @Test
    fun theReopenReadsTheTailCaseAside() {
        val reopen = ImeSources.declaring("internal class WordReopen(").text
        assertTrue(reopen.contains("it.isWordIgnoringCase(word) || it.holdsInTail(word, ignoringCase = true)"))
    }

    @Test
    fun theImeHandsTheComposerItsTailThreadsAndShutsThem() {
        val ime = ImeSources.declaring("class KineticaIME :").text
        assertTrue(ime.contains("extraDecodeExecutor, tailExecutors,"))
        for (role in listOf("active", "alternate", "extra")) assertTrue(role, ime.contains("tailExecutors.$role.shutdown()"))
    }

    @Test
    fun theImeSetsTheComposersBarSwitchAtLoadAndOnChange() {
        val ime = ImeSources.declaring("class KineticaIME :").text
        assertTrue(ime.contains("it.tailsByScore = config.barRareFirstPage"))
        assertTrue(ime.contains("if (config.barRareFirstPage != previous.barRareFirstPage) composer?.tailsByScore = config.barRareFirstPage"))
    }

    @Test
    fun noOtherCodeReachesIntoATail() {
        // A predictor's tail asked directly, past holdsInTail. (`word.tail` in WordEdits is a String.)
        val direct = Regex("\\.tail\\??\\.(decode|isWord|holds|frequency|trie|geometry|language)")
        for (s in sources) assertTrue("${s.name} reads a tail", direct.find(s.text) == null)
    }
}
