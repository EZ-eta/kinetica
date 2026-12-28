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
 * One lift on the suggestion bar that picked, swapped or was refused, in the bar's own pixels.
 * A letter aimed at the top row can land on the bar: the trace line places and times each lift
 * against the last key down, so a guard can be priced before it is built.
 */
data class BarLift(
    /** What the lift did: pick, correction, recent, swap, flick, retype, action, shortcuts, refuse, key (typed below). */
    val out: String,
    /** Why a lift did nothing: off (left the bar), zone, cell, empty, selected; edge for a key; `-` otherwise. */
    val why: String,
    /** The zone the touch went down in: word, beside, recent, retype, shortcuts, action, none. */
    val zone: String,
    /** The recent cell the touch went down on, -1 off the recent columns. */
    val cell: Int,
    /** The recent column's commits before the newest, -1 when no column was picked. */
    val back: Int,
    val downX: Float,
    val downY: Float,
    val upX: Float,
    val upY: Float,
    val width: Int,
    val height: Int,
    /** The touch's own down time, on the clock the keyboard's touches use (uptime, ms). */
    val downTime: Long,
    val upTime: Long,
) {
    companion object {
        /**
         * The DEV trace line: points and size in key widths of the keyboard below, `since` the bar's
         * down after the last key down (`-` with none), `last` that key's letter or its type, `word`
         * 1 when a word was in hand.
         */
        fun line(lift: BarLift, keyWidthPx: Float, since: Long?, last: String?, wordInHand: Boolean): String {
            val kw = if (keyWidthPx > 0f) keyWidthPx else 1f
            fun f(px: Float) = String.format(Locale.ROOT, "%.2f", px / kw)
            return "  bar tap out=${lift.out}" +
                (if (lift.why != "-") " why=${lift.why}" else "") +
                " zone=${lift.zone} cell=${lift.cell} back=${lift.back}" +
                " down=${f(lift.downX)},${f(lift.downY)} up=${f(lift.upX)},${f(lift.upY)}" +
                " w=${f(lift.width.toFloat())} h=${f(lift.height.toFloat())}" +
                " dur=${lift.upTime - lift.downTime}" +
                " since=${since ?: "-"} last=${last ?: "-"} word=${if (wordInHand) 1 else 0} t=${lift.downTime}"
        }
    }
}
