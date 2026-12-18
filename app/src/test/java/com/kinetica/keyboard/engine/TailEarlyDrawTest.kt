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

import com.kinetica.keyboard.engine.models.WordCandidate
import com.kinetica.keyboard.engine.models.WordCandidate.Source
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bar shown before the active tail is awaited: only when no tail can change its first page or the word in
 * hand, and then the tail joins the bar alone, past that page.
 */
class TailEarlyDrawTest {

    private val g = TestData.qwertyGeometry()
    private val direct = Executor { it.run() }
    private val page = KineticaConstants.TAIL_BAR_LIST_SLOTS + 1

    private fun c(word: String, score: Float, lang: String, tail: Boolean = false) =
        WordCandidate(word, score, 0.1f, 1f, 1f, -1, Source.SWIPE, lang, tail = tail)

    @Test
    fun aFixedPageIsTheJoinedPageWhateverTheTailHolds() {
        val r = Random(5)
        val langs = listOf("it", "en")
        var fixed = 0
        var moved = 0
        repeat(4000) {
            val n = r.nextInt(1, 11)
            val list = List(n) { c("w$it", r.nextFloat(), langs[r.nextInt(2)]) }.let { l ->
                if (r.nextBoolean()) l.sortedByDescending { it.score } else l
            }
            val weights = mapOf("it" to 0.5f + r.nextFloat(), "en" to 0.5f + r.nextFloat())
            val w = { x: WordCandidate -> weights[x.language] ?: 1f }
            val m = WordComposer.Merged(list, if (r.nextInt(5) == 0) null else list.firstOrNull(), 0, "test")
            val tails = List(r.nextInt(0, 12)) {
                // Some tail words spell a list word: the join drops those.
                val word = if (r.nextInt(4) == 0) "w${r.nextInt(n)}" else "t$it"
                c(word, r.nextFloat() * 2f, langs[r.nextInt(2)], tail = true)
            }
            if (!TailTier.pageFixed(m, w, KineticaConstants.TAIL_BAR_LIST_SLOTS)) {
                val joined = TailTier.joinMerged(m, tails, "", { false }, w, KineticaConstants.TAIL_BAR_LIST_SLOTS)
                if (joined.candidates.take(page) != list.take(page)) moved++
                return@repeat
            }
            fixed++
            val joined = TailTier.joinMerged(m, tails, "", { false }, w, KineticaConstants.TAIL_BAR_LIST_SLOTS)
            for (i in 0 until page) assertSame("slot $i", list[i], joined.candidates[i])
            assertSame(m.tentative, joined.tentative)
        }
        assertTrue("the property must be exercised: fixed=$fixed", fixed > 200)
        assertTrue("and refuse pages a tail moves: moved=$moved", moved > 100)
    }

    @Test
    fun theRankedListAnswersPageFixedAsItsJoinWould() {
        val r = Random(7)
        val langs = listOf("it", "en")
        val composer = WordComposer(predictor(list, tail), direct, direct, Capture())
        val counts = IntArray(2)
        repeat(4000) {
            val n = r.nextInt(1, 11)
            val l = List(n) { c("w$it", r.nextFloat(), langs[r.nextInt(2)]) }.let { x ->
                if (r.nextBoolean()) x.sortedByDescending { it.score } else x
            }
            val weights = if (r.nextBoolean()) null else mapOf("it" to 0.5f + r.nextFloat(), "en" to 0.5f + r.nextFloat())
            val ranked = composer.Ranked(WordComposer.Merged(l, l.firstOrNull(), 0, "test"), emptyList(), weights)
            val tails = List(r.nextInt(0, 4)) { k -> List(r.nextInt(0, 4)) { c("t$k$it", r.nextFloat() * 2f, langs[r.nextInt(2)], tail = true) } }
            for (held in listOf(0, KineticaConstants.TAIL_BAR_LIST_SLOTS)) {
                val fixed = ranked.pageFixed(held)
                assertEquals(ranked.join(tails, "", held).pageFixed, fixed)
                if (fixed) counts[1]++ else counts[0]++
            }
        }
        assertTrue("both answers exercised: ${counts.toList()}", counts.all { it > 200 })
    }

    /** No JVM reach decides when the early list is built, so the source is read: the answer comes first. */
    @Test
    fun theEarlyListIsBuiltOnlyAfterThePageIsKnownFixed() {
        val rel = "src/main/java/com/kinetica/keyboard/engine/WordComposer.kt"
        val path = Paths.get(rel).takeIf { Files.exists(it) } ?: Paths.get("app/$rel")
        val text = Files.newBufferedReader(path).use { it.readText() }
        val from = text.indexOf("private fun showsBeforeTail(")
        assertTrue(from >= 0)
        val body = text.substring(from, text.indexOf("\n    }\n", from))
        val asked = body.indexOf("if (!ranked.pageFixed(held)) return false")
        val built = body.indexOf("ranked.join(")
        assertTrue(body, asked >= 0 && built > asked)
    }

    @Test
    fun noPageIsFixedWhenTailsGoByScoreOrTheListIsShort() {
        val list = List(page) { c("w$it", 1f - it * 0.1f, "it") }
        val m = WordComposer.Merged(list, list.first(), 0, "test")
        assertTrue(TailTier.pageFixed(m, { 1f }, KineticaConstants.TAIL_BAR_LIST_SLOTS))
        assertFalse(TailTier.pageFixed(m, { 1f }, 0))
        assertFalse(TailTier.pageFixed(m.copy(candidates = list.take(page - 1)), { 1f }, KineticaConstants.TAIL_BAR_LIST_SLOTS))
    }

    private class Capture : WordComposer.Callbacks {
        val shown = ArrayList<List<WordCandidate>>()
        val joined = ArrayList<List<WordCandidate>>()
        var tentative: WordCandidate? = null

        override fun onCandidates(
            candidates: List<WordCandidate>,
            tentative: WordCandidate?,
            literal: String,
            generation: Int,
            literalScore: Float,
        ) {
            shown.add(candidates)
            this.tentative = tentative
        }

        override fun onTailJoined(candidates: List<WordCandidate>, generation: Int) {
            joined.add(candidates)
        }
    }

    private fun predictor(list: String, tail: String): WordPredictor {
        val t = DictionaryLoader.load(tail.reader().buffered())
        val d = DictionaryLoader.load(list.reader().buffered())
        return WordPredictor(
            d.trie, BigramTable.EMPTY, g, d.forms, language = "de",
            tail = WordPredictor(t.trie, BigramTable.EMPTY, g, t.forms, language = "de"),
        )
    }

    private val list = "tired\t100\ntried\t5000\ntire\t2000\ntier\t1500\ntries\t1200\nties\t1000\ntiers\t900\nthe\t100000\n"
    private val tail = "#top\t100000\ntires\t90000\ntiered\t500\n"

    private fun <T> withTails(block: (WordComposer.TailExecutors) -> T): T {
        fun thread(): ExecutorService = Executors.newSingleThreadExecutor()
        val tails = WordComposer.TailExecutors(thread(), thread(), thread())
        try {
            return block(tails)
        } finally {
            listOf(tails.active, tails.alternate, tails.extra).forEach { it.shutdownNow() }
        }
    }

    @Test
    fun aListOfAFullPageIsShownBeforeItsTailAndTheTailJoinsTheBarAlone() = withTails { tails ->
        val cap = Capture()
        val composer = WordComposer(predictor(list, tail), direct, direct, cap, null, null, tails)
        composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
        assertEquals("one delivery to the editor", 1, cap.shown.size)
        assertEquals("then the tail, to the bar alone", 1, cap.joined.size)
        val early = cap.shown.single()
        val late = cap.joined.single()
        assertTrue(early.none { it.tail })
        assertTrue("$late", late.any { it.tail && it.word == "tires" })
        assertEquals(early.take(page).map { it.word }, late.take(page).map { it.word })
        // The same list waited for: the page and the word in hand are the ones shown early.
        val waited = Capture()
        val composer2 = WordComposer(predictor(list, tail), direct, direct, waited)
        composer2.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
        assertTrue(waited.joined.isEmpty())
        assertEquals(waited.shown.single().map { it.word }, late.map { it.word })
        assertEquals(waited.tentative?.word, cap.tentative?.word)
    }

    @Test
    fun underFollowTheBarComesBeforeTheActiveTailToo() = withTails { tails ->
        val cap = Capture()
        val alt = Executors.newSingleThreadExecutor()
        try {
            val composer = WordComposer(predictor(list, tail), direct, direct, cap, alt, null, tails)
            val en = DictionaryLoader.load("tired\t300\ntried\t200\ntire\t100\nthe\t100000\n".reader().buffered())
            composer.alternatePredictor = WordPredictor(en.trie, BigramTable.EMPTY, g, en.forms, language = "en")
            composer.languageWeights = mapOf("de" to 1f, "en" to 0.6f)
            composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
            assertEquals(1, cap.shown.size)
            assertEquals("then the tail, to the bar alone", 1, cap.joined.size)
        } finally {
            alt.shutdownNow()
        }
    }

    @Test
    fun withTailsByScoreTheBarWaitsForTheTail() = withTails { tails ->
        val cap = Capture()
        val composer = WordComposer(predictor(list, tail), direct, direct, cap, null, null, tails)
        composer.tailsByScore = true
        composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
        assertTrue(cap.joined.isEmpty())
        assertTrue(cap.shown.single().any { it.tail })
    }
}
