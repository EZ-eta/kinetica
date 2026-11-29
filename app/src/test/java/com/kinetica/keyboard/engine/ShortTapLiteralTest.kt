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

import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A short word tapped one key off is written as the word meant, not as a rare list row.
 *
 * The English list holds subtitle junk: `kr`, `thr`, `jt`, `ut`. Two or three taps that spell one
 * filled the list with its own completions, so `or` and `the` were never read, and letters that
 * spell a word were always written as typed. Now the short buffer reads its neighbours, and the
 * letters give way to a lead scoring well above their own best reading in either language. A
 * word meant, in either language, stays.
 *
 * The board is the phone's (rows 1.17 kw apart); each tap lands part of the way toward the key
 * meant, as a thumb does. The user types the common words daily: 50 uses each.
 */
class ShortTapLiteralTest {

    private val direct = Executor { it.run() }
    private val g = TestData.qwertyGeometry(1.17f)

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

    /** What a space writes after [taps], English active and Italian resident, as the IME asks it. */
    private fun written(taps: List<TapToken>, learned: List<Pair<String, Int>> = emptyList()): String {
        val en = predictor("en", learned)
        val cap = Capture()
        val composer = WordComposer(en, direct, direct, cap)
        composer.alternatePredictor = italian
        for (t in taps) composer.onToken(t)
        val target = en.tapAutocorrect(cap.literal, cap.tentative, KineticaConstants.AUTOCORRECT_CONF_NORMAL, cap.literalScore)
        return target?.word ?: cap.literal
    }

    /**
     * [keys] tapped in turn, one per thumb: each lands [f] of the way from its key's centre
     * toward the key of [meant] at the same position.
     */
    private fun struck(keys: String, meant: String, f: Float): List<TapToken> = keys.mapIndexed { i, c ->
        val a = g.alphabet.codeOf(c)
        val b = g.alphabet.codeOf(meant[i])
        val x = g.centerX(a) + (g.centerX(b) - g.centerX(a)) * f
        val y = g.centerY(a) + (g.centerY(b) - g.centerY(a)) * f
        val t = i * 150L
        TapToken(if (i % 2 == 0) StreamId.LEFT else StreamId.RIGHT, a, x, y, false, t, t + 60)
    }

    @Test
    fun aRareRowTappedOneKeyOffWritesTheWordMeant() {
        for (f in listOf(0.3f, 0.45f)) {
            for ((keys, meant) in JUNK) {
                assertEquals("$keys for $meant at $f", meant, written(struck(keys, meant, f)))
            }
        }
    }

    @Test
    fun lettersSpellingNoWordStillTakeTheirNeighbour() {
        for (f in listOf(0.3f, 0.45f)) {
            for ((keys, meant) in NO_WORD) {
                assertEquals("$keys for $meant at $f", meant, written(struck(keys, meant, f)))
            }
        }
    }

    @Test
    fun aWordMeantIsWrittenAsTyped() {
        for (word in MEANT) {
            assertEquals(word, word, written(struck(word, word, 0f)))
        }
    }

    @Test
    fun aRareRowTheUserTypesIsWrittenAsTyped() {
        // `kg` and `ir` are rare rows, and sometimes the word: a user who types them keeps them.
        for (word in listOf("kg", "ir")) {
            assertEquals(word, word, written(struck(word, word, 0f), learned = listOf(word to 20)))
        }
    }

    private fun predictor(lang: String, learned: List<Pair<String, Int>> = emptyList()): WordPredictor {
        val path = asset("${lang}_wordlist.txt")
        assumeTrue("$lang wordlist unavailable", path != null)
        val d = Files.newBufferedReader(path!!).use { DictionaryLoader.load(it, DictionaryLoader.userWordsForMerge(learned)) }
        val counts = if (lang == "en") DAILY.associateWith { 50 } + learned else learned.toMap()
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, counts, language = lang, learnedOnly = d.learned)
    }

    private val italian: WordPredictor by lazy { predictor("it") }

    private fun asset(name: String) = listOf(
        Paths.get("src/main/assets/dictionaries/$name"),
        Paths.get("app/src/main/assets/dictionaries/$name"),
    ).firstOrNull { Files.exists(it) }

    private companion object {
        val DAILY = listOf("it", "or", "the", "is", "and", "if")

        /** Taps that spell a rare English row, and the word one key over. */
        val JUNK = listOf("kr" to "or", "thr" to "the", "jt" to "it", "ut" to "it", "os" to "is")

        /** Taps that spell no word, and the word one key over. */
        val NO_WORD = listOf("lr" to "or", "thw" to "the", "abd" to "and", "kf" to "if")

        /** Words tapped as meant, English and Italian: frequent, rare, or another language's. */
        val MEANT = listOf("it", "or", "its", "dont", "lf", "bene", "ma", "ti", "ne", "sia", "di", "le")
    }
}
