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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * [ChildOrder] gives every node's children in the order a fresh stable sort by subtree frequency gives,
 * the first time and every time after, whatever order the nodes are asked in.
 */
class ChildOrderTest {

    @Test
    fun everyNodeReadsAsAFreshSortOnTheBundledTries() {
        var parents = 0
        for (name in listOf("en_wordlist.txt", "it_wordlist.txt", "it_tail.txt")) {
            val trie = load(name)
            val order = ChildOrder(trie)
            val nodes = (0 until trie.nodeCount).filter { trie.childCount(it) > 1 }.shuffled(Random(7))
            val out = IntArray(Alphabet.MAX_SIZE + 1)
            // Each node twice, the second read from what the first wrote, with other nodes in between.
            for (pass in 0..1) {
                for (node in nodes) {
                    val n = order.fill(node, out)
                    assertArrayEquals("$name node $node pass $pass", reference(trie, node), out.copyOf(n))
                }
            }
            parents += nodes.size
        }
        assertEquals(true, parents > 50_000)
    }

    @Test
    fun aLeafAndAnOnlyChildNeedNoSort() {
        val trie = load("en_wordlist.txt")
        val order = ChildOrder(trie)
        val out = IntArray(Alphabet.MAX_SIZE + 1)
        val leaf = (0 until trie.nodeCount).first { trie.childCount(it) == 0 }
        assertEquals(0, order.fill(leaf, out))
        val only = (0 until trie.nodeCount).first { trie.childCount(it) == 1 }
        assertEquals(1, order.fill(only, out))
        assertEquals(trie.firstChild(only), out[0])
        assertEquals(1, order.fill(only, out))
        assertEquals(trie.firstChild(only), out[0])
    }

    /** Kotlin's sort is stable: equal frequencies keep the trie's order. */
    private fun reference(trie: Trie, node: Int): IntArray {
        val first = trie.firstChild(node)
        return (first until first + trie.childCount(node)).sortedByDescending { trie.maxDescendantFreq(it) }.toIntArray()
    }

    private fun load(name: String): Trie {
        val p = listOf(Paths.get("src/main/assets/dictionaries/$name"), Paths.get("app/src/main/assets/dictionaries/$name"))
            .firstOrNull { Files.exists(it) }
        assumeTrue("$name not found", p != null)
        return Files.newBufferedReader(p as Path).use { DictionaryLoader.load(it).trie }
    }
}
