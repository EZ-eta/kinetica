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

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ripple: each engine lift sends a wave out through the keys, and each key a swipe crosses a smaller
 * one ([CROSS_STRENGTH]). The static layer is drawn through a coarse mesh whose vertices move along
 * their radius from each live ripple; with none alive the layer is drawn plain.
 *
 * A ring buffer of [capacity] slots, so spawning and warping allocate nothing; the oldest ripple gives
 * way. The mesh's outer vertices never move, so the board's edge never pulls in, and no vertex moves
 * past [maxPushKw] however many waves meet there. The user's strength ([gain]) scales every wave's push,
 * reach and that cap together. No Android imports, so the wave is testable
 * without a device.
 */
class Ripples(val capacity: Int = CAPACITY) {

    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private val strengths = FloatArray(capacity)
    private val born = LongArray(capacity) { NEVER }
    private var next = 0
    private var lastBorn = NEVER

    /** A ripple's life, ms; the view sets it at the phone's animator scale ([MotionGate.scaled]). */
    var lifeMs = LIFE_MS

    /** Look > Motion > Ripple strength as a factor ([gain] of the percent): push, reach and cap alike. */
    var gain = 1f

    /** A wave from [x], [y]; [strength] scales its push and its reach, 1 for a lift. */
    fun spawn(x: Float, y: Float, now: Long, strength: Float = 1f) {
        val i = next
        next = (next + 1) % capacity
        xs[i] = x
        ys[i] = y
        strengths[i] = strength
        born[i] = now
        lastBorn = now
    }

    /** From 0 at birth to 1 at the end of its life; -1 for an empty or finished slot. */
    fun progress(i: Int, now: Long): Float {
        if (born[i] == NEVER || lifeMs <= 0L) return -1f
        val age = now - born[i]
        if (age < 0L || age >= lifeMs) return -1f
        return age / lifeMs.toFloat()
    }

    /** True while any ripple still moves the board. */
    fun anyAlive(now: Long): Boolean = lastBorn != NEVER && lifeMs > 0L && now - lastBorn < lifeMs

    fun clear() {
        born.fill(NEVER)
        lastBorn = NEVER
    }

    /**
     * [base], a grid of ([cols] + 1) x ([rows] + 1) vertices as x, y pairs row by row, moved by every
     * live ripple into [out]. The outer vertices are copied unmoved. [pxPerKw] turns the wave's kw into px.
     */
    fun warpInto(base: FloatArray, out: FloatArray, cols: Int, rows: Int, now: Long, pxPerKw: Float) {
        val n = (cols + 1) * (rows + 1) * 2
        System.arraycopy(base, 0, out, 0, n)
        if (pxPerKw <= 0f) return
        var live = 0
        for (i in 0 until capacity) {
            val p = progress(i, now)
            if (p < 0f) continue
            live++
            val cx = xs[i]
            val cy = ys[i]
            val strength = strengths[i] * gain
            // Past three widths of the front the wave is under a hundredth of its push: skipped unmeasured.
            val frontPx = REACH_KW * strength * p * pxPerKw
            val bandPx = FRONT_CUT_SIGMAS * FRONT_SIGMA_KW * pxPerKw
            for (r in 1 until rows) {
                for (c in 1 until cols) {
                    val k = 2 * (r * (cols + 1) + c)
                    val vx = base[k] - cx
                    val vy = base[k + 1] - cy
                    val d = sqrt(vx * vx + vy * vy)
                    if (d < MIN_DISTANCE_PX || abs(d - frontPx) > bandPx) continue
                    val off = offsetKw(d / pxPerKw, p, strength) * pxPerKw
                    out[k] += vx / d * off
                    out[k + 1] += vy / d * off
                }
            }
        }
        if (live < 2) return
        // Waves from a swipe's keys meet: their sum is held to one push, so no letter leaves its key.
        val maxPx = maxPushKw(gain) * pxPerKw
        for (r in 1 until rows) {
            for (c in 1 until cols) {
                val k = 2 * (r * (cols + 1) + c)
                val dx = out[k] - base[k]
                val dy = out[k + 1] - base[k + 1]
                val len = sqrt(dx * dx + dy * dy)
                if (len <= maxPx) continue
                out[k] = base[k] + dx * maxPx / len
                out[k + 1] = base[k + 1] + dy * maxPx / len
            }
        }
    }

    companion object {
        /** A fast swipe crosses a key every 30-50 ms, two thumbs at once: room for both within a life. */
        const val CAPACITY = 16
        const val NO_MESH = 0

        /** Long enough to see the wave cross a few keys, short enough to be gone before the next letter's. Set by eye. */
        const val LIFE_MS = 400L

        /** The wave's largest push, kw: a tenth of a key, seen without moving a letter off its key. Set by eye. */
        const val AMP_KW = 0.10f

        /** The wave's length, kw: about one key, so a key leans one way and its neighbour the other. Set by eye. */
        const val WAVELENGTH_KW = 0.9f

        /** The width of the moving front, kw: the wave reaches about a key either side of it. Set by eye. */
        const val FRONT_SIGMA_KW = 0.5f

        /** How far the front has gone at the end of the life, kw: about a third of a phone's board. Set by eye. */
        const val REACH_KW = 3.2f

        /** A crossed key's wave against a lift's, push and reach: the swipe moves the board, the lift lands it. Set by eye. */
        const val CROSS_STRENGTH = 0.6f

        /** The most any vertex moves, kw, however many waves meet: a little over one lift's peak. */
        const val MAX_PUSH_KW = 0.14f

        /** Ripple strength, percent: a quarter of the shipped wave up to twice it, whose cap still keeps a letter on its key. */
        const val MIN_STRENGTH = 25
        const val MAX_STRENGTH = 200
        const val DEFAULT_STRENGTH = 100

        /** The factor a strength in percent applies to every wave. */
        fun gain(percent: Int): Float = percent.coerceIn(MIN_STRENGTH, MAX_STRENGTH) / 100f

        /** The meeting waves' cap at [gain], kw: one lift's peak and a little more, at any strength. */
        fun maxPushKw(gain: Float): Float = MAX_PUSH_KW * gain

        /** Fronts this many sigmas away move a vertex by under 1.1% of the peak: not computed. */
        const val FRONT_CUT_SIGMAS = 3f

        /** A vertex about every 0.4 kw: coarse, but it draws a 0.9 kw wave. */
        const val MESH_STEP_KW = 0.4f
        const val MIN_COLS = 12
        const val MAX_COLS = 40
        const val MIN_ROWS = 6
        const val MAX_ROWS = 20

        private const val MIN_DISTANCE_PX = 0.5f
        private const val TWO_PI = (2.0 * Math.PI).toFloat()

        /** The wave's strength over the life: full at the lift, gone at the end. */
        fun envelope(p: Float): Float {
            val q = 1f - p.coerceIn(0f, 1f)
            return q * q
        }

        /** The push at [rKw] from the centre at [p], kw, outward when positive; [strength] scales push and reach. */
        fun offsetKw(rKw: Float, p: Float, strength: Float = 1f): Float {
            val u = rKw - REACH_KW * strength * p.coerceIn(0f, 1f)
            val g = u / FRONT_SIGMA_KW
            return AMP_KW * strength * envelope(p) * sin(TWO_PI * u / WAVELENGTH_KW) * exp(-0.5f * g * g)
        }

        /** Mesh columns for a board [widthPx] wide. */
        fun meshCols(widthPx: Float, pxPerKw: Float): Int = steps(widthPx, pxPerKw, MIN_COLS, MAX_COLS)

        /** Mesh rows for a board [heightPx] tall. */
        fun meshRows(heightPx: Float, pxPerKw: Float): Int = steps(heightPx, pxPerKw, MIN_ROWS, MAX_ROWS)

        private fun steps(px: Float, pxPerKw: Float, min: Int, max: Int): Int {
            if (px <= 0f || pxPerKw <= 0f) return NO_MESH
            return ceil(px / pxPerKw / MESH_STEP_KW).toInt().coerceIn(min, max)
        }

        /** The unmoved grid over [widthPx] x [heightPx] into [out], row by row. */
        fun fillGrid(out: FloatArray, cols: Int, rows: Int, widthPx: Float, heightPx: Float) {
            for (r in 0..rows) {
                for (c in 0..cols) {
                    val k = 2 * (r * (cols + 1) + c)
                    out[k] = widthPx * c / cols
                    out[k + 1] = heightPx * r / rows
                }
            }
        }

        /** Floats a [cols] x [rows] mesh holds. */
        fun meshFloats(cols: Int, rows: Int): Int = (cols + 1) * (rows + 1) * 2

        private const val NEVER = Long.MIN_VALUE / 2
    }
}
