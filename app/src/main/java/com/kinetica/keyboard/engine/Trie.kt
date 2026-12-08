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
 * Dictionary trie stored as one flat IntArray, two ints per node:
 *
 *  int0: bits 0-5   letter code in [alphabet] (Latin: 0-25 a-z, 26 apostrophe)
 *        bit  6     isWord
 *        bits 7-14  freqByte (log-quantized unigram frequency, word nodes only)
 *        bits 15-22 maxDescendantFreq (max freqByte in this subtree, incl. self)
 *        bits 23-28 maxWordLen (the longest word at or below, in letters)
 *  int1: bits 0-23  first child node id
 *        bits 24-29 child count (0-63)
 *
 * Six bits for the letter and the count, not five: Cyrillic has 32 letters and Arabic 33, and
 * a root with 32 children wraps a five-bit count to zero. Latin decodes are unchanged.
 * The longest word takes six bits too, up to 63 letters: five would wrap a 32-letter word to 0
 * and prune it.
 *
 * Children of a node are contiguous and sorted by letter (guaranteed by BFS id
 * assignment at build time), so child lookup is a short linear scan over
 * adjacent memory. ~170k nodes for a 47k-word list = ~1.4 MB.
 *
 * A word's id is its terminal node id; the bigram table is keyed on these ids.
 */
class Trie private constructor(
    private val nodes: IntArray,
    val wordCount: Int,
    /** The letters this trie is spelled in; its codes are this alphabet's. */
    val alphabet: Alphabet,
) {
    val nodeCount: Int get() = nodes.size / 2
    val root: Int get() = 0

    fun letter(node: Int): Int = nodes[node * 2] and 0x3F
    fun isWord(node: Int): Boolean = (nodes[node * 2] shr 6 and 1) == 1
    fun frequency(node: Int): Int = nodes[node * 2] shr 7 and 0xFF
    fun maxDescendantFreq(node: Int): Int = nodes[node * 2] shr 15 and 0xFF

    /**
     * The longest word at or below [node], in letters from the root, so a search can skip a
     * subtree too short for the input it still has to spell.
     */
    fun maxWordLen(node: Int): Int = nodes[node * 2] ushr 23 and 0x3F
    fun firstChild(node: Int): Int = nodes[node * 2 + 1] and 0xFFFFFF
    fun childCount(node: Int): Int = nodes[node * 2 + 1] shr 24 and 0x3F

    /** Child of [node] with letter [code], or -1. */
    fun child(node: Int, code: Int): Int {
        val first = firstChild(node)
        val count = childCount(node)
        for (i in 0 until count) {
            val c = first + i
            val l = letter(c)
            if (l == code) return c
            if (l > code) return -1  // children are letter-sorted
        }
        return -1
    }

    /** Terminal node id for [word], or -1 if the word is absent. */
    fun nodeFor(word: CharSequence): Int {
        var node = root
        for (ch in word) {
            val code = alphabet.codeOf(ch)
            if (code < 0) return -1
            node = child(node, code)
            if (node == -1) return -1
        }
        return if (isWord(node)) node else -1
    }

    fun contains(word: CharSequence): Boolean = nodeFor(word) != -1

    /**
     * The node [prefix] reaches, word or not, or -1 if the path runs out.
     *
     * [nodeFor] cannot answer this: it ends on `if (isWord(node)) node else -1`, so it
     * says no to every half-typed word. The autospace retraction gate needs the
     * difference: `autom` has to answer yes and `automaticop` no.
     */
    fun prefixNode(prefix: CharSequence): Int {
        var node = root
        for (ch in prefix) {
            val code = alphabet.codeOf(ch)
            if (code < 0) return -1
            node = child(node, code)
            if (node == -1) return -1
        }
        return node
    }

    /** The node [node] hangs from, or -1 for the root. Ids are breadth-first, so a parent's id is smaller. */
    fun parentOf(node: Int): Int {
        if (node <= 0) return -1
        var lo = 0
        var hi = node - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (firstChild(mid) <= node) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** The letters from the root to [node]: the trie's own spelling, folded and lowercase. */
    fun wordOf(node: Int): String {
        val codes = IntArray(KineticaConstants.MAX_WORD_LEN)
        var n = 0
        var x = node
        while (x > 0 && n < codes.size) {
            codes[n++] = letter(x)
            x = parentOf(x)
        }
        val sb = StringBuilder(n)
        for (i in n - 1 downTo 0) sb.append(alphabet.charOf(codes[i]))
        return sb.toString()
    }

    /** Approximate retained size for the memory-budget test. */
    fun sizeBytes(): Int = nodes.size * 4

    /** The packed nodes themselves, for the test that holds the build to its earlier output bit for bit. */
    internal fun packedNodes(): IntArray = nodes

    /** Keys and raw counts by index. The build reads each key twice: once to size, once to encode. */
    internal interface Input {
        val size: Int
        fun key(i: Int): String
        fun count(i: Int): Int

        /** The least count frequencies scale against: a tail's list's top, so its bytes read on the list's scale. */
        val scaleTop: Long get() = 1L
    }

    companion object {
        private const val NO_NODE = -1

        /**
         * Log-quantized frequency byte, shared with [DictionaryLoader] so
         * per-variant display forms score on the same scale as trie nodes.
         */
        fun freqByteFor(count: Int, maxCount: Long): Int =
            max(1, (255.0 * ln(1.0 + count) / ln(1.0 + maxCount)).toInt())

        /**
         * Builds from (word, rawCount) pairs. Raw counts are log-quantized to
         * bytes: prediction needs frequency *ranks* spanning orders of
         * magnitude, not absolute counts. A key given twice keeps its stronger
         * frequency and counts as one word.
         */
        fun build(words: List<Pair<String, Int>>, alphabet: Alphabet = Alphabet.LATIN): Trie =
            build(object : Input {
                override val size: Int get() = words.size
                override fun key(i: Int): String = words[i].first
                override fun count(i: Int): Int = words[i].second
            }, alphabet)

        /**
         * Every array is sized once from the input: the node count is known before the first node,
         * since sorted keys add their length less the prefix shared with the key before. Each
         * phase runs in its own call, so its arrays are free once it returns, compiled or not:
         * the build's peak is about 24 bytes a node, where growing six arrays from 3x the word
         * count took 3-5x what the trie keeps.
         */
        internal fun build(input: Input, alphabet: Alphabet): Trie {
            var keys: Encoded? = encode(input, alphabet)
            var order: IntArray? = sortedOrder(keys!!)
            val nodes = Building(nodeCount(keys, order!!))
            insert(nodes, keys, order)
            keys = null
            order = null
            summarize(nodes)
            return Trie(pack(nodes), nodes.words, alphabet)
        }

        /** The valid keys' letter codes end to end, a key's start in [start], its count in [counts]. */
        private class Encoded(val codes: ByteArray, val start: IntArray, val counts: IntArray, val maxCount: Long) {
            val size: Int get() = counts.size
            fun length(k: Int): Int = start[k + 1] - start[k]
        }

        private fun encodes(w: String, alphabet: Alphabet): Boolean {
            if (w.isEmpty() || w.length > KineticaConstants.MAX_WORD_LEN) return false
            for (ch in w) if (alphabet.codeOf(ch) < 0) return false
            return true
        }

        private fun encode(input: Input, alphabet: Alphabet): Encoded {
            var valid = 0
            var letters = 0
            for (i in 0 until input.size) {
                val w = input.key(i)
                if (!encodes(w, alphabet)) continue
                valid++
                letters += w.length
            }
            val codes = ByteArray(letters)
            val start = IntArray(valid + 1)
            val counts = IntArray(valid)
            var maxCount = max(1L, input.scaleTop)
            var k = 0
            var at = 0
            for (i in 0 until input.size) {
                val w = input.key(i)
                if (!encodes(w, alphabet)) continue
                start[k] = at
                for (ch in w) codes[at++] = alphabet.codeOf(ch).toByte()
                counts[k] = input.count(i)
                maxCount = max(maxCount, counts[k].toLong())
                k++
            }
            start[valid] = at
            return Encoded(codes, start, counts, maxCount)
        }

        /** Code order, the order children are packed in: letter by letter, a prefix first. */
        private fun compareKeys(e: Encoded, a: Int, b: Int): Int {
            val la = e.length(a)
            val lb = e.length(b)
            val sa = e.start[a]
            val sb = e.start[b]
            for (i in 0 until minOf(la, lb)) {
                val d = e.codes[sa + i] - e.codes[sb + i]
                if (d != 0) return d
            }
            return la - lb
        }

        private fun shared(e: Encoded, a: Int, b: Int): Int {
            val n = minOf(e.length(a), e.length(b))
            val sa = e.start[a]
            val sb = e.start[b]
            var i = 0
            while (i < n && e.codes[sa + i] == e.codes[sb + i]) i++
            return i
        }

        /** The keys' indices in code order, by a bottom-up merge sort over two int arrays. */
        private fun sortedOrder(e: Encoded): IntArray {
            val n = e.size
            var src = IntArray(n) { it }
            var dst = IntArray(n)
            var width = 1
            while (width < n) {
                var lo = 0
                while (lo < n) {
                    val mid = minOf(lo + width, n)
                    val hi = minOf(lo + 2 * width, n)
                    var i = lo
                    var j = mid
                    var k = lo
                    while (i < mid && j < hi) dst[k++] = if (compareKeys(e, src[j], src[i]) < 0) src[j++] else src[i++]
                    while (i < mid) dst[k++] = src[i++]
                    while (j < hi) dst[k++] = src[j++]
                    lo = hi
                }
                val t = src
                src = dst
                dst = t
                width *= 2
            }
            return src
        }

        private fun nodeCount(e: Encoded, order: IntArray): Int {
            var count = 1
            for (k in order.indices) {
                count += e.length(order[k]) - if (k == 0) 0 else shared(e, order[k], order[k - 1])
            }
            return count
        }

        /**
         * The trie before its ids are final: nodes in the order sorted insertion makes them, which
         * is pre-order, so every node's id is below its descendants'. [flags] holds a node's
         * frequency and word bit until [summarize] turns it into the packed first int.
         */
        private class Building(val size: Int) {
            var letter: ByteArray? = ByteArray(size)
            var depth: ByteArray? = ByteArray(size)
            val flags = IntArray(size)
            val firstChild = IntArray(size) { NO_NODE }
            val nextSibling = IntArray(size) { NO_NODE }
            var words = 0
        }

        private fun insert(b: Building, e: Encoded, order: IntArray) {
            val letter = b.letter!!
            val depth = b.depth!!
            val stack = IntArray(KineticaConstants.MAX_WORD_LEN + 1)
            var made = 1
            var prevLength = 0
            for (k in order.indices) {
                val w = order[k]
                val length = e.length(w)
                val common = if (k == 0) 0 else shared(e, w, order[k - 1])
                for (d in common until length) {
                    val node = made++
                    letter[node] = e.codes[e.start[w] + d]
                    depth[node] = (d + 1).toByte()
                    // Sorted keys append a parent's children in letter order. Below the shared
                    // prefix the parent is new; at it, the key before went on below the parent
                    // only if it was longer, and then its node there is the parent's last child.
                    if (d == common && prevLength > common) b.nextSibling[stack[d + 1]] = node
                    else b.firstChild[stack[d]] = node
                    stack[d + 1] = node
                }
                val terminal = stack[length]
                if (b.flags[terminal] and 1 == 0) b.words++
                val freqByte = freqByteFor(e.counts[w], e.maxCount)
                b.flags[terminal] = (max(freqByte, b.flags[terminal] shr 1) shl 1) or 1
                prevLength = length
            }
        }

        /** Each node's packed first int, children first: a reverse id scan meets every child before its parent. */
        private fun summarize(b: Building) {
            val letter = b.letter!!
            val depth = b.depth!!
            for (n in b.size - 1 downTo 0) {
                val f = b.flags[n]
                var m = f shr 1
                var len = if (f and 1 == 1) depth[n].toInt() else 0
                var c = b.firstChild[n]
                while (c != NO_NODE) {
                    val p = b.flags[c]
                    m = max(m, p shr 15 and 0xFF)
                    len = max(len, p ushr 23 and 0x3F)
                    c = b.nextSibling[c]
                }
                b.flags[n] = (letter[n].toInt() and 0x3F) or
                    ((f and 1) shl 6) or
                    (((f shr 1) and 0xFF) shl 7) or
                    ((m and 0xFF) shl 15) or
                    ((len and 0x3F) shl 23)
            }
            b.letter = null
            b.depth = null
        }

        /**
         * Breadth-first ids: a node's children take the next ids handed out, so its first child is
         * the queue's tail when it leaves the queue. A childless node keeps that tail too, so
         * first-child ids never decrease in id order and [parentOf] is one binary search.
         */
        private fun pack(b: Building): IntArray {
            val queue = IntArray(b.size)
            val packed = IntArray(b.size * 2)
            var head = 0
            var tail = 1
            while (head < tail) {
                val n = queue[head]
                packed[head * 2] = b.flags[n]
                val first = tail
                var count = 0
                var c = b.firstChild[n]
                while (c != NO_NODE) {
                    queue[tail++] = c
                    count++
                    c = b.nextSibling[c]
                }
                packed[head * 2 + 1] = (first and 0xFFFFFF) or ((count and 0x3F) shl 24)
                head++
            }
            return packed
        }
    }
}
