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

import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.WordCandidate
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Follow with three lists: a tapped word reads the third as it reads the second. Behind Italian and English,
 * German `Vollständigkeit` typed out key by key was written `vollstandigkeit`.
 */
class ThirdLanguageTapTest {

    private val g = TestData.qwertyGeometry()
    private val direct = Executor { it.run() }
    private val pools = ArrayList<ExecutorService>()

    private class Last : WordComposer.Callbacks {
        var candidates: List<WordCandidate> = emptyList()
        var tentative: WordCandidate? = null
        var literalScore = Float.NaN
        override fun onCandidates(
            candidates: List<WordCandidate>,
            tentative: WordCandidate?,
            literal: String,
            generation: Int,
            literalScore: Float,
        ) {
            this.candidates = candidates
            this.tentative = tentative
            this.literalScore = literalScore
        }
    }

    @After
    fun shut() {
        for (p in pools) p.shutdownNow()
    }

    private fun asset(name: String): Path =
        listOf(Paths.get("src/main/assets/dictionaries/$name"), Paths.get("app/src/main/assets/dictionaries/$name"))
            .firstOrNull { Files.exists(it) } ?: Paths.get("app/src/main/assets/dictionaries/$name")

    private fun predictor(lang: String): WordPredictor {
        val p = asset("${lang}_wordlist.txt")
        assumeTrue("$lang wordlist asset not found", Files.exists(p))
        val d = Files.newBufferedReader(p).use { DictionaryLoader.load(it) }
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = lang, tail = TailAssets.predictor(lang, g))
    }

    private val italian by lazy { predictor("it") }
    private val english by lazy { predictor("en") }
    private val german by lazy { predictor("de") }

    private fun pool(): ExecutorService = Executors.newSingleThreadExecutor().also { pools.add(it) }

    private fun taps(word: String): List<InputToken> =
        word.mapIndexed { i, ch -> TestData.tap(ch, g, 1_000L + 180L * i, if (i % 2 == 0) StreamId.LEFT else StreamId.RIGHT) }

    /** One decode of [word] tapped out, Italian active, English second, German third when [third]. */
    private fun decode(word: String, third: Boolean, beside: Boolean = false): Last {
        val last = Last()
        val c = WordComposer(
            italian, direct, direct, last,
            alternateExecutor = if (beside) pool() else null,
            extraExecutor = if (beside) pool() else null,
        )
        c.alternatePredictor = english
        c.extraPredictor = if (third) german else null
        c.languageWeights = if (third) mapOf("it" to 1f, "en" to 1f, "de" to 1f) else mapOf("it" to 1f, "en" to 1f)
        c.seed(taps(word))
        return last
    }

    @Test
    fun aGermanWordTappedOutBehindItalianAndEnglishLeadsInItsOwnSpelling() {
        assumeTrue("de tail asset not found", TailAssets.path("de") != null)
        for (beside in listOf(false, true)) {
            val got = decode("vollstandigkeit", third = true, beside = beside)
            assertEquals("beside=$beside", "Vollständigkeit", got.tentative?.word)
            assertEquals("de", got.tentative?.language)
        }
    }

    @Test
    fun withTwoListsTheGermanWordIsNotRead() {
        assumeTrue("de tail asset not found", TailAssets.path("de") != null)
        val got = decode("vollstandigkeit", third = false)
        assertNull(got.tentative)
        assertTrue(got.candidates.none { it.language == "de" })
    }

    @Test
    fun aGermanListWordTappedWithoutItsUmlautIsOfferedAndTheTapsKeepTheirLetters() {
        val got = decode("madchen", third = true)
        assertTrue(got.candidates.map { it.word }.toString(), got.candidates.any { it.word == "Mädchen" && it.language == "de" })
        // The active list reads nothing here, and a tapped word another list explains keeps its letters.
        assertNotEquals("Mädchen", got.tentative?.word)
    }

    @Test
    fun italianTappedWordsKeepTheirLeadWithGermanThird() {
        for (word in listOf("casa", "come", "anche", "sono", "grazie")) {
            val two = decode(word, third = false)
            val three = decode(word, third = true)
            assertEquals(word, two.tentative?.word)
            assertEquals(word, three.tentative?.word)
        }
    }

    @Test
    fun aSpellingTheThirdListAlsoHoldsIsScoredThereToo() {
        // Italian holds these, so the merge drops German's reading; the letters' own score must still see it.
        fun own(p: WordPredictor, word: String, beam: Boolean) =
            p.decodeTiers(taps(word), emptyList(), beam = beam).list.firstOrNull { it.word == word }?.score ?: 0f
        val word = listOf("alle", "da", "die", "so", "man").firstOrNull { w ->
            own(german, w, false) > maxOf(own(italian, w, true), own(english, w, false)) && own(italian, w, true) > 0f
        }
        assumeTrue("no shared spelling German reads highest", word != null)
        assertEquals(own(german, word!!, false), decode(word, third = true).literalScore, 1e-6f)
    }
}
