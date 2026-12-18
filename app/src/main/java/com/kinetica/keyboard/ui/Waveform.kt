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

import com.kinetica.keyboard.engine.models.StreamId
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The wave riding the trail: an oscillator per thumb whose amplitude follows the thumb's speed and
 * whose frequency rises on a curve, so a quick straight run swings wide and slow while a letter's
 * turn ripples tight. The phase is laid along the path; a travelling term moves the wave along it.
 *
 * No Android imports, so the wave is testable without a device.
 */
object Waveform {

    /** Below [SLOW_KW_S] the smallest swing, past [FAST_KW_S] the widest. */
    const val SLOW_KW_S = 2f
    const val FAST_KW_S = 12f

    /** The swing either side of the path, as a share of the trail's width. */
    const val AMP_MIN = 0.1f
    const val AMP_MAX = 1.1f

    /** Each thumb's wavelength on a straight run, kw: two oscillators, never in step. */
    const val WAVELENGTH_LEFT_KW = 0.9f
    const val WAVELENGTH_RIGHT_KW = 0.65f

    /** At a quarter turn the wavelength is this many times shorter, plus one. */
    const val CURVE_GAIN = 2f
    private const val FULL_TURN_RAD = (PI / 2).toFloat()

    /** Each thumb's travel, radians a second. */
    const val OMEGA_LEFT = 9f
    const val OMEGA_RIGHT = 12f

    /** The right thumb's colour, this far round the hue circle from the left's. */
    const val RIGHT_HUE_SHIFT = 150f

    /** Where each thumb's oscillator starts a run. */
    fun startPhase(stream: StreamId): Float = if (stream == StreamId.RIGHT) (PI / 2).toFloat() else 0f

    fun amplitudePx(speedKwS: Float, widthPx: Float): Float {
        val s = ((speedKwS - SLOW_KW_S) / (FAST_KW_S - SLOW_KW_S)).coerceIn(0f, 1f)
        return widthPx * (AMP_MIN + (AMP_MAX - AMP_MIN) * s)
    }

    /** The widest swing, for the layer's bounds. */
    fun widestPx(widthPx: Float): Float = widthPx * AMP_MAX

    /** The phase gained over [segPx] of path bending by [turnRad], on a board of [pxPerKw]. */
    fun phaseStep(segPx: Float, turnRad: Float, pxPerKw: Float, stream: StreamId): Float {
        if (pxPerKw <= 0f || segPx <= 0f) return 0f
        val base = if (stream == StreamId.RIGHT) WAVELENGTH_RIGHT_KW else WAVELENGTH_LEFT_KW
        val wavelengthPx = base * pxPerKw / (1f + CURVE_GAIN * (turnRad / FULL_TURN_RAD).coerceIn(0f, 1f))
        return (2 * PI).toFloat() * segPx / wavelengthPx
    }

    /** The offset from the path at [phase], swing [amp], [timeMs] into the wave's travel. */
    fun offset(phase: Float, amp: Float, timeMs: Long, stream: StreamId): Float {
        val omega = if (stream == StreamId.RIGHT) OMEGA_RIGHT else OMEGA_LEFT
        return amp * sin(phase - omega * ((timeMs % TRAVEL_WRAP_MS) / 1000f))
    }

    /** The wave's drawn spacing, dp: fine enough that a fast stroke's swing stays a curve. Set by eye. */
    const val STEP_DP = 3f

    /** The most steps one piece is drawn in. */
    const val MAX_STEPS = 16

    /** Full travel this long after the last point was laid, ms; then it slows. */
    const val TRAVEL_HOLD_MS = 1700f

    /** The slowing, ms: from full travel to still. */
    const val TRAVEL_EASE_MS = 300f

    /** Past this, ms after the last point, a kept wave is still and asks no frames. */
    const val STILL_MS: Long = (TRAVEL_HOLD_MS + TRAVEL_EASE_MS).toLong()

    /** Steps for a piece [lenPx] long at [stepPx] apart, at least one. */
    fun steps(lenPx: Float, stepPx: Float): Int =
        if (stepPx <= 0f || !lenPx.isFinite()) 1 else ceil(lenPx / stepPx).toInt().coerceIn(1, MAX_STEPS)

    /**
     * Wave ms travelled [sinceMs] after the last point was laid: in step with the clock, then slowing
     * linearly over [TRAVEL_EASE_MS] to still, so a kept wave settles instead of freezing mid-swing.
     */
    fun travelMs(sinceMs: Long): Float {
        val s = sinceMs.toFloat().coerceAtLeast(0f)
        if (s <= TRAVEL_HOLD_MS) return s
        val e = (s - TRAVEL_HOLD_MS).coerceAtMost(TRAVEL_EASE_MS)
        return TRAVEL_HOLD_MS + e - e * e / (2f * TRAVEL_EASE_MS)
    }

    /**
     * The piece from (sx, sy) by control (cx, cy) to (ex, ey) as [steps] + 1 points into [out] (x, y
     * pairs), each pushed along the curve's normal by the wave there plus [shift]. Phase and swing are
     * laid along the curve as its points are, so pieces meet where their ends meet.
     */
    fun pieceInto(
        out: FloatArray,
        sx: Float, sy: Float, cx: Float, cy: Float, ex: Float, ey: Float,
        phS: Float, phC: Float, phE: Float,
        ampS: Float, ampC: Float, ampE: Float,
        timeMs: Long,
        stream: StreamId,
        shift: Float,
        steps: Int,
    ) {
        for (j in 0..steps) {
            val t = j / steps.toFloat()
            val u = 1f - t
            val a = u * u
            val b = 2f * u * t
            val c = t * t
            val x = a * sx + b * cx + c * ex
            val y = a * sy + b * cy + c * ey
            var dx = 2f * u * (cx - sx) + 2f * t * (ex - cx)
            var dy = 2f * u * (cy - sy) + 2f * t * (ey - cy)
            var len = sqrt(dx * dx + dy * dy)
            if (len <= 0f) {
                dx = ex - sx
                dy = ey - sy
                len = sqrt(dx * dx + dy * dy)
            }
            if (len <= 0f) {
                out[2 * j] = x
                out[2 * j + 1] = y
                continue
            }
            val off = offset(a * phS + b * phC + c * phE, a * ampS + b * ampC + c * ampE, timeMs, stream) + shift
            out[2 * j] = x - dy / len * off
            out[2 * j + 1] = y + dx / len * off
        }
    }

    // The travel's clock wraps so a long uptime keeps a float's millisecond precision; the wrap is one
    // skipped frame of travel every half hour.
    private const val TRAVEL_WRAP_MS = 2_000_000L
}
