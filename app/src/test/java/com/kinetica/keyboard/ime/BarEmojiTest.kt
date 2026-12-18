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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the bar offers emoji for a word, and how a pick writes it: the rules, and the wiring read from source. */
class BarEmojiTest {

    private fun body(text: String, head: String): String {
        val from = text.indexOf(head)
        assertTrue("$head not found", from >= 0)
        val next = Regex("""\n    (private |internal |override )*(fun |val |var )""").find(text, from + head.length)
        return text.substring(from, next?.range?.first ?: text.length)
    }

    private val bar by lazy { ImeSources.declaring("internal class BarContents").text }
    private val commit by lazy { ImeSources.declaring("class CommitPath").text }

    @Test
    fun onlyTheSwitchOpensIt() {
        assertTrue(emojiOffered(on = true, privateMode = false, raw = false, searching = false))
        assertFalse(emojiOffered(on = false, privateMode = false, raw = false, searching = false))
    }

    @Test
    fun aPrivateFieldGetsNone() {
        // The emoji would show on screen what the password is.
        assertFalse(emojiOffered(on = true, privateMode = true, raw = false, searching = false))
    }

    @Test
    fun aRawFieldOrTheSearchGetsNone() {
        assertFalse(emojiOffered(on = true, privateMode = false, raw = true, searching = false))
        assertFalse(emojiOffered(on = true, privateMode = false, raw = false, searching = true))
    }

    @Test
    fun anotherOfferHoldsTheBarWithNoEmoji() {
        assertEquals("pizza", emojiWordInHand("pizza", otherOffer = false))
        assertNull(emojiWordInHand("pizza", otherOffer = true))
        assertNull(emojiWordInHand(null, otherOffer = false))
    }

    @Test
    fun theWordsGoUpBeforeTheEmojiAreLookedUp() {
        // The latency line marks the bar when the words are set: the lookup comes after.
        val push = body(bar, "fun pushSuggestions(")
        val words = push.indexOf("updateBarWordPending()")
        val emoji = push.indexOf("offerEmoji(")
        assertTrue(words in 0 until emoji)
    }

    @Test
    fun everyStripTheBarShowsGetsItsEmoji() {
        val beside = body(bar, "private fun showBeside(")
        assertTrue(beside.contains("bar.showCorrectionBeside(") && beside.contains("offerStripEmoji()"))
        val committed = commit.substring(commit.indexOf("ime.suggestionBar?.showCorrection("))
        assertTrue(committed.substringBefore('\n', "").isNotEmpty())
        assertTrue(committed.lineSequence().drop(1).first().contains("offerStripEmoji()"))
    }

    @Test
    fun anEmojiOverACommitReprovesTheSpanAndGivesTheWordBack() {
        val pick = body(commit, "fun onEmojiForWord(")
        assertTrue(pick.contains("commitSpan("))
        assertTrue(pick.contains("if (span < 0 ||"))
        assertTrue(pick.contains("unlearnWord(current)"))
        assertTrue(pick.contains("unlearnLastPair()"))
        assertTrue("an emoji is no word to learn", !pick.contains("learnWord(emoji") && !pick.contains(".learnWord("))
        assertTrue(pick.contains("recordEmojiUse(emoji)"))
    }

    @Test
    fun keptCellsNameTheLastCommitWhileItIsLastBeforeTheCursor() {
        // Autospace committed `pizza` and wrote its space: the cells stay for it.
        assertEquals("pizza", keptEmojiWord(true, "pizza", false, "I want pizza "))
        assertEquals("pizza", keptEmojiWord(true, "pizza", false, "I want pizza! "))
        assertEquals("Pizza", keptEmojiWord(true, "Pizza", false, "pizza\n"))
        // Off, a word in hand, or nothing remembered: none.
        assertNull(keptEmojiWord(false, "pizza", false, "pizza "))
        assertNull(keptEmojiWord(true, "pizza", true, "pizza "))
        assertNull(keptEmojiWord(true, null, false, "pizza "))
        // An emoji or a word written after it, or the word gone: none.
        assertNull(keptEmojiWord(true, "pizza", false, "pizza \uD83D\uDE02"))
        assertNull(keptEmojiWord(true, "pizza", false, "pizza and "))
        assertNull(keptEmojiWord(true, "pizza", false, "pasta "))
        assertNull(keptEmojiWord(true, "pizza", false, null))
    }

    @Test
    fun aCellWithNoWordInHandReplacesTheStripOrTheKeptWord() {
        assertEquals("strip", emojiCommitTarget("strip", "last", keep = false))
        assertEquals("strip", emojiCommitTarget("strip", "last", keep = true))
        assertEquals("last", emojiCommitTarget(null, "last", keep = true))
        assertNull(emojiCommitTarget(null, "last", keep = false))
        val pick = body(commit, "fun onEmojiForWord(")
        assertTrue(pick.contains("emojiCommitTarget(ime.lastCommit.stripWord, ime.lastCommit.retypeWord, ime.config.barEmojiKeep)"))
    }

    @Test
    fun aKeptCellIsRefusedOnceTextFollowsTheWord() {
        // `notes`, then an edge-swiped `8` with no bar refresh: the cells were still up.
        assertNull(keptEmojiWord(true, "notes", false, "notes8"))
        // commitSpan skips the digit, so the span alone would take `notes8`.
        assertTrue(commitSpan("notes8", "notes", KineticaIME.COMMIT_TAIL_CHARS) >= 0)
        val pick = body(commit, "fun onEmojiForWord(")
        assertTrue(pick.contains("kept && keptEmojiWord(true, current, false, before) == null"))
        assertTrue(pick.contains("if (kept) ime.barContents.refreshPredictions()"))
    }

    @Test
    fun everyIdleBarOffersTheKeptCellsAfterItsWords() {
        val refresh = body(bar, "fun refreshPredictions(")
        // Next words newly up, still up, none, and the quiet bar with next words off.
        assertEquals(4, Regex("""offerKeptEmoji\(\)""").findAll(refresh).count())
        val set = refresh.indexOf("bar.setSuggestions(shown.map")
        assertTrue("the words go up first", set >= 0 && refresh.indexOf("offerKeptEmoji()", set) > set)
        val kept = body(bar, "private fun offerKeptEmoji(")
        assertTrue(kept.contains("if (!ime.config.barEmojiKeep) return"))
        assertTrue(kept.contains("if (inHand) return"))
    }
}
