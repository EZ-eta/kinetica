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

import java.io.BufferedReader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryMergerTest {

    private fun reader(s: String): BufferedReader = BufferedReader(StringReader(s))

    private val primary = listOf("the" to 1_000_000, "of" to 500_000, "cat" to 100)

    @Test
    fun mergesNewWordsOntoPrimaryScale() {
        val aosp = """
            dictionary=main:en_us,locale=en_US,date=1414726260,version=54
             word=the,f=222
             word=hello,f=255
             word=zyxwvut,f=0
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "en")
        // "the" is already primary: not double-added.
        assertEquals(1_000_000, result.rows.first { it.first == "the" }.second)
        // f=255 de-quantizes to the primary maximum.
        assertEquals(1_000_000, result.rows.first { it.first == "hello" }.second)
        // f=0 de-quantizes to 1.
        assertEquals(1, result.rows.first { it.first == "zyxwvut" }.second)
        assertEquals(2, result.added)
        assertEquals(3, result.aospParsed)
        // Sorted by count descending.
        for (i in 1 until result.rows.size) {
            assertTrue(result.rows[i - 1].second >= result.rows[i].second)
        }
    }

    @Test
    fun dropsFlaggedAndMalformedEntries() {
        val aosp = """
             word=asap,f=100,flags=abbreviation
             word=badword,f=100,possibly_offensive=true
             word=verylongwordthatgoesonandon,f=100
             word=émigré,f=100
             word=fine,f=100
             not_a_word_line=1
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "en")
        val words = result.rows.map { it.first }
        assertFalse(words.contains("asap"))
        assertFalse(words.contains("badword"))
        assertFalse(words.contains("verylongwordthatgoesonandon"))
        // Accented forms are rejected for en but pass the it pattern.
        assertFalse(words.contains("émigré"))
        assertTrue(words.contains("fine"))
        assertEquals(1, result.added)
    }

    @Test
    fun italianPatternAdmitsAccentedVowels() {
        val aosp = """
             word=perché,f=200
             word=ciò,f=180
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "it")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("perché"))
        assertTrue(words.contains("ciò"))
    }

    @Test
    fun spanishPatternAdmitsAccentedWords() {
        val aosp = """
             word=señal,f=200
             word=también,f=180
             word=città,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "es")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("señal"))
        assertTrue(words.contains("también"))
        // Grave accents are not Spanish orthography: filtered on import.
        assertFalse(words.contains("città"))
    }

    @Test
    fun polishPatternAdmitsAccentedWords() {
        val aosp = """
             word=zażółć,f=200
             word=gęślą,f=180
             word=jaźń,f=170
             word=señal,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "pl")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("zażółć"))
        assertTrue(words.contains("gęślą"))
        assertTrue(words.contains("jaźń"))
        // Ñ is not Polish orthography: filtered on import.
        assertFalse(words.contains("señal"))
    }

    @Test
    fun czechPatternAdmitsAccentedWords() {
        val aosp = """
             word=příliš,f=200
             word=žluťoučký,f=180
             word=kůň,f=170
             word=zażółć,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "cs")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("příliš"))
        assertTrue(words.contains("žluťoučký"))
        assertTrue(words.contains("kůň"))
        // Polish-only letters are not Czech orthography: filtered on import.
        assertFalse(words.contains("zażółć"))
    }

    @Test
    fun dutchPatternAdmitsAccentedWords() {
        val aosp = """
             word=efficiënt,f=200
             word=café,f=180
             word=žluťoučký,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "nl")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("efficiënt"))
        assertTrue(words.contains("café"))
        // Czech carons are not Dutch orthography: filtered on import.
        assertFalse(words.contains("žluťoučký"))
    }

    @Test
    fun germanPatternAdmitsUmlautsAndEszett() {
        val aosp = """
             word=möglich,f=200
             word=größe,f=180
             word=während,f=170
             word=señal,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "de")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("möglich"))
        assertTrue(words.contains("größe"))
        assertTrue(words.contains("während"))
        // Ñ is not German orthography: filtered on import.
        assertFalse(words.contains("señal"))
    }

    @Test
    fun frenchPatternAdmitsAccentsAndTheOeLigature() {
        val aosp = """
             word=réalité,f=200
             word=sœur,f=180
             word=être,f=170
             word=zażółć,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "fr")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("réalité"))
        assertTrue(words.contains("sœur"))
        assertTrue(words.contains("être"))
        // Polish letters are not French orthography: filtered on import.
        assertFalse(words.contains("zażółć"))
    }

    @Test
    fun norwegianPatternAdmitsItsOwnThreeLetters() {
        val aosp = """
             word=være,f=200
             word=støtte,f=180
             word=måte,f=170
             word=größe,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "no")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("være"))
        assertTrue(words.contains("støtte"))
        assertTrue(words.contains("måte"))
        // Eszett is not Norwegian orthography: filtered on import.
        assertFalse(words.contains("größe"))
    }

    @Test
    fun romanianPatternAdmitsAccentedWords() {
        val aosp = """
             word=mașină,f=200
             word=țară,f=180
             word=câine,f=170
             word=señal,f=150
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "ro")
        val words = result.rows.map { it.first }
        assertTrue(words.contains("mașină"))
        assertTrue(words.contains("țară"))
        assertTrue(words.contains("câine"))
        // Ñ is not Romanian orthography: filtered on import.
        assertFalse(words.contains("señal"))
    }

    @Test
    fun portuguesePatternAdmitsAccentedWords() {
        val aosp = """
             word=coração,f=200
             word=você,f=180
             word=pôr,f=170
             word=señal,f=150
        """.trimIndent()
        for (lang in listOf("pt", "pt_pt")) {
            val result = DictionaryMerger.merge(primary, reader(aosp), lang)
            val words = result.rows.map { it.first }
            assertTrue(lang, words.contains("coração"))
            assertTrue(lang, words.contains("você"))
            assertTrue(lang, words.contains("pôr"))
            // Ñ is not Portuguese orthography: filtered on import.
            assertFalse(lang, words.contains("señal"))
        }
    }

    @Test
    fun readPrimaryParsesTabSeparatedRows() {
        val rows = DictionaryMerger.readPrimary(reader("the\t1000\nbroken line\nof\t500\n"))
        assertEquals(listOf("the" to 1000, "of" to 500), rows)
    }

    @Test
    fun anImportDoesNotBringBackALeftOffAccent() {
        // AOSP's Italian list holds `perche` and `cosi`, which the bundled list drops as
        // spellings with the accents left off.
        val italian = listOf("perché" to 900_000, "così" to 700_000, "e" to 5_000_000, "è" to 2_000_000, "pane" to 1_000)
        val aosp = """
             word=perche,f=80
             word=cosi,f=115
             word=pancetta,f=90
        """.trimIndent()
        val words = DictionaryMerger.merge(italian, reader(aosp), "it").rows.map { it.first }
        assertFalse("perche" in words)
        assertFalse("cosi" in words)
        assertTrue("pancetta" in words)
        // A real pair's plain spelling is in the bundled list already, so it is not this case.
        assertFalse(DictionaryMerger.leavesAccentsOff("e", setOf("e", "è"), setOf("e")))
    }

    @Test
    fun anImportKeepsItsStrongestAdditionsUpToTheCap() {
        // Out of frequency order, as a list may be: the cap keeps the three strongest, not the
        // first three, and a tie keeps the word seen first.
        val aosp = """
             word=weak,f=10
             word=strong,f=250
             word=tiefirst,f=120
             word=middle,f=200
             word=tiesecond,f=120
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "en", maxAdded = 3)
        val words = result.rows.map { it.first }
        assertTrue("strong" in words)
        assertTrue("middle" in words)
        assertTrue("tiefirst" in words)
        assertFalse("tiesecond" in words)
        assertFalse("weak" in words)
        assertEquals(3, result.added)
        assertEquals(2, result.dropped)
        assertEquals(5, result.aospParsed)
        // Every bundled row stays, at its own count.
        for ((w, c) in primary) assertEquals(c, result.rows.first { it.first == w }.second)
        assertEquals(primary.size + 3, result.rows.size)
    }

    @Test
    fun aCapOfZeroKeepsTheBundledListAlone() {
        val aosp = """
             word=hello,f=255
             word=world,f=200
        """.trimIndent()
        val result = DictionaryMerger.merge(primary, reader(aosp), "en", maxAdded = 0)
        assertEquals(primary.sortedByDescending { it.second }, result.rows)
        assertEquals(0, result.added)
        assertEquals(2, result.dropped)
    }
}
