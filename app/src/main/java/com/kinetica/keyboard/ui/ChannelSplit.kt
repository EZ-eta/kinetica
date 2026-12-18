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

import kotlin.math.sqrt

/**
 * The RGB split: a red and a blue copy of the trail either side of it, parting with the thumb's
 * speed, so a fast stroke reads as a misregistered screen. The trail itself is drawn between them:
 * a green copy there would only sit under it. Goes with any [TrailStyle].
 *
 * No Android imports, so the offset and the channels are testable without a device.
 */
object ChannelSplit {

    /** Below [SLOW_KW_S] the copies lie under the trail; past [FAST_KW_S] they are furthest apart. */
    const val SLOW_KW_S = 4f
    const val FAST_KW_S = 16f

    /** The furthest a copy moves from the trail, as a share of its width. */
    const val MAX_SHARE = 0.6f

    /** A copy nearer than this, px, is not drawn: it would show as a blur, not a split. */
    const val MIN_PX = 0.5f

    /** A channel never darker than this, so a copy of a colour with little of it still shows. */
    const val FLOOR = 0x60

    const val RED = 16
    const val GREEN = 8
    const val BLUE = 0

    fun offsetPx(speedKwS: Float, widthPx: Float): Float =
        widthPx * MAX_SHARE * ((speedKwS - SLOW_KW_S) / (FAST_KW_S - SLOW_KW_S)).coerceIn(0f, 1f)

    /** The widest a copy moves, for the layer's bounds. */
    fun widestPx(widthPx: Float): Float = widthPx * MAX_SHARE

    /** [argb] with only the channel at [shift] ([RED], [GREEN], [BLUE]), its alpha kept. */
    fun channel(argb: Int, shift: Int): Int {
        val v = maxOf((argb ushr shift) and 0xFF, FLOOR)
        return (argb and -0x1000000) or (v shl shift)
    }

    /**
     * Moves [quad] (start, control, end) by [d] along the path's normals: the start along the piece
     * from (ax, ay) to (px, py), the end along the one from (px, py) to (qx, qy), the control along
     * their mean. A piece's end and the next one's start move alike, so the copy stays whole on a bend.
     */
    fun shiftQuad(quad: FloatArray, ax: Float, ay: Float, px: Float, py: Float, qx: Float, qy: Float, d: Float) {
        var n1x = -(py - ay)
        var n1y = px - ax
        val l1 = sqrt(n1x * n1x + n1y * n1y)
        var n2x = -(qy - py)
        var n2y = qx - px
        val l2 = sqrt(n2x * n2x + n2y * n2y)
        if (l1 <= 0f && l2 <= 0f) return
        if (l1 > 0f) {
            n1x /= l1
            n1y /= l1
        }
        if (l2 > 0f) {
            n2x /= l2
            n2y /= l2
        }
        if (l1 <= 0f) {
            n1x = n2x
            n1y = n2y
        }
        if (l2 <= 0f) {
            n2x = n1x
            n2y = n1y
        }
        var mx = n1x + n2x
        var my = n1y + n2y
        val lm = sqrt(mx * mx + my * my)
        if (lm > 0f) {
            mx /= lm
            my /= lm
        } else {
            mx = n1x
            my = n1y
        }
        quad[0] += n1x * d
        quad[1] += n1y * d
        quad[2] += mx * d
        quad[3] += my * d
        quad[4] += n2x * d
        quad[5] += n2y * d
    }
}
