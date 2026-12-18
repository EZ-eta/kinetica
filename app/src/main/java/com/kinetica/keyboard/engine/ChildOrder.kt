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
 * A trie's children best-first by subtree frequency, sorted the first time a node is asked and read
 * back after. The order is the trie's alone, so every decode of a word walks the same one; sorting it
 * again was 8% of a two-thumb lift's decode. One per predictor, on its decode thread only.
 */
internal class ChildOrder(private val trie: Trie) {

    // A child's place in its parent's order, counted from the parent's first child: a node has at most
    // 63 children, so a byte holds it. A parent's bit says its children's places are written.
    private val places = ByteArray(trie.nodeCount)
    private val sorted = LongArray((trie.nodeCount + 63) ushr 6)

    /**
     * Fills [out] with [node]'s children, the most frequent subtree first and ties in trie order, and
     * returns their count: if the candidate cap ever bites, it bites the rarest subtrees.
     */
    fun fill(node: Int, out: IntArray): Int {
        val count = trie.childCount(node)
        if (count == 0) return 0
        val first = trie.firstChild(node)
        val word = node ushr 6
        val bit = 1L shl (node and 63)
        if (sorted[word] and bit != 0L) {
            for (i in 0 until count) out[i] = first + places[first + i]
            return count
        }
        for (i in 0 until count) out[i] = first + i
        for (i in 1 until count) {
            val v = out[i]
            val key = trie.maxDescendantFreq(v)
            var j = i - 1
            while (j >= 0 && trie.maxDescendantFreq(out[j]) < key) {
                out[j + 1] = out[j]
                j--
            }
            out[j + 1] = v
        }
        for (i in 0 until count) places[first + i] = (out[i] - first).toByte()
        sorted[word] = sorted[word] or bit
        return count
    }
}
