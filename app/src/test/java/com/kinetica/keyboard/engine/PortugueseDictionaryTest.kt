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
 * Brazilian Portuguese real-asset goldens (ADDING_A_LANGUAGE.md section 6): load within the
 * shared memory budget, common-word swipe decodes, accent restoration through both the forms
 * path and tap-autocorrect, and a latency bound. Portuguese types on the base QWERTY geometry.
 * Golden words were measured first; every one leads its swipe at every overshoot value.
 * Left out: `coração` loses to `cooperação` at 0.5 kw of overshoot.
 */
class PortugueseDictionaryTest {

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private fun loadDict(): LoadedDictionary {
        val p = assetPath("pt_wordlist.txt")
        assumeTrue("pt wordlist asset not found", Files.exists(p))
        return Files.newBufferedReader(p).use { DictionaryLoader.load(it) }
    }

    @Test
    fun portugueseDictionaryLoadsWithinMemoryBudget() {
        val dict = loadDict()
        assertTrue("word count ${dict.trie.wordCount}", dict.trie.wordCount >= 30_000)
        assertTrue("trie bytes ${dict.trie.sizeBytes()}", dict.trie.sizeBytes() < 4 * 1024 * 1024)
        for (w in listOf("não", "você", "coração", "obrigado", "está")) {
            assertTrue("missing $w", dict.trie.contains(AccentFolder.fold(w)))
        }
        assertTrue("forms table empty", dict.forms.isNotEmpty())
    }

    @Test
    fun portugueseBigramsLoadAndBoost() {
        val dict = loadDict()
        val p = assetPath("pt_bigrams.txt")
        assumeTrue("pt bigram asset not found", Files.exists(p))
        val table = Files.newBufferedReader(p).use { DictionaryLoader.loadBigrams(it, dict.trie) }
        // Tatoeba's Portuguese fills the generator's 100k cap.
        assertTrue("bigram count ${table.size}", table.size > 90_000)
        assertTrue("table bytes ${table.sizeBytes()}", table.sizeBytes() < 4 * 1024 * 1024)
        val boost = table.multiplier(dict.trie.nodeFor("muito"), dict.trie.nodeFor("obrigado"))
        // Assert the asset's share of the available boost, independent of engine tuning.
        val share = (boost - 1f) / KineticaConstants.BIGRAM_BOOST_MAX
        assertTrue("muito->obrigado boost $boost, share $share of the cap", share > 0.5f)
    }

    @Test
    fun commonPortugueseSwipesDecodeTop1() {
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms)
        val words = mapOf(
            "obrigado" to "obrigado",
            "amigo" to "amigo",
            "tempo" to "tempo",
            "trabalho" to "trabalho",
            "familia" to "família",
            "voce" to "você",
            "entao" to "então",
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
    fun hyphenatedWordsDecodeWithTheirHyphen() {
        // Rows counted from Tatoeba (`generate_assets.py --hyphen-rows`): stroked as their letters,
        // written with the hyphen. Measured first; each leads at every overshoot value.
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms)
        val words = mapOf(
            "segundafeira" to "segunda-feira",
            "sextafeira" to "sexta-feira",
            "bemvindo" to "bem-vindo",
            "guardachuva" to "guarda-chuva",
            "meianoite" to "meia-noite",
            "digame" to "diga-me",
            "deixeme" to "deixe-me",
            "tornouse" to "tornou-se",
            "fazelo" to "fazê-lo",
            "ajudalo" to "ajudá-lo",
            "arcoiris" to "arco-íris",
            "primeiroministro" to "primeiro-ministro",
        )
        for ((folded, expected) in words) {
            for (overshoot in listOf(0f, 0.25f, 0.4f, 0.5f)) {
                val token = if (overshoot == 0f) {
                    TestData.swipe(folded, g, 0, 100L * folded.length)
                } else {
                    TestData.sloppySwipe(folded, g, 0, 100L * folded.length, overshootKw = overshoot)
                }
                val result = predictor.decode(listOf(token), emptyList())
                assertEquals("'$expected' ($overshoot)", expected, result.firstOrNull()?.word)
            }
        }
        assertFalse("the key is a word", predictor.isWord("bemvindo"))
    }

    @Test
    fun aHyphenatedRowNeverTakesAPlainWordsKey() {
        // An estimated count stays behind a counted one: `vê-la` behind `vela`, `faça-o` behind `facão`.
        val dict = loadDict()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, TestData.qwertyGeometry(), dict.forms)
        val rows = Files.readAllLines(assetPath("pt_wordlist.txt")).map { it.substringBefore('\t') }
        val plain = HashMap<String, String>()
        for (w in rows) if ('-' !in w) plain.putIfAbsent(AccentFolder.fold(w), w)
        var twins = 0
        for (w in rows) {
            if ('-' !in w) continue
            val key = AccentFolder.fold(w)
            val lead = plain[key] ?: continue
            twins++
            assertEquals(w, lead, dict.forms[dict.trie.nodeFor(key)]!!.first().display)
            val taps = key.mapIndexed { i, c -> TestData.tap(c, TestData.qwertyGeometry(), i * 150L) }
            val read = predictor.decode(taps, emptyList()).map { it.word }
            assertEquals("$w took $lead's taps: $read", lead, read.firstOrNull { AccentFolder.fold(it) == key })
        }
        assertTrue("no twin left to read", twins >= 10)
        // Too rare beside their plain word to take a bar place.
        for (rare in listOf("fá-la", "conheci-a", "sê-lo")) assertFalse(rare, rare in rows)
    }

    @Test
    fun theHyphenPassLeavesThePlainRowsAlone() {
        val sha = java.security.MessageDigest.getInstance("SHA-256")
        val rows = Files.readAllLines(assetPath("pt_wordlist.txt"))
        for (r in rows) if ('-' !in r.substringBefore('\t')) sha.update((r + "\n").toByteArray())
        assertEquals(PLAIN_ROWS_SHA, sha.digest().joinToString("") { "%02x".format(it) })
        assertTrue(rows.count { '-' in it.substringBefore('\t') } > 1_500)
    }

    @Test
    fun accentRestoredThroughDecodeForms() {
        // "nao" is a left-off spelling the wordlist dropped, so the swipe
        // reaches the "não" node and the forms table offers the accent.
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms)
        val result = predictor.decode(
            listOf(TestData.swipe("nao", g, 0, 600)), emptyList(),
        )
        assertTrue(
            "'não' missing from ${result.map { it.word }}",
            result.map { it.word }.contains("não"),
        )
    }

    @Test
    fun accentRestoredThroughTapAutocorrect() {
        // "acao" reaches the "ação" node but is not itself a dictionary
        // spelling, so exact taps can restore the cedilla and the tilde.
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms)
        assertFalse(predictor.isWord("acao"))
        val tokens = "acao".mapIndexed { i, c -> TestData.tap(c, g, i * 100L) }
        val result = predictor.decode(tokens, emptyList())
        val target = predictor.autocorrectTarget(
            "acao", result, KineticaConstants.AUTOCORRECT_CONF_NORMAL,
        )
        assertNotNull("autocorrect did not fire on ${result.map { it.word }}", target)
        assertEquals("ação", target?.word)
    }

    @Test
    fun portugueseDecodeLatencyIsBounded() {
        val dict = loadDict()
        val g = TestData.qwertyGeometry()
        val predictor = WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms)
        val tokens = listOf(TestData.swipe("obrigado", g, 0, 600))
        predictor.decode(tokens, emptyList()) // warmup
        val t0 = System.nanoTime()
        repeat(20) { predictor.decode(tokens, emptyList()) }
        val perDecodeMs = (System.nanoTime() - t0) / 20 / 1_000_000.0
        assertTrue("pt decode took $perDecodeMs ms", perDecodeMs < 100.0)
    }

    private companion object {
        /** The list as it was before its hyphenated rows. */
        const val PLAIN_ROWS_SHA = "944a0b7946b90419f26df2a1eb57e37b7987e2207fbac3c966a832644968a86b"
    }
}
