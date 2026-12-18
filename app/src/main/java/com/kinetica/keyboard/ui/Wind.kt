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

package com.kinetica.keyboard.ui

import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Wind: after a swipe lifts, its trail is drawn again from start to end, then drifts off along the
 * stroke's last heading and upward, wavering and thinning until it is gone. A faster stroke blows
 * harder: the copy lives longer and drifts further; a slow one leaves none. Look > Motion > Wind
 * strength scales the whole gust by [gain].
 *
 * No Android imports, so the gust is testable without a device.
 */
object Wind {

    /** Mean stroke speeds, kw/s: under the floor no gust, past the ceiling the strongest. Set by eye. */
    const val FLOOR_KW_S = 4f
    const val CEILING_KW_S = 16f

    /** A gust's life: the weakest, and what the strongest adds. */
    const val BASE_LIFE_MS = 260L
    const val EXTRA_LIFE_MS = 340L

    /** How far the copy drifts over its life, kw: the weakest, and what the strongest adds. */
    const val BASE_DRIFT_KW = 0.4f
    const val EXTRA_DRIFT_KW = 1.2f

    /** The share of its life the copy takes to be drawn again from start to end. */
    const val REPLAY_SHARE = 0.25f

    /** The waver across the drift at the strongest, kw. */
    const val WAVER_KW = 0.15f

    /** How much the drift leans upward over the stroke's own heading. */
    const val LIFT = 0.6f

    /** Points kept per gust: the stroke resampled by index to at most this many. */
    const val MAX_POINTS = 48

    /**
     * Wind strength, percent: the slider's ends, the value that draws the vc153 gust (gain 1) and the
     * default, twice that: at gain 1 a typical 8-9 kw/s stroke drifted under 1 kw, mostly hidden under
     * its own fading trail, and the gate read it as barely there.
     */
    const val MIN_STRENGTH = 10
    const val MAX_STRENGTH = 100
    const val STRENGTH_AT_GAIN_ONE = 30
    const val DEFAULT_STRENGTH = 60

    /** The gust's gain from the stored [percent]: 1 at [STRENGTH_AT_GAIN_ONE]. */
    fun gain(percent: Int): Float = percent.coerceIn(MIN_STRENGTH, MAX_STRENGTH) / STRENGTH_AT_GAIN_ONE.toFloat()

    /**
     * The gust's strength, 0 to 1, from the stroke's mean speed; 0 means no gust. A higher [gain]
     * lowers the floor, so slower strokes blow too; the ceiling stays.
     */
    fun strength(meanKwS: Float, gain: Float = 1f): Float {
        val floor = (FLOOR_KW_S / gain.coerceAtLeast(MIN_GAIN)).coerceAtMost(CEILING_KW_S - 1f)
        return ((meanKwS - floor) / (CEILING_KW_S - floor)).coerceIn(0f, 1f)
    }

    private const val MIN_GAIN = 0.1f

    /** Mean speed of a stroke [lengthPx] long drawn over [ms]. */
    fun meanKwS(lengthPx: Float, ms: Long, pxPerKw: Float): Float =
        if (ms <= 0L || pxPerKw <= 0f) 0f else lengthPx / pxPerKw * 1000f / ms

    /** A gust's life; [gain] lengthens it by its square root, so a strong gust is seen, not dragged. */
    fun lifeMs(strength: Float, gain: Float = 1f): Long =
        ((BASE_LIFE_MS + EXTRA_LIFE_MS * strength.coerceIn(0f, 1f)) * sqrt(gain.coerceAtLeast(MIN_GAIN))).toLong()

    /** How many of [count] points show at progress [p]: the replay from the first point. */
    fun shown(count: Int, p: Float): Int =
        if (count <= 0) 0 else (count * (p / REPLAY_SHARE)).toInt().coerceIn(1, count)

    /** The copy's width share at [p]: it thins to nothing. */
    fun width(p: Float): Float = (1f - p).coerceIn(0f, 1f)

    /** The width share at the stroke's start: the copy tapers there, as the live trail does with age. */
    const val TAIL_WIDTH_SHARE = 0.35f

    /** Point [k] of [n]'s width share along the stroke: [TAIL_WIDTH_SHARE] at its start, full at the lift. */
    fun along(k: Int, n: Int): Float =
        if (n <= 1) 1f else TAIL_WIDTH_SHARE + (1f - TAIL_WIDTH_SHARE) * k.coerceIn(0, n - 1) / (n - 1).toFloat()

    /**
     * The copy's alpha share at [p]: at gain 1 faster than the width, so it ends as a faint thread;
     * a higher [gain] holds it longer, linear at 2.
     */
    fun alpha(p: Float, gain: Float = 1f): Float {
        val q = (1f - p).coerceIn(0f, 1f)
        return q.pow(2f / gain.coerceAtLeast(MIN_GAIN))
    }

    /**
     * Point [k] of [n]'s offset at progress [p], in px, into [out] (dx, dy): drift along the heading
     * ([dirX], [dirY], unit) lifted upward, eased out; the stroke's start drifts a little further, so
     * the copy loosens; a waver across the drift grows with age and strength. Both scale with [gain].
     */
    fun offsetInto(
        out: FloatArray, k: Int, n: Int, p: Float, strength: Float, dirX: Float, dirY: Float, pxPerKw: Float, gain: Float = 1f,
    ) {
        val s = strength.coerceIn(0f, 1f)
        val q = p.coerceIn(0f, 1f)
        val ease = 1f - (1f - q) * (1f - q)
        val fromStart = if (n <= 1) 0f else 1f - k / (n - 1).toFloat()
        val drift = (BASE_DRIFT_KW + EXTRA_DRIFT_KW * s) * ease * (0.7f + 0.3f * fromStart) * pxPerKw * gain
        var hx = dirX
        var hy = dirY - LIFT
        val len = sqrt(hx * hx + hy * hy)
        if (len > 0f) {
            hx /= len
            hy /= len
        } else {
            hx = 0f
            hy = -1f
        }
        val waver = WAVER_KW * s * q * sin(k * 0.9f + q * 6f) * pxPerKw * gain
        out[0] = hx * drift - hy * waver
        out[1] = hy * drift + hx * waver
    }
}

/**
 * The gusts alive now, [SLOTS] of them, each up to [Wind.MAX_POINTS] points, in arrays sized once:
 * a lift's gust allocates nothing. The newest takes the oldest's slot.
 */
class WindGusts {

    private val xs = Array(SLOTS) { FloatArray(Wind.MAX_POINTS) }
    private val ys = Array(SLOTS) { FloatArray(Wind.MAX_POINTS) }
    private val counts = IntArray(SLOTS)
    private val born = LongArray(SLOTS) { NEVER }
    private val lives = LongArray(SLOTS)
    private val strengths = FloatArray(SLOTS)
    private val gains = FloatArray(SLOTS) { 1f }
    // Each point's colour as the trail drew it: a rainbow or gradient stroke blows away in its own colours.
    private val colors = Array(SLOTS) { IntArray(Wind.MAX_POINTS) }
    private val dirXs = FloatArray(SLOTS)
    private val dirYs = FloatArray(SLOTS)
    private var next = 0

    /** Real ms per gust ms: the phone's animator scale ([MotionGate.scaled]). */
    var timeScale = 1f

    /**
     * A gust of [strength] at [gain] from [now]; returns its slot, filled by [put], closed by [finish].
     * The gain is kept with it: a slider moved mid-gust changes the next one.
     */
    fun start(strength: Float, now: Long, gain: Float = 1f): Int {
        val i = next
        next = (next + 1) % SLOTS
        counts[i] = 0
        born[i] = now
        lives[i] = MotionGate.scaled(Wind.lifeMs(strength, gain), timeScale)
        strengths[i] = strength
        gains[i] = gain
        dirXs[i] = 0f
        dirYs[i] = 0f
        return i
    }

    /** A point at [x], [y] drawn in [color], opaque ARGB. */
    fun put(i: Int, x: Float, y: Float, color: Int = 0) {
        val c = counts[i]
        if (c >= Wind.MAX_POINTS) return
        xs[i][c] = x
        ys[i][c] = y
        colors[i][c] = color
        counts[i] = c + 1
    }

    /** The heading from the last two points; a gust of fewer than two points is dropped. */
    fun finish(i: Int) {
        val c = counts[i]
        if (c < 2) {
            born[i] = NEVER
            return
        }
        val dx = xs[i][c - 1] - xs[i][c - 2]
        val dy = ys[i][c - 1] - ys[i][c - 2]
        val len = sqrt(dx * dx + dy * dy)
        if (len > 0f) {
            dirXs[i] = dx / len
            dirYs[i] = dy / len
        }
    }

    /** 0 at the lift to 1 at the end; -1 for an empty or finished slot. */
    fun progress(i: Int, now: Long): Float {
        if (born[i] == NEVER || lives[i] <= 0L) return -1f
        val age = now - born[i]
        if (age < 0L || age >= lives[i]) return -1f
        return age / lives[i].toFloat()
    }

    fun count(i: Int): Int = counts[i]
    fun x(i: Int, k: Int): Float = xs[i][k]
    fun y(i: Int, k: Int): Float = ys[i][k]
    fun strength(i: Int): Float = strengths[i]
    fun gain(i: Int): Float = gains[i]
    fun color(i: Int, k: Int): Int = colors[i][k]
    fun dirX(i: Int): Float = dirXs[i]
    fun dirY(i: Int): Float = dirYs[i]

    fun anyAlive(now: Long): Boolean {
        for (i in 0 until SLOTS) if (progress(i, now) >= 0f) return true
        return false
    }

    fun clear() {
        born.fill(NEVER)
    }

    companion object {
        /** One per thumb: two strokes lifted together each blow their own. */
        const val SLOTS = 2

        /**
         * The stride over a run of [n] points that, with the last point added after it, keeps a gust
         * within [Wind.MAX_POINTS]: indices 0, stride, ... below n - 1, then n - 1.
         */
        fun stride(n: Int): Int =
            if (n <= Wind.MAX_POINTS) 1 else (n - 1 + Wind.MAX_POINTS - 2) / (Wind.MAX_POINTS - 1)

        private const val NEVER = Long.MIN_VALUE / 2
    }
}
