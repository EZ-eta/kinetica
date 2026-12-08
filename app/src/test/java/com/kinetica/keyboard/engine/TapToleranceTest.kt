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
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Tap tolerance: a word typed with taps only reads the key straight above or below each tap.
 *
 * On the phone's board the home and bottom rows sit 1.17 kw apart, past the 1.1 kw a tap reads, so a
 * tap one row off spelled junk (`vood` written `void`). With the switch on it reaches the word meant;
 * a word typed as meant, a slip row, and any buffer with a stroke in it read as before.
 */
class TapToleranceTest {

    private val direct = Executor { it.run() }
    private val phone = TraceReplay.board(ShortTapLiteralTest.GATE_BOARD)!!.g

    private class Capture : WordComposer.Callbacks {
        var tentative: WordCandidate? = null
        var literal = ""
        var literalScore = Float.NaN

        override fun onCandidates(
            candidates: List<WordCandidate>,
            tentative: WordCandidate?,
            literal: String,
            generation: Int,
            literalScore: Float,
        ) {
            this.tentative = tentative
            this.literal = literal
            this.literalScore = literalScore
        }
    }

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    private fun predictor(lang: String): WordPredictor {
        val path = listOf(
            Paths.get("src/main/assets/dictionaries/${lang}_wordlist.txt"),
            Paths.get("app/src/main/assets/dictionaries/${lang}_wordlist.txt"),
        ).firstOrNull { Files.exists(it) }
        assumeTrue("$lang wordlist unavailable", path != null)
        val d = Files.newBufferedReader(path!!).use { DictionaryLoader.load(it) }
        return WordPredictor(d.trie, BigramTable.EMPTY, phone, d.forms, language = lang, learnedOnly = d.learned)
    }

    private val en by lazy { predictor("en") }
    private val italian by lazy { predictor("it") }

    /** [keys] tapped on their centres, one per thumb in turn. */
    private fun tapped(keys: String): List<TapToken> = keys.mapIndexed { i, c ->
        val k = phone.alphabet.codeOf(c)
        val t = i * 150L
        TapToken(if (i % 2 == 0) StreamId.LEFT else StreamId.RIGHT, k, phone.centerX(k), phone.centerY(k), false, t, t + 60)
    }

    /** What a space writes after [tokens], [active] active and the other language resident, the switch [on] or off. */
    private fun written(active: String, tokens: List<InputToken>, on: Boolean): String {
        val p = if (active == "en") en else italian
        val other = if (active == "en") italian else en
        p.tapOnly = on
        other.tapOnly = on
        val cap = Capture()
        val composer = WordComposer(p, direct, direct, cap)
        composer.alternatePredictor = other
        for (t in tokens) composer.onToken(t)
        val target = p.tapAutocorrect(cap.literal, cap.tentative, KineticaConstants.AUTOCORRECT_CONF_NORMAL, cap.literalScore)
        return target?.word ?: cap.literal
    }

    @Test
    fun aWordTappedOneRowOffIsWrittenAsMeantWithTheSwitchOn() {
        for ((lang, keys, meant) in ONE_ROW_OFF) {
            assertEquals("$keys on", meant, written(lang, tapped(keys), on = true))
            assertNotEquals("$keys off", meant, written(lang, tapped(keys), on = false))
        }
    }

    @Test
    fun aWordTappedAsMeantStaysWithTheSwitchOn() {
        for ((lang, word) in MEANT) assertEquals(word, word, written(lang, tapped(word), on = true))
    }

    @Test
    fun theSlipRowsStillReachTheRowAbove() {
        // 1.2 kw does not reach `i` from `j` (1.33 on this board): the slip reach still does.
        for ((keys, meant) in listOf("jt" to "it", "kr" to "or", "thr" to "the")) {
            assertEquals(keys, meant, written("en", tapped(keys), on = true))
        }
    }

    @Test
    fun aBufferWithAStrokeInItReadsAsBefore() {
        val stroke = listOf<InputToken>(TestData.sloppySwipe("vood", phone, 0L, 500L))
        en.tapOnly = false
        val off = en.decode(stroke, emptyList()).map { "${it.word} ${it.score}" }
        en.tapOnly = true
        assertEquals(off, en.decode(stroke, emptyList()).map { "${it.word} ${it.score}" })
        // A tap beside a stroke keeps the old reach: `v` never reads `g`, taps alone do.
        val small = WordPredictor(load("goodness\t100\nthe\t1000\n"), BigramTable.EMPTY, phone, language = "en")
        small.tapOnly = true
        val mixed = listOf(tapped("v").first(), TestData.swipe("oodness", phone, 300L, 700L))
        assertTrue(small.decode(mixed, emptyList()).none { it.word == "goodness" })
        assertTrue(small.decode(tapped("voodness"), emptyList()).any { it.word == "goodness" })
    }

    @Test
    fun theTailReadsTheTapsAsItsListDoes() {
        // The tail decodes with its list's switch, copied at each decode: `good` is the tail's alone.
        val tail = WordPredictor(load("good\t100\n"), BigramTable.EMPTY, phone, language = "en")
        val list = WordPredictor(load("the\t1000\nvoid\t10\n"), BigramTable.EMPTY, phone, language = "en", tail = tail)
        list.tapOnly = true
        assertTrue(list.decodeTiers(tapped("vood"), emptyList()).tail.any { it.word == "good" })
        list.tapOnly = false
        assertTrue(list.decodeTiers(tapped("vood"), emptyList()).tail.none { it.word == "good" })
    }

    @Test
    fun theTraceNamesTheReachWhereItFires() {
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        fun reach(keys: String, on: Boolean): Set<String> {
            lines.clear()
            en.tapOnly = on
            en.decode(tapped(keys), emptyList())
            return lines.filter { "tap tolerance" in it || "slip reach" in it }.toSet()
        }
        assertEquals(setOf("  tap tolerance r=${KineticaConstants.TAP_ONLY_RADIUS_KW}"), reach("vood", on = true))
        assertEquals(setOf("  slip reach r=${KineticaConstants.SLIP_TAP_RADIUS_KW}"), reach("jt", on = true))
        assertEquals(emptySet<String>(), reach("nust", on = false))
    }

    private fun load(rows: String) = DictionaryLoader.load(rows.reader().buffered()).trie

    private companion object {
        /** Taps one row off the word meant, straight above or below (1.17 kw), and the word. */
        val ONE_ROW_OFF = listOf(
            Triple("en", "vood", "good"),
            Triple("en", "nust", "just"),
            Triple("en", "fome", "come"),
            Triple("en", "xog", "dog"),
            Triple("en", "zome", "some"),
            Triple("it", "mavari", "magari"),
            Triple("it", "zono", "sono"),
            Triple("it", "fasa", "casa"),
            Triple("it", "vente", "gente"),
            Triple("it", "hene", "bene"),
        )

        /** Words tapped as meant, each a key straight above or below another word's. */
        val MEANT = listOf("en" to "the", "en" to "come", "en" to "just", "en" to "good", "it" to "magari", "it" to "bene", "it" to "casa")
    }
}
