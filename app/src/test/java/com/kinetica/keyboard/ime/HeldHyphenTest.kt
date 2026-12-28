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

package com.kinetica.keyboard.ime

import com.kinetica.keyboard.engine.BigramTable
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.keys.heldHyphen
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A `-` is inside a word only where a list or the user's words hold that word, in every run read off the editor. */
class HeldHyphenTest {

    private val words = setOf("diz-me", "bem-vindo", "e-mail", "fim-de-semana")
    private val held: (String) -> Boolean = { it.lowercase() in words }
    private val none: (String) -> Boolean = { false }

    @Test
    fun aHeldHyphenIsPartOfEveryRun() {
        assertEquals("diz-me", trailingLetterRun("ele diz-me", held = held))
        assertEquals("Fim-de-semana", trailingLetterRun("Fim-de-semana", held = held))
        assertEquals("diz-me", reloadRun("ele diz-me", held))
        assertEquals("diz-me", wordBeforeAutospace("ele diz-me ", held = held))
        assertEquals("diz-me", previousWordForPrediction("ele diz-me ", held = held))
        assertEquals("diz-me", wordBefore("diz-me tudo", "tudo", held = held))
        assertEquals("diz-me", wordAfterCursor(" ", "diz-me tudo", 24, held = held))
        assertEquals(listOf("ele", "diz-me", "tudo"), seedableWords("ele diz-me tudo ", 0, 3, held = held))
    }

    @Test
    fun aHyphenNoListHoldsEndsTheWordAsBefore() {
        for (h in listOf(held, none)) {
            assertEquals("hearted", trailingLetterRun("half-hearted", held = h))
            assertEquals("hearted", reloadRun("half-hearted", h))
            assertEquals("half", wordAfterCursor(" ", "half-hearted", 24, held = h))
            assertNull(previousWordForPrediction("half-hearted ", held = h))
            assertEquals(listOf("half", "hearted"), seedableWords("half-hearted ", 0, 3, held = h))
            assertFalse(cursorInsideWord("half", "-hearted", held = h))
        }
        assertEquals("me", trailingLetterRun("ele diz-me"))
    }

    @Test
    fun aHyphenWithNoLetterOnASideIsNeverAsked() {
        val any: (String) -> Boolean = { true }
        for (t in listOf("a - b", "-me", "diz-", "5-a", "a--b", "a-5")) {
            for (i in t.indices) assertFalse("$t at $i", heldHyphen(t, i, any))
        }
        // No hyphen, no question: ordinary text costs nothing.
        trailingLetterRun("ordinary text", held = { error("asked for $it") })
    }

    @Test
    fun onlyTheHeldStretchIsJoined() {
        // Three pieces, two of them a word; and an article before one.
        assertEquals("diz-me", trailingLetterRun("ex-diz-me", held = held))
        assertEquals("l'e-mail", trailingLetterRun("l'e-mail", held = held))
        assertEquals("e-mail", reloadFragment(reloadRun("l'e-mail", held), none))
        assertEquals("diz-me'", trailingLetterRun("'diz-me'", held = held).removePrefix("'"))
    }

    @Test
    fun aCursorAnywhereInAHeldWordIsInsideIt() {
        for ((b, a) in listOf("d" to "iz-me", "diz" to "-me", "diz-" to "me", "diz-m" to "e")) {
            assertTrue("$b|$a", cursorInsideWord("ele $b", "$a tudo", held = held))
            assertEquals(WordAround(b, a), wordAroundCursor("ele $b", "$a tudo", 24, held = held))
            assertEquals(ShiftTapAct.INSIDE, shiftTapAct(0, b, a, held = held))
            assertTrue(midWordStillThere("ele $b", "$a tudo", WordAround(b, a), none, held = held))
            assertFalse(midWordStillThere("ele $b", "$a tudo", WordAround(b, a), none))
        }
    }

    @Test
    fun backspaceIntoAHyphenatedCommitCountsTheWholeWord() {
        assertEquals(-1, backspaceLeft("ele diz-me", "diz-me", 8))
        assertEquals(5, backspaceLeft("ele diz-m", "diz-me", 8))
        assertEquals(3, backspaceLeft("ele diz", "diz-me", 8))
        assertNull(backspaceLeft("ele traz-m", "diz-me", 8))
    }

    @Test
    fun whatBackspaceLeftOfACommitReopensWhole() {
        val marks = CommitMarks()
        val lesson = CommitLesson("diz-me", "pt_pt", counted = true, voted = false, caseBefore = null, pair = null)
        marks.record(4, "diz-me", lesson)
        fun run(text: String) = reloadRun(text) { held(it) || leftOfCommit(marks, text.length, it) }
        assertEquals("diz-m", run("ele diz-m"))
        assertEquals("diz", run("ele diz"))
        // The last commit reopened short: another ending takes back what it taught.
        assertTrue(armsLesson(marks.reopened(4, "diz-m")!!, "diz-m"))
        // The same letters anywhere else, or of another word, are not the commit.
        assertEquals("m", run("se ele diz-m"))
        assertEquals("m", run("ele faz-m"))
        assertEquals("m", reloadRun("ele diz-m", held))
        val src = ImeSources.declaring("fun reloadWordUnderCursor(").text
        assertTrue(src.contains("holdsHyphenated(w) || reopens && leftOfCommit(ime.commitMarks, ime.cursorExpected(), ime.lexical(w))"))
    }

    @Test
    fun wordsTypedAroundAHyphenKeepTheirOwnColumns() {
        // `diz`, `-`, `me` by hand are two commits; the chips still find each, and a whole commit too.
        assertEquals(listOf(3, 7, 11), alignRecent("ele diz-me ", 0, listOf("ele", "diz", "me")))
        assertEquals(listOf(7, 11), alignRecent("ele diz-me ", 0, listOf("ele", "diz-me")))
        assertEquals(3, commitSpan("diz-me ", "me", 8))
        assertEquals(7, commitSpan("diz-me ", "diz-me", 8))
    }

    private fun lexicon(lang: String, learned: List<Pair<String, Int>> = emptyList()): WordPredictor {
        val direct = Paths.get("src/main/assets/dictionaries/${lang}_wordlist.txt")
        val p = if (Files.exists(direct)) direct else Paths.get("app/src/main/assets/dictionaries/${lang}_wordlist.txt")
        assumeTrue("${lang}_wordlist asset not found", Files.exists(p))
        val dict = Files.newBufferedReader(p).use { DictionaryLoader.load(it, extraWords = DictionaryLoader.userWordsForMerge(learned)) }
        return WordPredictor(dict.trie, BigramTable.EMPTY, TestData.qwertyGeometry(), dict.forms, language = lang, learnedOnly = dict.learned)
    }

    @Test
    fun theListsAndTheLearnedWordsHoldTheirHyphens() {
        val pt = lexicon("pt_pt")
        for (w in listOf("diz-me", "Bem-vindo", "segunda-feira")) assertEquals(w, trailingLetterRun("x $w", held = pt::holdsSpelling))
        assertEquals("me", trailingLetterRun("x mesa-me", held = pt::holdsSpelling))
        // English holds `email` and `online`: the letters alone are not the hyphenated word.
        val en = lexicon("en")
        assertTrue(en.isWord("email") && en.isWord("online"))
        assertEquals("mail", trailingLetterRun("my e-mail", held = en::holdsSpelling))
        assertEquals("line", trailingLetterRun("on-line", held = en::holdsSpelling))
        assertEquals("e-mail", trailingLetterRun("my e-mail", held = lexicon("en", listOf("e-mail" to 2))::holdsSpelling))
        assertEquals("a first use is not merged yet", "mail", trailingLetterRun("my e-mail", held = lexicon("en", listOf("e-mail" to 1))::holdsSpelling))
    }

    /** No JVM reach: every caller of a run asks the residents, and the rules pass the question on. */
    @Test
    fun everyRunAsksForAHeldHyphen() {
        val calls = Regex(
            "(?<![.\\w`\\[])(trailingLetterRun|wordAroundCursor|cursorInsideWord|wordAfterCursor|shiftTapAct|wordBefore|" +
                "wordsBefore|seedableWords|previousWordForPrediction|wordBeforeAutospace|midWordStillThere|reloadRun)\\(",
        )
        var asked = 0
        for (f in ImeSources.all()) for (m in calls.findAll(f.text)) {
            val line = f.text.substring(f.text.lastIndexOf('\n', m.range.first) + 1, m.range.first)
            if ("fun " in line || line.trimStart().startsWith("*")) continue
            var depth = 1
            var i = m.range.last + 1
            while (depth > 0) {
                if (f.text[i] == '(') depth++ else if (f.text[i] == ')') depth--
                i++
            }
            val args = f.text.substring(m.range.last + 1, i - 1)
            // backspaceLeft's own question, passed after the call: the committed word's beginnings.
            if (f.text.startsWith(" { word.startsWith(it", i)) continue
            assertTrue("${f.name}: ${m.value}$args)", args.contains("::holdsHyphenated") || args.contains("held"))
            if (args.contains("::holdsHyphenated")) asked++
        }
        assertTrue("asked $asked", asked >= 18)
        // The word steps too: the slide's snapshot, the retype chain, the spacebar and its selection.
        for (f in ImeSources.all()) for (m in Regex("(DeleteSpan\\.(back|forward)|SlideSelect\\.stepLength|StagedSteps)\\((?!\"\", 0).*").findAll(f.text)) {
            assertTrue("${f.name}: ${m.value}", m.value.contains("::holdsHyphenated"))
        }
        assertTrue(ImeSources.declaring("internal fun holdsHyphenated(").text.contains("ime.predictorFor(lang)?.holdsSpelling(w) == true"))
    }
}
