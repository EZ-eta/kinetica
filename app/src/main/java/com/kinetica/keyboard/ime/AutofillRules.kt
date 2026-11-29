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

package com.kinetica.keyboard.ime

/**
 * The order of a password manager's pills in the strip: its suggestions as sent, then its pinned
 * ones (its own icon, an action), which the strip holds fixed at the end.
 */
internal object AutofillRules {

    /** Indices of the response's pills in strip order; stable within each group. */
    fun pinnedLast(pinned: List<Boolean>): List<Int> =
        pinned.indices.filter { !pinned[it] } + pinned.indices.filter { pinned[it] }
}

/**
 * One response's pills as their inflation answers, in any order. Each lands in its slot of
 * [AutofillRules.pinnedLast]; the batch is whole once every slot has answered. A pill that did not
 * inflate answers null and is left out, counted in [failed].
 */
internal class PillBatch<T : Any>(pinned: List<Boolean>) {

    /** Slot k holds the response's pill `order[k]`. */
    val order: List<Int> = AutofillRules.pinnedLast(pinned)

    private val pinnedAt = order.map { pinned[it] }
    private val views = ArrayList<T?>(order.map { null })
    private val answered = BooleanArray(order.size)

    var failed = 0
        private set

    /** True when this answer was the last one owed. A second answer for a slot is ignored. */
    fun answer(slot: Int, view: T?): Boolean {
        if (answered[slot]) return false
        answered[slot] = true
        views[slot] = view
        if (view == null) failed++
        return answered.all { it }
    }

    fun scrolling(): List<T> = order.indices.filter { !pinnedAt[it] }.mapNotNull { views[it] }

    fun pinned(): List<T> = order.indices.filter { pinnedAt[it] }.mapNotNull { views[it] }
}
