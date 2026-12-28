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

import com.kinetica.keyboard.engine.KineticaConstants

/**
 * A letter aimed at the top row that lands on the bar's bottom edge, mid-word, goes to the key below it. Left on the
 * bar it swapped the word before for a recent reading and its own letter was lost.
 */
object BarEdgeKey {

    /**
     * Whether a bar touch down at [downY] of a bar [height] high, lifted [travelKw] from its down, [sinceMs] after the
     * last key down (null with none) and with a word in hand, is that key run's next letter.
     */
    fun takesKey(downY: Float, height: Float, travelKw: Float, sinceMs: Long?, wordInHand: Boolean): Boolean {
        if (!wordInHand || sinceMs == null || height <= 0f) return false
        if (sinceMs !in 0..KineticaConstants.BAR_EDGE_KEY_MS) return false
        if (travelKw > KineticaConstants.BAR_EDGE_KEY_TRAVEL_KW) return false
        return downY >= height * (1f - KineticaConstants.BAR_EDGE_KEY_BAND)
    }

    /**
     * The key of the board's first row under [x], an index into [keys] (left, top, right, bottom), or -1: a gap of
     * that row has none, and a lower row's key is not the one below the bar.
     */
    fun keyBelow(x: Float, keys: List<FloatArray>): Int {
        val first = keys.minOfOrNull { it[1] } ?: return -1
        return keys.indexOfFirst { it[1] == first && x >= it[0] && x < it[2] }
    }
}
