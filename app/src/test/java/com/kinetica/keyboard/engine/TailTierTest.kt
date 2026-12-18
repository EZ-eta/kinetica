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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The tail decoded beside its list: the list's lead stays; with none, a word typed out that only the tail holds leads. */
class TailTierTest {

    private val g = TestData.qwertyGeometry()

    private fun predictor(list: String, tail: String?, lang: String = "de"): WordPredictor {
        val t = tail?.let {
            val d = DictionaryLoader.load(it.reader().buffered())
            WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = lang)
        }
        val d = DictionaryLoader.load(list.reader().buffered())
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = lang, tail = t)
    }

    private fun taps(word: String) = word.mapIndexed { i, c -> TestData.tap(c, g, i * 100L) }

    private fun swipe(word: String) = listOf(TestData.sloppySwipe(word, g, 0L, 600L))

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    @Test
    fun theListsLeadStaysOverAStrongerTailWord() {
        val p = predictor("tired\t100\nthe\t100000\n", "#top\t100000\ntires\t90000\n")
        val tiers = p.decodeTiers(swipe("tires"), emptyList())
        val lead = tiers.list.first()
        val tail = tiers.tail.first { it.word == "tires" }
        assertTrue("tail ${tail.score} over lead ${lead.score}", tail.score > lead.score)
        val joined = p.decode(swipe("tires"), emptyList())
        assertEquals(lead.word, joined.first().word)
        assertFalse(joined.first().tail)
        val tires = joined.single { it.word == "tires" }
        assertTrue(tires.tail)
        assertEquals("de", tires.language)
        // By score, the switch on: the tail's word next to the lead.
        assertEquals("tires", TailTier.join(tiers.list, tiers.tail, "", { false }, held = 0)[1].word)
    }

    @Test
    fun aTailWordCountsAsAWordWhereAWordTypedOutDoes() {
        val p = predictor("haus\t100\nHaus\t5000\n", "#top\t5000\nSteuerreform\t50\nfernsehen\t40\n")
        // As the list reads its own: `steuerreform` is the noun's key, not its spelling, unless case is aside.
        assertFalse(p.holdsInTail("steuerreform", ignoringCase = false))
        assertTrue(p.holdsInTail("steuerreform", ignoringCase = true))
        assertTrue(p.holdsInTail("fernsehen", ignoringCase = false))
        assertFalse(p.holdsInTail("haus", ignoringCase = true))
        assertFalse(predictor("haus\t100\n", null).holdsInTail("haus", ignoringCase = true))
    }

    @Test
    fun theTailsWordsJoinTheRestByScoreWithTheSwitchOn() {
        val p = predictor("tired\t100\ntried\t5000\ntire\t2000\nthe\t100000\n", "#top\t100000\ntires\t3000\ntiers\t10\n")
        val tiers = p.decodeTiers(swipe("tires"), emptyList())
        val rest = TailTier.join(tiers.list, tiers.tail, "", { false }, held = 0).drop(1)
        assertEquals(rest.sortedByDescending { it.score }.map { it.word }, rest.map { it.word })
        assertTrue(rest.any { it.tail } && rest.any { !it.tail })
    }

    @Test
    fun theListsNextWordsComeBeforeAnyTailWord() {
        val p = predictor("tired\t100\ntried\t5000\ntire\t2000\nthe\t100000\n", "#top\t100000\ntires\t3000\ntiers\t10\n")
        val joined = p.decode(swipe("tires"), emptyList())
        val listed = joined.count { !it.tail }
        // Every list word first, up to the held places past the lead, then the tail's, each part by score.
        assertTrue(joined.take(minOf(listed, 1 + KineticaConstants.TAIL_BAR_LIST_SLOTS)).none { it.tail })
        assertTrue(joined.any { it.tail })
        val tails = joined.filter { it.tail }
        assertEquals(tails.sortedByDescending { it.score }, tails)
    }

    @Test
    fun theListKeepsTheFirstPageAndATailWordNeverPushesAListWordOff() {
        val list = (1..10).map { candidate("list$it", 0.5f - it * 0.01f, tail = false) }
        val tail = (1..10).map { candidate("tail$it", 0.9f - it * 0.01f, tail = true) }
        val joined = TailTier.join(list, tail, "", { false })
        // The lead and the list's next four fill the first page; five tail words follow, then the list's rest.
        assertEquals((1..5).map { "list$it" }, joined.take(5).map { it.word })
        assertEquals((1..5).map { "tail$it" }, joined.subList(5, 10).map { it.word })
        assertEquals((6..10).map { "list$it" }, joined.drop(10).map { it.word })
        // By score, the switch on: nine places past the lead to tail words; the list's nine follow.
        val byScore = TailTier.join(list, tail, "", { false }, held = 0)
        assertEquals("list1", byScore.first().word)
        assertEquals((1..9).map { "tail$it" }, byScore.subList(1, 10).map { it.word })
        assertEquals((2..10).map { "list$it" }, byScore.drop(10).map { it.word })
    }

    @Test
    fun withNothingFromTheListTheTailLeads() {
        val p = predictor("van\t100000\nmax\t50000\n", "#top\t100000\ntires\t50\n")
        val tiers = p.decodeTiers(swipe("tires"), emptyList())
        assertTrue("list ${tiers.list.map { it.word to it.source }}", tiers.list.isEmpty())
        val joined = p.decode(swipe("tires"), emptyList())
        assertEquals("tires", joined.first().word)
        assertTrue(joined.first().tail)
    }

    @Test
    fun aWordTypedOutThatOnlyTheTailHoldsLeadsWhereNoListReadsIt() {
        val p = predictor("the\t100000\nzebra\t10\n", "#top\t100000\ntires\t1000\n")
        assertTrue(p.decodeTiers(taps("tires"), emptyList()).list.isEmpty())
        val joined = p.decode(taps("tires"), emptyList())
        assertEquals("tires", joined.first().word)
        assertTrue(joined.first().tail)
    }

    @Test
    fun aListWordOnOfferKeepsTheLeadOverAWordTypedOut() {
        // A reading one key off: `tires` typed, `tired` offered. Junk tail rows spell such slips (`pk`, `rer`).
        val p = predictor("tired\t3000\nthe\t100000\n", "#top\t100000\ntires\t1000\n")
        assertEquals("tired", p.decodeTiers(taps("tires"), emptyList()).list.first().word)
        val joined = p.decode(taps("tires"), emptyList())
        assertEquals("tired", joined.first().word)
        assertEquals("tires", joined[1].word)
        // A completion holds the lead too; the delimiter writes the letters either way.
        val completion = listOf(candidate("steuern", 0.9f, tail = false).copy(source = WordCandidate.Source.COMPLETION))
        val typed = candidate("Steuerreform", 0.2f, tail = true)
        assertEquals(listOf("steuern", "Steuerreform"), TailTier.join(completion, listOf(typed), "steuerreform", { false }).map { it.word })
    }

    @Test
    fun aWordTypedOutLeadsFromTheTailOnlyWithNoListLeadAndNoListHoldingIt() {
        val typed = listOf(candidate("Steuerreform", 0.4f, tail = true), candidate("Steuerreformen", 0.5f, tail = true))
        assertEquals("Steuerreform", TailTier.tappedTailWord(typed, "steuerreform", { false }, null)?.word)
        // A word learned into a list is a tail row too: the list's reading decides, even off its top ten.
        assertNull(TailTier.tappedTailWord(typed, "steuerreform", { true }, null))
        assertNull(TailTier.tappedTailWord(typed, "steuerreform", { false }, candidate("steuer", 0.1f, tail = false)))
        assertNull(TailTier.tappedTailWord(typed, "", { false }, null))
    }

    @Test
    fun aTailWordTypedOutTakesItsCapitalAndAccents() {
        val p = predictor("steuer\t100000\n", "#top\t100000\nSteuerreform\t13\nVollständigkeit\t20\n")
        assertEquals("Steuerreform", p.decode(taps("steuerreform"), emptyList()).first().word)
        assertEquals("Vollständigkeit", p.decode(taps("vollstandigkeit"), emptyList()).first().word)
    }

    @Test
    fun aTypedListWordNeverYieldsToTheTail() {
        val p = predictor("tires\t10\ntired\t100000\n", "#top\t100000\ntiers\t90000\n")
        val tiers = p.decodeTiers(taps("tires"), emptyList())
        val joined = p.decode(taps("tires"), emptyList())
        assertEquals(tiers.list.first().word, joined.first().word)
        assertFalse(joined.first().tail)
    }

    @Test
    fun withoutATailTheDecodeIsTheListsOwn() {
        val p = predictor("tired\t100\ntried\t5000\nthe\t100000\n", null)
        val tiers = p.decodeTiers(swipe("tires"), emptyList())
        assertTrue(tiers.tail.isEmpty())
        assertEquals(tiers.list, p.decode(swipe("tires"), emptyList()))
    }

    @Test
    fun theTraceKeepsOneDecodeBlockAndAddsTheTailsLines() {
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        predictor("tired\t100\nthe\t100000\n", "#top\t100000\ntires\t90000\n").decode(swipe("tires"), emptyList())
        assertEquals(1, lines.count { it.startsWith("decode in[de]:") })
        assertEquals(1, lines.count { it.startsWith("decode out[de]:") })
        assertEquals(1, lines.count { it.startsWith("decode time[de]:") })
        assertTrue(lines.single { it.startsWith("tail out[de]:") }.contains("tires("))
        assertEquals(1, lines.count { it.startsWith("tail time[de]:") })
        // Dropped unbuilt: a held list shared by every quiet decode would grow for the session.
        assertTrue(DecodeTrace.MUTED.isEmpty())
    }

    @Test
    fun aHeldDecodeHoldsTheTailsLinesToo() {
        val written = ArrayList<String>()
        DecodeTrace.sink = { written.add(it) }
        val p = predictor("tired\t100\nthe\t100000\n", "#top\t100000\ntires\t90000\n")
        val (_, held) = DecodeTrace.holding { p.decode(swipe("tires"), emptyList()) }
        assertTrue(written.isEmpty())
        assertEquals(1, held.count { it.startsWith("decode in[de]:") })
        assertEquals(1, held.count { it.startsWith("tail out[de]:") })
    }

    @Test
    fun aTailDecodedBesideItsListReadsAsOneDecodedAfterIt() {
        val p = predictor("tired\t100\ntried\t5000\nthe\t100000\n", "#top\t100000\ntires\t3000\ntiers\t10\n")
        val after = p.decodeTiers(swipe("tires"), emptyList())
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        val beside = Executors.newFixedThreadPool(1) as ThreadPoolExecutor
        try {
            val tiers = p.decodeTiers(swipe("tires"), emptyList(), beside = beside)
            assertEquals(after.list.map { it.word to it.score }, tiers.list.map { it.word to it.score })
            assertEquals(after.tail.map { it.word to it.score }, tiers.tail.map { it.word to it.score })
            assertEquals(1L, beside.taskCount)
            assertEquals(1, lines.count { it.startsWith("tail out[de]:") })
            assertEquals(1, lines.count { it.startsWith("tail time[de]:") })
            assertEquals(1, lines.count { it.startsWith("tail wait[de]:") })
            // Its own lines dropped on its own thread too: one block, the list's.
            assertEquals(1, lines.count { it.startsWith("decode out[de]:") })
        } finally {
            beside.shutdownNow()
        }
    }

    @Test
    fun aShutTailExecutorDecodesTheTailAfterTheList() {
        val p = predictor("tired\t100\nthe\t100000\n", "#top\t100000\ntires\t90000\n")
        val shut = Executors.newSingleThreadExecutor().also { it.shutdown(); it.awaitTermination(1, TimeUnit.SECONDS) }
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        val tiers = p.decodeTiers(swipe("tires"), emptyList(), beside = shut)
        assertEquals("tires", tiers.tail.first().word)
        assertEquals(1, lines.count { it.startsWith("tail time[de]:") })
        assertEquals(0, lines.count { it.startsWith("tail wait[de]:") })
    }

    @Test
    fun aTailWordTheListAlsoOffersIsOfferedOnce() {
        val list = listOf(candidate("Steuerreform", 0.5f, tail = false))
        val tail = listOf(candidate("Steuerreform", 0.9f, tail = true), candidate("Steuerreformen", 0.4f, tail = true))
        val joined = TailTier.join(list, tail, "", { false })
        assertEquals(listOf("Steuerreform", "Steuerreformen"), joined.map { it.word })
        assertFalse(joined.first().tail)
    }

    @Test
    fun aTailWordPassesHeldListWordsThatDoNotFitTheStroke() {
        // A captured stroke: `Vollständigkeit` 0.55 held behind four list words fitting 1.23 to 1.94.
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        val list = listOf(candidate("Vorstellungskraft", 0.042f, false, d = 1.5f)) +
            (1..4).map { candidate("list$it", 0.04f - it * 0.001f, false, d = far) }
        val tail = listOf(candidate("Vollständigkeit", 0.081f, true, d = 0.55f))
        val joined = TailTier.join(list, tail, "", { false })
        assertEquals("Vorstellungskraft", joined.first().word)
        assertEquals("Vollständigkeit", joined[1].word)
        // The list keeps its own order behind it.
        assertEquals((1..4).map { "list$it" }, joined.drop(2).map { it.word })
    }

    @Test
    fun heldPlacesReachToTheLastListWordThatFits() {
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        val near = KineticaConstants.TAIL_HOLD_FIT_KW - 0.1f
        val ds = listOf(far, near, far, far)
        val list = listOf(candidate("lead", 0.5f, false, d = far)) + ds.mapIndexed { i, d -> candidate("list${i + 1}", 0.4f - i * 0.01f, false, d = d) }
        val tail = listOf(candidate("tail", 0.9f, true, d = 0.2f))
        val joined = TailTier.join(list, tail, "", { false })
        // A list word past a far one that fits keeps both places; the far ones after it give theirs up.
        assertEquals(listOf("lead", "list1", "list2", "tail", "list3", "list4"), joined.map { it.word })
        // Every held word fitting: the hold as before.
        val fitting = list.map { if (it.word == "lead") it else it.copy(dtwDistance = near) }
        assertEquals(listOf("lead", "list1", "list2", "list3", "list4", "tail"), TailTier.join(fitting, tail, "", { false }).map { it.word })
        // A lead that fits: the list read the stroke, every held place kept.
        val fits = list.mapIndexed { i, c -> if (i == 0) c.copy(dtwDistance = near) else c }
        assertEquals(listOf("lead", "list1", "list2", "list3", "list4", "tail"), TailTier.join(fits, tail, "", { false }).map { it.word })
    }

    @Test
    fun aTailWordThatFitsNoBetterKeepsBehindTheReleasedListWords() {
        // A captured stroke: `cattive`, kept, held at place three; tail words fitting no better must not push it down.
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        val list = listOf(candidate("varrebbe", 0.5f, false, d = far)) +
            listOf("catherine", "cattive", "carruthers", "cartwright").mapIndexed { i, w -> candidate(w, 0.4f - i * 0.01f, false, d = far) }
        // vestirebbe fits about as badly as the list (0.97 there), carrube inside the hold's bound but not far better.
        val tails = listOf(
            candidate("vestirebbe", 0.9f, true, d = 0.97f),
            candidate("carrube", 0.8f, true, d = KineticaConstants.TAIL_PASS_FIT_KW + 0.05f),
            candidate("gattino", 0.395f, true, d = 0.3f),
        )
        val joined = TailTier.join(list, tails, "", { false })
        // Only the tail word fitting far better passes released words that score below it; the rest wait behind them.
        assertEquals(
            listOf("varrebbe", "catherine", "gattino", "cattive", "carruthers", "cartwright", "vestirebbe", "carrube"),
            joined.map { it.word },
        )
    }

    @Test
    fun aTappedWordKeepsTheHoldWhateverItsCharge() {
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        val list = listOf(candidate("lead", 0.5f, false, d = far)) + (1..4).map { candidate("list$it", 0.4f - it * 0.01f, false, d = far) }
        val tail = listOf(candidate("tail", 0.9f, true, d = 0.2f))
        val joined = TailTier.join(list, tail, "lea", { false })
        assertEquals(listOf("lead", "list1", "list2", "list3", "list4", "tail"), joined.map { it.word })
    }

    @Test
    fun aCutHoldIsTracedWithTheTailWordsItLetIn() {
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        val list = listOf(candidate("lead", 0.5f, false, d = far)) + (1..4).map { candidate("list$it", 0.4f - it * 0.01f, false, d = far) }
        TailTier.join(list, listOf(candidate("tail", 0.9f, true, d = 0.2f)), "", { false })
        assertEquals(listOf("tail hold cut held=4 kept=0 tail=tail"), lines.filter { it.startsWith("tail hold") })
        lines.clear()
        // A cut no tail word reaches the page through writes nothing.
        TailTier.join(list, listOf(candidate("tail", 0.01f, true, d = 0.2f)), "", { false })
        assertTrue(lines.none { it.startsWith("tail hold") })
    }

    @Test
    fun theFirstPageIsFixedOnlyWhenTheLastHeldWordFits() {
        val held = KineticaConstants.TAIL_BAR_LIST_SLOTS
        val near = KineticaConstants.TAIL_HOLD_FIT_KW - 0.1f
        val far = KineticaConstants.TAIL_HOLD_FIT_KW + 0.3f
        fun page(lastD: Float, leadD: Float = far): WordComposer.Merged {
            val list = (0..held).map { i -> candidate("w$i", 0.5f - i * 0.01f, false, d = if (i == held) lastD else if (i == 0) leadD else near) }
            return WordComposer.Merged(list, list.first(), 0, "native-lead")
        }
        assertTrue(TailTier.pageFixed(page(near), { 1f }, held))
        assertFalse(TailTier.pageFixed(page(far), { 1f }, held))
        assertTrue(TailTier.pageFixed(page(far, leadD = near), { 1f }, held))
        // A far word before a fitting last one keeps every place, so the page holds.
        val mixed = page(near).let { m -> m.copy(candidates = m.candidates.mapIndexed { i, c -> if (i == 1) c.copy(dtwDistance = far) else c }) }
        assertTrue(TailTier.pageFixed(mixed, { 1f }, held))
    }

    private fun candidate(word: String, score: Float, tail: Boolean, d: Float = 0.1f) =
        WordCandidate(word, score, d, 1f, 1f, -1, WordCandidate.Source.SWIPE, "de", tail = tail)
}
