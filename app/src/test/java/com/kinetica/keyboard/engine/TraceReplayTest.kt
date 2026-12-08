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
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a replayed buffer carries back from the capture line. */
class TraceReplayTest {

    private val g = TestData.qwertyGeometry()

    @Test
    fun aRecordedDwellComesBackOnTheRebuiltPath() {
        // The merge cuts a swipe at a dwell's midpoint, so a replay without them never ran
        // that generator.
        val line = "decode in[it]: tap[c,LEFT,t=38005068] swipe[LEFT,t=38005561..38006083,keys=q@0-273," +
            "w@273-345,e@345-522,dwell=38005561-38005802/0.26kw/55n;38005900-38006000/0.12kw/20n] ctx=[]"
        val s = TraceReplay.tokens(line, g).filterIsInstance<SwipeToken>().single()
        assertEquals(listOf(38005561L to 38005802L, 38005900L to 38006000L), s.dwells.map { it.tEnter to it.tExit })
        for (d in s.dwells) {
            assertTrue(d.enterIdx in 0..d.exitIdx && d.exitIdx < s.rawPath.size)
            assertTrue(s.rawPath[d.enterIdx].t >= d.tEnter && s.rawPath[d.exitIdx].t <= d.tExit)
        }
    }

    /** A wavering stroke over t-h-e drawn through a real engine, with its trace lines kept. */
    private fun drawn(lines: MutableList<String>): SwipeToken {
        val got = ArrayList<InputToken>()
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) { got.add(token) }
            override fun onKeyTransition(streamId: StreamId, code: Int) {}
            override fun onAllPointersUp() {}
        }).also { it.setGeometry(g, 30f) }
        DecodeTrace.sink = { lines.add(it) }
        try {
            val k = g.keyWidthPx
            val stops = "the".map { g.centerX(it - 'a') to g.centerY(it - 'a') }
            var t = 1_000L
            engine.onPointerDown(0, stops[0].first * k, stops[0].second * k, t)
            for (i in 1 until stops.size) {
                for (s in 1..12) {
                    val f = s / 12f
                    val x = stops[i - 1].first + f * (stops[i].first - stops[i - 1].first)
                    val y = stops[i - 1].second + f * (stops[i].second - stops[i - 1].second) + 0.13f * (s % 3 - 1)
                    t += 7
                    engine.onPointerMove(0, x * k, y * k, t)
                }
            }
            engine.onPointerUp(0, stops.last().first * k, stops.last().second * k, t + 5)
        } finally {
            DecodeTrace.sink = null
        }
        return got.single() as SwipeToken
    }

    @Test
    fun aStrokeRebuiltFromItsTracedPathKeepsItsPointsAndKeys() {
        // A polyline through key centres led with another word than the phone on most long
        // strokes; the traced points must bring the stroke back as it was drawn.
        val lines = ArrayList<String>()
        val s = drawn(lines)
        val board = requireNotNull(lines.firstNotNullOfOrNull { TraceReplay.board(it) })
        val path = requireNotNull(lines.firstNotNullOfOrNull { TraceReplay.path(it) })
        val back = requireNotNull(TraceReplay.rebuild(path, board))
        assertEquals(s.rawPath.size, back.rawPath.size)
        for ((a, b) in s.rawPath.zip(back.rawPath)) {
            assertTrue("x ${a.x} vs ${b.x}", abs(a.x - b.x) <= 0.006f)
            assertTrue("y ${a.y} vs ${b.y}", abs(a.y - b.y) <= 0.006f)
            assertEquals(a.t, b.t)
        }
        assertEquals(s.keyContacts, back.keyContacts)
        assertEquals(s.tStart to s.tEnd, back.tStart to back.tEnd)
        assertTrue(abs(s.arcLen - back.arcLen) <= 0.02f * s.arcLen)
    }

    @Test
    fun theBoardComesBackFromItsLine() {
        val line = GestureEngine.geometryLine(g, 0.3f)
        val board = requireNotNull(TraceReplay.board(line))
        assertEquals(0.3f, board.tapDispKw, 1e-4f)
        assertEquals(g.midlinePx / g.keyWidthPx, board.g.midlinePx / board.g.keyWidthPx, 0.006f)
        for (code in 0 until 26) {
            assertEquals(g.hasKey(code), board.g.hasKey(code))
            if (!g.hasKey(code)) continue
            assertEquals(g.centerX(code), board.g.centerX(code), 0.006f)
            assertEquals(g.centerY(code), board.g.centerY(code), 0.006f)
        }
    }

    @Test
    fun aCaptureWritesTheBoardOnceAndEachStrokesPathAgain() {
        val lines = ArrayList<String>()
        drawn(lines)
        assertEquals(1, lines.count { it.startsWith("geometry ") })
        assertEquals(1, lines.count { it.startsWith("path ") })
        assertTrue(lines.indexOfFirst { it.startsWith("geometry ") } < lines.indexOfFirst { it.startsWith("path ") })
    }

    @Test
    fun aClearedTraceGetsTheBoardAgain() {
        // A trace cleared before a capture loses the board line written before the clear, so the
        // first stroke after it writes the line again.
        val lines = ArrayList<String>()
        val got = ArrayList<InputToken>()
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) { got.add(token) }
            override fun onKeyTransition(streamId: StreamId, code: Int) {}
            override fun onAllPointersUp() {}
        }).also { it.setGeometry(g, 30f) }
        val k = g.keyWidthPx
        fun stroke(t: Long) {
            engine.onPointerDown(0, g.centerX('q' - 'a') * k, g.centerY('q' - 'a') * k, t)
            engine.onPointerMove(0, g.centerX('e' - 'a') * k, g.centerY('e' - 'a') * k, t + 40)
            engine.onPointerUp(0, g.centerX('t' - 'a') * k, g.centerY('t' - 'a') * k, t + 80)
        }
        DecodeTrace.sink = { lines.add(it) }
        try {
            stroke(0)
            stroke(500)
            DecodeTrace.epoch++
            stroke(1_000)
        } finally {
            DecodeTrace.sink = null
        }
        assertEquals(3, lines.count { it.startsWith("path ") })
        assertEquals(2, lines.count { it.startsWith("geometry ") })
    }

    /** Taps alone through a real engine, each landing [off] kw from its key's centre, the lines kept. */
    private fun tapped(lines: MutableList<String>, word: String, off: List<Pair<Float, Float>>): List<TapToken> {
        val got = ArrayList<InputToken>()
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) { got.add(token) }
            override fun onKeyTransition(streamId: StreamId, code: Int) {}
            override fun onAllPointersUp() {}
        }).also { it.setGeometry(g, 30f) }
        DecodeTrace.sink = { lines.add(it) }
        try {
            val k = g.keyWidthPx
            for ((i, ch) in word.withIndex()) {
                val x = g.centerX(ch - 'a') + off[i].first
                val y = g.centerY(ch - 'a') + off[i].second
                val t = 1_000L + 200L * i
                engine.onPointerDown(0, x * k, y * k, t)
                engine.onPointerMove(0, (x + 0.05f) * k, y * k, t + 30)
                engine.onPointerUp(0, (x + 0.05f) * k, y * k, t + 60)
            }
        } finally {
            DecodeTrace.sink = null
        }
        return got.map { it as TapToken }
    }

    @Test
    fun aTapLogsWhereItLandedAndComesBackThere() {
        // A tap's letter says which key it took, not where on it: `jt` tapped low on `j` read
        // the row below on the phone and `it` on the replay, which put the tap on the centre.
        val lines = ArrayList<String>()
        val taps = tapped(lines, "jt", listOf(0.04f to 0.27f, -0.12f to -0.08f))
        assertEquals(1, lines.count { it.startsWith("geometry ") })
        val tapLines = lines.filter { it.startsWith("tap ") }
        assertEquals(2, tapLines.size)
        assertTrue(lines.indexOfFirst { it.startsWith("geometry ") } < lines.indexOfFirst { it.startsWith("tap ") })
        assertEquals("tap stream=${taps[0].streamId} t=1000 off=0.04,0.27 drift=0.05 n=3", tapLines[0])
        val traced = tapLines.mapNotNull { TraceReplay.tap(it) }
        assertEquals(2, traced.size)
        val board = requireNotNull(lines.firstNotNullOfOrNull { TraceReplay.board(it) })
        val line = "decode in[en]: " + taps.joinToString(" ") { "tap[${('a' + it.code)},${it.streamId},t=${it.tStart}]" } + " ctx=[]"
        val back = TraceReplay.tokens(line, board.g, traced).map { it as TapToken }
        for ((a, b) in taps.zip(back)) {
            assertEquals(a.code, b.code)
            assertEquals(a.x, b.x, 0.006f)
            assertEquals(a.y, b.y, 0.006f)
        }
        // With no traced taps the replay keeps them on their centres, as before.
        val centred = TraceReplay.tokens(line, board.g, emptyList()).map { it as TapToken }
        for (t in centred) {
            assertEquals(board.g.centerX(t.code), t.x, 1e-6f)
            assertEquals(board.g.centerY(t.code), t.y, 1e-6f)
        }
    }

    @Test
    fun aTapLineGoesOnlyWithATapOnAKey() {
        assertNull(GestureEngine.tapLine(TapToken.apostrophe(StreamId.LEFT, g.alphabet.apostrophe, 5L), g, 0f, 1))
        val t = TapToken(StreamId.RIGHT, 'k' - 'a', g.centerX('k' - 'a'), g.centerY('k' - 'a'), false, 7L, 60L)
        assertEquals("tap stream=RIGHT t=7 off=0.00,0.00 drift=0.10 n=4", GestureEngine.tapLine(t, g, 0.1f, 4))
        // A stroke writes a path line, never a tap line.
        val lines = ArrayList<String>()
        drawn(lines)
        assertEquals(0, lines.count { it.startsWith("tap ") })
    }

    @Test
    fun aSpacebarTapLogsItsPointOnTheBoardsFrame() {
        val lines = ArrayList<String>()
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) {}
            override fun onKeyTransition(streamId: StreamId, code: Int) {}
            override fun onAllPointersUp() {}
        }).also { it.setGeometry(g, 30f) }
        val k = g.keyWidthPx
        engine.traceSpaceTap(5.2f * k, 4.1f * k, 2.5f * k, 3.6f * k, 7.5f * k, 4.8f * k)
        assertTrue(lines.isEmpty())
        DecodeTrace.sink = { lines.add(it) }
        try {
            engine.traceSpaceTap(5.2f * k, 4.1f * k, 2.5f * k, 3.6f * k, 7.5f * k, 4.8f * k)
        } finally {
            DecodeTrace.sink = null
        }
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("geometry "))
        assertEquals("space tap at=5.20,4.10 key=2.50,3.60,7.50,4.80", lines[1])
    }
}
