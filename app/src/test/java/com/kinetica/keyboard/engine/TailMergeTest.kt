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
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The composer's merge with tails: the lists decide the lead and what commits, the tails join behind. */
class TailMergeTest {

    private val g = TestData.qwertyGeometry()
    private val direct = Executor { it.run() }

    private fun c(word: String, score: Float, lang: String, tail: Boolean = false, source: Source = Source.SWIPE, d: Float = 0.1f) =
        WordCandidate(word, score, d, 1f, 1f, -1, source, lang, tail = tail)

    private fun merged(candidates: List<WordCandidate>, tentative: WordCandidate?, reason: String = "native-lead") =
        WordComposer.Merged(candidates, tentative, 0, reason)

    private fun join(
        m: WordComposer.Merged,
        tails: List<WordCandidate>,
        literal: String = "",
        holds: Boolean = false,
        w: Map<String, Float> = emptyMap(),
        held: Int = KineticaConstants.TAIL_BAR_LIST_SLOTS,
    ) = TailTier.joinMerged(m, tails, literal, { holds }, { w[it.language] ?: 1f }, held)

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    @Test
    fun theListsLeadAndCommitStayOverStrongerTailWords() {
        val native = c("tired", 0.3f, "de")
        val m = join(merged(listOf(native, c("tried", 0.2f, "de")), native), listOf(c("tires", 0.9f, "de", tail = true)))
        assertEquals(listOf("tired", "tried", "tires"), m.candidates.map { it.word })
        assertEquals("tired", m.tentative?.word)
        assertEquals("native-lead", m.reason)
        // By score, the switch on: the tail word passes the list's second, never its lead.
        val byScore = join(merged(listOf(native, c("tried", 0.2f, "de")), native), listOf(c("tires", 0.9f, "de", tail = true)), held = 0)
        assertEquals(listOf("tired", "tires", "tried"), byScore.candidates.map { it.word })
        assertEquals("tired", byScore.tentative?.word)

        val foreign = c("verdad", 0.4f, "es")
        val f = join(merged(listOf(foreign, c("verde", 0.3f, "it")), foreign, "foreign-lead"), listOf(c("verdade", 0.8f, "it", tail = true)))
        assertEquals("verdad", f.candidates.first().word)
        assertEquals("verdad", f.tentative?.word)
    }

    @Test
    fun aMergedStrokesTailWordPassesForeignAndNativeListWordsThatDoNotFit() {
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        val lead = c("Geburtstagsfeier", 0.05f, "de", d = far)
        val rest = listOf(c("Gelegenheit", 0.049f, "de", d = far), c("relatively", 0.048f, "en", d = far),
            c("figuratively", 0.047f, "en", d = far), c("rausgekriegt", 0.046f, "de", d = far))
        val tails = listOf(c("Fernsehauftritt", 0.09f, "de", tail = true, d = 0.42f))
        val m = join(merged(listOf(lead) + rest, lead), tails)
        assertEquals(listOf("Geburtstagsfeier", "Fernsehauftritt"), m.candidates.take(2).map { it.word })
        assertEquals("Geburtstagsfeier", m.tentative?.word)
        // Tapped, the hold stands: a tap's distance is its slip charge.
        val tapped = join(merged(listOf(lead) + rest, lead), tails, literal = "geburtstagsfeier")
        assertEquals("Fernsehauftritt", tapped.candidates[5].word)
    }

    @Test
    fun aRescueOnlyListStaysPickOnlyWithTailWordsBesideIt() {
        val rescued = c("haus", 0.2f, "de", source = Source.RESCUE)
        val m = join(merged(listOf(rescued), null, "rescue-only"), listOf(c("hausen", 0.5f, "de", tail = true)))
        assertNull(m.tentative)
        assertEquals(listOf("haus", "hausen"), m.candidates.map { it.word })
    }

    @Test
    fun withNoListWordAStrokesTailHeadCommitsAndATapKeepsItsLetters() {
        val tails = listOf(c("steuerreform", 0.3f, "de", tail = true), c("steuerreformen", 0.2f, "de", tail = true))
        val stroke = join(merged(emptyList(), null, "empty"), tails)
        assertEquals("steuerreform", stroke.tentative?.word)
        assertEquals("tail-only", stroke.reason)
        val tap = join(merged(emptyList(), null, "empty"), tails, literal = "steuerref")
        assertNull(tap.tentative)
        assertEquals(listOf("steuerreform", "steuerreformen"), tap.candidates.map { it.word })
    }

    @Test
    fun aTailOnlyRescueIsPickOnlyAsAListsIs() {
        val m = join(merged(emptyList(), null, "empty"), listOf(c("steuerreform", 0.3f, "de", tail = true, source = Source.RESCUE, d = 0.9f)))
        assertNull(m.tentative)
    }

    @Test
    fun aWordTypedOutThatOnlyATailHoldsLeadsAndCommitsWithNoListWordToCommit() {
        val typed = c("Steuerreform", 0.3f, "de", tail = true, source = Source.EXACT_TAP, d = 0f)
        val m = join(merged(emptyList(), null), listOf(typed), literal = "steuerreform")
        assertEquals("Steuerreform", m.tentative?.word)
        assertEquals("tail-typed", m.reason)
        // A rescue-only list holds nothing to commit: the tail's spelling of the letters is written.
        val rescue = c("steuer", 0.4f, "de", source = Source.RESCUE)
        val held = join(merged(listOf(rescue), null, "rescue-held"), listOf(typed), literal = "steuerreform")
        assertEquals(listOf("Steuerreform", "steuer"), held.candidates.map { it.word })
        assertEquals("Steuerreform", held.tentative?.word)
        // A list lead, a fuzzy reading included, commits as before; the typed word joins behind.
        val listLead = c("steuer", 0.4f, "de", source = Source.FUZZY_TAP)
        val kept = join(merged(listOf(listLead), listLead), listOf(typed), literal = "steuerreform")
        assertEquals("steuer", kept.tentative?.word)
        assertEquals(listOf("steuer", "Steuerreform"), kept.candidates.map { it.word })
        // A list holding the key: the tail's word is offered, never written.
        val listed = join(merged(emptyList(), null), listOf(typed), literal = "steuerreform", holds = true)
        assertNull(listed.tentative)
    }

    @Test
    fun underEqualFootingATailWordNeverLeadsAListWord() {
        val lead = c("haus", 0.2f, "de")
        val lists = merged(listOf(lead, c("house", 0.1f, "en")), lead, "equal")
        val tails = listOf(c("hausen", 0.9f, "de", tail = true), c("housed", 0.5f, "en", tail = true))
        val w = mapOf("de" to 0.2f, "en" to 1f)
        val m = join(lists, tails, w = w)
        assertEquals(listOf("haus", "house", "housed", "hausen"), m.candidates.map { it.word })
        // By score times weight, the switch on, as the lists were: housed 0.5, hausen 0.18, house 0.1.
        assertEquals(listOf("haus", "housed", "hausen", "house"), join(lists, tails, w = w, held = 0).candidates.map { it.word })
    }

    @Test
    fun aTailWordTheMergeAlreadyHoldsIsOfferedOnce() {
        val lead = c("Steuerreform", 0.3f, "de")
        val m = join(merged(listOf(lead), lead), listOf(c("steuerreform", 0.9f, "de", tail = true), c("Steuerreform", 0.8f, "nl", tail = true)))
        assertEquals(listOf("Steuerreform"), m.candidates.map { it.word })
    }

    // ---- through the composer ---------------------------------------------------------

    private class Capture : WordComposer.Callbacks {
        var candidates: List<WordCandidate> = emptyList()
        var tentative: WordCandidate? = null
        override fun onCandidates(candidates: List<WordCandidate>, tentative: WordCandidate?, literal: String, generation: Int, literalScore: Float) {
            this.candidates = candidates
            this.tentative = tentative
        }
    }

    private fun predictor(list: String, tail: String?, lang: String): WordPredictor {
        val t = tail?.let {
            val d = DictionaryLoader.load(it.reader().buffered())
            WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = lang)
        }
        val d = DictionaryLoader.load(list.reader().buffered())
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = lang, tail = t)
    }

    private fun taps(word: String) = word.mapIndexed { i, ch -> TestData.tap(ch, g, i * 100L) }

    @Test
    fun theComposerJoinsBothTailsAndTheOthersLessWhatTheActiveListSpells() {
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        val cap = Capture()
        val de = predictor("tired\t100\nthe\t100000\n", "#top\t100000\ntires\t90000\n", "de")
        val composer = WordComposer(de, direct, direct, cap)
        composer.alternatePredictor = predictor("tied\t100\nthe\t100000\n", "#top\t100000\ntired\t90000\ntiers\t80000\n", "nl")
        composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
        assertEquals("tired", cap.tentative?.word)
        assertEquals("de", cap.tentative?.language)
        assertFalse(cap.candidates.first().tail)
        val tails = cap.candidates.filter { it.tail }.map { "${it.word}[${it.language}]" }
        assertTrue("tails $tails", "tires[de]" in tails && "tiers[nl]" in tails)
        // Dutch's tail `tired` is the German list's own word: offered once, as German's.
        assertEquals(1, cap.candidates.count { it.word == "tired" })
        assertTrue(lines.any { it.startsWith("tier lead=tired[de] tail=") })
    }

    @Test
    fun theOthersTailLosesWhatTheActiveListSpellsEvenOffItsCandidates() {
        val de = predictor("tired\t100\ntiers\t5\nthe\t100000\n", null, "de")
        val nl = predictor("tied\t100\n", null, "nl")
        val lead = c("tired", 0.3f, "de")
        val m = WordComposer(de, direct, direct, Capture()).mergeTiers(
            WordPredictor.Tiers(listOf(lead), emptyList()),
            WordPredictor.Tiers(emptyList(), listOf(c("tiers", 0.9f, "nl", tail = true), c("tiersen", 0.8f, "nl", tail = true))),
            "", nl,
        )
        assertEquals(listOf("tired", "tiersen"), m.candidates.map { it.word })
    }

    @Test
    fun theComposerDecodesEachTailOnItsLanguagesTailThread() {
        fun thread() = Executors.newFixedThreadPool(1) as ThreadPoolExecutor
        val tails = WordComposer.TailExecutors(thread(), thread(), thread())
        val alt = thread()
        try {
            val cap = Capture()
            val de = predictor("tired\t100\nthe\t100000\n", "#top\t100000\ntires\t90000\n", "de")
            val composer = WordComposer(de, direct, direct, cap, alt, null, tails)
            composer.alternatePredictor = predictor("tied\t100\nthe\t100000\n", "#top\t100000\ntiers\t80000\n", "nl")
            composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
            assertEquals("tired", cap.tentative?.word)
            val words = cap.candidates.filter { it.tail }.map { "${it.word}[${it.language}]" }
            assertTrue("tails $words", "tires[de]" in words && "tiers[nl]" in words)
            assertEquals(1L, (tails.active as ThreadPoolExecutor).taskCount)
            assertEquals(1L, (tails.alternate as ThreadPoolExecutor).taskCount)
            assertEquals(0L, (tails.extra as ThreadPoolExecutor).taskCount)
        } finally {
            listOf(tails.active, tails.alternate, tails.extra, alt).forEach { it.shutdownNow() }
        }
    }

    @Test
    fun theComposerHoldsTheListsFirstPageUnlessTailsGoByScore() {
        val cap = Capture()
        val de = predictor("tired\t100\ntried\t5000\ntire\t2000\nthe\t100000\n", "#top\t100000\ntires\t90000\n", "de")
        val composer = WordComposer(de, direct, direct, cap)
        composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
        val held = cap.candidates.map { it.word }
        val listed = cap.candidates.count { !it.tail }
        assertTrue("$held", cap.candidates.take(minOf(listed, 1 + KineticaConstants.TAIL_BAR_LIST_SLOTS)).none { it.tail })
        composer.clear()
        composer.tailsByScore = true
        composer.onToken(TestData.sloppySwipe("tires", g, 0L, 600L))
        assertEquals("tires", cap.candidates[1].word)
        assertEquals(held.first(), cap.candidates.first().word)
    }

    @Test
    fun theComposerCommitsAWordTypedOutThatOnlyATailHolds() {
        val cap = Capture()
        // No list reading of the letters: `tired` one key off would keep the lead.
        val composer = WordComposer(predictor("the\t100000\nzebra\t10\n", "#top\t100000\ntires\t10\n", "de"), direct, direct, cap)
        for (t in taps("tires")) composer.onToken(t)
        assertEquals("tires", cap.tentative?.word)
        assertTrue(cap.tentative!!.tail)
    }
}
