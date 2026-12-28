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

import java.util.Locale

/**
 * One burst of the view's frame clock, from its first frame until nothing moves: the frames, the
 * worst gap between two vsyncs, the worst draw, and which effects ran. Read at the burst's end as
 * one DEV trace line, so a felt stutter has a number beside it.
 *
 * No Android imports, so the counting is testable without a device.
 */
class FrameBurst {

    var frames = 0
        private set
    private var lastFrameNs = 0L
    private var worstGapNs = 0L
    private var worstDrawNs = 0L
    private var slowGaps = 0
    private var slowDraws = 0
    private var fx = 0
    private var paced = false

    fun reset() {
        frames = 0
        lastFrameNs = 0L
        worstGapNs = 0L
        worstDrawNs = 0L
        slowGaps = 0
        slowDraws = 0
        fx = 0
        paced = false
    }

    /** A vsync at [frameTimeNs], as the clock's callback receives it. */
    fun frame(frameTimeNs: Long) {
        if (frames > 0 && !paced) {
            val gap = frameTimeNs - lastFrameNs
            worstGapNs = maxOf(worstGapNs, gap)
            if (gap > SLOW_GAP_NS) slowGaps++
        }
        lastFrameNs = frameTimeNs
        paced = false
        frames++
    }

    /** The next frame waits out the ambient effects' cap ([ambientOnly]): its gap is not jank. */
    fun paced() {
        paced = true
    }

    /** The burst has run long enough to write its line now, so an endless drift still traces. */
    fun full(): Boolean = frames >= MAX_FRAMES

    /** One draw took [ns]. */
    fun drew(ns: Long) {
        worstDrawNs = maxOf(worstDrawNs, ns)
        if (ns > SLOW_DRAW_NS) slowDraws++
    }

    /** The effects in [mask] drew this frame (the `FX_` bits). */
    fun ran(mask: Int) {
        fx = fx or mask
    }

    /** The trace line, or null for a burst that drew no frame. */
    fun line(): String? {
        if (frames == 0) return null
        val names = FX_NAMES.indices.filter { fx and (1 shl it) != 0 }.joinToString(",") { FX_NAMES[it] }
        return String.format(
            Locale.ROOT, "frame n=%d worst=%.1fms slow=%d draw=%.1fms drawSlow=%d fx=%s",
            frames, worstGapNs / 1e6, slowGaps, worstDrawNs / 1e6, slowDraws, names.ifEmpty { "none" },
        )
    }

    companion object {
        /**
         * A gap past this missed a frame on any phone: 60 Hz is 16.7 ms, 90 Hz 11.1. One stall in a
         * burst then reads apart from steady jank.
         */
        const val SLOW_GAP_NS = 20_000_000L

        /** A draw past this leaves a 90 Hz frame little room for the keys and the text. */
        const val SLOW_DRAW_NS = 4_000_000L

        const val FX_TRAIL = 1
        const val FX_BURST = 1 shl 1
        const val FX_WAKE = 1 shl 2
        const val FX_RING = 1 shl 3
        const val FX_SPRING = 1 shl 4
        const val FX_PILL = 1 shl 5
        const val FX_WIND = 1 shl 6
        const val FX_FLIGHT = 1 shl 7
        const val FX_METER = 1 shl 8
        const val FX_RIPPLE = 1 shl 9
        const val FX_GLOW = 1 shl 10
        const val FX_SURFACE = 1 shl 11
        const val FX_DRIFT = 1 shl 12

        /**
         * Whether [mask] moves only by itself, for as long as the keyboard is up: the drift, the surface or
         * both. These frames are paced; one a thumb started takes every vsync.
         */
        fun ambientOnly(mask: Int): Boolean = mask != 0 && mask and (FX_DRIFT or FX_SURFACE).inv() == 0

        /** 10 s of drift at 30 fps; every other burst ends far sooner. */
        const val MAX_FRAMES = 300

        /** In bit order; the gate reads these names in the trace. */
        val FX_NAMES = listOf("trail", "burst", "wake", "ring", "spring", "pill", "wind", "flight", "meter", "ripple", "glow", "surface", "drift")
    }
}
