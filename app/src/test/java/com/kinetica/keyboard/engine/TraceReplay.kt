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

import com.kinetica.keyboard.engine.models.Dwell
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.KeyContact
import com.kinetica.keyboard.engine.models.PathPoint
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import kotlin.math.sqrt

/**
 * Rebuilds a token buffer from a `decode in` line of a device capture.
 *
 * Contacts and their times bring the buffer back exactly: same streams, intervals,
 * keys and order. The path between contacts does not come back: the trace records
 * which keys a thumb crossed and when, not where it went, so the polyline runs
 * through the contact key centres. That is cleaner than a real thumb and compresses
 * the distance between rival words, so a replayed buffer is a reachability fixture,
 * not a ranking one: whether a word can be spelled is preserved, which of two words
 * wins is not.
 *
 * The polyline also runs 27% shorter than the real stroke, and arc decides how many
 * letters a piece may spell, so a capture carrying `arc=` has its recorded arc
 * injected. What stays a reconstruction is the shape.
 */
object TraceReplay {

    // A tapped apostrophe joins a word as an anchor of its own, so a trace can hold `tap[',`.
    private val TAP = Regex("""tap\[([a-z']),(LEFT|RIGHT),t=(\d+)]""")
    // The whole bracket, not just the contacts, so the fields that follow `keys=` can be
    // read. Stops at the first `]`, and a swipe label contains none.
    private val SWIPE = Regex("""swipe\[(LEFT|RIGHT),t=(\d+)\.\.(\d+),keys=([^\]]*)\]""")
    private val CONTACT = Regex("""([a-z])@(-?\d+)-(-?\d+)""")
    private val ARC = Regex("""arc=([0-9.]+)""")
    private val DWELL = Regex("""(\d+)-(\d+)/[0-9.]+kw/\d+n""")

    private val PATH = Regex("""^path stream=(LEFT|RIGHT) t=(\d+)\.\.(\d+) pts=(\S+)$""")
    private val TAPLINE = Regex("""^tap stream=(LEFT|RIGHT) t=(\d+) off=(-?[0-9.]+),(-?[0-9.]+) drift=([0-9.]+) n=(\d+)$""")
    private val BOARD = Regex("""^geometry kwpx=([0-9.]+) mid=([0-9.]+) tap=([0-9.]+) keys=(\S+)$""")

    /** A capture's board: the keys its strokes were drawn on, and the tap radius it used. */
    class Board(val g: KeyboardGeometry, val tapDispKw: Float)

    /** Row pitch of the phone's boards, kw: 1.17-1.28 on every recorded one, 1.17 the most often. */
    const val PHONE_ROW_PITCH_KW = 1.17f

    // `KINETICA_TAP_GRID=1` reads tapped buffers on TestData's 1.5 kw grid, as before the boards.
    private val TAP_GRID = System.getenv("KINETICA_TAP_GRID") == "1"
    private val PHONE_GRID by lazy { TestData.qwertyGeometry(PHONE_ROW_PITCH_KW) }

    /** True for a buffer of taps alone: no swipe, so no stroke to rebuild. */
    fun allTaps(buffer: String): Boolean = !buffer.contains("swipe[")

    /**
     * A buffer's shape, as the DEV `latency` line names it: P taps only, S one stroke alone, T both
     * thumbs with a stroke, M the rest. The probes split their timing by it, as the phone's map does.
     */
    fun kindOf(tokens: List<InputToken>): String {
        val swipes = tokens.count { it is SwipeToken }
        return when {
            swipes == 0 -> "P"
            swipes == 1 && tokens.size == 1 -> "S"
            tokens.map { it.streamId }.distinct().size == 2 -> "T"
            else -> "M"
        }
    }

    /**
     * The board an all-tap buffer is read on: the row's own, else its capture's, else QWERTY at
     * the phone's row pitch. A replayed tap sits on its key's centre, so the board's distances
     * decide which keys it reaches: the 1.5 kw grid put `i` 1.58 kw from `j`, the phone's boards
     * 1.26-1.44. Null under `KINETICA_TAP_GRID=1`: the caller keeps its old grid.
     */
    fun tapBoard(own: Board?, capture: Board?): KeyboardGeometry? =
        if (TAP_GRID) null else (own ?: capture)?.g ?: PHONE_GRID

    /** One stroke's raw points as the capture traced them, in kw. */
    class TracedPath(val stream: StreamId, val tStart: Long, val tEnd: Long, val points: List<PathPoint>)

    /** The board of a `geometry` line, or null for any other line. */
    fun board(line: String): Board? {
        val m = BOARD.find(line) ?: return null
        val kwPx = m.groupValues[1].toFloat()
        val rects = ArrayList<FloatArray>()
        val codes = ArrayList<Int>()
        var apostropheKw: FloatArray? = null
        for (k in m.groupValues[4].split(';')) {
            val (ch, r) = k.split(':')
            val kwRect = r.split(',').map { it.toFloat() }
            if (ch[0] == '\'') {
                apostropheKw = kwRect.toFloatArray()
                continue
            }
            rects.add(FloatArray(4) { kwRect[it] * kwPx })
            codes.add(Alphabet.LATIN.codeOf(ch[0]))
        }
        val letters = KeyboardGeometry.fromPx(kwPx, m.groupValues[2].toFloat() * kwPx, rects, codes.toIntArray())
        val g = apostropheKw?.let { letters.withApostropheKey(it) } ?: letters
        return Board(g, m.groupValues[3].toFloat())
    }

    /** The stroke of a `path` line, or null for any other line. */
    fun path(line: String): TracedPath? {
        val m = PATH.find(line) ?: return null
        val t0 = m.groupValues[2].toLong()
        var t = t0
        val pts = m.groupValues[4].split(';').map { p ->
            val (x, y, dt) = p.split(',')
            t += dt.toLong()
            PathPoint(x.toFloat(), y.toFloat(), t)
        }
        return TracedPath(StreamId.valueOf(m.groupValues[1]), t0, m.groupValues[3].toLong(), pts)
    }

    /** The strokes of a field of `path` lines joined by ` | `, as a row carries them; `-` is none. */
    fun paths(field: String): List<TracedPath> = field.split(" | ").mapNotNull { path(it) }

    /** One letter tap as the capture traced it: where it landed from its key's centre, kw. */
    class TracedTap(val stream: StreamId, val tStart: Long, val dx: Float, val dy: Float, val driftKw: Float, val samples: Int)

    /** The tap of a `tap` line, or null for any other line. */
    fun tap(line: String): TracedTap? {
        val m = TAPLINE.find(line) ?: return null
        val v = m.groupValues
        return TracedTap(StreamId.valueOf(v[1]), v[2].toLong(), v[3].toFloat(), v[4].toFloat(), v[5].toFloat(), v[6].toInt())
    }

    /** The taps of a field of `tap` lines joined by ` | `; `-` or no field is none. */
    fun taps(field: String?): List<TracedTap> = field?.split(" | ")?.mapNotNull { tap(it) }.orEmpty()

    /**
     * The buffer with each traced tap moved from its key's centre to where it landed, matched by
     * stream and start time; a tap with no line stays on its centre, as every tap did before.
     */
    fun landed(tokens: List<InputToken>, taps: List<TracedTap>, g: KeyboardGeometry): List<InputToken> {
        if (taps.isEmpty()) return tokens
        val byStart = taps.associateBy { it.stream to it.tStart }
        return tokens.map { t ->
            if (t !is TapToken || !g.hasKey(t.code)) return@map t
            val tap = byStart[t.streamId to t.tStart] ?: return@map t
            t.copy(x = g.centerX(t.code) + tap.dx, y = g.centerY(t.code) + tap.dy)
        }
    }

    /** [tokens] with the traced taps where they landed. */
    fun tokens(line: String, g: KeyboardGeometry, taps: List<TracedTap>): List<InputToken> =
        landed(tokens(line, g), taps, g)

    /**
     * The stroke rebuilt as the phone built it: its raw points fed through a [GestureStream] on
     * the capture's board. Null when the points no longer make a swipe.
     */
    fun rebuild(p: TracedPath, board: Board): SwipeToken? {
        val g = board.g
        val k = g.keyWidthPx
        val first = p.points.first()
        val code = g.keyAt(first.x, first.y).let { if (it >= 0) it else g.nearestKey(first.x, first.y) }
        val s = GestureStream(p.stream, 0, g, board.tapDispKw, first.x * k, first.y * k, first.t, code) {}
        for (i in 1 until p.points.size) s.addPoint(p.points[i].x * k, p.points[i].y * k, p.points[i].t)
        return s.finish(p.tEnd) as? SwipeToken
    }

    /**
     * The buffer on the capture's own board, each swipe with a traced path rebuilt from its raw
     * points; a swipe without one keeps the polyline.
     */
    fun tokens(line: String, board: Board, paths: List<TracedPath>, taps: List<TracedTap> = emptyList()): List<InputToken> {
        val byStart = paths.associateBy { it.stream to it.tStart }
        return landed(
            tokens(line, board.g).map { t ->
                if (t !is SwipeToken) return@map t
                byStart[t.streamId to t.tStart]?.let { rebuild(it, board) } ?: t
            },
            taps, board.g,
        )
    }

    fun tokens(line: String, g: KeyboardGeometry): List<InputToken> {
        val out = ArrayList<InputToken>(4)
        for (m in TAP.findAll(line)) {
            val t = m.groupValues[3].toLong()
            val stream = StreamId.valueOf(m.groupValues[2])
            if (m.groupValues[1] == "'") {
                out.add(TapToken.apostrophe(stream, g.alphabet.apostrophe, t))
                continue
            }
            val code = m.groupValues[1][0] - 'a'
            out.add(
                TapToken(
                    stream, code,
                    g.centerX(code), g.centerY(code), false, t, t + 60,
                ),
            )
        }
        for (m in SWIPE.findAll(line)) {
            out.add(swipe(m, g))
        }
        return out.sortedBy { it.tStart }
    }

    private fun swipe(m: MatchResult, g: KeyboardGeometry): SwipeToken {
        val stream = StreamId.valueOf(m.groupValues[1])
        val t0 = m.groupValues[2].toLong()
        val t1 = m.groupValues[3].toLong()
        val contacts = ArrayList<KeyContact>()
        for (c in CONTACT.findAll(m.groupValues[4])) {
            val code = c.groupValues[1][0] - 'a'
            contacts.add(KeyContact(code, t0 + c.groupValues[2].toLong(), t0 + c.groupValues[3].toLong()))
        }
        // When a contact begins the finger is on the edge between the key it leaves and
        // the key it enters; when the last contact ends it is on that key's centre,
        // where the gesture stopped. So vertices sit on key boundaries at contact-entry
        // times and the path interpolates between them. Parking samples on each key
        // centre would give a piece cut inside a contact zero arc, which the split's
        // minimum-arc rule rejects.
        val path = ArrayList<PathPoint>(64)
        val vx = ArrayList<Float>(); val vy = ArrayList<Float>(); val vt = ArrayList<Long>()
        for ((i, c) in contacts.withIndex()) {
            val cx = g.centerX(c.code); val cy = g.centerY(c.code)
            if (i == 0) {
                vx.add(cx); vy.add(cy); vt.add(c.tEnter)
            } else {
                val p = contacts[i - 1]
                vx.add((g.centerX(p.code) + cx) / 2f)
                vy.add((g.centerY(p.code) + cy) / 2f)
                vt.add(c.tEnter)
            }
        }
        contacts.lastOrNull()?.let {
            vx.add(g.centerX(it.code)); vy.add(g.centerY(it.code)); vt.add(maxOf(it.tExit, vt.last() + 1))
        }
        if (vx.size == 1) {
            for (k in 0 until 8) path.add(PathPoint(vx[0], vy[0], t0 + (t1 - t0) * k / 8))
        } else {
            val perSeg = 6
            for (i in 0 until vx.size - 1) {
                for (k in 0 until perSeg) {
                    val f = k / perSeg.toFloat()
                    path.add(
                        PathPoint(
                            vx[i] + f * (vx[i + 1] - vx[i]),
                            vy[i] + f * (vy[i + 1] - vy[i]),
                            vt[i] + ((vt[i + 1] - vt[i]) * k / perSeg),
                        ),
                    )
                }
            }
            if (vx.isNotEmpty()) path.add(PathPoint(vx.last(), vy.last(), vt.last()))
        }
        if (path.isEmpty()) path.add(PathPoint(0f, 0f, t0))
        var arc = 0f
        for (i in 1 until path.size) {
            val dx = path[i].x - path[i - 1].x
            val dy = path[i].y - path[i - 1].y
            arc += sqrt(dx * dx + dy * dy)
        }
        // The recorded arc wins when the capture carries one: against 1 204 real swipes
        // the polyline runs 27% short at the median (ratio 0.73, p10 0.48), and for 141
        // of 971 the real arc demands two letters of a piece where the polyline demands
        // one. `Matcher.buildSegment` reads arc for minLetters, maxLetters and both
        // length bands.
        // Shape from the reconstruction, travel from the measurement: the resampled path
        // is untouched, so pass and endpoint geometry and DTW scores are unchanged.
        // Residual: MergeAlternatives recomputes a cut piece's arc from the sliced path,
        // so split pieces keep the short arc. Whole gestures are exact, and they make 81%
        // of the minLetters decisions.
        val recorded = ARC.find(m.groupValues[4])?.groupValues?.get(1)?.toFloatOrNull()
        val resampled = FloatArray(2 * KineticaConstants.RESAMPLE_N)
        DtwMatcher().resample(path, resampled)
        return SwipeToken(
            stream, path, resampled, contacts, recorded ?: arc, t0, t1,
            dwells = dwells(m.groupValues[4], path),
        )
    }

    /**
     * The pauses the capture recorded, placed on the rebuilt path by time. The merge cuts at a
     * dwell's midpoint, so the times are what it reads; the indices only bound the run.
     */
    private fun dwells(fields: String, path: List<PathPoint>): List<Dwell> {
        val at = fields.indexOf("dwell=")
        if (at < 0) return emptyList()
        val out = ArrayList<Dwell>(2)
        for (d in DWELL.findAll(fields.substring(at))) {
            val tIn = d.groupValues[1].toLong()
            val tOut = d.groupValues[2].toLong()
            val first = path.indexOfFirst { it.t >= tIn }.let { if (it < 0) path.size - 1 else it }
            val last = maxOf(first, path.indexOfLast { it.t <= tOut })
            out.add(Dwell(first, last, tIn, tOut))
        }
        return out
    }
}
