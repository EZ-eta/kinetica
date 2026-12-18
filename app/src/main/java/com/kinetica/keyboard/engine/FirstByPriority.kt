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
 * The first [width] of [all] in a stable sort by [priority], ties in the order [all] gives them,
 * without sorting all: the [width]th priority is selected in linear time, and only the states kept are
 * sorted, as (priority, place) pairs packed in a long, so no comparison boxes a float. Sorting every
 * state a beam letter reached was 26% of the beam's profile on the scripted rows. Priorities order as
 * `sortedBy` orders them, by `java.lang.Float.compare`.
 */
internal inline fun <T> firstByPriority(all: Collection<T>, width: Int, crossinline priority: (T) -> Float): List<T> {
    val n = all.size
    val items = arrayOfNulls<Any>(n)
    val keys = IntArray(n)
    var i = 0
    for (h in all) {
        items[i] = h
        keys[i] = floatOrderKey(priority(h))
        i++
    }
    val packed: LongArray
    if (n > width) {
        val cut = selectNth(keys.copyOf(), width - 1)
        packed = LongArray(width)
        var m = 0
        for (k in 0 until n) if (keys[k] < cut) packed[m++] = packedPlace(keys[k], k)
        for (k in 0 until n) {
            if (m >= width) break
            if (keys[k] == cut) packed[m++] = packedPlace(keys[k], k)
        }
    } else {
        packed = LongArray(n) { packedPlace(keys[it], it) }
    }
    packed.sort()
    @Suppress("UNCHECKED_CAST")
    return List(packed.size) { items[(packed[it] and 0xffffffffL).toInt()] as T }
}

/** [key] above, [place] below: longs that order by key, then by place, as a stable sort does. */
internal fun packedPlace(key: Int, place: Int): Long = (key.toLong() shl 32) or place.toLong()

/** An int that orders as `java.lang.Float.compare` orders [f]: -0.0 before 0.0, NaN last. */
internal fun floatOrderKey(f: Float): Int {
    val b = java.lang.Float.floatToIntBits(f)
    return b xor ((b shr 31) and 0x7fffffff)
}

/** The [k]th smallest of [a], counted from 0, by selection: [a] is reordered. */
internal fun selectNth(a: IntArray, k: Int): Int {
    var lo = 0
    var hi = a.size - 1
    while (hi > lo) {
        val mid = (lo + hi) ushr 1
        val x = a[lo]
        val y = a[mid]
        val z = a[hi]
        val pivot = if (x < y) {
            if (y < z) y else if (x < z) z else x
        } else {
            if (x < z) x else if (y < z) z else y
        }
        var i = lo
        var j = hi
        while (i <= j) {
            while (a[i] < pivot) i++
            while (a[j] > pivot) j--
            if (i <= j) {
                val t = a[i]
                a[i] = a[j]
                a[j] = t
                i++
                j--
            }
        }
        if (k <= j) {
            hi = j
        } else if (k >= i) {
            lo = i
        } else {
            return a[k]
        }
    }
    return a[k]
}
