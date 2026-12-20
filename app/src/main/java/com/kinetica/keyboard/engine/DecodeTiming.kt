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
 * One decode request's stamps, from the main thread's request to the end of its delivery there, made only
 * under a trace sink (the DEV build). Each part is written by the thread that runs it, and every hand-over
 * between them (the executor, a future, the main handler) orders the writes, so plain fields do.
 * Times are `System.nanoTime`; a span is -1 where its part did not run.
 */
class DecodeTiming(val generation: Int, val requestNs: Long) {
    internal var inspect = false
    internal var searches: List<SearchReport> = emptyList()

    /** The decode thread took the request. */
    var startNs = 0L

    /** This thread's line time when it took the request, for [traceNs]. */
    var traceFromNs = 0L

    /** The active language's list and tail, as its thread ran them. */
    var decNs = -1L

    /** The active list's passes, copied from its [PassClock]. */
    val passNs = LongArray(PassClock.SLOTS)
    var ran = 0
    var orders = 0
    var listNs = -1L
    var tailNs = -1L
    var tailWaitNs = -1L

    /** The second and third languages' own decodes, each on its thread beside the active one. */
    var altNs = -1L
    var extraNs = -1L

    /** The decode thread blocked on them after its own decode, their held lines written. */
    var awaitNs = -1L

    /** The merge of every list and tail, and the literal's score. */
    var mergeNs = -1L

    /**
     * The list went to the bar before the active tail was awaited ([WordComposer] `showsBeforeTail`):
     * [decNs] ends at the list, and the tail's wait came after the bar.
     */
    var early = false
    /** Handed to the main thread. */
    var postNs = 0L

    /** Time the decode thread spent on its trace lines, taken to posted. */
    var traceNs = 0L

    /** The delivery on the main thread: its start, end, and line time between them. */
    var mainStartNs = 0L
    var mainEndNs = 0L
    var mainTraceNs = 0L

    fun copyPasses(clock: PassClock) {
        if (!clock.on) return
        clock.ns.copyInto(passNs)
        if (inspect) searches = clock.searches.toList()
        ran = clock.ran
        orders = clock.orders
        listNs = clock.listNs
        tailNs = clock.tailNs
        tailWaitNs = clock.tailWaitNs
    }

    /** The active tail's own time and wait, once awaited: after the list was copied, when the bar came first. */
    fun copyTail(clock: PassClock) {
        if (!clock.on) return
        tailNs = clock.tailNs
        tailWaitNs = clock.tailWaitNs
    }

    fun ranAt(slot: Int): Boolean = ran and (1 shl slot) != 0
}
