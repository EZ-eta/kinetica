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

import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.io.BufferedReader
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A short word tapped one key off is written as the word meant, not as a rare list row.
 *
 * The English list holds subtitle junk: `kr`, `thr`, `jt`, `ut`. Two or three taps that spell one
 * filled the list with its own completions, so `or` and `the` were never read, and letters that
 * spell a word were always written as typed. Now the short buffer reads its neighbours, and the
 * letters give way to a lead scoring well above their own best reading in either language. A
 * word meant, in either language, stays.
 *
 * The board is the phone's (rows 1.17 kw apart); each tap lands part of the way toward the key
 * meant, as a thumb does. The user types the common words daily: 50 uses each. A slip row tapped
 * on its own keys reaches the word one row up; the vc132 gate's board, with its home row shifted,
 * puts `i` 1.33 kw from `j`'s centre.
 */
class ShortTapLiteralTest {

    private val direct = Executor { it.run() }
    private val g = TestData.qwertyGeometry(1.17f)
    private val phone = TraceReplay.board(GATE_BOARD)!!.g

    private class Capture : WordComposer.Callbacks {
        var tentative: WordCandidate? = null
        var literal = ""
        var literalScore = Float.NaN

        override fun onCandidates(
            candidates: List<WordCandidate>,
            tentative: WordCandidate?,
            literal: String,
            generation: Int,
            literalScore: Float,
        ) {
            this.tentative = tentative
            this.literal = literal
            this.literalScore = literalScore
        }
    }

    /**
     * What a space writes after [taps], English active and Italian resident, as the IME asks it.
     * [fresh]: a new install, no word typed before.
     */
    private fun written(
        taps: List<TapToken>,
        learned: List<Pair<String, Int>> = emptyList(),
        fresh: Boolean = false,
        board: KeyboardGeometry = g,
        blocked: Set<String> = emptySet(),
    ): String = writtenWith(taps, learned, fresh, board, blocked).first

    /** What a space writes, and every word either list offered for [taps]. [blocked] in both lists. */
    private fun writtenWith(
        taps: List<TapToken>,
        learned: List<Pair<String, Int>> = emptyList(),
        fresh: Boolean = false,
        board: KeyboardGeometry = g,
        blocked: Set<String> = emptySet(),
    ): Pair<String, Set<String>> {
        val en = predictor("en", learned, daily = !fresh, board = board, blocked = blocked)
        val ital = if (board === g && blocked.isEmpty()) italian else predictor("it", board = board, blocked = blocked)
        val cap = Capture()
        val composer = WordComposer(en, direct, direct, cap)
        composer.alternatePredictor = ital
        for (t in taps) composer.onToken(t)
        val target = en.tapAutocorrect(cap.literal, cap.tentative, KineticaConstants.AUTOCORRECT_CONF_NORMAL, cap.literalScore)
        val offered = (en.decode(taps, emptyList()) + ital.decode(taps, emptyList())).mapTo(HashSet()) { c -> c.word }
        return (target?.word ?: cap.literal) to offered
    }

    /**
     * [keys] tapped in turn, one per thumb: each lands [f] of the way from its key's centre
     * toward the key of [meant] at the same position.
     */
    private fun struck(keys: String, meant: String, f: Float, board: KeyboardGeometry = g): List<TapToken> = keys.mapIndexed { i, c ->
        val a = board.alphabet.codeOf(c)
        val b = board.alphabet.codeOf(meant[i])
        val x = board.centerX(a) + (board.centerX(b) - board.centerX(a)) * f
        val y = board.centerY(a) + (board.centerY(b) - board.centerY(a)) * f
        val t = i * 150L
        TapToken(if (i % 2 == 0) StreamId.LEFT else StreamId.RIGHT, a, x, y, false, t, t + 60)
    }

    @Test
    fun aRareRowTappedOneKeyOffWritesTheWordMeant() {
        for (f in listOf(0.3f, 0.45f)) {
            for ((keys, meant) in JUNK) {
                assertEquals("$keys for $meant at $f", meant, written(struck(keys, meant, f)))
            }
        }
    }

    @Test
    fun aFreshInstallWritesTheWordMeantForTheSlipRows() {
        // No word typed yet: `or` led the bundled `kr` at only 1.11x. The slip rows sit at count 1.
        for (f in listOf(0.3f, 0.45f)) {
            for ((keys, meant) in SLIP_ROWS) {
                assertEquals("$keys for $meant at $f", meant, written(struck(keys, meant, f), fresh = true))
            }
        }
    }

    @Test
    fun aSlipRowTappedOnItsKeysWritesTheWordOneRowUp() {
        // The vc132 gate's tries on its own board: `jt` and `kr` tapped on the key's centre or a little
        // toward the key meant, a new install and a daily user alike. `kr` tapped low reads `mr`, a word.
        for (f in listOf(0.1f, 0f)) {
            for ((keys, meant) in SLIP_ROWS) {
                for (fresh in listOf(true, false)) {
                    val got = written(struck(keys, meant, f, phone), fresh = fresh, board = phone)
                    assertEquals("$keys for $meant at $f fresh=$fresh", meant, got)
                }
            }
        }
    }

    @Test
    fun aSlipRowTappedLowReadsTheWordOneRowUp() {
        // The vc140 gate's six `jt` tries for `it`, each tap where it landed: `j` 0.26-0.37 kw low, `i` 1.56-1.64
        // kw away. Round at 1.5 the reach never met `i` and read the row below instead (`by`). `kr` tapped low
        // still writes `me`: `m` lies within 1.1 kw of a low `k`, and the reach past it is not the lever.
        val board = TraceReplay.board(T73_BOARD)!!.g
        val en = predictor("en", board = board)
        for ((buffer, taps) in LOW_JT) {
            val tokens = TraceReplay.tokens(buffer, board, TraceReplay.taps(taps)).map { it as TapToken }
            for (fresh in listOf(true, false)) {
                assertEquals("$taps fresh=$fresh", "it", written(tokens, fresh = fresh, board = board))
            }
            val words = en.decode(tokens, emptyList()).map { it.word }
            assertFalse("by in $words", "by" in words)
        }
    }

    @Test
    fun aBlockedSlipRowKeepsItsReach() {
        // The vc141 gate's six `jt` after the user blocked `jt` in both lists: the block dropped the row and
        // its reach with it, and all six wrote `jr`. Blocked, the letters read one row up as the slip row does,
        // and `jt` is never offered. The third try's `j` landed 1.72 kw from `i`, past the reach either way.
        val board = TraceReplay.board(T73_BOARD)!!.g
        for ((buffer, taps) in BLOCKED_JT) {
            val tokens = TraceReplay.tokens(buffer, board, TraceReplay.taps(taps)).map { it as TapToken }
            val meant = if ("t=31221801" in buffer) "jr" else "it"
            for (fresh in listOf(true, false)) {
                val (word, offered) = writtenWith(tokens, fresh = fresh, board = board, blocked = setOf("jt"))
                assertEquals("$taps fresh=$fresh", meant, word)
                assertEquals("$taps fresh=$fresh as the slip row", written(tokens, fresh = fresh, board = board), word)
                assertFalse("jt in $offered", "jt" in offered)
            }
        }
    }

    @Test
    fun aSlipTypedAndNeverLearnedKeepsItsReach() {
        // The vc141 gate's five `jt` before the block: the gate before had learned six typed `jt`, so the row
        // was no slip and all five stayed `jt`. A typed slip row is no longer learned; never learned, the
        // same taps read one row up and write `it`.
        val board = TraceReplay.board(T73_BOARD)!!.g
        for ((buffer, taps) in LEARNED_JT) {
            val tokens = TraceReplay.tokens(buffer, board, TraceReplay.taps(taps)).map { it as TapToken }
            for (fresh in listOf(true, false)) {
                assertEquals("$taps fresh=$fresh learned", "jt", written(tokens, listOf("jt" to 6), fresh, board))
                assertEquals("$taps fresh=$fresh", "it", written(tokens, fresh = fresh, board = board))
            }
        }
    }

    @Test
    fun aWordThatIsNoSlipRowReadsNoKeyPastTheNextOne() {
        // On their keys `or` and `bug` reached `of` and `buy`, which the pair before them then put ahead in
        // the bar (`issue of`, `to buy`): only a slip row reads the row above's diagonal.
        val en = predictor("en", board = phone)
        for ((word, far) in listOf("or" to "of", "bug" to "buy", "ms" to "me", "sas" to "was")) {
            val words = en.decode(struck(word, word, 0f, phone), emptyList()).map { it.word }
            assertEquals(word, word, words.first())
            assertFalse("$far for $word in $words", far in words)
        }
    }

    @Test
    fun aSlipRowIsKnownByItsWord() {
        val en = predictor("en", board = phone)
        for (w in listOf("jt", "Jt", "kr", "thr")) assertTrue(w, en.isSlipRow(w))
        for (w in listOf("it", "or", "the", "zzq")) assertFalse(w, en.isSlipRow(w))
        assertTrue(italian.isSlipRow("jt"))
        assertFalse(predictor("en", listOf("jt" to 6), board = phone).isSlipRow("jt"))
    }

    @Test
    fun aSlipRowTheUserLearnedIsNoSlip() {
        // A user who types `jt` and keeps it has the row merged at their count: it stays as typed.
        assertEquals("jt", written(struck("jt", "jt", 0f, phone), learned = listOf("jt" to 20), board = phone))
    }

    @Test
    fun lettersSpellingNoWordStillTakeTheirNeighbour() {
        for (f in listOf(0.3f, 0.45f)) {
            for ((keys, meant) in NO_WORD) {
                assertEquals("$keys for $meant at $f", meant, written(struck(keys, meant, f)))
            }
        }
    }

    @Test
    fun aWordMeantIsWrittenAsTyped() {
        for (word in MEANT) {
            assertEquals(word, word, written(struck(word, word, 0f)))
        }
    }

    @Test
    fun aRareRowTheUserTypesIsWrittenAsTyped() {
        // `kg` and `ir` are rare rows, and sometimes the word: a user who types them keeps them.
        for (word in listOf("kg", "ir")) {
            assertEquals(word, word, written(struck(word, word, 0f), learned = listOf(word to 20)))
        }
    }

    @Test
    fun aSlipSwappedBackAtTheGatesYields() {
        // The phone's own scores at the vc132 and vc133 gates: letters and lead as logged, each slip
        // swapped back to the word meant by hand. Below them, words meant: `id` (a capture), `if`.
        val p = WordPredictor(
            DictionaryLoader.load(BufferedReader(StringReader(GATE_ROWS.joinToString("") { "$it\t1000\n" }))).trie,
            BigramTable.EMPTY,
            g,
        )
        fun written(letters: String, lettersScore: Float, lead: String, leadScore: Float, d: Float): String {
            val c = WordCandidate(lead, leadScore, d, 0.9f, 1f, 0, WordCandidate.Source.FUZZY_TAP, "en")
            return p.tapAutocorrect(letters, c, KineticaConstants.AUTOCORRECT_CONF_NORMAL, lettersScore)?.word ?: letters
        }
        assertEquals("kr 1.534", "or", written("kr", 0.912f, "or", 1.399f, 0.13f))
        assertEquals("jt 1.537", "it", written("jt", 0.902f, "it", 1.386f, 0.10f))
        assertEquals("kr 1.545", "or", written("kr", 0.952f, "or", 1.471f, 0.11f))
        assertEquals("id 1.467", "id", written("id", 1.0f, "di", 1.467f, 0.10f))
        assertEquals("if 1.429", "if", written("if", 1.704f, "of", 2.435f, 0.10f))
    }

    private fun predictor(
        lang: String,
        learned: List<Pair<String, Int>> = emptyList(),
        daily: Boolean = true,
        board: KeyboardGeometry = g,
        blocked: Set<String> = emptySet(),
    ): WordPredictor {
        val path = asset("${lang}_wordlist.txt")
        assumeTrue("$lang wordlist unavailable", path != null)
        val d = Files.newBufferedReader(path!!).use {
            DictionaryLoader.load(it, DictionaryLoader.userWordsForMerge(learned), blocked)
        }
        val counts = if (lang == "en" && daily) DAILY.associateWith { 50 } + learned else learned.toMap()
        return WordPredictor(
            d.trie, BigramTable.EMPTY, board, d.forms, counts, language = lang, learnedOnly = d.learned,
            blockedSlips = d.blockedSlips,
        )
    }

    private val italian: WordPredictor by lazy { predictor("it") }

    private fun asset(name: String) = listOf(
        Paths.get("src/main/assets/dictionaries/$name"),
        Paths.get("app/src/main/assets/dictionaries/$name"),
    ).firstOrNull { Files.exists(it) }

    internal companion object {
        val DAILY = listOf("it", "or", "the", "is", "and", "if")

        /** Taps that spell a rare English row, and the word one key over. */
        val JUNK = listOf("kr" to "or", "thr" to "the", "jt" to "it", "ut" to "it", "os" to "is")

        /** The rows `generate_assets.py --short-junk` sets to count 1, and the word one key over. */
        val SLIP_ROWS = listOf("kr" to "or", "thr" to "the", "jt" to "it")

        /** Taps that spell no word, and the word one key over. */
        val NO_WORD = listOf("lr" to "or", "thw" to "the", "abd" to "and", "kf" to "if")

        /** The rows [aSlipSwappedBackAtTheGatesYields] reads: letters and leads alike. */
        val GATE_ROWS = listOf("kr", "or", "jt", "it", "id", "di", "if", "of")

        /** The vc132 gate's board as its trace recorded it: rows 1.17 kw apart, the home row 0.15 kw left. */
        const val GATE_BOARD = "geometry kwpx=108.00 mid=5.00 tap=0.292 keys=a:0.31,1.17,1.31,2.33;" +
            "b:5.50,2.33,6.50,3.50;c:3.50,2.33,4.50,3.50;d:2.32,1.17,3.33,2.33;e:2.00,0.00,3.00,1.17;" +
            "f:3.33,1.17,4.33,2.33;g:4.33,1.17,5.34,2.33;h:5.34,1.17,6.35,2.33;i:7.00,0.00,8.00,1.17;" +
            "j:6.35,1.17,7.35,2.33;k:7.35,1.17,8.36,2.33;l:8.36,1.17,9.37,2.33;m:7.50,2.33,8.50,3.50;" +
            "n:6.50,2.33,7.50,3.50;o:8.00,0.00,9.00,1.17;p:9.00,0.00,10.00,1.17;q:0.00,0.00,1.00,1.17;" +
            "r:3.00,0.00,4.00,1.17;s:1.31,1.17,2.32,2.33;t:4.00,0.00,5.00,1.17;u:6.00,0.00,7.00,1.17;" +
            "v:4.50,2.33,5.50,3.50;w:1.00,0.00,2.00,1.17;x:2.50,2.33,3.50,3.50;y:5.00,0.00,6.00,1.17;" +
            "z:1.50,2.33,2.50,3.50;':9.50,1.17,10.00,2.33"

        /** The vc140 gate's board as its trace recorded it, the vc141 gate's too: rows 1.22 kw apart. */
        const val T73_BOARD = "geometry kwpx=108.00 mid=5.00 tap=0.292 keys=a:0.31,1.22,1.31,2.44;" +
            "b:5.50,2.44,6.50,3.67;c:3.50,2.44,4.50,3.67;d:2.32,1.22,3.33,2.44;e:2.00,0.00,3.00,1.22;" +
            "f:3.33,1.22,4.33,2.44;g:4.33,1.22,5.34,2.44;h:5.34,1.22,6.35,2.44;i:7.00,0.00,8.00,1.22;" +
            "j:6.35,1.22,7.35,2.44;k:7.35,1.22,8.36,2.44;l:8.36,1.22,9.37,2.44;m:7.50,2.44,8.50,3.67;" +
            "n:6.50,2.44,7.50,3.67;o:8.00,0.00,9.00,1.22;p:9.00,0.00,10.00,1.22;q:0.00,0.00,1.00,1.22;" +
            "r:3.00,0.00,4.00,1.22;s:1.31,1.22,2.32,2.44;t:4.00,0.00,5.00,1.22;u:6.00,0.00,7.00,1.22;" +
            "v:4.50,2.44,5.50,3.67;w:1.00,0.00,2.00,1.22;x:2.50,2.44,3.50,3.67;y:5.00,0.00,6.00,1.22;" +
            "z:1.50,2.44,2.50,3.67;':9.50,1.22,10.00,2.44"

        /** The vc140 gate's `jt` tapped low for `it` (its `zzlow` block): the buffer and each tap's landing. */
        val LOW_JT = listOf(
            "tap[j,RIGHT,t=17364042] tap[t,LEFT,t=17364167]" to
                "tap stream=RIGHT t=17364042 off=0.21,0.28 drift=0.00 n=24 | tap stream=LEFT t=17364167 off=-0.07,-0.11 drift=0.00 n=23",
            "tap[j,RIGHT,t=17382362] tap[t,LEFT,t=17382515]" to
                "tap stream=RIGHT t=17382362 off=0.09,0.26 drift=0.00 n=33 | tap stream=LEFT t=17382515 off=-0.25,0.08 drift=0.00 n=11",
            "tap[j,RIGHT,t=17395640] tap[t,LEFT,t=17395793]" to
                "tap stream=RIGHT t=17395640 off=0.14,0.33 drift=0.00 n=28 | tap stream=LEFT t=17395793 off=-0.21,0.18 drift=0.00 n=29",
            "tap[j,RIGHT,t=17399996] tap[t,LEFT,t=17400143]" to
                "tap stream=RIGHT t=17399996 off=0.21,0.36 drift=0.00 n=27 | tap stream=LEFT t=17400143 off=-0.05,0.31 drift=0.00 n=29",
            "tap[j,RIGHT,t=17405212] tap[t,LEFT,t=17405364]" to
                "tap stream=RIGHT t=17405212 off=0.31,0.37 drift=0.00 n=34 | tap stream=LEFT t=17405364 off=0.02,0.21 drift=0.00 n=33",
            "tap[j,RIGHT,t=17410514] tap[t,LEFT,t=17410651]" to
                "tap stream=RIGHT t=17410514 off=0.25,0.29 drift=0.00 n=31 | tap stream=LEFT t=17410651 off=-0.29,0.45 drift=0.00 n=30",
        )

        /** The vc141 gate's `jt` for `it` after `jt` was blocked in both lists: the buffer and each tap's landing. */
        val BLOCKED_JT = listOf(
            "tap[j,RIGHT,t=31204752] tap[t,LEFT,t=31204939]" to
                "tap stream=RIGHT t=31204752 off=0.23,0.32 drift=0.00 n=20 | tap stream=LEFT t=31204939 off=-0.17,0.14 drift=0.00 n=13",
            "tap[j,RIGHT,t=31218344] tap[t,LEFT,t=31218535]" to
                "tap stream=RIGHT t=31218344 off=0.21,0.41 drift=0.00 n=28 | tap stream=LEFT t=31218535 off=-0.42,0.27 drift=0.00 n=23",
            "tap[j,RIGHT,t=31221801] tap[t,LEFT,t=31221960]" to
                "tap stream=RIGHT t=31221801 off=0.15,0.43 drift=0.00 n=28 | tap stream=LEFT t=31221960 off=-0.37,-0.12 drift=0.05 n=27",
            "tap[j,RIGHT,t=31224337] tap[t,LEFT,t=31224523]" to
                "tap stream=RIGHT t=31224337 off=0.24,0.03 drift=0.00 n=30 | tap stream=LEFT t=31224523 off=-0.46,0.23 drift=0.18 n=30",
            "tap[j,RIGHT,t=31226466] tap[t,LEFT,t=31226685]" to
                "tap stream=RIGHT t=31226466 off=0.13,0.07 drift=0.15 n=27 | tap stream=LEFT t=31226685 off=-0.15,-0.12 drift=0.00 n=31",
            "tap[j,RIGHT,t=31229528] tap[t,LEFT,t=31229752]" to
                "tap stream=RIGHT t=31229528 off=0.25,0.05 drift=0.00 n=29 | tap stream=LEFT t=31229752 off=-0.03,0.15 drift=0.00 n=26",
        )

        /** The vc141 gate's five `jt` committed before the block, taps where they landed. */
        val LEARNED_JT = listOf(
            "tap[j,RIGHT,t=31176915] tap[t,LEFT,t=31177150]" to
                "tap stream=RIGHT t=31176915 off=0.25,0.31 drift=0.00 n=30 | tap stream=LEFT t=31177150 off=-0.23,0.05 drift=0.00 n=28",
            "tap[j,RIGHT,t=31181570] tap[t,LEFT,t=31181761]" to
                "tap stream=RIGHT t=31181570 off=0.09,0.30 drift=0.00 n=32 | tap stream=LEFT t=31181761 off=-0.28,0.07 drift=0.00 n=28",
            "tap[j,RIGHT,t=31184799] tap[t,LEFT,t=31185045]" to
                "tap stream=RIGHT t=31184799 off=0.14,0.31 drift=0.00 n=33 | tap stream=LEFT t=31185045 off=-0.34,0.15 drift=0.00 n=27",
            "tap[j,RIGHT,t=31188636] tap[t,LEFT,t=31188822]" to
                "tap stream=RIGHT t=31188636 off=0.19,0.37 drift=0.00 n=32 | tap stream=LEFT t=31188822 off=-0.12,0.19 drift=0.00 n=23",
            "tap[j,RIGHT,t=31191973] tap[t,LEFT,t=31192142]" to
                "tap stream=RIGHT t=31191973 off=0.10,0.36 drift=0.00 n=20 | tap stream=LEFT t=31192142 off=-0.19,0.24 drift=0.00 n=22",
        )

        /** Words tapped as meant, English and Italian: frequent, rare, or another language's. */
        val MEANT = listOf("it", "or", "its", "dont", "lf", "bene", "ma", "ti", "ne", "sia", "di", "le")
    }
}
