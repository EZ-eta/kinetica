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
 * The trail's width and opacity, as Look settings, and the arithmetic the renderer draws with.
 * The defaults draw as before the settings: 10 dp tapering to 3 dp with age, the head at 78%.
 * No Android imports, so the numbers are testable without a device.
 */
object TrailLook {

    /** Full width of a fresh trail, dp. */
    const val WIDTH_DEFAULT = 10
    const val WIDTH_MIN = 2
    const val WIDTH_MAX = 20

    /** Opacity of a fresh trail, percent: 200 of 255, the alpha every piece had before. */
    const val ALPHA_DEFAULT = 78
    const val ALPHA_MIN = 10
    const val ALPHA_MAX = 100

    // An expiring piece keeps 3 of 10 dp, as it always did, so a fading tail stays readable.
    private const val TAIL_WIDTH_SHARE = 0.3f

    /** A piece's width at strength [f] (TrailLife.strength), for a fresh trail [fullPx] wide. */
    fun widthPx(f: Float, fullPx: Float): Float = fullPx * (TAIL_WIDTH_SHARE + (1f - TAIL_WIDTH_SHARE) * f)

    /** A piece's alpha inside the trail's layer: the age fade alone, the opacity applied once. */
    fun pieceAlpha(f: Float): Int = (255 * f).toInt().coerceIn(0, 255)

    /** The layer's alpha for an opacity of [pct] percent. */
    fun layerAlpha(pct: Int): Int = (pct.coerceIn(ALPHA_MIN, ALPHA_MAX) * 255 + 50) / 100
}

/**
 * The box the trail's layer needs this frame: every point, padded by half the widest line or
 * dot. Reused every frame, so the layer costs no allocation.
 */
class TrailBounds {
    var left = 0f
        private set
    var top = 0f
        private set
    var right = 0f
        private set
    var bottom = 0f
        private set

    /** Whether any point was taken since [reset]. */
    var any = false
        private set

    fun reset() {
        any = false
    }

    fun include(x: Float, y: Float) {
        if (!any) {
            left = x
            right = x
            top = y
            bottom = y
            any = true
            return
        }
        if (x < left) left = x
        if (x > right) right = x
        if (y < top) top = y
        if (y > bottom) bottom = y
    }

    /** Grows the box by [pad] on every side. */
    fun pad(pad: Float) {
        left -= pad
        top -= pad
        right += pad
        bottom += pad
    }
}
