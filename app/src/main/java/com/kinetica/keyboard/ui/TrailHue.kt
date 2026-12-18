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

/**
 * The hue a swipe trail is drawn in. Rainbow starts the right thumb 60 deg on and steps 30 deg
 * per key; any other choice keeps its own hue for both thumbs, or the setting reads as rainbow.
 * Under rainbow each thumb's hue runs on across touches, one step per touch-down, so a run of taps
 * cycles the wheel instead of staying on its first colour.
 *
 * No Android imports, so the rule is testable without a device.
 */
object TrailHue {

    const val RIGHT_OFFSET = 60f
    const val STEP = 30f

    /** The hue a stream starts at, over [base] in degrees. */
    fun start(base: Float, stream: StreamId, cycles: Boolean): Float =
        (base + if (cycles && stream == StreamId.RIGHT) RIGHT_OFFSET else 0f) % 360f

    /**
     * The hue a touch-down on [stream] draws in: rainbow steps on from [current], unless the thumb
     * is [fresh] (first touch, or the colour changed since), which starts it at [start].
     */
    fun down(current: Float, fresh: Boolean, base: Float, stream: StreamId, cycles: Boolean): Float =
        if (!cycles || fresh) start(base, stream, cycles) else next(current, cycles)

    /** The hue after the trail enters a new key. */
    fun next(hue: Float, cycles: Boolean): Float = if (cycles) (hue + STEP) % 360f else hue

    /** Shared rainbow: degrees per key width drawn, one rainbow step per key crossed. */
    const val DEG_PER_KW = STEP

    /** Shared rainbow: a tap counts as a key width drawn, so a run of taps cycles the wheel. */
    const val TAP_KW = 1f
}

/**
 * The shared rainbow: one distance for both thumbs, so the hue runs on across them as one line
 * would. Only the ground a thumb covers counts, never the jump to where the next stroke starts.
 * Indexed by stream ordinal; no Android imports.
 */
class SharedHue {

    private val lastX = FloatArray(2)
    private val lastY = FloatArray(2)
    private val has = BooleanArray(2)

    /** Distance drawn so far, kw, wrapped at one turn of the wheel. */
    var kw = 0f
        private set

    /** [stream] is at [x], [y]; [fresh] starts a run there (a touch-down), adding nothing. */
    fun move(stream: Int, x: Float, y: Float, fresh: Boolean, pxPerKw: Float) {
        if (!fresh && has[stream] && pxPerKw > 0f) {
            val dx = x - lastX[stream]
            val dy = y - lastY[stream]
            add(kotlin.math.sqrt(dx * dx + dy * dy) / pxPerKw)
        }
        lastX[stream] = x
        lastY[stream] = y
        has[stream] = true
    }

    /** A tap on [stream]: one key's worth, and its next point starts a run of its own. */
    fun tap(stream: Int) {
        add(TrailHue.TAP_KW)
        has[stream] = false
    }

    /** The hue over [base] for the distance so far. */
    fun hue(base: Float): Float = (base + kw * TrailHue.DEG_PER_KW) % 360f

    fun reset() {
        kw = 0f
        has.fill(false)
    }

    private fun add(d: Float) {
        kw = (kw + d) % TURN_KW
    }

    private companion object {
        // One turn of the wheel; wrapping here keeps the float from losing precision over a long session.
        const val TURN_KW = 360f / TrailHue.DEG_PER_KW
    }
}
