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

package com.kinetica.keyboard.engine

/**
 * Where one list decode spends its time, pass by pass, read by the DEV build's latency line. Owned by its
 * predictor's decode thread and read there by the composer once the decode returns. Off unless a trace sink
 * is set when the decode starts, so a release build reads no clock here.
 */
class PassClock {

    internal var inspect = false
    internal val searches = ArrayList<SearchReport>()

    var on = false
        private set

    /** Nanoseconds per slot, both apostrophe readings of one buffer added together. */
    val ns = LongArray(SLOTS)

    /** One bit per slot whose pass began its work. */
    var ran = 0
        private set

    /** Merge orders searched: the time the order and split margins cost is compute, not a wait. */
    var orders = 0
        private set

    /** The list's own decode, as its `decode time` line; -1 when it read nothing. */
    var listNs = -1L

    /** The tail's own decode and the list thread's wait for it; -1 with no tail. */
    var tailNs = -1L
    var tailWaitNs = -1L

    fun reset(enabled: Boolean) {
        searches.clear()
        on = enabled
        if (!enabled) return
        ns.fill(0L)
        ran = 0
        orders = 0
        listNs = -1L
        tailNs = -1L
        tailWaitNs = -1L
    }

    /** The clock now, or 0 when off. */
    fun now(): Long = if (on) System.nanoTime() else 0L

    /** Adds the time since [since] to [slot], marks it run when [began], and returns the next lap's start. */
    fun lap(slot: Int, since: Long, began: Boolean = true): Long {
        if (!on) return 0L
        val t = System.nanoTime()
        ns[slot] += t - since
        if (began) ran = ran or (1 shl slot)
        return t
    }

    fun countOrders(n: Int) {
        if (on) orders += n
    }

    fun ranAt(slot: Int): Boolean = ran and (1 shl slot) != 0

    companion object {
        const val SEQ = 0
        const val SEARCH = 1
        const val CUT = 2
        const val STREAM = 3
        const val TAPS = 4
        const val RESCUE = 5
        const val BEAM = 6
        const val STRAY = 7
        const val FIN = 8
        const val SLOTS = 9

        /** The latency line's names, by slot. */
        val NAMES = listOf("seq", "search", "cut", "stream", "taps", "rescue", "beam", "stray", "fin")
    }
}
