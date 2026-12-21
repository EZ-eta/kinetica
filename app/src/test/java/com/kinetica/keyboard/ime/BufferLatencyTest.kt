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

package com.kinetica.keyboard.ime

import com.kinetica.keyboard.engine.DecodeTiming
import com.kinetica.keyboard.engine.PassClock
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.models.StreamId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DEV build's latency line: one per word buffer, its spans from the lift to the bar drawn adding up to
 * `to_bar`, `-` for a part that never happened, and the way the word ended.
 */
class BufferLatencyTest {

    private val g = TestData.qwertyGeometry()
    private val lines = ArrayList<String>()
    private val latency = BufferLatency { lines.add(it) }

    private val h = 10_000_000_000L
    private val ms = 1_000_000L

    /** A decode of generation [gen] requested half a millisecond into the lift's handling. */
    private fun timing(gen: Int): DecodeTiming = DecodeTiming(gen, h + ms / 2).apply {
        startNs = requestNs + ms / 10
        decNs = 12 * ms
        passNs[PassClock.SEQ] = ms / 5
        passNs[PassClock.SEARCH] = 3 * ms
        passNs[PassClock.BEAM] = ms
        passNs[PassClock.FIN] = ms / 10
        ran = (1 shl PassClock.SEQ) or (1 shl PassClock.SEARCH) or (1 shl PassClock.BEAM) or (1 shl PassClock.FIN)
        orders = 2
        listNs = 11 * ms
        mergeNs = 3 * ms / 10
        postNs = startNs + 25 * ms / 2
        mainStartNs = postNs + 8 * ms / 10
        mainEndNs = mainStartNs + 3 * ms / 2
        traceNs = 12 * ms / 10
        mainTraceNs = ms / 5
    }

    @Test
    fun structuredDurationsFollowTheDeliveredLiftThroughDrawAndEnd() {
        val capture = com.kinetica.keyboard.engine.SwipeEngineCaptureFixture.capture("the", listOf("the"), segment = 31)
        val token = com.kinetica.keyboard.capture.CaptureReplay.replay(capture).engineTokens.single()
        val observer = BufferLatency(null)
        val spans = mutableListOf<Map<String, Long>>()
        observer.onDurations = { generation, segment, values ->
            assertEquals(7, generation)
            assertEquals(31L, segment)
            spans.add(values)
        }
        observer.lift(token, h, token.tEnd + 4, 7, 1)
        val t = timing(7)
        observer.written(t.mainStartNs, t.mainStartNs + ms)
        observer.delivered(t)
        observer.barDrawn(t.mainStartNs, t.mainEndNs + ms, t.mainEndNs + 2 * ms)
        observer.dropped(h + 300 * ms)
        assertEquals(2, spans.size)
        assertEquals(ms, spans.first()["write"])
        assertEquals(ms, spans.first()["draw"])
        assertEquals(t.mainEndNs + 6 * ms - h, spans.first()["liftToBar"])
        assertEquals(304 * ms, spans.last()["liftToEnd"])
    }

    @Test
    fun aSwipedWordCommittedByTheAutomaticSpace() {
        val s = TestData.sloppySwipe("then", g, 700, 300, stream = StreamId.RIGHT)
        latency.lift(s, h, s.tEnd + 4, 7, 1)
        val t = timing(7)
        // Inside the delivery: the bar set, the word written, the space armed.
        latency.written(t.mainStartNs + ms / 2, t.mainStartNs + ms)
        latency.autospaceArmed(300, 280, t.mainStartNs + 12 * ms / 10)
        latency.delivered(t)
        latency.barDrawn(t.mainStartNs + 3 * ms / 10, t.mainEndNs + 6 * ms, t.mainEndNs + 64 * ms / 10)
        val fire = t.mainStartNs + 12 * ms / 10 + 281 * ms
        latency.autospaceFired(fire)
        latency.nextVia = BufferLatency.VIA_AUTO
        latency.committed(picked = false, nowNs = fire + ms / 5)
        assertEquals(
            listOf(
                "  latency n=0 kind=S tokens=1 lift=${s.tEnd} gen=7 disp=4.00 pre=0.50 queue=0.10 dec=12.00 await=- " +
                    "merge=0.30 post=0.80 ui=1.50 frame=6.00 draw=0.40 early=0 orders=2 seq=0.20 search=3.00 cut=- stream=- " +
                    "taps=- rescue=- beam=1.00 stray=- fin=0.10 list=11.00 tail=- twait=- alt=- extra=- dtrace=1.20 " +
                    "write=0.50 mtrace=0.20 auto=300/280 late=1.00 stale=- to_text=18.90 to_bar=25.80 to_commit=300.30 via=auto",
            ),
            lines,
        )
    }

    @Test
    fun aBarShownBeforeTheTailSaysSo() {
        val s = TestData.sloppySwipe("then", g, 700, 300, stream = StreamId.RIGHT)
        latency.lift(s, h, s.tEnd + 4, 7, 1)
        val t = timing(7).apply { early = true }
        latency.delivered(t)
        latency.committed(picked = false, nowNs = t.mainEndNs + 300 * ms)
        assertTrue(lines.single(), lines.single().contains(" draw=- early=1 orders=2 "))
    }

    @Test
    fun theKindIsTheLabellersShape() {
        fun kindOf(vararg tokens: com.kinetica.keyboard.engine.models.InputToken): String {
            val l = BufferLatency { }
            tokens.forEachIndexed { i, t -> l.lift(t, h, t.tEnd, i + 1, i + 1) }
            return l.kind()
        }
        val tapL = TestData.tap('t', g, 0, StreamId.LEFT)
        val tapR = TestData.tap('h', g, 100, StreamId.RIGHT)
        val swipeR = TestData.sloppySwipe("hen", g, 200, 300, stream = StreamId.RIGHT)
        val swipeR2 = TestData.sloppySwipe("ing", g, 600, 300, stream = StreamId.RIGHT)
        assertEquals("P", kindOf(tapL, tapR))
        assertEquals("S", kindOf(swipeR))
        assertEquals("T", kindOf(tapL, swipeR))
        assertEquals("M", kindOf(tapR, swipeR))
        assertEquals("M", kindOf(swipeR, swipeR2))
    }

    @Test
    fun aWordWithNoDeliveryHasOnlyItsLiftAndEnd() {
        val tap = TestData.tap('a', g, 500, StreamId.LEFT)
        latency.lift(tap, h, tap.tEnd + 2, 3, 1)
        latency.dropped(h + 50 * ms)
        val line = lines.single()
        assertTrue(line, line.startsWith("  latency n=0 kind=P tokens=1 lift=${tap.tEnd} gen=3 disp=2.00 pre=- queue=- dec=- "))
        assertTrue(line, line.endsWith(" to_text=- to_bar=- to_commit=52.00 via=drop"))
    }

    @Test
    fun anotherGenerationsDeliveryAndAnEarlyOrStrayDrawAreNotThisLifts() {
        val s = TestData.sloppySwipe("then", g, 0, 300)
        latency.lift(s, h, s.tEnd, 7, 1)
        // A draw before any delivery belongs to an earlier word.
        latency.barDrawn(h, h + ms, h + 2 * ms)
        latency.delivered(timing(6))
        latency.committed(picked = false, nowNs = h + 400 * ms)
        assertTrue(lines.single(), lines.single().contains(" pre=- ") && lines.single().contains(" to_bar=- "))

        lines.clear()
        latency.lift(s, h, s.tEnd, 7, 1)
        val t = timing(7)
        latency.delivered(t)
        // Words last set before the delivery: the draw shows an earlier lift's.
        latency.barDrawn(t.mainStartNs - ms, t.mainEndNs + 2 * ms, t.mainEndNs + 3 * ms)
        // Set again after the delivery, before the frame: the draw still shows the delivery's words.
        latency.barDrawn(t.mainEndNs + ms, t.mainEndNs + 5 * ms, t.mainEndNs + 6 * ms)
        // Only the first draw after the delivery counts.
        latency.barDrawn(t.mainStartNs, t.mainEndNs + 20 * ms, t.mainEndNs + 21 * ms)
        latency.committed(picked = false, nowNs = h + 400 * ms)
        assertTrue(lines.single(), lines.single().contains(" frame=5.00 draw=1.00 "))
    }

    @Test
    fun theWayAWordEnded() {
        val tap = TestData.tap('a', g, 500, StreamId.LEFT)
        fun endOf(end: () -> Unit): String {
            lines.clear()
            latency.lift(tap, h, tap.tEnd, 1, 1)
            end()
            return lines.single().substringAfterLast(" via=")
        }
        assertEquals("pick", endOf { latency.nextVia = BufferLatency.VIA_AUTO; latency.committed(true, h) })
        assertEquals("key", endOf { latency.committed(false, h) })
        assertEquals("auto", endOf { latency.nextVia = BufferLatency.VIA_AUTO; latency.committed(false, h) })
        assertEquals("drop", endOf { latency.dropped(h) })
        assertEquals("stale", endOf { latency.nextVia = BufferLatency.VIA_STALE; latency.dropped(h) })
        assertEquals("the route is read once", "key", endOf { latency.committed(false, h) })
    }

    @Test
    fun aNewWordOverAnOpenOneEndsItLostAndCountsOn() {
        val a = TestData.tap('a', g, 100, StreamId.LEFT)
        val b = TestData.tap('b', g, 900, StreamId.LEFT)
        latency.lift(a, h, a.tEnd, 1, 1)
        latency.lift(b, h + 800 * ms, b.tEnd, 2, 1)
        latency.committed(false, h + 900 * ms)
        assertEquals(2, lines.size)
        assertTrue(lines[0], lines[0].startsWith("  latency n=0 ") && lines[0].endsWith(" via=lost"))
        assertTrue(lines[1], lines[1].startsWith("  latency n=1 ") && lines[1].endsWith(" via=key"))
        // A second token of the same word keeps the buffer.
        lines.clear()
        latency.lift(a, h, a.tEnd, 3, 1)
        latency.lift(b, h, b.tEnd, 4, 2)
        latency.committed(false, h)
        assertTrue(lines.single(), lines.single().startsWith("  latency n=2 kind=P tokens=2 lift=${b.tEnd} gen=4 "))
    }

    @Test
    fun nothingIsWrittenForAWordNeverLifted() {
        latency.committed(false, h)
        latency.dropped(h)
        assertTrue(lines.isEmpty())
    }
}
