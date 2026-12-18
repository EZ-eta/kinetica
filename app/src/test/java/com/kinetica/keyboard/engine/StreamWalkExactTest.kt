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
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The stream pass reads a piece's first letter from its start keys alone and its cut halves once a pass: work
 * skipped, never a reading. On the heaviest captured buffer, whose pass the step budget stops, the walk's own
 * counts and the list are pinned: a walk that visits one state in another order changes where the budget bites.
 */
class StreamWalkExactTest {

    @Test
    fun theBudgetBoundWalkKeepsItsCountsAndItsList() {
        val g = TestData.qwertyGeometry()
        val p = listOf(
            Paths.get("src/main/assets/dictionaries/it_wordlist.txt"),
            Paths.get("app/src/main/assets/dictionaries/it_wordlist.txt"),
        ).firstOrNull { Files.exists(it) }
        assumeTrue("it wordlist not found", p != null)
        val d = Files.newBufferedReader(p!!).use { DictionaryLoader.load(it) }
        val predictor = WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms)
        val line = "decode in[it]: " +
            "swipe[LEFT,t=11952904..11954936,keys=x@0-71,f@71-99,g@99-131,y@131-153,u@153-204,j@204-317,h@317-361,v@361-437,c@437-525,v@525-547,h@547-585,j@585-656,k@656-865,i@865-887,u@887-920,h@920-1013,b@1013-1172,n@1172-1221,j@1221-1461,k@1461-1636,m@1636-1658,n@1658-1713,b@1713-1806,h@1806-1888,u@1888-1909,i@1909-1964,k@1964-2009,l@2009-2032,arc=29.85,n=492/4ms]" +
            " swipe[RIGHT,t=11953720..11954888,keys=f@0-104,r@104-142,e@142-279,s@279-416,x@416-481,f@481-601,d@601-642,s@642-738,a@738-804,z@804-875,x@875-926,c@926-979,f@979-1061,d@1061-1110,e@1110-1126,s@1126-1142,a@1142-1168,arc=17.46,n=284/4ms] ctx=[]"
        val lines = ArrayList<String>()
        DecodeTrace.sink = { lines.add(it) }
        val out = try {
            predictor.decode(TraceReplay.tokens(line, g), emptyList())
        } finally {
            DecodeTrace.sink = null
        }
        val stream = lines.filter { it.startsWith("stream[") || it.startsWith("  stream") }
        assertEquals(STREAM, stream.joinToString(" | "))
        assertEquals(LIST, out.joinToString(",") { it.word })
    }

    private companion object {
        // As the walk over every child counted them, before it read start keys alone.
        const val STREAM = "stream[segs=2,anchors=0,handbacks=327,refusedHandover=677] attempts=0 cands=0 " +
            "abandon(score=0,ideal=0,dtw=0) cap=400 stops=10 firstStop=corrig attemptsByFirst= " +
            "nodesByFirst=c:94740,z:5006,x:248 " +
            "gates(start=85935,pass=15240,bandHi=213,minLetters=6842,closes=7366,bandLo=955,maxLetters=116)"
        const val LIST = "considerata,considerava,condivideva,considerare,continuava,considerate,controfferta," +
            "conosceva,conserva,convocata"
    }
}
