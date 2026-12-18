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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recent-words bar's memory, and how it finds its words again in the editor. */
class RecentWordsTest {

    @Test
    fun theWordsAreFoundNewestFirstAsDistancesToTheCursor() {
        assertEquals(listOf(3, 8, 13), alignRecent("I have seen it ", 0, listOf("have", "seen", "it")))
    }

    @Test
    fun theWordBeingTypedIsSkipped() {
        // `wor` is the word in progress, committed letters in this keyboard's text model.
        assertEquals(listOf(7, 13), alignRecent("hello the wor", 3, listOf("hello", "the")))
    }

    @Test
    fun punctuationBetweenWordsIsAllowed() {
        assertEquals(listOf(8, 14), alignRecent("fine, thanks! ", 0, listOf("fine", "thanks")))
    }

    @Test
    fun theWalkStopsWhereTheEditorNoLongerAgrees() {
        // The user deleted `seen` and wrote `saw`.
        assertEquals(listOf(3), alignRecent("I have saw it ", 0, listOf("have", "seen", "it")))
        // A word inside a longer one is not the word.
        assertEquals(emptyList<Int>(), alignRecent("unseen ", 0, listOf("seen")))
        assertEquals(emptyList<Int>(), alignRecent("seenit", 2, listOf("seen")))
        assertEquals(emptyList<Int>(), alignRecent("", 0, listOf("seen")))
        assertEquals(emptyList<Int>(), alignRecent("it", 5, listOf("it")))
    }

    @Test
    fun aSwapRewritesFromTheWordToTheCursorAndKeepsTheRest() {
        val before = "I have seen it "
        val span = alignRecent(before, 0, listOf("have", "seen", "it"))[1]
        assertEquals("saw it ", recentRewrite(before, span, "seen".length, "saw"))
        // With `wor` being typed, the pending letters are part of the tail and come back.
        val typing = "hello the wor"
        val s = alignRecent(typing, 3, listOf("hello", "the"))[0]
        assertEquals("then wor", recentRewrite(typing, s, "the".length, "then"))
        assertEquals("hello then wor", typing.substring(0, typing.length - s) + recentRewrite(typing, s, 3, "then"))
    }

    @Test
    fun caseIsMatchedNotCompared() {
        assertEquals(listOf(4), alignRecent("The ", 0, listOf("the")))
        assertEquals("There", matchCase("The", "there"))
        assertEquals("THERE", matchCase("THE", "there"))
        assertEquals("there", matchCase("the", "there"))
        assertEquals("I", matchCase("I", "i"))
    }

    @Test
    fun aReplacedWordLeadsItsOwnAlternativesSoItCanComeBack() {
        val r = RecentWords(3)
        r.onCommit("world", listOf("word", "worked", "World"), emptyMap(), filed = null)
        assertEquals(listOf("word", "worked"), r.entries().single().alternatives)
        r.onReplaced(0, "word", filed = null)
        assertEquals("word", r.entries().single().word)
        assertEquals(listOf("world", "worked"), r.entries().single().alternatives)
    }

    @Test
    fun onlyTheLastFewAreKeptAndARetypeTakesTheNewestBack() {
        val r = RecentWords(2)
        r.onCommit("a", emptyList(), emptyMap(), filed = null)
        r.onCommit("b", emptyList(), emptyMap(), filed = null)
        r.onCommit("c", emptyList(), emptyMap(), filed = null)
        assertEquals(listOf("b", "c"), r.entries().map { it.word })
        r.dropNewest()
        assertEquals(listOf("b"), r.entries().map { it.word })
        r.onReplaced(5, "x", filed = null)
        assertEquals(listOf("b"), r.entries().map { it.word })
    }

    @Test
    fun aCommitMovesAnEarlierWordOneFurtherBack() {
        // The word picked on its chip before the word in progress was committed: an index read
        // before the commit would now name the newer word.
        val r = RecentWords(3)
        r.onCommit("the", emptyList(), emptyMap(), filed = null)
        r.onCommit("quick", emptyList(), emptyMap(), filed = null)
        val quick = r.entries().last()
        assertEquals(0, r.backOf(quick))
        r.onCommit("brown", emptyList(), emptyMap(), filed = null)
        assertEquals(1, r.backOf(quick))
        r.onCommit("fox", emptyList(), emptyMap(), filed = null)
        r.onCommit("jumps", emptyList(), emptyMap(), filed = null)
        assertEquals(-1, r.backOf(quick))
    }

    @Test
    fun aFieldOpenedOnTextOffersItsLastWords() {
        // Written before the keyboard opened: the words are read back from the text.
        val before = "Well, hi this is "
        val words = wordsBefore(before, pending = 0, max = 3)
        assertEquals(listOf("hi", "this", "is"), words)
        // The chips act on them as on any commit: each is found again where it stands.
        assertEquals(listOf(3, 8, 11), alignRecent(before, 0, words))
        assertEquals(listOf("is"), wordsBefore("is", pending = 0, max = 3))
        assertEquals(emptyList<String>(), wordsBefore("", pending = 0, max = 3))
    }

    @Test
    fun aSeededWordStopsAtWhatIsNotAWord() {
        // A word being typed is skipped; a word the cursor cuts, or one the read may have cut, is left out.
        assertEquals(listOf("hi", "this"), wordsBefore("hi this is", pending = 2, max = 3))
        assertEquals(listOf("hi", "this"), wordsBefore("hi this i", pending = 0, max = 3, letterAfter = true))
        assertEquals(listOf("this", "is"), wordsBefore("hi this is ", pending = 0, max = 3, cut = true))
        // A run of separators too long, or digits, ends the words.
        assertEquals(listOf("is"), wordsBefore("hi this ----- is ", pending = 0, max = 3))
        assertEquals(listOf("is"), wordsBefore("call 42 is ", pending = 0, max = 3))
        // Seeded words carry no alternatives and replace what was kept.
        val r = RecentWords(3)
        r.onCommit("old", listOf("odd"), emptyMap(), filed = "en")
        r.seedFromText(listOf("a", "b", "c", "d"))
        assertEquals(listOf("b", "c", "d"), r.entries().map { it.word })
        assertTrue(r.entries().all { it.alternatives.isEmpty() && it.filed == null })
    }

    @Test
    fun aWordTheCursorCutsSeedsNothingSoTheFillCannotLoop() {
        // "hi this i|s": the words found are not where the chips look for them, so a seed would be
        // seeded again by the push its own fill makes.
        assertEquals(emptyList<String>(), seedableWords("hi this i", pending = 0, max = 3, letterAfter = true))
        assertEquals(listOf("hi", "this", "is"), seedableWords("hi this is ", pending = 0, max = 3))
        assertEquals(listOf("hi", "this"), seedableWords("hi this is", pending = 2, max = 3))
        for (before in listOf("Well, hi this is ", "hi this ----- is ", "call 42 is ", "is", "a, b. c ")) {
            val seeded = seedableWords(before, pending = 0, max = 3)
            assertEquals(before, seeded.size, alignRecent(before, 0, seeded).size)
        }
    }

    @Test
    fun aSeededWordTakesItsDecodedAlternativesWhileKept() {
        val r = RecentWords(3)
        r.seedFromText(listOf("an", "idea"))
        val idea = r.entries().last()
        // The word itself and repeats are left out, as for a commit.
        assertTrue(r.fillAlternatives(idea, listOf("idea", "ideal", "Ideal", "ideas")))
        assertEquals(listOf("ideal", "ideas"), r.entries().last().alternatives)
        assertEquals("idea", r.entries().last().word)
        // An entry no longer kept is left alone.
        r.onCommit("now", emptyList(), emptyMap(), filed = null)
        r.onCommit("then", emptyList(), emptyMap(), filed = null)
        r.onCommit("more", emptyList(), emptyMap(), filed = null)
        assertFalse(r.fillAlternatives(idea, listOf("ideal")))
    }

    @Test
    fun aSwapMovesTheLearnedPairsAroundTheWord() {
        assertEquals(
            listOf(PairMove("hello", "word", -1), PairMove("hello", "world", 1), PairMove("word", "peace", -1), PairMove("world", "peace", 1)),
            recentPairMoves("hello", "word", "world", "peace"),
        )
        assertEquals(listOf(PairMove("word", "is", -1), PairMove("world", "is", 1)), recentPairMoves(null, "word", "world", "is"))
        assertEquals(emptyList<PairMove>(), recentPairMoves("a", "Word", "word", "b"))
    }

    @Test
    fun aColumnOffersTheWordsOwnLanguageFirst() {
        val langs = mapOf("word" to "en", "world" to "en", "mondo" to "it", "parola" to "it")
        assertEquals(listOf("world"), sameLanguage(listOf("mondo", "world", "parola"), langs, "word", "it"))
        // A word the map does not name takes the active language.
        assertEquals(listOf("mondo", "parola"), sameLanguage(listOf("mondo", "world", "parola"), langs, "casa", "it"))
        // None share it: all of them, not an empty column.
        assertEquals(listOf("mondo"), sameLanguage(listOf("mondo"), langs, "word", "it"))
    }

    @Test
    fun aDropdownListsTheWordsOwnLanguageFirstAndKeepsTheRest() {
        val langs = mapOf("word" to "en", "world" to "en", "work" to "en", "mondo" to "it", "parola" to "it")
        assertEquals(
            listOf("world", "work", "mondo", "parola"),
            ownLanguageFirst(listOf("mondo", "world", "parola", "work"), langs, "word", "it"),
        )
        assertEquals(listOf("mondo"), ownLanguageFirst(listOf("mondo"), langs, "word", "it"))
    }

    @Test
    fun aSwapTakesTheOldPairsBackInTheOldWordsLanguage() {
        // All four moves were filed under the new word's language, so an Italian pair
        // taken back from the English store did nothing and the Italian one stayed.
        val moves = recentPairMoves("ciao", "word", "world", "peace")
        val filed = moves.map { it to pairMoveLanguage(it, oldLang = "it", newLang = "en") }
        assertEquals(listOf("it", "en", "it", "en"), filed.map { it.second })
        assertEquals(listOf(-1, 1, -1, 1), filed.map { it.first.delta })
    }

    @Test
    fun aDecrementReachesTheSpellingThatHoldsTheCount() {
        // Learned once as `perché`, once as `perche`: one folded key with two rows. Taking two
        // back takes the larger row first, then the other, and never a pair with another key.
        val rows = listOf(
            StoredPair("perché", "no", 1),
            StoredPair("perche", "no", 3),
            StoredPair("perche", "si", 5),
        )
        val key = com.kinetica.keyboard.engine.WordPredictor.pairKey("perché", "no")
        assertEquals(listOf(StoredPair("perche", "no", 3) to 2), pickPairRows(rows, key, 2))
        assertEquals(
            listOf(StoredPair("perche", "no", 3) to 3, StoredPair("perché", "no", 1) to 1),
            pickPairRows(rows, key, 9),
        )
        assertEquals(emptyList<Pair<StoredPair, Int>>(), pickPairRows(rows, com.kinetica.keyboard.engine.WordPredictor.pairKey("a", "b"), 1))
    }

    @Test
    fun aRecentWordIsAdjustedInTheLanguageItWasDecodedIn() {
        val r = RecentWords(4)
        r.onCommit("perché", listOf("perche"), mapOf("perché" to "it"), filed = null)
        r.onCommit("world", listOf("word"), mapOf("world" to "en", "word" to "en"), filed = null)
        assertEquals("it", r.languageOf("Perché"))
        assertEquals("en", r.languageOf("word"))
        assertEquals(null, r.languageOf("ciao"))
    }

    // A gate's slip: `jt` typed for `it` with English active, written as typed and learned in
    // Italian (Follow files by the bundled lists), then two more words. The decode named it en.
    private fun afterTheSlip(): RecentWords {
        val r = RecentWords(4)
        r.onCommit("jt", listOf("it", "th"), mapOf("jt" to "en", "it" to "en", "th" to "en"), filed = "it")
        r.onCommit("was", listOf("wad"), mapOf("was" to "en"), filed = "en")
        r.onCommit("fine", listOf("dine"), mapOf("fine" to "en"), filed = "en")
        return r
    }

    private fun RecentWords.entryAt(back: Int): RecentWords.Entry = entries().let { it[it.size - 1 - back] }

    @Test
    fun aSwapTakesTheWordBackWhereItWasFiledAtAnyDepth() {
        val r = afterTheSlip()
        // back 2: the decode's language, the active one, was where the old code took it back from.
        assertEquals("it", swapTakeBackLanguage(r.entryAt(2), default = "en"))
        assertEquals("en", swapTakeBackLanguage(r.entryAt(1), default = "it"))
        assertEquals("en", swapTakeBackLanguage(r.entryAt(0), default = "it"))
        // back 0 the same: the newest commit's entry names its filing too.
        val newest = RecentWords(2).apply { onCommit("jt", listOf("it"), mapOf("jt" to "en"), filed = "it") }
        assertEquals("it", swapTakeBackLanguage(newest.entryAt(0), default = "en"))
    }

    @Test
    fun aSecondSwapOfTheSameColumnTakesBackWhereTheFirstFiled() {
        val r = afterTheSlip()
        r.onReplaced(2, "it", filed = "en")
        assertEquals("it", r.entryAt(2).word)
        assertEquals("en", swapTakeBackLanguage(r.entryAt(2), default = "it"))
        // And back again: the swap filed `jt` where the column's language says.
        r.onReplaced(2, "jt", filed = "it")
        assertEquals("it", swapTakeBackLanguage(r.entryAt(2), default = "en"))
    }

    @Test
    fun aWordNothingLearnedFallsBackToTheDecodesLanguage() {
        // A no-learning field files nothing; the old reading stands.
        val r = RecentWords(2).apply { onCommit("perché", listOf("perche"), mapOf("perché" to "it"), filed = null) }
        assertEquals("it", swapTakeBackLanguage(r.entryAt(0), default = "en"))
        val bare = RecentWords(2).apply { onCommit("ciao", emptyList(), emptyMap(), filed = null) }
        assertEquals("en", swapTakeBackLanguage(bare.entryAt(0), default = "en"))
    }

    @Test
    fun theSwapAndTheCommitCarryTheFiling() {
        val bar = ImeSources.declaring("    fun onRecentPicked(back: Int, word: String) {").text
        val pick = bar.substringAfter("fun onRecentPicked(").substringBefore("\n    fun ")
        assertTrue("the swap never reads the entry's filing", pick.contains("val oldLang = swapTakeBackLanguage(entry,"))
        assertTrue("the unlearn is not filed", pick.contains("unlearnWord(entry.word, filed = oldLang)"))
        assertTrue("the entry loses the swap's filing", pick.contains("recentWords.onReplaced(back, replacement, lang)"))
        assertTrue("the pairs are not taken back there", pick.contains("pairMoveLanguage(m, oldLang, lang)"))
        // The filing is decided before the entry is replaced, or it reads the new word.
        assertTrue(pick.indexOf("val oldLang =") < pick.indexOf("recentWords.onReplaced("))
        val commit = ImeSources.declaring("recentWords.onCommit(").text
        val call = commit.substringAfter("recentWords.onCommit(").substringBefore("\n            )")
        assertTrue("a commit's entry is not filed", call.trimEnd().endsWith("lesson?.lang,"))
        val strip = commit.substringAfter("fun onCorrectionPicked(").substringBefore("\n    fun ")
        assertTrue(strip.contains("recentWords.onReplaced(0, replacement, replacementLang)"))
    }

    @Test
    fun aDemotedMergedWordReloadsTheTrie() {
        // Without a reload its merged trie frequency keeps the old count, so a slide down
        // barely moves it.
        assertTrue(userDictDemoted(300, 150))
        assertFalse(userDictDemoted(300, 300))
        assertFalse("never merged, nothing stale", userDictDemoted(1, 0))
    }
}
