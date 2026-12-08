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
import kotlin.math.sqrt

/**
 * Per-key tap offsets fitted from taps whose letter is known, and a held-out check of them.
 *
 * A thumb misses a key by a habit of that key more than of the thumb, so the offset is per key and
 * thumb, pulled toward the thumb's own mean by [KineticaConstants.TAP_CALIBRATION_PRIOR_TAPS] and
 * capped at [KineticaConstants.TAP_CALIBRATION_CAP_KW]. [heldOut] says whether the offsets read taps
 * they were not fitted on better than none; [tapCode] reads a tap through them.
 */
object TapCalibration {

    /** A tap and the letter it was meant as: kw on the board it was typed on; [word] groups taps for [heldOut]. */
    class LabelledTap(val stream: StreamId, val xKw: Float, val yKw: Float, val code: Int, val word: Int)

    /** Where a tap lands from its key's centre, kw, per thumb and letter code. */
    class Fit internal constructor(internal val xs: Array<FloatArray>, internal val ys: Array<FloatArray>) {
        fun dx(stream: StreamId, code: Int): Float = xs[stream.ordinal][code]
        fun dy(stream: StreamId, code: Int): Float = ys[stream.ordinal][code]

        /** The letters it holds an offset for: its board's alphabet. */
        val letters: Int get() = xs[0].size

        companion object {
            /** No offsets: every key read where it is drawn. */
            fun none(g: KeyboardGeometry): Fit {
                val n = StreamId.entries.size
                return Fit(Array(n) { FloatArray(g.letterCount) }, Array(n) { FloatArray(g.letterCount) })
            }
        }
    }

    /**
     * Raw reading against the fitted one on taps the fit never saw, one word left out at a time.
     * [lost] counts taps the raw reading got right and the fitted one wrong, [gained] the other way.
     */
    class Check(
        val taps: Int,
        val rawHits: Int,
        val fitHits: Int,
        val rawMeanKw: Float,
        val fitMeanKw: Float,
        val lost: Int,
        val gained: Int,
    ) {
        /** More taps on their letter and none lost: the strict bar, which S8's card-to-paragraph fit missed by 3 taps. */
        val beatsRaw: Boolean get() = fitHits > rawHits && lost == 0

        /** More taps on their letter than raw, losses allowed: the bar a calibration run must clear to apply. */
        val netGain: Boolean get() = fitHits > rawHits
    }

    /**
     * The board a fit was made on: its letters' centres, kw, and the key width, dp. An offset is a
     * habit of a place on the screen, so a fit is read only on the board it was made on.
     */
    class Board(
        val letters: Int,
        internal val present: BooleanArray,
        internal val centersX: FloatArray,
        internal val centersY: FloatArray,
        val keyWidthDp: Float,
    ) {
        /** [g] at [keyWidthDp] is this board: the same letters, each centre and the key width within their bounds. */
        fun matches(g: KeyboardGeometry, keyWidthDp: Float): Boolean {
            if (g.letterCount != letters || this.keyWidthDp <= 0f) return false
            if (abs(keyWidthDp / this.keyWidthDp - 1f) > KineticaConstants.TAP_CALIBRATION_BOARD_WIDTH_RATIO) return false
            for (code in 0 until letters) {
                if (g.hasKey(code) != present[code]) return false
                if (!present[code]) continue
                if (abs(g.centerX(code) - centersX[code]) > KineticaConstants.TAP_CALIBRATION_BOARD_KW) return false
                if (abs(g.centerY(code) - centersY[code]) > KineticaConstants.TAP_CALIBRATION_BOARD_KW) return false
            }
            return true
        }

        companion object {
            fun of(g: KeyboardGeometry, keyWidthDp: Float): Board {
                val n = g.letterCount
                val present = BooleanArray(n) { g.hasKey(it) }
                return Board(
                    n, present,
                    FloatArray(n) { if (present[it]) g.centerX(it) else 0f },
                    FloatArray(n) { if (present[it]) g.centerY(it) else 0f },
                    keyWidthDp,
                )
            }
        }
    }

    /** Why a word's taps cannot be labelled. */
    enum class Refusal { NOT_TAPS, COUNT, OFF_BOARD }

    /** A word's taps paired with its letters, or the reason they are not. */
    class Labelled(val taps: List<LabelledTap>?, val refusal: Refusal?, val tapCount: Int, val letters: Int)

    /**
     * Pairs [tokens] in time order with the letters of [word], one tap per letter, each in [group]:
     * every token a tap with a place of its own, every letter one of [g]'s keys (accents folded).
     * With [slides], a press that slid no further than [KineticaConstants.TAP_CALIBRATION_SLIDE_KW]
     * counts as a tap where it landed: the card asks where a thumb lands, and a slide lands too.
     */
    fun label(word: String, tokens: List<InputToken>, g: KeyboardGeometry, group: Int, slides: Boolean = false): Labelled {
        val folded = AccentFolder.fold(word.lowercase())
        val landings = tokens.mapNotNull { landing(it, slides) }
        if (landings.size != tokens.size || landings.any { it.x <= TapToken.NO_KEY_KW }) {
            return Labelled(null, Refusal.NOT_TAPS, landings.size, folded.length)
        }
        val codes = IntArray(folded.length) { g.alphabet.codeOf(folded[it]) }
        if (codes.any { !g.hasKey(it) }) return Labelled(null, Refusal.OFF_BOARD, landings.size, folded.length)
        if (landings.size != codes.size) return Labelled(null, Refusal.COUNT, landings.size, folded.length)
        val ordered = landings.sortedBy { it.t }
        return Labelled(
            ordered.mapIndexed { i, l -> LabelledTap(l.stream, l.x, l.y, codes[i], group) },
            null, landings.size, folded.length,
        )
    }

    /** Where a token's thumb came down, kw, or null when it is no tap (nor, with [slides], a short slide). */
    private fun landing(token: InputToken, slides: Boolean): Landing? = when {
        token is TapToken -> Landing(token.streamId, token.x, token.y, token.tStart)
        slides && token is SwipeToken && !token.softStart && token.rawPath.isNotEmpty() &&
            token.arcLen <= KineticaConstants.TAP_CALIBRATION_SLIDE_KW ->
            token.rawPath.first().let { Landing(token.streamId, it.x, it.y, token.tStart) }
        else -> null
    }

    private class Landing(val stream: StreamId, val x: Float, val y: Float, val t: Long)

    /** Where [stream]'s taps land from their keys' centres on average, kw (x right, y down); null with none. */
    fun thumbMean(taps: List<LabelledTap>, stream: StreamId, g: KeyboardGeometry): FloatArray? {
        val mine = taps.filter { it.stream == stream && g.hasKey(it.code) }
        if (mine.isEmpty()) return null
        return floatArrayOf(
            mine.map { it.xKw - g.centerX(it.code) }.average().toFloat(),
            mine.map { it.yKw - g.centerY(it.code) }.average().toFloat(),
        )
    }

    /**
     * Kept taps read raw and fitted, over the last [window] to twice [window] taps: two buckets, the
     * older dropped when the newer fills. A net loss is fewer fitted hits than raw once the window is full.
     */
    class Tally(
        var olderTaps: Int = 0,
        var olderRaw: Int = 0,
        var olderFit: Int = 0,
        var newerTaps: Int = 0,
        var newerRaw: Int = 0,
        var newerFit: Int = 0,
        private val window: Int = KineticaConstants.TAP_CALIBRATION_CHECK_TAPS,
    ) {
        val taps: Int get() = olderTaps + newerTaps
        val rawHits: Int get() = olderRaw + newerRaw
        val fitHits: Int get() = olderFit + newerFit

        fun add(raw: Boolean, fit: Boolean) {
            newerTaps++
            if (raw) newerRaw++
            if (fit) newerFit++
            if (newerTaps >= window) {
                olderTaps = newerTaps
                olderRaw = newerRaw
                olderFit = newerFit
                newerTaps = 0
                newerRaw = 0
                newerFit = 0
            }
        }

        /** Each of [labelled]'s taps read on [g] raw and through [fit], added. */
        fun addAll(labelled: List<LabelledTap>, fit: Fit, g: KeyboardGeometry) {
            for (t in labelled) {
                add(g.letterNear(t.xKw, t.yKw) == t.code, letterAt(fit, t.stream, t.xKw, t.yKw, g) == t.code)
            }
        }

        val netLoss: Boolean get() = taps >= window && fitHits < rawHits
    }

    /** The offsets of [taps] on [g]; a tap on a letter [g] does not draw is skipped. */
    fun fit(
        taps: List<LabelledTap>,
        g: KeyboardGeometry,
        prior: Float = KineticaConstants.TAP_CALIBRATION_PRIOR_TAPS,
        capKw: Float = KineticaConstants.TAP_CALIBRATION_CAP_KW,
    ): Fit {
        val out = Fit.none(g)
        for (stream in StreamId.entries) {
            val n = IntArray(g.letterCount)
            val sx = FloatArray(g.letterCount)
            val sy = FloatArray(g.letterCount)
            var all = 0
            var mx = 0f
            var my = 0f
            for (t in taps) {
                if (t.stream != stream || !g.hasKey(t.code)) continue
                val rx = t.xKw - g.centerX(t.code)
                val ry = t.yKw - g.centerY(t.code)
                n[t.code]++
                sx[t.code] += rx
                sy[t.code] += ry
                all++
                mx += rx
                my += ry
            }
            if (all > 0) {
                mx /= all
                my /= all
            }
            for (code in 0 until g.letterCount) {
                if (!g.hasKey(code)) continue
                // A key's own mean weighed against its thumb's: with no taps of its own it is the thumb's.
                var ox = (sx[code] + prior * mx) / (n[code] + prior)
                var oy = (sy[code] + prior * my) / (n[code] + prior)
                val len = sqrt(ox * ox + oy * oy)
                if (len > capKw) {
                    ox *= capKw / len
                    oy *= capKw / len
                }
                out.xs[stream.ordinal][code] = ox
                out.ys[stream.ordinal][code] = oy
            }
        }
        return out
    }

    /**
     * The letter a tap at the point means under [fit]: the key whose rect, moved by its offset, holds
     * the point, the nearest moved centre where two or none do. Off the letter block, -1, as
     * [KeyboardGeometry.letterNear]. With no offsets it reads as [KeyboardGeometry.letterNear].
     */
    fun letterAt(fit: Fit, stream: StreamId, xKw: Float, yKw: Float, g: KeyboardGeometry): Int {
        if (g.letterNear(xKw, yKw) == -1) return -1
        var best = -1
        var bestD = Float.MAX_VALUE
        var holders = 0
        var holder = -1
        for (code in 0 until g.letterCount) {
            if (!g.hasKey(code)) continue
            val ox = fit.dx(stream, code)
            val oy = fit.dy(stream, code)
            if (g.insideInflated(xKw - ox, yKw - oy, code, 0f)) {
                holders++
                holder = code
            }
            val d = g.distToCenter(xKw - ox, yKw - oy, code)
            if (d < bestD) {
                bestD = d
                best = code
            }
        }
        if (holders == 1) return holder
        if (holders == 0) return best
        // Moved rects overlap: the nearest moved centre among those that hold the point.
        var pick = -1
        var pickD = Float.MAX_VALUE
        for (code in 0 until g.letterCount) {
            if (!g.hasKey(code)) continue
            val ox = fit.dx(stream, code)
            val oy = fit.dy(stream, code)
            if (!g.insideInflated(xKw - ox, yKw - oy, code, 0f)) continue
            val d = g.distToCenter(xKw - ox, yKw - oy, code)
            if (d < pickD) {
                pickD = d
                pick = code
            }
        }
        return pick
    }

    /**
     * The letter a tap that landed on [downCode] means under [fit]: [letterAt] at its down point. No
     * fit, a fit for another alphabet, or a reading that is no letter key keeps [downCode]. Taps
     * only: a swipe's first key is where it began.
     */
    fun tapCode(fit: Fit?, stream: StreamId, xKw: Float, yKw: Float, downCode: Int, g: KeyboardGeometry): Int {
        if (fit == null || fit.letters != g.letterCount || !g.hasKey(downCode)) return downCode
        val read = letterAt(fit, stream, xKw, yKw, g)
        return if (g.hasKey(read)) read else downCode
    }

    /** Leaves each word out in turn, fits the rest, and reads the word's taps raw and fitted. */
    fun heldOut(
        taps: List<LabelledTap>,
        g: KeyboardGeometry,
        prior: Float = KineticaConstants.TAP_CALIBRATION_PRIOR_TAPS,
        capKw: Float = KineticaConstants.TAP_CALIBRATION_CAP_KW,
    ): Check {
        var n = 0
        var rawHits = 0
        var fitHits = 0
        var rawSum = 0f
        var fitSum = 0f
        var lost = 0
        var gained = 0
        for (word in taps.map { it.word }.distinct()) {
            val fit = fit(taps.filter { it.word != word }, g, prior, capKw)
            for (t in taps) {
                if (t.word != word || !g.hasKey(t.code)) continue
                n++
                val raw = g.letterNear(t.xKw, t.yKw) == t.code
                val fitted = letterAt(fit, t.stream, t.xKw, t.yKw, g) == t.code
                if (raw) rawHits++
                if (fitted) fitHits++
                if (raw && !fitted) lost++
                if (fitted && !raw) gained++
                rawSum += g.distToCenter(t.xKw, t.yKw, t.code)
                fitSum += g.distToCenter(t.xKw - fit.dx(t.stream, t.code), t.yKw - fit.dy(t.stream, t.code), t.code)
            }
        }
        return Check(n, rawHits, fitHits, if (n > 0) rawSum / n else 0f, if (n > 0) fitSum / n else 0f, lost, gained)
    }
}
