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

/**
 * The swipe tick: one short buzz for each new key a stroke crosses, so the thumb feels the keys it
 * runs over. One motor serves both thumbs, so the minimum gap between ticks is one for both: a fast
 * stroke over close keys would otherwise blur into a hum.
 *
 * No Android imports, so the gap and the strength are testable without a device.
 */
class SwipeTicks {

    /** The least time between two ticks, ms. */
    var gapMs = DEFAULT_GAP_MS

    private var lastAt = NEVER

    /** Ticks given and held back since the last [takeCounts]: the DEV trace's numbers. */
    var fired = 0
        private set
    var held = 0
        private set

    /** A key was crossed at [now]: true when it ticks, false when inside the gap. */
    fun fires(now: Long): Boolean {
        if (lastAt != NEVER && now - lastAt < gapMs) {
            held++
            return false
        }
        lastAt = now
        fired++
        return true
    }

    /** True when any tick was given or held back since the counts were last taken. */
    val counted: Boolean
        get() = fired + held > 0

    fun takeCounts() {
        fired = 0
        held = 0
    }

    companion object {
        /** Short enough to read as a tick, not a buzz; a key press is 12 ms. */
        const val TICK_MS = 8L

        const val STRENGTH_MIN = 10
        const val STRENGTH_MAX = 100
        const val DEFAULT_STRENGTH = 40

        /**
         * A stroke crosses a key every 50-100 ms at a careful pace and every 20-30 ms at a fast one:
         * 30 ms ticks every key of a careful stroke and thins only the fastest.
         */
        const val GAP_MIN_MS = 10
        const val GAP_MAX_MS = 150
        const val DEFAULT_GAP_MS = 30

        /** The motor's amplitude, 1-255, for a strength of [pct] percent. */
        fun amplitude(pct: Int): Int = ((pct.coerceIn(STRENGTH_MIN, STRENGTH_MAX) * 255 + 50) / 100).coerceIn(1, 255)

        private const val NEVER = Long.MIN_VALUE / 2
    }
}
