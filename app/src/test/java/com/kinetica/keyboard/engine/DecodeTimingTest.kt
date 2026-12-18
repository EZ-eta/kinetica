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
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DEV build's latency line reads its decode parts from [DecodeTiming]: each pass that ran timed, the
 * composer's spans in order, and nothing at all without a trace sink. Timing must never move a candidate.
 */
class DecodeTimingTest {

    private val direct = Executor { it.run() }
    private val g = TestData.qwertyGeometry()

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    private class Inline : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() = Unit
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private class Capture : WordComposer.Callbacks {
        var candidates: List<WordCandidate> = emptyList()
        override fun onCandidates(candidates: List<WordCandidate>, tentative: WordCandidate?, literal: String, generation: Int, literalScore: Float) {
            this.candidates = candidates
        }
    }

    /** `then` with two thumbs: `t` tapped on the left, `hen` drawn on the right. */
    private fun twoThumbs(): List<InputToken> = listOf(
        TestData.tap('t', g, 0, StreamId.LEFT),
        TestData.sloppySwipe("hen", g, 90, 320, stream = StreamId.RIGHT),
    )

    private fun tapped(): List<InputToken> = listOf(
        TestData.tap('t', g, 0, StreamId.LEFT),
        TestData.tap('h', g, 150, StreamId.RIGHT),
        TestData.tap('e', g, 300, StreamId.LEFT),
    )

    private class Run(val candidates: List<String>, val timings: List<DecodeTiming>)

    private fun run(tokens: List<InputToken>, sink: Boolean, alternate: Boolean = false): Run {
        val cap = Capture()
        val timings = ArrayList<DecodeTiming>()
        if (sink) DecodeTrace.sink = { }
        try {
            val p = WordPredictor(TestData.smallDictionary(), BigramTable.EMPTY, g, language = "en")
            val composer = WordComposer(p, direct, direct, cap, if (alternate) Inline() else null)
            if (alternate) {
                composer.alternatePredictor = WordPredictor(Trie.build(listOf("tee" to 100, "then" to 80)), BigramTable.EMPTY, g, language = "it")
            }
            composer.latencySink = { timings.add(it) }
            for (t in tokens) composer.onToken(t)
        } finally {
            DecodeTrace.sink = null
        }
        return Run(cap.candidates.map { "${it.word}/${it.language}/${it.score.toRawBits()}/${it.source}" }, timings)
    }

    private fun DecodeTiming.ranNames(): List<String> = PassClock.NAMES.filterIndexed { i, _ -> ranAt(i) }

    @Test
    fun aTwoThumbDecodeTimesItsPassesAndSpansInOrder() {
        val t = run(twoThumbs(), sink = true).timings.last()
        assertEquals("one timing per token", 2, run(twoThumbs(), sink = true).timings.size)
        assertEquals(listOf("seq", "search", "stream", "beam", "fin"), t.ranNames().filter { it != "cut" && it != "rescue" && it != "taps" })
        assertTrue("stream pass ran on two thumbs", t.ranAt(PassClock.STREAM))
        assertTrue("orders counted", t.orders >= 1)
        assertTrue("passes inside the list: ${t.passNs.sum()} of ${t.listNs}", t.listNs > 0 && t.passNs.sum() <= t.listNs)
        assertTrue("list inside the tiers", t.decNs >= t.listNs)
        assertTrue("request, start, post, main in order", t.requestNs <= t.startNs && t.startNs + t.decNs <= t.postNs)
        assertTrue("main after post", t.postNs <= t.mainStartNs && t.mainStartNs <= t.mainEndNs)
        assertEquals("no tail", -1L, t.tailNs)
        assertEquals("one language: no beside decode", -1L, t.altNs)
        assertEquals("one language: no wait on one", -1L, t.awaitNs)
        assertTrue("merge timed", t.mergeNs >= 0L)
        assertTrue("the decode's own lines timed", t.traceNs > 0L)
    }

    @Test
    fun aTappedDecodeRunsTheTapPassesAndNoStroke() {
        val t = run(tapped(), sink = true).timings.last()
        assertTrue(t.ranAt(PassClock.TAPS))
        assertFalse(t.ranAt(PassClock.STREAM))
        assertFalse(t.ranAt(PassClock.BEAM))
        assertFalse(t.ranAt(PassClock.RESCUE))
        assertTrue(t.ranAt(PassClock.FIN))
    }

    @Test
    fun theSecondLanguageIsTimedBesideAndWaitedFor() {
        val t = run(twoThumbs(), sink = true, alternate = true).timings.last()
        assertTrue("its own decode: ${t.altNs}", t.altNs > 0L)
        assertTrue("the wait on it: ${t.awaitNs}", t.awaitNs >= 0L)
        assertEquals(-1L, t.extraNs)
    }

    @Test
    fun timingMovesNoCandidate() {
        for (tokens in listOf(twoThumbs(), tapped())) {
            for (alternate in listOf(false, true)) {
                val off = run(tokens, sink = false, alternate = alternate)
                val on = run(tokens, sink = true, alternate = alternate)
                assertTrue("fixture decodes nothing", off.candidates.isNotEmpty())
                assertEquals(off.candidates, on.candidates)
            }
        }
    }

    @Test
    fun noSinkNoTiming() {
        val r = run(twoThumbs(), sink = false)
        assertTrue("timed with tracing off: ${r.timings.size}", r.timings.isEmpty())
        val p = WordPredictor(TestData.smallDictionary(), BigramTable.EMPTY, g, language = "en")
        p.decode(twoThumbs(), emptyList())
        assertFalse("the clock stays off", p.passes.on)
        assertEquals(0L, p.passes.ns.sum())
    }

    @Test
    fun aLineIsTimedOnItsOwnThreadOnly() {
        DecodeTrace.sink = {
            val until = System.nanoTime() + 1_000_000L
            while (System.nanoTime() < until) Unit
        }
        val before = DecodeTrace.spentNs()
        DecodeTrace.log { "line" }
        assertTrue("a line's cost lands on its thread", DecodeTrace.spentNs() - before >= 1_000_000L)
        var other = -1L
        val th = Thread { other = DecodeTrace.spentNs() }
        th.start()
        th.join()
        assertEquals("another thread spent nothing", 0L, other)
        val muted = DecodeTrace.spentNs()
        DecodeTrace.quiet { DecodeTrace.log { "dropped" } }
        assertEquals("a muted line costs nothing", muted, DecodeTrace.spentNs())
    }
}
