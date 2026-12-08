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
import com.kinetica.keyboard.engine.models.KeyContact
import com.kinetica.keyboard.engine.models.PathPoint
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import kotlin.math.hypot
import kotlin.math.sqrt

/** Shared fixtures: synthetic keyboard geometries and hand-built tokens. */
object TestData {
    const val KEY_W = 100f

    /**
     * Standard QWERTY grid, 1000px wide, 150px row height (kw: keys 1.0 wide,
     * rows 1.5 tall), the proportions of assets/layouts/qwerty.json.
     */
    fun qwertyGeometry(): KeyboardGeometry = qwertyGeometry(DEFAULT_ROW_PITCH_KW)

    /**
     * [g] with the apostrophe key where the layout adds it: the last 0.5 kw of the letter block's
     * width, as tall as `l`'s row. On a home row that already reaches the edge it is no key at all.
     */
    fun withApostropheKey(g: KeyboardGeometry): KeyboardGeometry {
        val l = g.rectKw(g.alphabet.codeOf('l'))
        var right = 0f
        for (code in 0 until g.letterCount) if (g.hasKey(code)) right = maxOf(right, g.rectKw(code)[2])
        return g.withApostropheKey(floatArrayOf(right - APOSTROPHE_KEY_KW, l[1], right, l[3]))
    }

    /**
     * QWERTY as it is drawn with the apostrophe key on, the key not yet added: the home row
     * 0.15 kw further left, so `l` ends 0.15 kw short of the key.
     */
    fun qwertyHomeRowShifted(): KeyboardGeometry = letterGeometry(
        listOf(
            "qwertyuiop" to 0.0f,
            "asdfghjkl" to 0.5f - APOSTROPHE_ROW_SHIFT_KW,
            "zxcvbnm" to 1.5f,
        ),
        DEFAULT_ROW_PITCH_KW,
    )

    /** [qwertyHomeRowShifted] with the apostrophe key on it. */
    fun qwertyWithApostropheKey(): KeyboardGeometry = withApostropheKey(qwertyHomeRowShifted())

    /** The apostrophe key's width and the home row's nudge, kw: 0.05 and 0.015 of a ten-key board. */
    const val APOSTROPHE_KEY_KW = 0.5f
    const val APOSTROPHE_ROW_SHIFT_KW = 0.15f

    /**
     * The same grid at an arbitrary row pitch, because `kw` is derived from key
     * width alone: rows are 1.5 kw apart on this fixture, 1.94 on a Pixel 7 at 35%
     * height, and near 0.5 on an unfolded foldable at the height floor, where two
     * vertically adjacent keys are closer than two horizontally adjacent ones.
     *
     * From 1.94 down to 0.31 the pitch moves no word off the top; it compresses the
     * margin to the nearest wrong word.
     */
    fun qwertyGeometry(rowPitchKw: Float): KeyboardGeometry = letterGeometry(
        listOf(
            "qwertyuiop" to 0.0f,
            "asdfghjkl" to 0.5f,
            "zxcvbnm" to 1.5f,
        ),
        rowPitchKw,
    )

    /** The same grid with Y and Z exchanged, as in the QWERTZ setting. */
    fun qwertzGeometry(): KeyboardGeometry = letterGeometry(
        listOf(
            "qwertzuiop" to 0.0f,
            "asdfghjkl" to 0.5f,
            "yxcvbnm" to 1.5f,
        ),
        DEFAULT_ROW_PITCH_KW,
    )

    /**
     * AZERTY, which is not a letter swap: rows run 10/10/6 against QWERTY's
     * 10/9/7, the home row starts flush left instead of half-indented, and M
     * sits at its end. Mirrors assets/layouts/azerty_fr.json key for key, so a
     * French golden decoded here is decoded on the board a French user sees.
     */
    fun azertyGeometry(): KeyboardGeometry = letterGeometry(
        listOf(
            "azertyuiop" to 0.0f,
            "qsdfghjklm" to 0.0f,
            "wxcvbn" to 2.0f,
        ),
        DEFAULT_ROW_PITCH_KW,
    )

    /**
     * Russian ЙЦУКЕН, mirroring assets/layouts/native_ru.json: 12 / 11 / 9, each key a
     * twelfth of the board. At one keyboard height the rows sit 1.2 times further apart in
     * kw than on a ten-key board, since kw is the narrower key.
     */
    fun jcukenGeometry(): KeyboardGeometry = letterGeometry(
        listOf(
            "йцукенгшщзхъ" to 0.0f,
            "фывапролджэ" to 0.5f,
            "ячсмитьбю" to 1.5f,
        ),
        DEFAULT_ROW_PITCH_KW * 1.2f,
        Alphabet.CYRILLIC,
    )

    /** Ukrainian, mirroring assets/layouts/native_uk.json: Russian's rows with ї, і and є. */
    fun ukrainianGeometry(): KeyboardGeometry = letterGeometry(
        listOf(
            "йцукенгшщзхї" to 0.0f,
            "фівапролджє" to 0.5f,
            "ячсмитьбю" to 1.5f,
        ),
        DEFAULT_ROW_PITCH_KW * 1.2f,
        Alphabet.UKRAINIAN,
    )

    /**
     * Hebrew, mirroring assets/layouts/native_he.json: 8 (centred) / 10 / 9, the bottom row
     * squeezed to 0.85 of the board beside backspace. kw is the narrowest letter, so the bottom
     * keys are 1 kw and the rest, and the row pitch, are 0.1 / 0.0944 times larger.
     */
    fun hebrewGeometry(): KeyboardGeometry {
        val wide = HEBREW_TEN_KEY_W / HEBREW_BOTTOM_KEY_W
        return letterGeometry(
            listOf(
                "קראטוןםפ" to wide,
                "שדגכעיחלךף" to 0.0f,
                "זסבהנמצתץ" to 0.0f,
            ),
            DEFAULT_ROW_PITCH_KW * wide,
            Alphabet.HEBREW,
            keyWidthsKw = listOf(wide, wide, 1f),
        )
    }

    /** native_he.json's key widths, as fractions of the board. */
    private const val HEBREW_TEN_KEY_W = 0.1f
    private const val HEBREW_BOTTOM_KEY_W = 0.0944f

    /** Arabic, mirroring assets/layouts/native_ar.json: 12 / 11 / 10, twelfth widths. */
    fun arabicGeometry(): KeyboardGeometry = letterGeometry(
        listOf(
            "ضصثقفغعهخحجد" to 0.0f,
            "شسيبلاتنمكط" to 0.5f,
            "ذئءؤرىةوزظ" to 0.0f,
        ),
        DEFAULT_ROW_PITCH_KW * 1.2f,
        Alphabet.ARABIC,
    )

    /**
     * Rows of letters with a left offset in kw. [keyWidthsKw] gives each row's key width, 1 kw
     * unless a board mixes widths; kw is always the narrowest, as on the device.
     */
    private fun letterGeometry(
        rows: List<Pair<String, Float>>,
        rowPitchKw: Float,
        alphabet: Alphabet = Alphabet.LATIN,
        keyWidthsKw: List<Float> = rows.map { 1f },
    ): KeyboardGeometry {
        val rowH = rowPitchKw * KEY_W
        val rects = ArrayList<FloatArray>()
        val codes = ArrayList<Int>()
        for ((rowIdx, row) in rows.withIndex()) {
            val (letters, offsetKw) = row
            val keyW = keyWidthsKw[rowIdx] * KEY_W
            val top = rowIdx * rowH
            for ((i, ch) in letters.withIndex()) {
                val left = offsetKw * KEY_W + i * keyW
                rects.add(floatArrayOf(left, top, left + keyW, top + rowH))
                codes.add(alphabet.codeOf(ch))
            }
        }
        return KeyboardGeometry.fromPx(KEY_W, 1000f, rects, codes.toIntArray(), alphabet)
    }

    const val DEFAULT_ROW_PITCH_KW = 1.5f

    fun smallDictionary(): Trie = Trie.build(
        listOf(
            "the" to 12000, "then" to 5000, "them" to 4000, "they" to 4500,
            "there" to 3000, "their" to 2800, "these" to 2500,
            "something" to 1500, "sometimes" to 1400, "someone" to 1300,
            "some" to 3500, "so" to 6000, "son" to 900,
            "hello" to 2000, "help" to 1800, "hell" to 400,
            "a" to 20000, "and" to 15000, "at" to 9000,
            "smoothing" to 50, "soothing" to 60,
            "don't" to 2200, "dont" to 5,
            "tie" to 300, "toe" to 200,
        ),
    )

    /** Tap at the exact key center; an apostrophe has no key and carries no position. */
    fun tap(c: Char, g: KeyboardGeometry, t0: Long, stream: StreamId = StreamId.LEFT): TapToken {
        if (c == '\'') return TapToken.apostrophe(stream, g.alphabet.apostrophe, t0)
        val code = g.alphabet.codeOf(c)
        return TapToken(stream, code, g.centerX(code), g.centerY(code), false, t0, t0 + 60)
    }

    /**
     * A clean swipe through the word's key centers: the ideal polyline,
     * densified to ~10 samples per segment with linear timestamps.
     */
    fun swipe(
        letters: String,
        g: KeyboardGeometry,
        t0: Long,
        durMs: Long,
        stream: StreamId = StreamId.RIGHT,
    ): SwipeToken {
        val centers = ArrayList<Pair<Float, Float>>()
        var prev = -1
        for (ch in letters) {
            val code = g.alphabet.codeOf(ch)
            if (code == prev) continue
            centers.add(g.centerX(code) to g.centerY(code))
            prev = code
        }
        require(centers.size >= 1)
        val path = ArrayList<PathPoint>()
        if (centers.size == 1) {
            for (k in 0 until 8) {
                path.add(PathPoint(centers[0].first, centers[0].second, t0 + k))
            }
        } else {
            val perSeg = 10
            val totalPts = (centers.size - 1) * perSeg + 1
            var idx = 0
            for (s in 0 until centers.size - 1) {
                val (x0, y0) = centers[s]
                val (x1, y1) = centers[s + 1]
                for (k in 0 until perSeg) {
                    val f = k / perSeg.toFloat()
                    val t = t0 + durMs * idx / (totalPts - 1)
                    path.add(PathPoint(x0 + f * (x1 - x0), y0 + f * (y1 - y0), t))
                    idx++
                }
            }
            path.add(PathPoint(centers.last().first, centers.last().second, t0 + durMs))
        }
        var arc = 0f
        for (i in 1 until path.size) {
            val dx = path[i].x - path[i - 1].x
            val dy = path[i].y - path[i - 1].y
            arc += sqrt(dx * dx + dy * dy)
        }
        val resampled = FloatArray(2 * KineticaConstants.RESAMPLE_N)
        DtwMatcher().resample(path, resampled)
        return SwipeToken(stream, path, resampled, contactsAlong(path, g), arc, t0, t0 + durMs)
    }

    /**
     * A press on [c] that slid as it lifted: [path] is (dx, dy, dt) from [c]'s centre, kw and ms, as
     * the trace's `path` line gives it. Past the 12 dp tap bound, so a swipe of one key.
     */
    fun slide(c: Char, g: KeyboardGeometry, t0: Long, stream: StreamId, path: List<Triple<Float, Float, Long>>): SwipeToken {
        val code = g.alphabet.codeOf(c)
        var t = t0
        val pts = path.map { (dx, dy, dt) ->
            t += dt
            PathPoint(g.centerX(code) + dx, g.centerY(code) + dy, t)
        }
        var arc = 0f
        for (i in 1 until pts.size) arc += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        val resampled = FloatArray(2 * KineticaConstants.RESAMPLE_N)
        DtwMatcher().resample(pts, resampled)
        return SwipeToken(stream, pts, resampled, contactsAlong(pts, g), arc, pts.first().t, pts.last().t)
    }

    /** A traced right thumb on `b` in `black`: 80 ms still, then 0.34 kw up and right as it lifted. */
    val B_SLIDE: List<Triple<Float, Float, Long>> = listOf(
        Triple(0.13f, 0.155f, 0L), Triple(0.13f, 0.155f, 80L), Triple(0.19f, 0.105f, 6L), Triple(0.29f, 0.025f, 6L),
        Triple(0.36f, -0.035f, 3L), Triple(0.39f, -0.065f, 2L), Triple(0.39f, -0.065f, 4L),
    )

    /** A traced left thumb on `a` in the same word: 0.33 kw right as it lifted. */
    val A_SLIDE: List<Triple<Float, Float, Long>> = listOf(
        Triple(0.19f, -0.14f, 0L), Triple(0.19f, -0.14f, 26L), Triple(0.22f, -0.16f, 6L), Triple(0.28f, -0.16f, 9L),
        Triple(0.36f, -0.14f, 7L), Triple(0.42f, -0.14f, 6L), Triple(0.51f, -0.11f, 5L), Triple(0.51f, -0.11f, 4L),
    )

    /**
     * A realistic imperfect swipe: at every interior vertex the finger
     * overshoots the turn by [overshootKw] along the incoming direction before
     * correcting toward the next key. Perfect center-to-center paths mask
     * pruning bugs that only fire when local minima shift by a sample or two.
     */
    fun sloppySwipe(
        letters: String,
        g: KeyboardGeometry,
        t0: Long,
        durMs: Long,
        overshootKw: Float = 0.4f,
        stream: StreamId = StreamId.RIGHT,
    ): SwipeToken {
        val centers = ArrayList<Pair<Float, Float>>()
        var prev = -1
        for (ch in letters) {
            val code = g.alphabet.codeOf(ch)
            if (code == prev) continue
            centers.add(g.centerX(code) to g.centerY(code))
            prev = code
        }
        require(centers.size >= 2)
        val vertices = ArrayList<Pair<Float, Float>>()
        vertices.add(centers[0])
        for (i in 1 until centers.size) {
            val (px, py) = centers[i - 1]
            val (cx, cy) = centers[i]
            val len = sqrt((cx - px) * (cx - px) + (cy - py) * (cy - py))
            vertices.add(cx to cy)
            if (i < centers.size - 1 && len > 1e-3f) {
                vertices.add(cx + (cx - px) / len * overshootKw to cy + (cy - py) / len * overshootKw)
            }
        }
        val path = ArrayList<PathPoint>()
        val perSeg = 10
        val totalPts = (vertices.size - 1) * perSeg + 1
        var idx = 0
        for (s in 0 until vertices.size - 1) {
            val (x0, y0) = vertices[s]
            val (x1, y1) = vertices[s + 1]
            for (k in 0 until perSeg) {
                val f = k / perSeg.toFloat()
                val t = t0 + durMs * idx / (totalPts - 1)
                path.add(PathPoint(x0 + f * (x1 - x0), y0 + f * (y1 - y0), t))
                idx++
            }
        }
        path.add(PathPoint(vertices.last().first, vertices.last().second, t0 + durMs))
        var arc = 0f
        for (i in 1 until path.size) {
            val dx = path[i].x - path[i - 1].x
            val dy = path[i].y - path[i - 1].y
            arc += sqrt(dx * dx + dy * dy)
        }
        val resampled = FloatArray(2 * KineticaConstants.RESAMPLE_N)
        DtwMatcher().resample(path, resampled)
        return SwipeToken(stream, path, resampled, contactsAlong(path, g), arc, t0, t0 + durMs)
    }

    /**
     * One continuous swipe with a mid-path rest: the finger travels through
     * [before]'s key centers, rests on the last of them across a time gap
     * (many stationary samples), then resumes from that rest position through
     * [after]'s key centers. Models a thumb that pauses mid-word while the
     * other thumb acts, the resume-after-interruption pattern the merge's
     * split generators cover. [overshootKw] adds turn overshoot so the fixture
     * is not a perfect-center path.
     */
    fun dwellSwipe(
        before: String,
        after: String,
        g: KeyboardGeometry,
        t0: Long,
        travelMs: Long,
        restMs: Long,
        resumeMs: Long,
        overshootKw: Float = 0f,
        stream: StreamId = StreamId.LEFT,
        /**
         * Attach the [Dwell] marker GestureStream would produce for the rest
         * span. Off by default so the other fixtures stay dwell-free controls:
         * those goldens must keep proving the geometric split mechanisms
         * without dwell help.
         */
        markDwell: Boolean = false,
    ): SwipeToken {
        val beforeCenters = uniqueCenters(before, g)
        require(beforeCenters.isNotEmpty())
        val restCenter = beforeCenters.last()
        // The resumed leg starts at the rest position and visits the after-keys.
        val resumeCenters = ArrayList<Pair<Float, Float>>()
        resumeCenters.add(restCenter)
        for (c in uniqueCenters(after, g)) if (c != resumeCenters.last()) resumeCenters.add(c)
        require(resumeCenters.size >= 2) { "resume leg needs at least one new key" }

        val path = ArrayList<PathPoint>()
        appendPolyline(path, withOvershoot(beforeCenters, overshootKw), t0, t0 + travelMs)
        val restStart = t0 + travelMs
        val restEnd = restStart + restMs
        // Stationary samples across the pause: the held pointer keeps receiving
        // timestamped samples at the same coordinate while the other thumb moves.
        val restFirstIdx = path.size
        val restSamples = 12
        for (k in 0..restSamples) {
            val t = restStart + (restEnd - restStart) * k / restSamples
            path.add(PathPoint(restCenter.first, restCenter.second, t))
        }
        val restLastIdx = path.size - 1
        appendPolyline(path, withOvershoot(resumeCenters, overshootKw), restEnd, restEnd + resumeMs)

        var arc = 0f
        for (i in 1 until path.size) {
            val dx = path[i].x - path[i - 1].x
            val dy = path[i].y - path[i - 1].y
            arc += sqrt(dx * dx + dy * dy)
        }
        val resampled = FloatArray(2 * KineticaConstants.RESAMPLE_N)
        DtwMatcher().resample(path, resampled)
        val dwells = if (markDwell) {
            listOf(Dwell(restFirstIdx, restLastIdx, restStart, restEnd))
        } else {
            emptyList()
        }
        return SwipeToken(
            stream, path, resampled, contactsAlong(path, g), arc, t0, restEnd + resumeMs,
            dwells = dwells,
        )
    }

    /**
     * Key contacts along [path], the way a real gesture carries them.
     *
     * A device token gets these from GestureStream, which applies hysteresis. This is
     * a simpler approximation (nearest key per sample, consecutive samples on the same
     * key grouped into one contact), close enough for the merge, which uses a contact
     * only for the moment it began.
     */
    fun contactsAlong(path: List<PathPoint>, g: KeyboardGeometry): List<KeyContact> {
        val out = ArrayList<KeyContact>()
        var code = -1
        var enter = 0L
        for (p in path) {
            val k = g.nearestKey(p.x, p.y)
            if (k != code) {
                if (code >= 0) out.add(KeyContact(code, enter, p.t))
                code = k
                enter = p.t
            }
        }
        if (code >= 0 && path.isNotEmpty()) out.add(KeyContact(code, enter, path.last().t))
        return out
    }

    /** Key centers for a string, dropping consecutive duplicates. */
    private fun uniqueCenters(letters: String, g: KeyboardGeometry): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        var prev = -1
        for (ch in letters) {
            val code = g.alphabet.codeOf(ch)
            if (code == prev) continue
            out.add(g.centerX(code) to g.centerY(code))
            prev = code
        }
        return out
    }

    /** Overshoot each interior vertex along its incoming direction (as sloppySwipe). */
    private fun withOvershoot(
        centers: List<Pair<Float, Float>>,
        overshootKw: Float,
    ): List<Pair<Float, Float>> {
        if (overshootKw <= 0f || centers.size < 2) return centers
        val out = ArrayList<Pair<Float, Float>>()
        out.add(centers[0])
        for (i in 1 until centers.size) {
            val (px, py) = centers[i - 1]
            val (cx, cy) = centers[i]
            val len = sqrt((cx - px) * (cx - px) + (cy - py) * (cy - py))
            out.add(cx to cy)
            if (i < centers.size - 1 && len > 1e-3f) {
                out.add(cx + (cx - px) / len * overshootKw to cy + (cy - py) / len * overshootKw)
            }
        }
        return out
    }

    /** Interpolate ~10 samples per leg through [vertices], timestamps over [tStart,tEnd]. */
    private fun appendPolyline(
        path: ArrayList<PathPoint>,
        vertices: List<Pair<Float, Float>>,
        tStart: Long,
        tEnd: Long,
    ) {
        if (vertices.size < 2) {
            path.add(PathPoint(vertices[0].first, vertices[0].second, tStart))
            return
        }
        val perSeg = 10
        val totalPts = (vertices.size - 1) * perSeg + 1
        var idx = 0
        for (s in 0 until vertices.size - 1) {
            val (x0, y0) = vertices[s]
            val (x1, y1) = vertices[s + 1]
            for (k in 0 until perSeg) {
                val f = k / perSeg.toFloat()
                val t = tStart + (tEnd - tStart) * idx / (totalPts - 1)
                path.add(PathPoint(x0 + f * (x1 - x0), y0 + f * (y1 - y0), t))
                idx++
            }
        }
        path.add(PathPoint(vertices.last().first, vertices.last().second, tEnd))
    }
}
