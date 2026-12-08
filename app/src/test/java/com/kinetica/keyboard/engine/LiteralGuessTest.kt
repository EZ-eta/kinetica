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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The keys a buffer that decodes nothing writes as its guess: every touch of both thumbs, by time. */
class LiteralGuessTest {

    private val g = TestData.qwertyGeometry()

    private fun guess(vararg t: InputToken) = keyLiteral(t.toList(), g.alphabet)

    /** Letters of [s] appear in [guess] in order: the keys meant are among the keys crossed. */
    private fun holdsInOrder(guess: String, s: String): Boolean {
        var i = 0
        for (c in guess) if (i < s.length && c == s[i]) i++
        return i == s.length
    }

    @Test
    fun aStrokeGuessesEveryKeyItCrossed() {
        // z to x, up across s and a to q, down across w s d f and c to v.
        assertEquals("zxsaqwsdfcv", guess(TestData.sloppySwipe("zxqv", g, 0, 700, overshootKw = 0f)))
        for (o in listOf(0.25f, 0.45f)) {
            val s = guess(TestData.sloppySwipe("zxqv", g, 0, 700, overshootKw = o))
            assertTrue("$o: $s", s.first() == 'z' && s.last() == 'v' && holdsInOrder(s, "zxqv"))
            assertTrue("$o: $s", s.zipWithNext().none { (a, b) -> a == b })
        }
    }

    @Test
    fun twoThumbsAreReadByTime() {
        // The right thumb's tap lands while the left stroke is still on `s`.
        val stroke = TestData.sloppySwipe("sd", g, 0, 200, stream = StreamId.LEFT)
        val tap = TestData.tap('p', g, 30, StreamId.RIGHT)
        assertEquals("spd", guess(stroke, tap))
        assertEquals("spd", guess(tap, stroke))
    }

    @Test
    fun aTapOnTheKeyAStrokeEndedOnIsOneLetter() {
        val stroke = TestData.sloppySwipe("kl", g, 0, 200)
        assertEquals("kl", guess(stroke, TestData.tap('l', g, 300, StreamId.LEFT)))
    }

    @Test
    fun twoTapsOnOneKeyStayADoubleLetter() {
        val taps = "hell".mapIndexed { i, c -> TestData.tap(c, g, 100L * i) }
        val stroke = TestData.sloppySwipe("op", g, 500, 200)
        assertEquals("hellop", keyLiteral(taps + stroke, g.alphabet))
    }

    @Test
    fun aKeylessApostropheIsKeptAndAForeignCodeGivesNothing() {
        val stroke = TestData.sloppySwipe("lo", g, 300, 200)
        assertEquals("o'lo", guess(TestData.tap('o', g, 0), TestData.tap('\'', g, 100), stroke))
        val foreign = TapToken(StreamId.LEFT, g.alphabet.size + 3, 0f, 0f, false, 50, 110)
        assertEquals("", guess(stroke, foreign))
    }

    /** A captured two-thumb try: `o` `'` `c` tapped, `lo` swiped, `c` `k` tapped. On the phone every decode was empty. */
    @Test
    fun aRealBufferThatDecodesNothingGuessesTheWordMeant() {
        val p = Paths.get("src/main/assets/dictionaries/en_wordlist.txt").let {
            if (Files.exists(it)) it else Paths.get("app/src/main/assets/dictionaries/en_wordlist.txt")
        }
        assumeTrue("wordlist asset not found", Files.exists(p))
        val trie = Files.newBufferedReader(p).use { DictionaryLoader.loadWordlist(it) }
        val predictor = WordPredictor(trie, BigramTable.EMPTY, g)
        val head = "tap[o,RIGHT,t=20493446] tap[',RIGHT,t=20493663] tap[c,LEFT,t=20493779] " +
            "swipe[RIGHT,t=20493894..20494157,keys=l@0-77,o@77-263,arc=1.97,n=55/4ms]"
        val whole = "$head tap[c,LEFT,t=20494131] tap[k,RIGHT,t=20494315]"
        for ((line, meant) in listOf(head to "o'clo", whole to "o'clock")) {
            val tokens = TraceReplay.tokens(line, g)
            assertEquals(meant, emptyList<String>(), predictor.decode(tokens, emptyList()).map { it.word })
            assertEquals(meant, keyLiteral(tokens, g.alphabet))
        }
    }

    @Test
    fun theComposerGuessesItsOwnBufferAndSendsNoLiteral() {
        val direct = Executor { it.run() }
        val seen = ArrayList<String>()
        val callbacks = object : WordComposer.Callbacks {
            override fun onCandidates(
                candidates: List<WordCandidate>,
                tentative: WordCandidate?,
                literal: String,
                generation: Int,
                literalScore: Float,
            ) {
                seen.add(literal)
            }
        }
        val predictor = WordPredictor(TestData.smallDictionary(), BigramTable.EMPTY, g)
        val composer = WordComposer(predictor, direct, direct, callbacks)
        composer.onToken(TestData.tap('s', g, 0, StreamId.LEFT))
        composer.onToken(TestData.sloppySwipe("om", g, 200, 200))
        // The decode's literal stays the tapped one: a buffer with a stroke sends none, so its decode is as before.
        assertEquals(listOf("s", ""), seen)
        // From `o` down to `m` the stroke crosses `k`.
        assertEquals("sokm", composer.guessLiteral())
    }
}
