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

import java.io.BufferedReader
import kotlin.math.ln
import kotlin.math.max

/**
 * The dictionary load as it stood before the loader was made lean, kept as the oracle the lean one
 * must match array for array. Its trie is the packed node array itself, so the comparison reads
 * every bit, including the ones no accessor reads.
 */
object LegacyDictionaryLoader {

    class Packed(val nodes: IntArray, val wordCount: Int, val alphabet: Alphabet) {
        private fun letter(node: Int): Int = nodes[node * 2] and 0x3F
        private fun isWord(node: Int): Boolean = (nodes[node * 2] shr 6 and 1) == 1
        private fun firstChild(node: Int): Int = nodes[node * 2 + 1] and 0xFFFFFF
        private fun childCount(node: Int): Int = nodes[node * 2 + 1] shr 24 and 0x3F

        private fun child(node: Int, code: Int): Int {
            val first = firstChild(node)
            for (i in 0 until childCount(node)) {
                val l = letter(first + i)
                if (l == code) return first + i
                if (l > code) return -1
            }
            return -1
        }

        fun nodeFor(word: CharSequence): Int {
            var node = 0
            for (ch in word) {
                val code = alphabet.codeOf(ch)
                if (code < 0) return -1
                node = child(node, code)
                if (node == -1) return -1
            }
            return if (isWord(node)) node else -1
        }
    }

    class Loaded(val trie: Packed, val forms: Map<Int, List<WordForm>>, val learned: Set<String>)

    class Pairs(val keys: LongArray, val boosts: ByteArray)

    fun load(
        reader: BufferedReader,
        extraWords: List<Pair<String, Int>> = emptyList(),
        blocked: Set<String> = emptySet(),
        spellingSwaps: Map<String, String> = emptyMap(),
        alphabet: Alphabet = Alphabet.LATIN,
        cases: Map<String, DictionaryLoader.LearnedCase> = emptyMap(),
    ): Loaded {
        val countByDisplay = LinkedHashMap<String, Int>(50_000 + extraWords.size)
        reader.forEachLine { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEachLine
            val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@forEachLine
            val word = line.substring(0, tab)
            if (word.lowercase() in blocked) return@forEachLine
            countByDisplay[word] = (countByDisplay[word] ?: 0) + count
        }
        val bundledSpellings = HashSet<String>()
        val bundledKeys = HashSet<String>()
        val bundledCases = HashMap<String, MutableList<String>>()
        if (extraWords.isNotEmpty()) {
            for (w in countByDisplay.keys) {
                val lower = w.lowercase()
                bundledSpellings.add(lower)
                bundledKeys.add(AccentFolder.fold(w))
                bundledCases.getOrPut(lower) { ArrayList(1) }.add(w)
            }
        }
        val learned = HashSet<String>()
        for ((word, count) in extraWords) {
            val lower = word.lowercase()
            if (lower in blocked) continue
            if (AccentFolder.fold(lower) == lower && lower !in bundledSpellings && lower in bundledKeys) continue
            if (lower !in bundledSpellings) learned.add(lower)
            val variants = bundledCases[lower].orEmpty()
            val case = cases[lower]?.takeIf { it.display.lowercase() == lower }
            val tier = case?.tier(listWord = lower in variants) ?: DictionaryLoader.CapitalTier.NONE
            val target = when {
                tier == DictionaryLoader.CapitalTier.LEADS && case != null -> {
                    val strongest = variants.maxOfOrNull { countByDisplay[it] ?: 0 } ?: 0
                    val lead = maxOf(countByDisplay[case.display] ?: 0, strongest) + count
                    countByDisplay[case.display] = lead
                    val behind = (lead * KineticaConstants.LEARNED_CAPITAL_SECOND_SHARE).toInt()
                    for (v in variants) if (v != case.display) countByDisplay[v] = minOf(countByDisplay[v] ?: 0, behind)
                    continue
                }
                tier == DictionaryLoader.CapitalTier.SECOND && case != null -> {
                    val lowercase = (countByDisplay[lower] ?: 0) + count
                    countByDisplay[lower] = lowercase
                    val second = (lowercase * KineticaConstants.LEARNED_CAPITAL_SECOND_SHARE).toInt()
                    countByDisplay[case.display] = maxOf(countByDisplay[case.display] ?: 0, second)
                    continue
                }
                variants.isNotEmpty() && lower !in variants -> variants.maxBy { countByDisplay[it] ?: 0 }
                else -> word
            }
            countByDisplay[target] = (countByDisplay[target] ?: 0) + count
        }
        for ((from, to) in spellingSwaps) {
            val fromCount = countByDisplay[from] ?: continue
            val toCount = countByDisplay[to] ?: continue
            if (fromCount <= toCount) continue
            countByDisplay[from] = toCount
            countByDisplay[to] = fromCount
        }
        val byFolded = LinkedHashMap<String, ArrayList<Pair<String, Int>>>(countByDisplay.size)
        for ((word, count) in countByDisplay) {
            byFolded.getOrPut(AccentFolder.fold(word)) { ArrayList(1) }.add(word to count)
        }
        var maxCount = 1L
        val trieInput = ArrayList<Pair<String, Int>>(byFolded.size)
        for ((folded, variants) in byFolded) {
            val top = variants.maxOf { it.second }
            trieInput.add(folded to top)
            maxCount = max(maxCount, top.toLong())
        }
        val trie = build(trieInput, alphabet)
        val forms = HashMap<Int, List<WordForm>>()
        for ((folded, variants) in byFolded) {
            if (variants.size == 1 && variants[0].first == folded) continue
            val node = trie.nodeFor(folded)
            if (node == -1) continue
            forms[node] = variants
                .sortedByDescending { it.second }
                .map { WordForm(it.first, Trie.freqByteFor(it.second, maxCount)) }
        }
        return Loaded(trie, forms, learned)
    }

    fun loadBigrams(reader: BufferedReader, trie: Packed): Pairs {
        val entries = ArrayList<Triple<Int, Int, Long>>(100_000)
        reader.forEachLine { line ->
            val t1 = line.indexOf('\t')
            if (t1 <= 0) return@forEachLine
            val t2 = line.indexOf('\t', t1 + 1)
            if (t2 <= t1 + 1) return@forEachLine
            val count = line.substring(t2 + 1).trim().toLongOrNull() ?: return@forEachLine
            val prevId = trie.nodeFor(AccentFolder.fold(line.substring(0, t1)))
            if (prevId == -1) return@forEachLine
            val nextId = trie.nodeFor(AccentFolder.fold(line.substring(t1 + 1, t2)))
            if (nextId == -1) return@forEachLine
            entries.add(Triple(prevId, nextId, count))
        }
        return buildPairs(entries)
    }

    private fun pack(prev: Int, next: Int): Long = (prev.toLong() shl 32) or (next.toLong() and 0xFFFFFFFFL)

    fun buildPairs(entries: List<Triple<Int, Int, Long>>): Pairs {
        if (entries.isEmpty()) return Pairs(LongArray(0), ByteArray(0))
        val keys = LongArray(entries.size)
        val counts = LongArray(entries.size)
        val idx = entries.indices.sortedBy { pack(entries[it].first, entries[it].second) }
        var uniqueCount = 0
        for (i in idx) {
            val e = entries[i]
            val key = pack(e.first, e.second)
            if (uniqueCount > 0 && keys[uniqueCount - 1] == key) {
                counts[uniqueCount - 1] += e.third
            } else {
                keys[uniqueCount] = key
                counts[uniqueCount] = e.third
                uniqueCount++
            }
        }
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
        return Pairs(keys.copyOf(uniqueCount), boosts)
    }

    fun build(words: List<Pair<String, Int>>, alphabet: Alphabet = Alphabet.LATIN): Packed {
        val noNode = -1
        val valid = ArrayList<Pair<IntArray, Int>>(words.size)
        var maxCount = 1L
        for ((w, c) in words) {
            if (w.isEmpty() || w.length > KineticaConstants.MAX_WORD_LEN) continue
            val codes = alphabet.encode(w) ?: continue
            valid.add(codes to c)
            maxCount = max(maxCount, c.toLong())
        }
        valid.sortWith { a, b -> compareCodes(a.first, b.first) }
        val maxCountFinal = maxCount
        var cap = max(64, valid.size * 3)
        var letter = IntArray(cap)
        var flags = IntArray(cap)
        var firstChild = IntArray(cap)
        var lastChild = IntArray(cap)
        var nextSibling = IntArray(cap)
        var depthOf = IntArray(cap)
        var size = 0

        fun newNode(l: Int): Int {
            if (size == cap) {
                cap *= 2
                letter = letter.copyOf(cap)
                flags = flags.copyOf(cap)
                firstChild = firstChild.copyOf(cap)
                lastChild = lastChild.copyOf(cap)
                nextSibling = nextSibling.copyOf(cap)
                depthOf = depthOf.copyOf(cap)
            }
            letter[size] = l
            flags[size] = 0
            firstChild[size] = noNode
            lastChild[size] = noNode
            nextSibling[size] = noNode
            return size++
        }

        val tmpRoot = newNode(0)
        val stack = IntArray(KineticaConstants.MAX_WORD_LEN + 1)
        stack[0] = tmpRoot
        var stackDepth = 0
        var prevCodes = IntArray(0)
        var uniqueWords = 0
        for ((codes, count) in valid) {
            val common = minOf(common(codes, prevCodes), stackDepth)
            stackDepth = common
            for (d in common until codes.size) {
                val node = newNode(codes[d])
                depthOf[node] = d + 1
                val parent = stack[stackDepth]
                if (firstChild[parent] == noNode) firstChild[parent] = node
                else nextSibling[lastChild[parent]] = node
                lastChild[parent] = node
                stackDepth++
                stack[stackDepth] = node
            }
            val terminal = stack[stackDepth]
            if (flags[terminal] and 1 == 0) uniqueWords++
            val freqByte = Trie.freqByteFor(count, maxCountFinal)
            flags[terminal] = (max(freqByte, flags[terminal] shr 1) shl 1) or 1
            prevCodes = codes
        }
        val maxDesc = IntArray(size)
        val maxLen = IntArray(size)
        run {
            val st = IntArray(size + 1)
            val visited = BooleanArray(size)
            var sp = 0
            st[sp++] = tmpRoot
            while (sp > 0) {
                val n = st[sp - 1]
                if (!visited[n]) {
                    visited[n] = true
                    var c = firstChild[n]
                    while (c != noNode) {
                        st[sp++] = c
                        c = nextSibling[c]
                    }
                } else {
                    sp--
                    var m = flags[n] shr 1
                    var len = if (flags[n] and 1 == 1) depthOf[n] else 0
                    var c = firstChild[n]
                    while (c != noNode) {
                        m = max(m, maxDesc[c])
                        len = max(len, maxLen[c])
                        c = nextSibling[c]
                    }
                    maxDesc[n] = m
                    maxLen[n] = len
                }
            }
        }
        val finalId = IntArray(size) { noNode }
        val order = IntArray(size)
        var head = 0
        var tail = 0
        order[tail] = tmpRoot
        finalId[tmpRoot] = tail++
        while (head < tail) {
            val n = order[head++]
            var c = firstChild[n]
            while (c != noNode) {
                order[tail] = c
                finalId[c] = tail++
                c = nextSibling[c]
            }
        }
        val packed = IntArray(size * 2)
        for (tmp in 0 until size) {
            val id = finalId[tmp]
            var count = 0
            var firstId = 0
            var c = firstChild[tmp]
            if (c != noNode) {
                firstId = finalId[c]
                while (c != noNode) {
                    count++
                    c = nextSibling[c]
                }
            }
            val isWord = flags[tmp] and 1
            val freq = flags[tmp] shr 1
            packed[id * 2] = (letter[tmp] and 0x3F) or
                (isWord shl 6) or
                ((freq and 0xFF) shl 7) or
                ((maxDesc[tmp] and 0xFF) shl 15) or
                ((maxLen[tmp] and 0x3F) shl 23)
            packed[id * 2 + 1] = (firstId and 0xFFFFFF) or ((count and 0x3F) shl 24)
        }
        var nextFree = 1
        for (id in 0 until size) {
            val count = packed[id * 2 + 1] ushr 24 and 0x3F
            if (count == 0) {
                packed[id * 2 + 1] = nextFree and 0xFFFFFF
            } else {
                nextFree = (packed[id * 2 + 1] and 0xFFFFFF) + count
            }
        }
        return Packed(packed, uniqueWords, alphabet)
    }

    private fun common(a: IntArray, b: IntArray): Int {
        val n = minOf(a.size, b.size)
        var i = 0
        while (i < n && a[i] == b[i]) i++
        return i
    }

    private fun compareCodes(a: IntArray, b: IntArray): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            if (a[i] != b[i]) return a[i] - b[i]
        }
        return a.size - b.size
    }
}
