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

import kotlin.math.exp

/**
 * The rhythm meter: a level that jumps at each word and falls back like a VU meter's needle, so a
 * steady cadence holds it up and a pause lets it drop. A peak mark holds, then falls slower.
 *
 * Times follow the phone's animator scale ([timeScale]). No Android imports, so the decay and the
 * cadence are testable without a device.
 */
class RhythmMeter {

    private var level0 = 0f
    // The band drawn when the last beat came, so it rises from there over [ATTACK_MS].
    private var from0 = 0f
    private var at = NEVER
    private var peak0 = 0f
    private var peakAt = NEVER

    /** Real ms per meter ms: the phone's animator scale. */
    var timeScale = 1f

    private val scale: Float
        get() = timeScale.coerceAtLeast(MIN_SCALE)

    /** A word ended at [now]. */
    fun beat(now: Long) {
        from0 = shown(now)
        val l = (level(now) + BEAT).coerceAtMost(1f)
        level0 = l
        at = now
        if (l >= peak(now)) {
            peak0 = l
            peakAt = now
        }
    }

    /** 0 to 1: each beat's share added, released by e every [RELEASE_TAU_MS]. */
    fun level(now: Long): Float {
        if (at == NEVER) return 0f
        val age = (now - at).coerceAtLeast(0L)
        return level0 * exp(-age / (RELEASE_TAU_MS * scale))
    }

    /**
     * The band as drawn: the [level], reached over [ATTACK_MS] from where the band was at the beat,
     * eased out, so a beat swells instead of jumping.
     */
    fun shown(now: Long): Float {
        val l = level(now)
        if (at == NEVER) return l
        val age = (now - at).coerceAtLeast(0L) / scale
        if (age >= ATTACK_MS) return l
        val q = 1f - age / ATTACK_MS
        return l + (from0 - l) * q * q * q
    }

    /** The peak mark: held [PEAK_HOLD_MS], then falling [PEAK_FALL_PER_S] a second. */
    fun peak(now: Long): Float {
        if (peakAt == NEVER) return 0f
        val falling = (now - peakAt - PEAK_HOLD_MS * scale).coerceAtLeast(0f)
        return (peak0 - falling / scale * PEAK_FALL_PER_S / 1000f).coerceAtLeast(0f)
    }

    /** True while the band or its peak mark still shows. */
    fun alive(now: Long): Boolean = level(now) > SHOWN || peak(now) > SHOWN

    fun clear() {
        level0 = 0f
        from0 = 0f
        at = NEVER
        peak0 = 0f
        peakAt = NEVER
    }

    companion object {
        /**
         * A word's share of the full band. With a word every 300 ms the level settles near 0.8, every
         * 1.2 s near 0.4: a steady typist sees the band held, a slow one sees it pulse. Set by eye.
         */
        const val BEAT = 0.35f

        /** The release, ms: about a VU meter's integration time. */
        const val RELEASE_TAU_MS = 500f
        const val PEAK_HOLD_MS = 400f

        /** The swell to a beat's level, ms: a frame or four, felt as a pulse, not a lag. Set by eye. */
        const val ATTACK_MS = 60f
        const val PEAK_FALL_PER_S = 1f

        /** Below a hundredth of the band nothing shows: the burst ends. */
        const val SHOWN = 0.01f

        private const val MIN_SCALE = 0.01f
        private const val NEVER = Long.MIN_VALUE / 2
    }
}
