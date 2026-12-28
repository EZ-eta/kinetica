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

import com.kinetica.keyboard.ime.heldByResidents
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
 * European Portuguese real-asset goldens: load within the memory budget, Portugal's words on
 * swipes, the 1990 spellings in place of the old ones, accents restored, a latency bound, and
 * both Portuguese lists resident at once. Golden words were measured first on this list; every
 * one leads its swipe at every overshoot value. Left out: `casa` loses to `cada` at 0.5 kw.
 *
 * Read off disk, so a fail-first check here needs `--no-build-cache`.
 */
class EuropeanPortugueseDictionaryTest {

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private fun load(lang: String): LoadedDictionary {
        val p = assetPath("${lang}_wordlist.txt")
        assumeTrue("$lang wordlist asset not found", Files.exists(p))
        return Files.newBufferedReader(p).use { DictionaryLoader.load(it) }
    }

    private val g = TestData.qwertyGeometry()

    private fun predictor(lang: String): WordPredictor {
        val d = load(lang)
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = lang)
    }

    @Test
    fun europeanPortugueseDictionaryLoadsWithinMemoryBudget() {
        val dict = load("pt_pt")
        assertTrue("word count ${dict.trie.wordCount}", dict.trie.wordCount >= 30_000)
        assertTrue("trie bytes ${dict.trie.sizeBytes()}", dict.trie.sizeBytes() < 4 * 1024 * 1024)
        for (w in listOf("não", "equipa", "comboio", "telemóvel", "autocarro", "rapariga", "facto")) {
            assertTrue("missing $w", dict.trie.contains(AccentFolder.fold(w)))
        }
        assertTrue("forms table empty", dict.forms.isNotEmpty())
    }

    @Test
    fun europeanPortugueseBigramsLoadAndBoost() {
        val dict = load("pt_pt")
        val p = assetPath("pt_pt_bigrams.txt")
        assumeTrue("pt_pt bigram asset not found", Files.exists(p))
        val table = Files.newBufferedReader(p).use { DictionaryLoader.loadBigrams(it, dict.trie) }
        // Tatoeba's Portuguese fills the generator's 100k cap.
        assertTrue("bigram count ${table.size}", table.size > 90_000)
        assertTrue("table bytes ${table.sizeBytes()}", table.sizeBytes() < 4 * 1024 * 1024)
        val boost = table.multiplier(dict.trie.nodeFor("muito"), dict.trie.nodeFor("obrigado"))
        val share = (boost - 1f) / KineticaConstants.BIGRAM_BOOST_MAX
        assertTrue("muito->obrigado boost $boost, share $share of the cap", share > 0.5f)
    }

    @Test
    fun theReformedSpellingIsTheWordAndThePronouncedConsonantStays() {
        val p = predictor("pt_pt")
        // Moved to the 1990 spelling, counts summed.
        for (old in listOf("acção", "óptimo", "actual", "director", "projecto", "exactamente")) {
            assertFalse("$old is still a word", p.isWord(old))
        }
        for (w in listOf("ação", "ótimo", "atual", "diretor", "projeto", "exatamente")) assertTrue("$w missing", p.isWord(w))
        // Portugal says the c; and without it pacto, apto would be other words.
        for (w in listOf("facto", "contacto", "fato", "pacto", "pato", "apto", "carácter")) {
            assertTrue("$w missing", p.isWord(w))
        }
    }

    @Test
    fun commonEuropeanPortugueseSwipesDecodeTop1() {
        val predictor = predictor("pt_pt")
        val words = mapOf(
            "obrigado" to "obrigado",
            "equipa" to "equipa",
            "rapariga" to "rapariga",
            "miudo" to "miúdo",
            "facto" to "facto",
            "contacto" to "contacto",
            "comboio" to "comboio",
            "telemovel" to "telemóvel",
            "autocarro" to "autocarro",
            "tambem" to "também",
            "entao" to "então",
            "voce" to "você",
            "otimo" to "ótimo",
            "fixe" to "fixe",
        )
        for ((folded, expected) in words) {
            for (overshoot in listOf(0f, 0.25f, 0.4f, 0.5f)) {
                val token = if (overshoot == 0f) {
                    TestData.swipe(folded, g, 0, 100L * folded.length)
                } else {
                    TestData.sloppySwipe(folded, g, 0, 100L * folded.length, overshootKw = overshoot)
                }
                val result = predictor.decode(listOf(token), emptyList())
                assertTrue("'$expected' ($overshoot) produced no candidates", result.isNotEmpty())
                assertEquals("'$expected' ($overshoot) lost top-1 to ${result[0].word}", expected, result[0].word)
            }
        }
    }

    @Test
    fun hyphenatedWordsDecodeWithTheirHyphen() {
        // The list's hyphenated rows (`generate_assets.py --hyphen-rows`): stroked as their
        // letters, written with the hyphen. Each leads at every overshoot value; measured first,
        // `cala-te` reads `calhar` (the doubled key, not the hyphen).
        val predictor = predictor("pt_pt")
        val words = mapOf(
            "dizme" to "diz-me",
            "dame" to "dá-me",
            "sintome" to "sinto-me",
            "deixame" to "deixa-me",
            "pequenoalmoco" to "pequeno-almoço",
            "fimdesemana" to "fim-de-semana",
            "bemvindo" to "bem-vindo",
            "segundafeira" to "segunda-feira",
            "fazelo" to "fazê-lo",
        )
        for ((folded, expected) in words) {
            for (overshoot in listOf(0f, 0.25f, 0.4f, 0.5f)) {
                val token = if (overshoot == 0f) {
                    TestData.swipe(folded, g, 0, 100L * folded.length)
                } else {
                    TestData.sloppySwipe(folded, g, 0, 100L * folded.length, overshootKw = overshoot)
                }
                val result = predictor.decode(listOf(token), emptyList())
                assertTrue("'$expected' ($overshoot) produced no candidates", result.isNotEmpty())
                assertEquals("'$expected' ($overshoot) lost top-1 to ${result[0].word}", expected, result[0].word)
            }
        }
        assertFalse("the key is a word", predictor.isWord("dizme"))
        // A plain word keeps its key; the `disseste` typo class is not on it.
        val dict = load("pt_pt")
        // Two real words on one key, in the subtitles' order (25 525 against 2 586).
        assertEquals(listOf("lembras-te", "lembraste"), dict.forms[dict.trie.nodeFor("lembraste")]?.map { it.display })
        val shown = dict.forms[dict.trie.nodeFor("disseste")]?.map { it.display } ?: listOf("disseste")
        assertEquals(listOf("disseste"), shown)
        val rows = Files.readAllLines(assetPath("pt_pt_wordlist.txt")).map { it.substringBefore('\t') }.toHashSet()
        for (typo in listOf("disses-te", "ouvis-te", "percebes-te")) assertFalse("$typo kept", typo in rows)
    }

    @Test
    fun accentRestoredThroughDecodeForms() {
        // "nao" is a left-off spelling the wordlist dropped.
        val predictor = predictor("pt_pt")
        assertFalse(predictor.isWord("nao"))
        val result = predictor.decode(listOf(TestData.swipe("nao", g, 0, 600)), emptyList())
        assertTrue("'não' missing from ${result.map { it.word }}", result.map { it.word }.contains("não"))
    }

    @Test
    fun accentRestoredThroughTapAutocorrect() {
        // "acao" reaches the "ação" node, now the only spelling of the word.
        val predictor = predictor("pt_pt")
        assertFalse(predictor.isWord("acao"))
        val tokens = "acao".mapIndexed { i, c -> TestData.tap(c, g, i * 100L) }
        val result = predictor.decode(tokens, emptyList())
        val target = predictor.autocorrectTarget("acao", result, KineticaConstants.AUTOCORRECT_CONF_NORMAL)
        assertNotNull("autocorrect did not fire on ${result.map { it.word }}", target)
        assertEquals("ação", target?.word)
    }

    @Test
    fun bothPortugueseListsFileAWordByTheOneThatWritesItMore() {
        // Both enabled: a word both lists hold goes where it is commoner, past the margin.
        val br = predictor("pt")
        val pp = predictor("pt_pt")
        val residents = listOf(br to "pt", pp to "pt_pt")
        val langs = listOf("pt", "pt_pt")
        val expected = mapOf("você" to "pt", "equipe" to "pt", "ônibus" to "pt", "equipa" to "pt_pt", "autocarro" to "pt_pt", "rapariga" to "pt_pt")
        for ((word, lang) in expected) {
            val held = heldByResidents(word, residents, listsOnly = true)
            assertEquals("$word held $held", setOf("pt", "pt_pt"), held.keys)
            assertEquals("$word held $held", lang, SharedWordFiling().languageFor(held, "pt", langs))
        }
        // Each list decodes its own word for the same idea.
        assertEquals("equipa", pp.decode(listOf(TestData.swipe("equipa", g, 0, 600)), emptyList())[0].word)
        assertEquals("equipe", br.decode(listOf(TestData.swipe("equipe", g, 0, 600)), emptyList())[0].word)
    }

    @Test
    fun europeanPortugueseDecodeLatencyIsBounded() {
        val predictor = predictor("pt_pt")
        val tokens = listOf(TestData.swipe("obrigado", g, 0, 600))
        predictor.decode(tokens, emptyList()) // warmup
        val t0 = System.nanoTime()
        repeat(20) { predictor.decode(tokens, emptyList()) }
        val perDecodeMs = (System.nanoTime() - t0) / 20 / 1_000_000.0
        assertTrue("pt_pt decode took $perDecodeMs ms", perDecodeMs < 100.0)
    }
}
