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

import kotlin.math.ln
import kotlin.math.max

/**
 * Bigram context boosts keyed on trie word ids: sorted packed longs
 * (prevId << 32 | nextId) with one quantized boost byte each. Boost bytes are
 * normalized per previous word (an approximation of P(next|prev)), so the
 * multiplier reorders near-ties without overriding clear gesture geometry.
 */
class BigramTable private constructor(
    private val keys: LongArray,
    private val boosts: ByteArray,
) {
    val size: Int get() = keys.size

    fun multiplier(prevWordId: Int, nextWordId: Int): Float {
        if (prevWordId < 0 || nextWordId < 0 || keys.isEmpty()) return 1f
        val key = pack(prevWordId, nextWordId)
        val i = java.util.Arrays.binarySearch(keys, key)
        if (i < 0) return 1f
        return 1f + KineticaConstants.BIGRAM_BOOST_MAX * (boosts[i].toInt() and 0xFF) / 255f
    }

    fun sizeBytes(): Int = keys.size * 8 + boosts.size

    /** The sorted keys and their boosts, for the test that holds the build to its earlier output. */
    internal fun packedKeys(): LongArray = keys
    internal fun packedBoosts(): ByteArray = boosts

    /**
     * What follows [prevWordId] in the table, strongest first, as (next word id, boost byte).
     * A previous word's pairs are contiguous in the sorted keys, so this is one search and a
     * slice.
     */
    fun successors(prevWordId: Int, limit: Int): List<Pair<Int, Int>> {
        if (prevWordId < 0 || keys.isEmpty() || limit <= 0) return emptyList()
        var i = java.util.Arrays.binarySearch(keys, pack(prevWordId, 0))
        if (i < 0) i = -i - 1
        val out = ArrayList<Pair<Int, Int>>()
        while (i < keys.size && (keys[i] ushr 32).toInt() == prevWordId) {
            out.add((keys[i] and 0xFFFFFFFFL).toInt() to (boosts[i].toInt() and 0xFF))
            i++
        }
        out.sortWith(compareByDescending<Pair<Int, Int>> { it.second }.thenBy { it.first })
        return if (out.size > limit) out.subList(0, limit) else out
    }

    companion object {
        val EMPTY = BigramTable(LongArray(0), ByteArray(0))

        private fun pack(prev: Int, next: Int): Long =
            (prev.toLong() shl 32) or (next.toLong() and 0xFFFFFFFFL)

        /** Entries are (prevWordId, nextWordId, rawCount); equal pairs sum their counts. */
        fun build(entries: List<Triple<Int, Int, Long>>): BigramTable {
            val keys = LongArray(entries.size)
            val counts = LongArray(entries.size)
            for (i in entries.indices) {
                keys[i] = pack(entries[i].first, entries[i].second)
                counts[i] = entries[i].third
            }
            return build(keys, counts, entries.size)
        }

        /**
         * The first [n] of [keys] (packed pairs) and [counts], sorted here in place. Equal pairs sum,
         * which no order changes, so the sort need not be stable. Two long arrays, where boxed
         * triples and a boxed index cost about 10 MB a list at each load.
         */
        internal fun build(keys: LongArray, counts: LongArray, n: Int): BigramTable {
            if (n == 0) return EMPTY
            sortPairs(keys, counts, 0, n - 1)
            var uniqueCount = 0
            for (i in 0 until n) {
                val key = keys[i]
                // Accent folding can make distinct spellings share a pair. Combine
                // their evidence before finding the context maximum or quantizing.
                if (uniqueCount > 0 && keys[uniqueCount - 1] == key) {
                    counts[uniqueCount - 1] += counts[i]
                } else {
                    keys[uniqueCount] = key
                    counts[uniqueCount] = counts[i]
                    uniqueCount++
                }
            }
            // Same-prev entries are contiguous after sorting; normalize each group
            // against its own maximum so every context uses the full byte range.
            val boosts = ByteArray(uniqueCount)
            var start = 0
            while (start < uniqueCount) {
                val prev = keys[start] ushr 32
                var end = start
                var maxCount = 1L
                while (end < uniqueCount && (keys[end] ushr 32) == prev) {
                    maxCount = max(maxCount, counts[end])
                    end++
                }
                val logMax = ln(1.0 + maxCount)
                for (i in start until end) {
                    val b = (255.0 * ln(1.0 + counts[i]) / logMax).toInt().coerceIn(1, 255)
                    boosts[i] = b.toByte()
                }
                start = end
            }
            return BigramTable(keys.copyOf(uniqueCount), boosts)
        }

        internal fun packPair(prev: Int, next: Int): Long = pack(prev, next)

        /** Quicksort of [keys] from [lo] to [hi], [counts] moved alongside. */
        private fun sortPairs(keys: LongArray, counts: LongArray, lo: Int, hi: Int) {
            var l = lo
            var h = hi
            while (h - l > 16) {
                val pivot = median(keys[l], keys[(l + h) ushr 1], keys[h])
                var i = l
                var j = h
                while (i <= j) {
                    while (keys[i] < pivot) i++
                    while (keys[j] > pivot) j--
                    if (i <= j) {
                        swap(keys, counts, i, j)
                        i++
                        j--
                    }
                }
                // The smaller side first, the larger by the loop: the stack stays logarithmic.
                if (j - l < h - i) {
                    sortPairs(keys, counts, l, j)
                    l = i
                } else {
                    sortPairs(keys, counts, i, h)
                    h = j
                }
            }
            for (i in l + 1..h) {
                var k = i
                while (k > l && keys[k - 1] > keys[k]) {
                    swap(keys, counts, k - 1, k)
                    k--
                }
            }
        }

        private fun median(a: Long, b: Long, c: Long): Long =
            if (a < b) (if (b < c) b else if (a < c) c else a) else (if (a < c) a else if (b < c) c else b)

        private fun swap(keys: LongArray, counts: LongArray, i: Int, j: Int) {
            val k = keys[i]
            keys[i] = keys[j]
            keys[j] = k
            val c = counts[i]
            counts[i] = counts[j]
            counts[j] = c
        }
    }
}
