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
 * A tail word learned twice merges into its list as any learned word, in the tail's spelling: the
 * commit read lowercase (`steuerreform` tapped with a list reading on offer) would otherwise lead
 * lowercase over the tail's noun.
 */
class TailLearnedCapitalTest {

    private val g = TestData.qwertyGeometry()

    private fun load(text: String, learned: List<Pair<String, Int>> = emptyList(), tail: LoadedDictionary? = null) =
        DictionaryLoader.load(text.reader().buffered(), DictionaryLoader.userWordsForMerge(learned), tail = tail)

    private fun displays(d: LoadedDictionary, key: String): List<String> =
        d.forms[d.trie.nodeFor(key)]?.map { it.display } ?: listOfNotNull(key.takeIf { d.trie.nodeFor(it) != -1 })

    private val tail = load("#top\t100000\nSteuerreform\t13\nVollständigkeit\t20\nfernsehauftritt\t9\n")

    @Test
    fun aLearnedTailNounMergesWithItsCapital() {
        val twice = listOf("steuerreform" to KineticaConstants.PERSONAL_MERGE_MIN_COUNT)
        assertEquals(listOf("Steuerreform"), displays(load("steuer\t100000\n", twice, tail), "steuerreform"))
        // Without the tail the commit's own spelling is all the list has.
        assertEquals(listOf("steuerreform"), displays(load("steuer\t100000\n", twice), "steuerreform"))
        // Learned, so the bundled-list questions still read it as the user's.
        assertTrue("steuerreform" in load("steuer\t100000\n", twice, tail).learned)
    }

    @Test
    fun aTailWordWithItsAccentsLeftOffIsNotMerged() {
        val d = load("steuer\t100000\n", listOf("vollstandigkeit" to 2), tail)
        assertEquals(-1, d.trie.nodeFor("vollstandigkeit"))
        // A lowercase tail word merges as written.
        assertEquals(listOf("fernsehauftritt"), displays(load("steuer\t100000\n", listOf("fernsehauftritt" to 2), tail), "fernsehauftritt"))
    }

    @Test
    fun aSettledCapitalStillDecides() {
        val cases = mapOf("steuerreform" to DictionaryLoader.LearnedCase("Steuerreform", KineticaConstants.LEARNED_CAPITAL_MIN_VOTES))
        val d = DictionaryLoader.load(
            "steuer\t100000\n".reader().buffered(),
            DictionaryLoader.userWordsForMerge(listOf("steuerreform" to 2)),
            cases = cases,
            tail = tail,
        )
        assertEquals(listOf("Steuerreform"), displays(d, "steuerreform"))
    }

    @Test
    fun onTheRealListsATailWordLearnedTwiceLeadsFromTheListWithItsCapital() {
        val list = assetPath("de_wordlist.txt")
        val tailPath = TailAssets.path("de")
        assumeTrue("de assets not found", Files.exists(list) && tailPath != null)
        val t = Files.newBufferedReader(tailPath!!).use { DictionaryLoader.load(it) }
        val counts = mapOf("steuerreform" to KineticaConstants.PERSONAL_MERGE_MIN_COUNT)
        val d = Files.newBufferedReader(list).use { DictionaryLoader.load(it, DictionaryLoader.userWordsForMerge(counts.toList()), tail = t) }
        val p = WordPredictor(
            d.trie, BigramTable.EMPTY, g, d.forms, counts, language = "de", learnedOnly = d.learned,
            tail = WordPredictor(t.trie, BigramTable.EMPTY, g, t.forms, counts, language = "de"),
        )
        val out = p.decode(listOf(TestData.sloppySwipe("steuerreform", g, 0L, 900L)), emptyList())
        assertEquals("Steuerreform", out.first().word)
        assertFalse(out.first().tail)
        assertTrue(out.none { it.word.equals("steuerreform", ignoreCase = true) && it !== out.first() })
    }

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }
}
