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

/**
 * The line drawn round each key, in px. Capped at a share of the narrowest key's shorter side, so
 * the widest setting on the 24 dp landscape keys still leaves the label its room.
 *
 * No Android imports, so the rule is testable without a device.
 */
object KeyBorder {

    const val MIN_DP = 1
    const val MAX_DP = 4

    /**
     * 4 dp is 14% of a 29 dp portrait key inside its gaps; on the 19 dp narrowest landscape key the
     * line stops near 3 dp.
     */
    const val MAX_SHARE = 0.15f

    /** The width for [widthDp] (0 = off); [narrowestSidePx] 0 means no layout yet, so no cap. */
    fun widthPx(widthDp: Int, density: Float, narrowestSidePx: Float): Float {
        if (widthDp <= 0) return 0f
        val px = widthDp.coerceIn(MIN_DP, MAX_DP) * density
        return if (narrowestSidePx > 0f) minOf(px, narrowestSidePx * MAX_SHARE) else px
    }

    /** The line's colour: its own when one is set, else the theme's hint colour, as before. */
    fun color(own: Int?, themeHint: Int): Int = own ?: themeHint

    /** How far the stroked rect sits inside the key, so the line stays within it. */
    fun inset(widthPx: Float): Float = widthPx / 2f

    /** How the line's colour runs across the board. */
    enum class Style(val stored: String) {
        /** Every key in the one border colour, as before. */
        ONE("one"),
        /** The border colour's hue turned once round the wheel, left to right. */
        RAINBOW("rainbow"),
        /** The border colour on the left to the second colour on the right. */
        GRADIENT("gradient"),
        ;

        companion object {
            /** An unknown or missing value is [ONE], today's look. */
            fun of(stored: String?): Style = entries.firstOrNull { it.stored == stored } ?: ONE
        }
    }

    /**
     * A theme's border is its hint grey, saturation 0.15 at most: the rainbow lifts it to this, so
     * the style shows on any border. A colour above it keeps its own.
     */
    const val RAINBOW_MIN_SAT = 0.6f

    /**
     * The line's colour for a key whose centre sits [fraction] of the way across the board, [from]
     * the border colour, [to] the gradient's second. Alpha is [from]'s in the rainbow.
     */
    fun colorAt(style: Style, fraction: Float, from: Int, to: Int): Int {
        val f = fraction.coerceIn(0f, 1f)
        return when (style) {
            Style.ONE -> from
            Style.GRADIENT -> blend(from, to, f)
            Style.RAINBOW -> {
                val turned = (Hsv.hueOf(from) + 360f * f) % 360f
                val sat = maxOf(Hsv.saturationOf(from), RAINBOW_MIN_SAT)
                (Hsv.toColor(turned, sat, Hsv.valueOf(from)) and 0x00FFFFFF) or (from and 0xFF000000.toInt())
            }
        }
    }

    /**
     * Where [centreX] sits between the board's [left] and [right] edges, 0 to 1: the span is the keys'
     * own, so a split's two halves share one run of colour. An empty span is the middle.
     */
    fun fractionOf(centreX: Float, left: Float, right: Float): Float =
        if (right > left) ((centreX - left) / (right - left)).coerceIn(0f, 1f) else 0.5f

    /** Border drift: the colours travel one board width in this, slow enough to read as calm. */
    const val DRIFT_PERIOD_MS = 8_000L

    /** Drift alone redraws at most every this: 30 fps moves a colour under 1% of the board a frame. */
    const val DRIFT_FRAME_MS = 33L

    /** How far the drift has travelled at [nowMs], in board widths, 0 to 1, over [periodMs]. */
    fun phaseAt(nowMs: Long, periodMs: Long = DRIFT_PERIOD_MS): Float =
        if (periodMs <= 0L) 0f else (nowMs.mod(periodMs)).toFloat() / periodMs

    /**
     * A key's place on the board moved [phase] board widths to the right. The rainbow wraps, since
     * its hue does; the gradient runs back and forth, so its two ends never meet at a seam.
     */
    fun shifted(style: Style, fraction: Float, phase: Float): Float = when (style) {
        Style.ONE -> fraction
        Style.RAINBOW -> (fraction - phase).mod(1f)
        Style.GRADIENT -> {
            val u = (fraction - phase).mod(2f)
            if (u > 1f) 2f - u else u
        }
    }

    /** The wait before drift's next frame when a frame began [sinceFrameMs] ago. */
    fun driftDelayMs(sinceFrameMs: Long): Long = (DRIFT_FRAME_MS - sinceFrameMs).coerceAtLeast(0L)

    /** [a] moved [t] of the way to [b], every channel alpha included. */
    private fun blend(a: Int, b: Int, t: Float): Int {
        var out = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            out = out or ((x + (y - x) * t + 0.5f).toInt().coerceIn(0, 255) shl shift)
        }
        return out
    }
}
