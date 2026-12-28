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
 * The colour the system navigation bar takes under the keyboard: the board's own background, or
 * over a background image the image's bottom edge as drawn, so a plain white or black picture
 * meets a bar of the same colour. No Android imports: testable on the JVM.
 */
object BarShade {

    /** The image rows the edge is read from, as a share of the drawn crop's height. */
    const val EDGE_SHARE = 0.02f

    /** At most this many samples across a row: the mean of a photo's edge needs no more. */
    const val MAX_COLUMNS = 64

    /** The opaque mean of the first [count] colours of [pixels]; alpha is ignored. */
    fun mean(pixels: IntArray, count: Int = pixels.size): Int {
        if (count <= 0) return OPAQUE
        var r = 0L
        var g = 0L
        var b = 0L
        for (i in 0 until count) {
            val c = pixels[i]
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        return rgb((r + count / 2) / count, (g + count / 2) / count, (b + count / 2) / count)
    }

    /** [top] drawn at [alpha] (0-255) over [under], as the container draws the image. */
    fun over(top: Int, alpha: Int, under: Int): Int {
        val a = alpha.coerceIn(0, 255)
        fun mix(shift: Int): Long {
            val t = (top shr shift) and 0xFF
            val u = (under shr shift) and 0xFF
            return ((t * a + u * (255 - a) + 127) / 255).toLong()
        }
        return rgb(mix(16), mix(8), mix(0))
    }

    /** The bar's colour: [background], or with an image's [edge] that edge at [alpha] over it. */
    fun of(background: Int, edge: Int?, alpha: Int): Int =
        if (edge == null) background or OPAQUE else over(edge, alpha, background)

    private const val OPAQUE = 0xFF000000.toInt()

    private fun rgb(r: Long, g: Long, b: Long): Int = OPAQUE or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
}
