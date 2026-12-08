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

import com.kinetica.keyboard.engine.TapCalibration.LabelledTap
import com.kinetica.keyboard.engine.models.InputToken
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
 * A calibrated tap on the phone's board with the real English list. The right thumb lands 0.25 kw
 * low as a habit (S8's calibration card read 0.19-0.25); a slip 0.65 kw low is on the row below,
 * so raw the word is another one, and through the fit it is the word meant.
 */
class CalibratedTapGoldenTest {

    private val direct = Executor { it.run() }
    private val phone = TraceReplay.board(ShortTapLiteralTest.GATE_BOARD)!!.g
    private val mid = 5.0f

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

    private val en by lazy {
        val path = listOf(
            Paths.get("src/main/assets/dictionaries/en_wordlist.txt"),
            Paths.get("app/src/main/assets/dictionaries/en_wordlist.txt"),
        ).firstOrNull { Files.exists(it) }
        assumeTrue("en wordlist unavailable", path != null)
        val d = Files.newBufferedReader(path!!).use { DictionaryLoader.load(it) }
        WordPredictor(d.trie, BigramTable.EMPTY, phone, d.forms, language = "en", learnedOnly = d.learned)
    }

    private fun right(k: Int) = phone.centerX(k) >= mid

    /** The habit: every right-thumb key 0.25 kw low, six taps each; the left thumb on its centres. */
    private val fit by lazy {
        TapCalibration.fit(
            (0 until phone.letterCount).filter { phone.hasKey(it) }.flatMap { k ->
                val s = if (right(k)) StreamId.RIGHT else StreamId.LEFT
                val dy = if (right(k)) 0.25f else 0f
                (0 until 6).map { i -> LabelledTap(s, phone.centerX(k), phone.centerY(k) + dy, k, i) }
            },
            phone,
        )
    }

    /**
     * [word] tapped, the right thumb [lowKw] below each key's centre; each tap's letter chosen as
     * `GestureStream.finish` does: the key under the touch, through [fit] when one is given.
     */
    private fun tapped(word: String, lowKw: Float, fit: TapCalibration.Fit?): List<InputToken> = word.mapIndexed { i, c ->
        val k = phone.alphabet.codeOf(c)
        val s = if (right(k)) StreamId.RIGHT else StreamId.LEFT
        val x = phone.centerX(k)
        val y = phone.centerY(k) + if (right(k)) lowKw else 0f
        val down = phone.keyAt(x, y).takeIf { it >= 0 } ?: phone.letterNear(x, y)
        val t = i * 150L
        TapToken(s, TapCalibration.tapCode(fit, s, x, y, down, phone), x, y, false, t, t + 60)
    }

    /** What a space writes after [tokens]. */
    private fun written(tokens: List<InputToken>): String {
        val cap = Capture()
        val composer = WordComposer(en, direct, direct, cap)
        for (t in tokens) composer.onToken(t)
        val target = en.tapAutocorrect(cap.literal, cap.tentative, KineticaConstants.AUTOCORRECT_CONF_NORMAL, cap.literalScore)
        return target?.word ?: cap.literal
    }

    @Test
    fun aRightThumbSlipBelowReadsAnotherWordRawAndTheWordMeantCalibrated() {
        for ((word, raw) in listOf("good" to "gold", "yes" to "he's", "you" to "hlj")) {
            assertEquals("$word raw", raw, written(tapped(word, 0.65f, fit = null)))
            assertEquals("$word calibrated", word, written(tapped(word, 0.65f, fit)))
        }
    }

    @Test
    fun aWordTappedOnItsHabitOrOnTheLeftReadsTheSameEitherWay() {
        for (word in listOf("good", "yes", "were", "start")) {
            assertEquals(word, written(tapped(word, 0.25f, fit = null)))
            assertEquals(word, written(tapped(word, 0.25f, fit)))
        }
    }
}
