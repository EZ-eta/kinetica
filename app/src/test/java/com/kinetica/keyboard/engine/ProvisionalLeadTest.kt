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
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A provisional bar lead: the buffer read with the stroke still down as if lifted now. It reads what that lift
 * would, shows on the bar only, writes no trace line, and leaves the real lift's decode as a cold one.
 */
class ProvisionalLeadTest {

    private val g = TestData.qwertyGeometry()
    private val direct = Executor { it.run() }

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    private class Capture : WordComposer.Callbacks {
        val shown = ArrayList<List<WordCandidate>>()
        val provisional = ArrayList<List<WordCandidate>>()
        val order = ArrayList<String>()

        override fun onCandidates(
            candidates: List<WordCandidate>,
            tentative: WordCandidate?,
            literal: String,
            generation: Int,
            literalScore: Float,
        ) {
            shown.add(candidates)
            order.add("lift")
        }

        override fun onProvisional(candidates: List<WordCandidate>, generation: Int) {
            provisional.add(candidates)
            order.add("provisional")
        }
    }

    /** Runs what it was given only when asked: the main thread after the decode, or a worker not yet started. */
    private class Later : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        fun drain() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    @Test
    fun aPeekIsTheSwipeItsLiftWouldGiveAndLeavesTheStream() {
        for ((_, line) in WORDS) {
            val last = lastStroke(line)
            for (cut in cuts(last)) {
                val peeked = streamUpTo(last, cut)
                val lifted = streamUpTo(last, cut)
                val p = peeked.peek(peeked.lastT)!!
                assertEquals(swipeFields(lifted.finish(lifted.lastT) as SwipeToken), swipeFields(p))
                // The stream goes on as if never read.
                assertEquals(swipeFields(p), swipeFields(peeked.finish(peeked.lastT) as SwipeToken))
            }
        }
        val tap = GestureStream(com.kinetica.keyboard.engine.models.StreamId.LEFT, 0, g, TAP_KW, 450f, 150f, 0L, 0) {}
        tap.addPoint(455f, 152f, 40L)
        assertNull(tap.peek(40L))
    }

    @Test
    fun aProvisionalListIsWhatALiftThereWouldShow() {
        for ((lang, line) in WORDS) {
            val (before, last) = split(line)
            for (cut in cuts(last)) {
                val s = streamUpTo(last, cut)
                val cap = Capture()
                val c = WordComposer(predictor(lang), direct, direct, cap)
                for (t in before) c.onToken(t)
                val shownBefore = cap.shown.size
                c.provisional(listOf(s.peek(s.lastT)!!))
                assertEquals("$lang no lift shown", shownBefore, cap.shown.size)

                val coldCap = Capture()
                val cold = WordComposer(predictor(lang), direct, direct, coldCap)
                for (t in before) cold.onToken(t)
                cold.onToken(s.finish(s.lastT))
                assertEquals("$lang cut $cut", fields(coldCap.shown.last()), fields(cap.provisional.single()))
            }
        }
    }

    @Test
    fun theLiftAfterProvisionalDecodesReadsAsAColdOne() {
        for ((lang, line) in WORDS) {
            val (before, last) = split(line)
            val cap = Capture()
            val c = WordComposer(predictor(lang), direct, direct, cap)
            for (t in before) c.onToken(t)
            for (cut in cuts(last)) {
                val s = streamUpTo(last, cut)
                c.provisional(listOf(s.peek(s.lastT)!!))
            }
            val whole = streamUpTo(last, last.rawPath.size)
            val final = whole.finish(whole.lastT)
            c.onToken(final)

            val coldCap = Capture()
            val cold = WordComposer(predictor(lang), direct, direct, coldCap)
            for (t in before) cold.onToken(t)
            cold.onToken(final)
            assertEquals(lang, fields(coldCap.shown.last()), fields(cap.shown.last()))
            assertEquals(lang, cuts(last).size, cap.provisional.size)
        }
    }

    @Test
    fun aProvisionalDecodeWritesNoTraceLine() {
        val (lang, line) = WORDS.first()
        val (before, last) = split(line)
        val lines = ArrayList<String>()
        val c = WordComposer(predictor(lang), direct, direct, Capture())
        for (t in before) c.onToken(t)
        DecodeTrace.sink = { lines.add(it) }
        for (cut in cuts(last)) {
            val s = streamUpTo(last, cut)
            c.provisional(listOf(s.peek(s.lastT)!!))
        }
        assertEquals(emptyList<String>(), lines)
        val whole = streamUpTo(last, last.rawPath.size)
        c.onToken(whole.finish(whole.lastT))
        assertTrue("the lift still traces", lines.any { it.startsWith("decode in") })
    }

    @Test
    fun aLiftOrAnEndDropsAProvisionalListNotYetShown() {
        val (lang, line) = WORDS.first()
        val (before, last) = split(line)
        val s = streamUpTo(last, last.rawPath.size / 2)

        // The lift lands while the provisional list waits for the main thread: it never shows.
        var main = Later()
        var cap = Capture()
        var c = WordComposer(predictor(lang), direct, main, cap)
        for (t in before) c.onToken(t)
        main.drain()
        c.provisional(listOf(s.peek(s.lastT)!!))
        c.onToken(streamUpTo(last, last.rawPath.size).let { it.finish(it.lastT) })
        main.drain()
        assertEquals(0, cap.provisional.size)

        // The stroke went away with no lift.
        main = Later()
        cap = Capture()
        c = WordComposer(predictor(lang), direct, main, cap)
        for (t in before) c.onToken(t)
        main.drain()
        c.provisional(listOf(s.peek(s.lastT)!!))
        c.endProvisional()
        main.drain()
        assertEquals(0, cap.provisional.size)
    }

    @Test
    fun aLiftWaitingBeforeTheWorkerStartsTakesItsPlace() {
        val (lang, line) = WORDS.first()
        val (before, last) = split(line)
        val worker = Later()
        val cap = Capture()
        val c = WordComposer(predictor(lang), worker, direct, cap)
        for (t in before) c.onToken(t)
        worker.drain()
        val shown = cap.shown.size
        val s = streamUpTo(last, last.rawPath.size / 2)
        c.provisional(listOf(s.peek(s.lastT)!!))
        c.onToken(streamUpTo(last, last.rawPath.size).let { it.finish(it.lastT) })
        worker.drain()
        assertEquals(0, cap.provisional.size)
        assertEquals(shown + 1, cap.shown.size)
    }

    /**
     * A lift still waiting when a stroke is read: the lift decodes first and is shown, never superseded, and the
     * provisional list shows after it.
     */
    @Test
    fun aProvisionalReadNeverSupersedesALiftWaiting() {
        val (lang, line) = WORDS.first()
        val (before, last) = split(line)
        val worker = Later()
        val cap = Capture()
        val c = WordComposer(predictor(lang), worker, direct, cap)
        for (t in before) c.onToken(t)
        val s = streamUpTo(last, last.rawPath.size / 2)
        c.provisional(listOf(s.peek(s.lastT)!!))
        worker.drain()
        assertEquals(listOf("lift", "provisional"), cap.order)

        val coldCap = Capture()
        val cold = WordComposer(predictor(lang), direct, direct, coldCap)
        for (t in before) cold.onToken(t)
        assertEquals(fields(coldCap.shown.last()), fields(cap.shown.single()))
    }

    /** The buffer's tokens lifted before its last stroke, and that stroke. */
    private fun split(line: String): Pair<List<InputToken>, SwipeToken> {
        val order = TraceReplay.tokens(line, g).sortedBy { it.tEnd }
        val last = order.last() as SwipeToken
        return order.dropLast(1) to last
    }

    private fun lastStroke(line: String): SwipeToken = split(line).second

    /**
     * Where the stroke is read while down: a quarter, half, three quarters and all but its last samples, each
     * once past the tap radius (a replayed stroke rests on its first key before it moves).
     */
    private fun cuts(s: SwipeToken): List<Int> {
        val n = s.rawPath.size
        return listOf(n / 4, n / 2, 3 * n / 4, n - 2).filter { it >= 2 }.distinct()
            .filter { streamUpTo(s, it).let { st -> st.peek(st.lastT) } != null }
            .also { assertTrue("cuts of ${s.rawPath.size}", it.size >= 2) }
    }

    /** [s]'s first [n] samples fed to a stream as the view feeds a pointer. */
    private fun streamUpTo(s: SwipeToken, n: Int): GestureStream {
        val pts = s.rawPath
        val w = g.keyWidthPx
        val first = pts[0]
        val down = g.keyAt(first.x, first.y).let { if (it == -1) g.letterNear(first.x, first.y) else it }
        val stream = GestureStream(s.streamId, 0, g, TAP_KW, first.x * w, first.y * w, first.t, down) {}
        for (i in 1 until minOf(n, pts.size)) stream.addPoint(pts[i].x * w, pts[i].y * w, pts[i].t)
        return stream
    }

    private fun swipeFields(s: SwipeToken): List<String> = listOf(
        s.streamId.toString(), s.tStart.toString(), s.tEnd.toString(), s.arcLen.toRawBits().toString(),
        s.rawPath.joinToString(";") { "${it.x.toRawBits()},${it.y.toRawBits()},${it.t}" },
        s.resampled.joinToString(",") { it.toRawBits().toString() },
        s.keyContacts.toString(), s.dwells.toString(),
    )

    private fun predictor(lang: String): WordPredictor {
        val d = dicts.getOrPut(lang) {
            val name = "${lang}_wordlist.txt"
            val p = listOf(Paths.get("src/main/assets/dictionaries/$name"), Paths.get("app/src/main/assets/dictionaries/$name"))
                .firstOrNull { Files.exists(it) }
            assumeTrue("$name not found", p != null)
            Files.newBufferedReader(p!!).use { DictionaryLoader.load(it) }
        }
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms)
    }

    private fun fields(list: List<WordCandidate>): List<String> =
        list.map { "${it.word} ${it.language} ${it.source} ${it.score.toRawBits()} ${it.dtwDistance.toRawBits()} $it" }

    private companion object {
        const val TAP_KW = 0.3f
        val dicts = HashMap<String, LoadedDictionary>()

        // Two-thumb buffers from DualThumbReplayTest, as PieceCarryTest reads them.
        const val PRATICAMENTE =
            "decode in[it]: tap[p,RIGHT,t=1843145] swipe[LEFT,t=1843179..1844206," +
                "keys=r@0-86,e@86-119,s@119-152,a@152-239,s@239-300,d@300-327,r@327-376,t@376-551," +
                "f@551-633,c@633-781,d@781-868,s@868-1027] tap[i,RIGHT,t=1843622] tap[m,RIGHT,t=1844158] " +
                "tap[n,RIGHT,t=1844370] swipe[LEFT,t=1844437..1844932," +
                "keys=e@0-124,r@124-163,t@163-223,y@223-310,t@310-348,r@348-436,e@436-495] ctx=[]"
        const val WONDERING =
            "decode in[en]: swipe[LEFT,t=4635556..4636808," +
                "keys=w@0-226,e@226-281,d@281-547,e@547-703,r@703-970,f@970-1024,g@1024-1252] " +
                "swipe[RIGHT,t=4635672..4635999,keys=o@0-126,k@126-186,j@186-236,n@236-327] " +
                "swipe[RIGHT,t=4636383..4636677,keys=i@0-110,j@110-236,n@236-294] ctx=[i'm, wondering]"
        const val COMUNQUE =
            "decode in[it]: tap[c,LEFT,t=28902365] " +
                "swipe[RIGHT,t=28902404..28903163,keys=o@0-97,k@97-218,n@218-234,j@234-294,u@294-443,j@443-591,h@591-706,u@706-759] " +
                "swipe[LEFT,t=28902781..28903222,keys=q@0-186,w@186-255,e@255-441] ctx=[comunque, comunque]"
        val WORDS = listOf("it" to PRATICAMENTE, "en" to WONDERING, "it" to COMUNQUE)
    }
}
