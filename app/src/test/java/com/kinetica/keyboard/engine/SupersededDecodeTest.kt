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
import java.nio.file.Paths
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A decode a newer request superseded stops at its next check and lists nothing, so the thread it held
 * takes the decode that will be shown. With no supplier, or one that never fires, nothing changes.
 */
class SupersededDecodeTest {

    private val g = TestData.qwertyGeometry()

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    private fun italian(): WordPredictor {
        val p = listOf(
            Paths.get("src/main/assets/dictionaries/it_wordlist.txt"),
            Paths.get("app/src/main/assets/dictionaries/it_wordlist.txt"),
        ).firstOrNull { Files.exists(it) }
        assumeTrue("it wordlist not found", p != null)
        val d = Files.newBufferedReader(p!!).use { DictionaryLoader.load(it) }
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, language = "it")
    }

    // Two long swipes, one per thumb: the stream pass runs to its step budget on this buffer.
    private val heavy = "decode in[it]: " +
        "swipe[LEFT,t=11952904..11954936,keys=x@0-71,f@71-99,g@99-131,y@131-153,u@153-204,j@204-317,h@317-361,v@361-437,c@437-525,v@525-547,h@547-585,j@585-656,k@656-865,i@865-887,u@887-920,h@920-1013,b@1013-1172,n@1172-1221,j@1221-1461,k@1461-1636,m@1636-1658,n@1658-1713,b@1713-1806,h@1806-1888,u@1888-1909,i@1909-1964,k@1964-2009,l@2009-2032,arc=29.85,n=492/4ms]" +
        " swipe[RIGHT,t=11953720..11954888,keys=f@0-104,r@104-142,e@142-279,s@279-416,x@416-481,f@481-601,d@601-642,s@642-738,a@738-804,z@804-875,x@875-926,c@926-979,f@979-1061,d@1061-1110,e@1110-1126,s@1126-1142,a@1142-1168,arc=17.46,n=284/4ms] ctx=[]"

    private fun words(list: List<com.kinetica.keyboard.engine.models.WordCandidate>) = list.map { "${it.word}:${it.score}" }

    @Test
    fun aSupplierThatNeverFiresChangesNothing() {
        val p = italian()
        val tokens = TraceReplay.tokens(heavy, g)
        val plain = p.decodeTiers(tokens, emptyList())
        var calls = 0
        val polled = p.decodeTiers(tokens, emptyList(), stale = { calls++; false })
        assertTrue("the decode must read the supplier", calls > 0)
        assertEquals(words(plain.list), words(polled.list))
        assertFalse(plain.list.isEmpty())
    }

    @Test
    fun aStaleDecodeStopsAtItsFirstCheckAndListsNothing() {
        val p = italian()
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        var calls = 0
        val tiers = p.decodeTiers(TraceReplay.tokens(heavy, g), emptyList(), stale = { calls++; true })
        assertTrue(tiers.list.isEmpty())
        assertEquals("a stop is read once and kept", 1, calls)
        assertEquals("decode out[it]: " + WordPredictor.SUPERSEDED_OUT, lines.single { it.startsWith("decode out") })
        assertTrue("no pass may run: $lines", lines.none { it.startsWith("search[") || it.startsWith("stream[") })
        assertEquals(1, lines.count { it.startsWith("decode time[it]:") })
    }

    @Test
    fun theTrieWalkReadsTheSupplierInsideAPass() {
        val p = italian()
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        var calls = 0
        var insidePass = false
        // The first read is the boundary before the first pass; the second, with no pass ended yet, is the walk's.
        val tiers = p.decodeTiers(TraceReplay.tokens(heavy, g), emptyList(), stale = {
            calls++
            if (calls == 2) insidePass = lines.none { it.startsWith("search[") }
            calls >= 2
        })
        assertTrue("the second read must come from inside the first pass's walk: $lines", insidePass)
        assertTrue(tiers.list.isEmpty())
        assertEquals(2, calls)
        // The stopped pass reads as a spent budget, and no other pass runs.
        val search = lines.single { it.startsWith("search[") }
        assertTrue(search, Regex("stops=(\\d+)").find(search)!!.groupValues[1].toInt() > 0)
        assertTrue(lines.none { it.startsWith("stream[") })
    }

    @Test
    fun aStaleDecodeStopsItsTailAndWritesNoTailLines() {
        val tail = DictionaryLoader.load("#top\t100000\ntires\t90000\n".reader().buffered())
        val list = DictionaryLoader.load("tired\t100\nthe\t100000\n".reader().buffered())
        val p = WordPredictor(
            list.trie, BigramTable.EMPTY, g, list.forms, language = "de",
            tail = WordPredictor(tail.trie, BigramTable.EMPTY, g, tail.forms, language = "de"),
        )
        val beside = Executors.newSingleThreadExecutor()
        try {
            val lines = ArrayList<String>()
            DecodeTrace.sink = { synchronized(lines) { lines.add(it) } }
            val swipe = listOf(TestData.sloppySwipe("tires", g, 0L, 600L))
            val tiers = p.decodeTiers(swipe, emptyList(), beside = beside, stale = { true })
            assertTrue(tiers.list.isEmpty())
            assertTrue(tiers.tail.isEmpty())
            assertTrue(lines.toString(), lines.none { it.startsWith("tail ") })
            // Awaited: the tail's thread is free for the next decode's tail.
            assertEquals(1, beside.submit<Int> { 1 }.get(1, TimeUnit.SECONDS))
            // The same predictor, not superseded, lists and tails as before.
            DecodeTrace.sink = null
            val again = p.decodeTiers(swipe, emptyList(), beside = beside)
            assertTrue(again.tail.any { it.word == "tires" })
        } finally {
            beside.shutdownNow()
        }
    }
}
