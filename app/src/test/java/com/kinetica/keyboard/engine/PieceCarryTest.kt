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

import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Each lift decodes the buffer so far, and a word's later decodes find the halves and tails its
 * earlier ones cut. What they read must be what a cold decode of the same buffer reads, field for field
 * and line for line in the trace; a new word, a backspace and a board change start cold.
 * `ScriptedProbe` with `KINETICA_LIFT=1` checks the same over every captured two-thumb row.
 */
class PieceCarryTest {

    private val g = TestData.qwertyGeometry()

    @After
    fun noSink() {
        DecodeTrace.sink = null
    }

    @Test
    fun everyLiftReadsAsAColdDecodeOfItsBuffer() {
        var kept = 0
        for ((lang, line) in WORDS) {
            val order = lifts(line)
            val lifted = predictor(lang, g)
            for (k in 1..order.size) {
                val buffer = order.subList(0, k).toList()
                val (warm, warmLines) = traced { lifted.decode(buffer, emptyList()) }
                val (cold, coldLines) = traced { predictor(lang, g).decode(buffer, emptyList()) }
                assertEquals("$lang lift $k of ${order.size}", fields(cold), fields(warm))
                assertEquals("$lang lift $k trace", masked(coldLines), masked(warmLines.filter { !it.startsWith(CARRY) }))
                kept += warmLines.filter { it.startsWith(CARRY) }.sumOf { keptIn(it) }
            }
        }
        // The carry is real: the words' later lifts found 1 384 halves and tails their earlier ones had cut.
        assertTrue("kept $kept", kept >= 1000)
    }

    @Test
    fun theSameBufferDecodedAgainBuildsNothing() {
        val order = lifts(PRATICAMENTE)
        val p = predictor("it", g)
        val first = p.decode(order, emptyList())
        val (again, lines) = traced { p.decode(order, emptyList()) }
        assertEquals(fields(first), fields(again))
        val carry = lines.single { it.startsWith(CARRY) }
        assertTrue(carry, keptIn(carry) > 0 && carry.endsWith(" built=0"))
    }

    @Test
    fun aColdDecodeWritesNoCarryLine() {
        for ((lang, line) in WORDS) {
            val (_, lines) = traced { predictor(lang, g).decode(lifts(line), emptyList()) }
            assertTrue(lines.joinToString("\n"), lines.none { it.startsWith(CARRY) })
        }
    }

    /** A board change mid-word: the halves carry the old board's key positions, so none is kept. */
    @Test
    fun aBoardChangeMidWordReadsAsTheNewBoardAlone() {
        val other = TestData.qwertyGeometry(TestData.DEFAULT_ROW_PITCH_KW + 0.3f)
        for ((lang, line) in WORDS) {
            val order = lifts(line)
            val p = predictor(lang, g)
            for (k in 1 until order.size) p.decode(order.subList(0, k).toList(), emptyList())
            p.geometry = other
            val (warm, lines) = traced { p.decode(order, emptyList()) }
            assertEquals(lang, fields(predictor(lang, other).decode(order, emptyList())), fields(warm))
            assertTrue(lines.none { it.startsWith(CARRY) })
        }
    }

    /** A backspace in the word, then a new word: each holds only its own buffer's pieces. */
    @Test
    fun onlyTheBufferDecodedLastIsHeld() {
        val order = lifts(PRATICAMENTE)
        val p = predictor("it", g)
        for (k in 1..order.size) p.decode(order.subList(0, k).toList(), emptyList())
        val shorter = order.subList(0, order.size - 1).toList()
        assertEquals(fields(predictor("it", g).decode(shorter, emptyList())), fields(p.decode(shorter, emptyList())))
        assertEquals(held("it", shorter), p.pieceSources().size)

        val next = lifts(PROBABILMENTE)
        for (k in 1..next.size) p.decode(next.subList(0, k).toList(), emptyList())
        val sources = p.pieceSources()
        assertTrue(order.none { t -> sources.any { it === t } })
        val fresh = predictor("it", g)
        for (k in 1..next.size) fresh.decode(next.subList(0, k).toList(), emptyList())
        assertEquals(fresh.pieceSources().size, sources.size)
    }

    /** A lift superseded mid-decode leaves only whole pieces: the next reads as cold. */
    @Test
    fun aSupersededLiftLeavesOnlyWholePieces() {
        val order = lifts(PROBABILMENTE)
        val cold = predictor("it", g).decodeTiers(order, emptyList())
        for (after in listOf(1, 5, 20, 80, 300)) {
            val p = predictor("it", g)
            for (k in 1 until order.size) {
                var polls = 0
                p.decodeTiers(order.subList(0, k).toList(), emptyList(), stale = { ++polls > after })
            }
            val warm = p.decodeTiers(order, emptyList())
            assertEquals("after $after", fields(cold.list), fields(warm.list))
            assertEquals("after $after", fields(cold.tail), fields(warm.tail))
        }
    }

    private fun held(lang: String, buffer: List<InputToken>): Int =
        predictor(lang, g).also { it.decode(buffer, emptyList()) }.pieceSources().size

    /** The buffer's tokens in the order the thumbs lifted them, as the phone decodes it. */
    private fun lifts(line: String): List<InputToken> = TraceReplay.tokens(line, g).sortedBy { it.tEnd }

    private fun predictor(lang: String, on: KeyboardGeometry): WordPredictor {
        val d = dicts.getOrPut(lang) {
            val name = "${lang}_wordlist.txt"
            val p = listOf(Paths.get("src/main/assets/dictionaries/$name"), Paths.get("app/src/main/assets/dictionaries/$name"))
                .firstOrNull { Files.exists(it) }
            assumeTrue("$name not found", p != null)
            Files.newBufferedReader(p!!).use { DictionaryLoader.load(it) }
        }
        return WordPredictor(d.trie, BigramTable.EMPTY, on, d.forms)
    }

    private fun <T> traced(block: () -> T): Pair<T, List<String>> {
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        try {
            return block() to lines
        } finally {
            DecodeTrace.sink = null
        }
    }

    private fun fields(list: List<WordCandidate>): List<String> =
        list.map { "${it.word} ${it.language} ${it.source} ${it.score.toRawBits()} ${it.dtwDistance.toRawBits()} $it" }

    private fun masked(lines: List<String>): List<String> = lines.map { it.replace(TIME, "Tms") }

    private fun keptIn(line: String): Int = Regex("kept=(\\d+)").find(line)!!.groupValues[1].toInt()

    private companion object {
        const val CARRY = "  carry kept="
        val TIME = Regex("-?\\d+(\\.\\d+)?ms")
        val dicts = HashMap<String, LoadedDictionary>()

        // Two-thumb buffers from DualThumbReplayTest, verbatim.
        const val PRATICAMENTE =
            "decode in[it]: tap[p,RIGHT,t=1843145] swipe[LEFT,t=1843179..1844206," +
                "keys=r@0-86,e@86-119,s@119-152,a@152-239,s@239-300,d@300-327,r@327-376,t@376-551," +
                "f@551-633,c@633-781,d@781-868,s@868-1027] tap[i,RIGHT,t=1843622] tap[m,RIGHT,t=1844158] " +
                "tap[n,RIGHT,t=1844370] swipe[LEFT,t=1844437..1844932," +
                "keys=e@0-124,r@124-163,t@163-223,y@223-310,t@310-348,r@348-436,e@436-495] ctx=[]"
        const val PROBABILMENTE =
            "decode in[it]: swipe[RIGHT,t=21820926..21822073,keys=p@0-143,o@143-207,i@207-245," +
                "u@245-267,h@267-328,b@328-387,v@387-573,h@573-650,u@650-726,i@726-808,o@808-901," +
                "l@901-918,k@918-1016,n@1016-1147,dwell=21821305-21821474/0.22kw/27n] " +
                "tap[r,LEFT,t=21820981] tap[a,LEFT,t=21821397] swipe[LEFT,t=21821982..21822635," +
                "keys=e@0-192,r@192-279,t@279-447,r@447-542,e@542-653,dwell=21821982-21822133/0.26kw/21n] " +
                "tap[n,RIGHT,t=21822206] ctx=[]"
        const val PROVERBIO =
            "decode in[it]: swipe[RIGHT,t=2139564..2141185,keys=p@0-178,o@178-278,i@278-344,j@344-377," +
                "h@377-442,g@442-502,v@502-956,b@956-1163,j@1163-1278,i@1278-1502,o@1502-1621] " +
                "tap[r,LEFT,t=2139690] tap[e,LEFT,t=2140155] tap[r,LEFT,t=2140379] ctx=[]"
        const val WONDERING =
            "decode in[en]: swipe[LEFT,t=4635556..4636808," +
                "keys=w@0-226,e@226-281,d@281-547,e@547-703,r@703-970,f@970-1024,g@1024-1252] " +
                "swipe[RIGHT,t=4635672..4635999,keys=o@0-126,k@126-186,j@186-236,n@236-327] " +
                "swipe[RIGHT,t=4636383..4636677,keys=i@0-110,j@110-236,n@236-294] ctx=[i'm, wondering]"
        const val COMUNQUE =
            "decode in[it]: tap[c,LEFT,t=28902365] " +
                "swipe[RIGHT,t=28902404..28903163,keys=o@0-97,k@97-218,n@218-234,j@234-294,u@294-443,j@443-591,h@591-706,u@706-759] " +
                "swipe[LEFT,t=28902781..28903222,keys=q@0-186,w@186-255,e@255-441] ctx=[comunque, comunque]"
        val WORDS = listOf("it" to PRATICAMENTE, "it" to PROBABILMENTE, "it" to PROVERBIO, "en" to WONDERING, "it" to COMUNQUE)
    }
}
