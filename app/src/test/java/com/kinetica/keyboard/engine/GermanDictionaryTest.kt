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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * German real-asset goldens (ADDING_A_LANGUAGE.md §6). Common words run on
 * both the base QWERTY geometry and the Y/Z swap, since a German user selects
 * QWERTZ. Eszett folds to two letters, so "grosse"
 * and "große" share one node and the forms table decides which is shown.
 */
class GermanDictionaryTest {

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private fun loadDict(): LoadedDictionary {
        val p = assetPath("de_wordlist.txt")
        assumeTrue("de wordlist asset not found", Files.exists(p))
        return Files.newBufferedReader(p).use { DictionaryLoader.load(it) }
    }

    @Test
    fun germanDictionaryLoadsWithinMemoryBudget() {
        val dict = loadDict()
        assertTrue("word count ${dict.trie.wordCount}", dict.trie.wordCount >= 30_000)
        assertTrue("trie bytes ${dict.trie.sizeBytes()}", dict.trie.sizeBytes() < 4 * 1024 * 1024)
        for (w in listOf("danke", "bitte", "heute", "möglich")) {
            assertTrue("missing $w", dict.trie.contains(AccentFolder.fold(w)))
        }
        assertTrue("forms table empty", dict.forms.isNotEmpty())
    }

    @Test
    fun germanBigramsLoadAndBoost() {
        val dict = loadDict()
        val p = assetPath("de_bigrams.txt")
        assumeTrue("de bigram asset not found", Files.exists(p))
        val table = Files.newBufferedReader(p).use { DictionaryLoader.loadBigrams(it, dict.trie) }
        // 780k Tatoeba sentences fill the generator's 100k pair cap.
        assertTrue("bigram count ${table.size}", table.size > 95_000)
        assertTrue("table bytes ${table.sizeBytes()}", table.sizeBytes() < 4 * 1024 * 1024)
        val boost = table.multiplier(dict.trie.nodeFor("ich"), dict.trie.nodeFor("bin"))
        // Assert the asset's share of the available boost, independent of engine tuning.
        val share = (boost - 1f) / KineticaConstants.BIGRAM_BOOST_MAX
        assertTrue("ich->bin boost $boost, share $share of the cap", share > 0.5f)
    }

    @Test
    fun commonGermanQwertySwipesDecodeTop1() =
        assertCommonGermanSwipesDecodeTop1(TestData.qwertyGeometry())

    @Test
    fun commonGermanQwertzSwipesDecodeTop1() =
        assertCommonGermanSwipesDecodeTop1(TestData.qwertzGeometry())


    private fun assertCommonGermanSwipesDecodeTop1(g: KeyboardGeometry) {
        val dict = loadDict()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, tail = TailAssets.predictor("de", g))
        val words = mapOf(
            "danke" to "danke",
            "bitte" to "bitte",
            "guten" to "guten",
            "heute" to "heute",
            "nicht" to "nicht",
            "moglich" to "möglich",
        )
        for ((folded, expected) in words) {
            for (overshoot in listOf(0f, 0.25f, 0.4f, 0.5f)) {
                val token = if (overshoot == 0f) {
                    TestData.swipe(folded, g, 0, 100L * folded.length)
                } else {
                    TestData.sloppySwipe(
                        folded, g, 0, 100L * folded.length, overshootKw = overshoot,
                    )
                }
                val result = predictor.decode(listOf(token), emptyList())
                assertTrue("'$expected' ($overshoot) produced no candidates", result.isNotEmpty())
                assertEquals(
                    "'$expected' ($overshoot) lost top-1 to ${result[0].word}",
                    expected,
                    result[0].word,
                )
            }
        }
    }

    @Test
    fun accentRestoredThroughDecodeForms() {
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, tail = TailAssets.predictor("de", g))
        val result = predictor.decode(
            listOf(TestData.swipe("fur", g, 0, 300)), emptyList(),
        )
        assertTrue(
            "'für' missing from ${result.map { it.word }}",
            result.map { it.word }.contains("für"),
        )
    }

    @Test
    fun accentRestoredThroughTapAutocorrect() {
        // "moglich" reaches the "möglich" node but is not itself a German
        // spelling, so exact taps restore the umlaut.
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, tail = TailAssets.predictor("de", g))
        assertFalse(predictor.isWord("moglich"))
        val tokens = "moglich".mapIndexed { i, c -> TestData.tap(c, g, i * 100L) }
        val result = predictor.decode(tokens, emptyList())
        val target = predictor.autocorrectTarget(
            "moglich", result, KineticaConstants.AUTOCORRECT_CONF_NORMAL,
        )
        assertNotNull("autocorrect did not fire on ${result.map { it.word }}", target)
        assertEquals("möglich", target?.word)
    }

    @Test
    fun nounsCommitWithTheirCapital() {
        // The case pass end to end on the real asset: German
        // capitalizes every noun, FrequencyWords is lowercased, and the capital
        // rides back as a display form on the lowercase trie key.
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, tail = TailAssets.predictor("de", g))
        // Every pair below leads at all four overshoot values. "mann" is left
        // out: it loses to "man", a real German word, on the doubled n, which is
        // the double-letter problem and not case.
        for ((folded, expected) in listOf(
            "haus" to "Haus", "zeit" to "Zeit", "arbeit" to "Arbeit",
            "kind" to "Kind", "welt" to "Welt", "vater" to "Vater",
        )) {
            val result = predictor.decode(
                listOf(TestData.swipe(folded, g, 0, 100L * folded.length)), emptyList(),
            )
            assertTrue("'$expected' produced no candidates", result.isNotEmpty())
            assertEquals(
                "'$expected' lost top-1 to ${result[0].word}", expected, result[0].word,
            )
        }
        // "morgen" is the adverb "tomorrow" more often than the noun
        // "Morgen", ratio 0.32, so the lowercase reading must lead. This is
        // the two-spelling path following the corpus's own order.
        val morgen = predictor.decode(
            listOf(TestData.swipe("morgen", g, 0, 600)), emptyList(),
        )
        assertTrue("morgen produced no candidates", morgen.isNotEmpty())
        assertEquals("morgen", morgen[0].word)
        // A function word must not be capitalized.
        assertTrue("nicht was capitalized", dict.trie.contains("nicht"))
        val nicht = dict.forms[dict.trie.nodeFor("nicht")]?.map { it.display }
        assertTrue("nicht carries a capital: $nicht", nicht == null || nicht.contains("nicht"))
    }

    @Test
    fun lowercaseOnlyNounsTakeTheirCapital() {
        // Rows Tatoeba saw under 5 times mid-sentence took a capital from their head noun
        // (`generate_assets.py --compound-capitals`). Mid-line they were written lowercase
        // before; a verb form one inflection off a lowercase word keeps its case.
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, tail = TailAssets.predictor("de", g))
        val context = listOf("die")
        for ((folded, expected) in listOf(
            "steuerung" to "Steuerung", "abrechnung" to "Abrechnung", "partnerschaft" to "Partnerschaft",
            "korperteile" to "Körperteile",
        )) {
            val result = predictor.decode(listOf(TestData.swipe(folded, g, 0, 100L * folded.length)), context)
            assertTrue("'$expected' produced no candidates", result.isNotEmpty())
            assertEquals("'$expected' lost top-1 to ${result[0].word}", expected, result[0].word)
        }
        for (verb in listOf("uberrede", "probier", "verletzt")) {
            val shown = dict.forms[dict.trie.nodeFor(verb)]?.map { it.display } ?: listOf(verb)
            assertTrue("$verb took a capital: $shown", shown.none { it[0].isUpperCase() })
        }
    }

    @Test
    fun theCapitalPassMovesOnlyCase() {
        // Every row's lowercase spelling and count, in order, as the list was before the pass:
        // the trie and every ranking are unchanged, only the display case moved.
        val p = assetPath("de_wordlist.txt")
        assumeTrue("de wordlist asset not found", Files.exists(p))
        val md = java.security.MessageDigest.getInstance("SHA-256")
        for (line in Files.readAllLines(p)) {
            if (line.isEmpty()) continue
            val (w, c) = line.split('\t')
            md.update("${w.lowercase()}\t$c\n".toByteArray(Charsets.UTF_8))
        }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        assertEquals("aca45a623745a69a13504ac02fc9a8fbdd4c3e97ff14a61ff7a91efb7bd9e02a", hex)
    }

    @Test
    fun aWordThatIsBothANounAndAVerbKeepsBothSpellings() {
        // "Leben" is life and "leben" is to live, so a single display form
        // cannot serve. Every variant is offered as its own candidate, so both
        // ship with the frequency the corpus gives them.
        val dict = loadDict()
        val node = dict.trie.nodeFor("leben")
        assertTrue("leben node missing", node != -1)
        val shown = dict.forms[node]?.map { it.display } ?: emptyList()
        assertTrue("Leben absent from $shown", shown.contains("Leben"))
        assertTrue("leben absent from $shown", shown.contains("leben"))
        // The corpus writes the noun about 72% of the time, so it leads.
        assertEquals("Leben", shown.first())
        // And where the lowercase reading dominates, it leads instead: "recht"
        // as an adverb outnumbers the noun "Recht".
        val recht = dict.forms[dict.trie.nodeFor("recht")]?.map { it.display } ?: emptyList()
        assertEquals("recht", recht.first())
    }

    @Test
    fun eszettFoldsToTwoLettersAndShareSitsOnOneNode() {
        // ß folds to "ss", so "große" and the Swiss "grosse" are one trie key.
        // Asserted because it is the only fold in the map that changes a word's
        // length, which the swipe path has to agree with.
        assertEquals("grosse", AccentFolder.fold("große"))
        val dict = loadDict()
        val node = dict.trie.nodeFor("grosse")
        assertTrue("große node missing", node != -1)
        val shown = dict.forms[node]?.map { it.display } ?: emptyList()
        assertTrue("große absent from $shown", shown.contains("große"))
    }

    @Test
    fun germanDecodeLatencyIsBounded() {
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, tail = TailAssets.predictor("de", g))
        val tokens = listOf(TestData.swipe("glucklich", g, 0, 600))
        predictor.decode(tokens, emptyList()) // warmup
        val t0 = System.nanoTime()
        repeat(20) { predictor.decode(tokens, emptyList()) }
        val perDecodeMs = (System.nanoTime() - t0) / 20 / 1_000_000.0
        assertTrue("de decode took $perDecodeMs ms", perDecodeMs < 100.0)
    }
}
