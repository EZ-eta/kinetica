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

package com.kinetica.keyboard.engine

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A capital learned on a word the bundled list holds lowercase competes with it: behind it
 * until its votes pass the list's bar, ahead of it after; a hand-set case decides at once. Two stray
 * capitals (a label, a title) must not capitalize a common word everywhere.
 */
class CompetingCapitalTest {

    private val g = TestData.qwertyGeometry()
    private val list = "you\t900000\nwill\t500000\nthe\t400000\n"

    private fun load(cases: Map<String, DictionaryLoader.LearnedCase>, learned: List<Pair<String, Int>>, text: String = list) =
        DictionaryLoader.load(text.reader().buffered(), DictionaryLoader.userWordsForMerge(learned), cases = cases)

    private fun displays(d: LoadedDictionary, key: String): List<String> =
        d.forms[d.trie.nodeFor(key)]?.map { it.display } ?: listOfNotNull(key.takeIf { d.trie.nodeFor(it) != -1 })

    private fun will(votes: Int) = mapOf("will" to DictionaryLoader.LearnedCase("Will", votes))
    private val twice = listOf("will" to KineticaConstants.PERSONAL_MERGE_MIN_COUNT)

    @Test
    fun aListWordCapitalShortOfItsBarIsOfferedSecond() {
        val d = load(will(KineticaConstants.LEARNED_CAPITAL_MIN_VOTES), twice)
        assertEquals(listOf("will", "Will"), displays(d, "will"))
        val forms = d.forms.getValue(d.trie.nodeFor("will"))
        assertTrue("the capital never ties its lowercase", forms[0].freqByte > forms[1].freqByte)
    }

    @Test
    fun aListWordCapitalAtItsBarLeads() {
        val d = load(will(KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES), twice)
        assertEquals(listOf("Will", "will"), displays(d, "will"))
    }

    @Test
    fun aListWordCapitalBelowTwoIsNotOffered() {
        assertEquals(listOf("will"), displays(load(will(1), twice), "will"))
    }

    @Test
    fun aHandSetCaseDecidesAtOnce() {
        val locked = KineticaConstants.CASE_VOTES_LOCKED
        assertEquals(listOf("Will", "will"), displays(load(will(locked), twice), "will"))
        // The lowercase lock: no capital, even where the list itself holds one.
        val sie = mapOf("sie" to DictionaryLoader.LearnedCase("sie", locked))
        val d = load(sie, listOf("sie" to 2), "Sie\t900000\nsie\t500000\n")
        assertEquals("sie", displays(d, "sie").first())
    }

    @Test
    fun aNewWordCapitalLeadsAtTwo() {
        val cases = mapOf("zorbetta" to DictionaryLoader.LearnedCase("Zorbetta", KineticaConstants.LEARNED_CAPITAL_MIN_VOTES))
        assertEquals(listOf("Zorbetta"), displays(load(cases, listOf("zorbetta" to 2)), "zorbetta"))
    }

    @Test
    fun onTheRealListASloppyWillStaysLowercaseWithASecondCapital() {
        val path = assetPath("en_wordlist.txt")
        assumeTrue("en assets not found", Files.exists(path))
        val counts = mapOf("will" to 4)
        fun decode(votes: Int): List<String> {
            val d = Files.newBufferedReader(path).use {
                DictionaryLoader.load(it, DictionaryLoader.userWordsForMerge(counts.toList()), cases = will(votes))
            }
            val p = WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, counts, language = "en", learnedOnly = d.learned)
            assertTrue(p.listHoldsLowercase("will"))
            return p.decode(listOf(TestData.sloppySwipe("will", g, 0L, 420L)), listOf("you")).map { it.word }
        }
        val second = decode(KineticaConstants.LEARNED_CAPITAL_MIN_VOTES)
        assertEquals("will", second.first())
        assertTrue("Will offered: $second", "Will" in second.take(KineticaConstants.TOP_K))
        assertEquals("Will", decode(KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES).first())
    }

    @Test
    fun aWordOnlyLearningPutThereIsNoListWord() {
        val d = load(emptyMap(), listOf("zorbetta" to 2))
        val p = WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, emptyMap(), language = "en", learnedOnly = d.learned)
        assertFalse(p.listHoldsLowercase("zorbetta"))
        assertTrue(p.listHoldsLowercase("will"))
    }

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }
}
