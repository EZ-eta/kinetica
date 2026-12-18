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
 * The trail gradient: each piece's colour mixed from the trail's own colour toward a second colour,
 * by its place along the trail, by the thumb's speed, or by thumb. The share is 0 for the trail's
 * own colour and 1 for the second.
 *
 * No Android imports, so the mix is testable without a device.
 */
enum class TrailGradient(val pref: String) {
    /** The trail's own colour only, as before the setting. */
    OFF("off"),

    /** The head in the trail's colour, the oldest point in the second. */
    LENGTH("length"),

    /** Slow in the trail's colour, fast in the second. */
    SPEED("speed"),

    /** The left thumb in the trail's colour, the right in the second. */
    THUMBS("thumbs");

    /**
     * The second colour's share for a point [fromTail] points after its stream's oldest, of [count];
     * drawn at [speedKwS] by the [right] thumb.
     */
    fun share(fromTail: Int, count: Int, speedKwS: Float, right: Boolean): Float = when (this) {
        OFF -> 0f
        LENGTH -> if (count <= 1) 0f else 1f - fromTail.coerceIn(0, count - 1) / (count - 1).toFloat()
        SPEED -> speedShare(speedKwS)
        THUMBS -> if (right) 1f else 0f
    }

    companion object {
        fun fromPref(value: String?): TrailGradient = values().firstOrNull { it.pref == value } ?: OFF

        /**
         * Below [SLOW_KW_S] the trail's colour, past [FAST_KW_S] the second. A careful stroke runs
         * a few key widths a second, a quick one over ten: set by eye.
         */
        const val SLOW_KW_S = 3f
        const val FAST_KW_S = 15f

        /** Each new sample moves the drawn speed this share of the way: a jitter does not flicker. */
        const val SMOOTHING = 0.35f

        fun speedShare(kwS: Float): Float = ((kwS - SLOW_KW_S) / (FAST_KW_S - SLOW_KW_S)).coerceIn(0f, 1f)

        /** The drawn speed after a [sample], from [prior]. */
        fun smooth(prior: Float, sample: Float): Float = prior + (sample - prior) * SMOOTHING

        /** [a] to [b] by [t], each channel alone; alpha too. */
        fun mix(a: Int, b: Int, t: Float): Int {
            val s = t.coerceIn(0f, 1f)
            if (s <= 0f) return a
            if (s >= 1f) return b
            fun ch(shift: Int): Int {
                val x = (a ushr shift) and 0xFF
                val y = (b ushr shift) and 0xFF
                return (x + (y - x) * s + 0.5f).toInt().coerceIn(0, 255) shl shift
            }
            return ch(24) or ch(16) or ch(8) or ch(0)
        }
    }
}
