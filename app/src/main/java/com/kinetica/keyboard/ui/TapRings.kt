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
 * Tap circles: a ring from a tap's key that grows to one key width as it fades, and the same ring
 * where a swipe lifts. A tap on a key whose ring is still showing fills an inner circle, so a double
 * letter reads as two taps, not one.
 *
 * A ring buffer of [capacity] slots, so spawning and drawing allocate nothing; the oldest ring gives
 * way. No Android imports, so the growth and fade are testable without a device.
 */
class TapRings(val capacity: Int = CAPACITY) {

    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private val widths = FloatArray(capacity)
    private val colors = IntArray(capacity)
    private val born = LongArray(capacity) { NEVER }
    private val keys = IntArray(capacity) { NO_KEY }
    private val inner = BooleanArray(capacity)
    private var next = 0
    private var lastBorn = NEVER

    /** A ring's life, ms; the view sets it at the phone's animator scale ([MotionGate.scaled]). */
    var lifeMs = LIFE_MS

    /**
     * A ring at [x], [y] growing to [keyWidth] in [color] ([EffectColor]). [key] is the tapped key's index, or [NO_KEY]
     * for a swipe's end, which never fills. Returns whether this ring fills.
     */
    fun spawn(key: Int, x: Float, y: Float, keyWidth: Float, color: Int, now: Long): Boolean {
        var repeat = false
        if (key != NO_KEY) {
            for (i in 0 until capacity) if (keys[i] == key && progress(i, now) >= 0f) repeat = true
        }
        val i = next
        next = (next + 1) % capacity
        xs[i] = x
        ys[i] = y
        widths[i] = keyWidth
        colors[i] = color
        born[i] = now
        keys[i] = key
        inner[i] = repeat
        lastBorn = now
        return repeat
    }

    /** From 0 at birth to 1 at the end of its life; -1 for an empty or finished slot. */
    fun progress(i: Int, now: Long): Float {
        if (born[i] == NEVER || lifeMs <= 0L) return -1f
        val age = now - born[i]
        if (age < 0L || age >= lifeMs) return -1f
        return age / lifeMs.toFloat()
    }

    fun x(i: Int): Float = xs[i]
    fun y(i: Int): Float = ys[i]
    fun color(i: Int): Int = colors[i]
    fun fills(i: Int): Boolean = inner[i]

    /**
     * The ring's diameter at [p]: born at [START_SHARE] of the key width, so its first frame is a
     * ring, not a dot; easing out at one key width.
     */
    fun diameter(i: Int, p: Float): Float = widths[i] * (START_SHARE + (1f - START_SHARE) * easeOut(p))

    /** True while any ring is still showing. */
    fun anyAlive(now: Long): Boolean = lastBorn != NEVER && now - lastBorn < lifeMs

    fun clear() {
        born.fill(NEVER)
        keys.fill(NO_KEY)
        lastBorn = NEVER
    }

    companion object {
        const val CAPACITY = 8
        const val NO_KEY = -1

        /** Long enough to read as a ring, short enough to be gone before the next letter's. Set by eye. */
        const val LIFE_MS = 320L

        /** The inner circle's share of the ring's diameter. */
        const val INNER_SHARE = 0.55f

        /** The diameter a ring is born at, as a share of the key width. Set by eye. */
        const val START_SHARE = 0.3f

        /** The alpha curve's power: above 1 the ring holds bright while it grows, then fades. Set by eye. */
        const val FADE_POWER = 2f

        /** The ring's line at the end of its life, as a share of its width at birth. */
        const val LINE_END_SHARE = 0.5f

        /** The inner fill is gone by this share of the ring's life, before the ring itself. */
        const val FILL_END = 0.6f

        /** Cubic ease-out: the ring leaves the key at once and slows as it reaches its size. */
        fun easeOut(p: Float): Float {
            val q = 1f - p.coerceIn(0f, 1f)
            return 1f - q * q * q
        }

        /** Alpha share at [p]: full at birth, gone at the end, eased so the ring is seen while it grows. */
        fun alpha(p: Float): Float = 1f - Math.pow(p.coerceIn(0f, 1f).toDouble(), FADE_POWER.toDouble()).toFloat()

        /** The line's width share at [p]: it thins as the ring grows, as a ripple does. */
        fun lineShare(p: Float): Float = 1f - (1f - LINE_END_SHARE) * easeOut(p)

        /** The inner fill's alpha share at [p]: it fades over the first [FILL_END] of the life. */
        fun fillAlpha(p: Float): Float = (1f - p / FILL_END).coerceIn(0f, 1f)

        private const val NEVER = Long.MIN_VALUE / 2
    }
}
