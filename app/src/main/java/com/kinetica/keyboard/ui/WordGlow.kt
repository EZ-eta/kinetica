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
 * Word glow: at each written word its own keys light in turn, in the effect colour of the thumb that
 * ended it ([EffectColor]), each fading on its own. A new word starts again from its first letter.
 *
 * Slots fixed at [capacity], so a word allocates nothing here; letters past it do not glow. No Android
 * imports, so the order and the fade are testable without a device.
 */
class WordGlow(val capacity: Int = MAX_KEYS) {

    private val keys = IntArray(capacity)
    private val starts = LongArray(capacity)

    /** Keys lit by the last word, consecutive repeats once. */
    var count = 0
        private set

    /** One key's glow, ms; the view sets it at the phone's animator scale ([MotionGate.scaled]). */
    var lifeMs = LIFE_MS

    fun key(i: Int): Int = keys[i]

    /**
     * The word's keys, [n] of [wordKeys] in letter order, from [now]: each [STEP_MS] after the last,
     * closer for a long word so its last key starts by [SPAN_MS]. Keys under 0 (a letter with no key)
     * are skipped; a doubled letter lights its key once.
     */
    fun start(wordKeys: IntArray, n: Int, now: Long) {
        count = 0
        for (i in 0 until minOf(n, wordKeys.size)) {
            val k = wordKeys[i]
            if (k < 0 || count >= capacity || (count > 0 && keys[count - 1] == k)) continue
            keys[count++] = k
        }
        if (count == 0) return
        // Scaled with the life, so the phone's animator scale slows the order with the fade.
        val scale = lifeMs.toFloat() / LIFE_MS
        val step = if (count < 2) 0f else minOf(STEP_MS.toFloat(), SPAN_MS.toFloat() / (count - 1)) * scale
        for (i in 0 until count) starts[i] = now + (i * step).toLong()
    }

    /** Slot [i]'s light at [now], 0 dark to 1 at its brightest. */
    fun glowAt(i: Int, now: Long): Float {
        if (i >= count || lifeMs <= 0L) return 0f
        val age = now - starts[i]
        if (age < 0L || age >= lifeMs) return 0f
        return shape(age / lifeMs.toFloat())
    }

    /** True until the last key's glow has faded. */
    fun alive(now: Long): Boolean = count > 0 && lifeMs > 0L && now < starts[count - 1] + lifeMs

    fun clear() {
        count = 0
    }

    companion object {
        /** The longest word lit; a longer one glows to here. */
        const val MAX_KEYS = 24

        /** One key's glow, ms: long enough to see several lit at once. Set by eye. */
        const val LIFE_MS = 520L

        /** The gap between letters, ms: slow enough to read the order. Set by eye. */
        const val STEP_MS = 60L

        /** A long word's last key starts by this, ms, so the glow never trails the next word. Set by eye. */
        const val SPAN_MS = 360L

        /** The share of a glow spent brightening; the rest fades. Set by eye. */
        const val RISE_SHARE = 0.2f

        /** The fill's alpha at the brightest, over the key: the letter stays readable. Set by eye. */
        const val FILL_ALPHA = 0.42f

        /** The edge's width, dp, and its alpha at the brightest. Set by eye. */
        const val EDGE_DP = 2.5f
        const val EDGE_ALPHA = 0.9f

        /** The light at [p] of a glow: eased up, then a fade that slows into dark. */
        fun shape(p: Float): Float {
            if (p <= 0f || p >= 1f) return 0f
            if (p < RISE_SHARE) {
                val q = 1f - p / RISE_SHARE
                return 1f - q * q
            }
            val q = 1f - (p - RISE_SHARE) / (1f - RISE_SHARE)
            return q * q
        }
    }
}
