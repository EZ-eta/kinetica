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

import com.kinetica.keyboard.engine.DictionaryLoader.CapitalTier
import com.kinetica.keyboard.engine.DictionaryLoader.LearnedCase
import com.kinetica.keyboard.engine.KineticaConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a commit says about a word's capital (#28): only a choice against what the keyboard
 * proposed, mid-sentence, and never a capital the dictionary holds as written.
 */
class LearnedCapitalsTest {

    private val mid = "I met "

    private fun vote(
        committed: String,
        proposal: String?,
        held: Boolean = false,
        before: CharSequence? = mid,
        learned: String? = null,
        lang: String = "en",
    ) = caseVote(committed, proposal, held, before, learned, lang)

    @Test
    fun aCapitalWrittenOverALowercaseProposalVotesForIt() {
        assertEquals(CaseVote(1, "Dennis"), vote("Dennis", "dennis"))
        assertEquals(CaseVote(1, "GitHub"), vote("GitHub", "github", before = "on "))
        // Nothing proposed (a pick from an offer): still the user's capital.
        assertEquals(CaseVote(1, "Dennis"), vote("Dennis", null))
    }

    @Test
    fun committingWhatTheKeyboardProposedSaysNothing() {
        // The ratchet: a learned capital, written because it leads, must not vote for itself.
        assertEquals(CaseVote.NONE, vote("Dennis", "Dennis", held = true, learned = "Dennis"))
        assertEquals(CaseVote.NONE, vote("dennis", "dennis"))
    }

    @Test
    fun aLowercaseWordWrittenOverALearnedCapitalVotesAgainstIt() {
        assertEquals(CaseVote(-1, null), vote("dennis", "Dennis", learned = "Dennis"))
        assertEquals(CaseVote.NONE, vote("mark", "mark"))
    }

    @Test
    fun aSentenceStartSaysNothing() {
        assertEquals(CaseVote.NONE, vote("Dennis", "dennis", before = ""))
        assertEquals(CaseVote.NONE, vote("Dennis", "dennis", before = "Hi. "))
        assertEquals(CaseVote.NONE, vote("dennis", "Dennis", before = "Hi. ", learned = "Dennis"))
        assertEquals(CaseVote.NONE, vote("Dennis", "dennis", before = null))
    }

    @Test
    fun aCamelCaseWordVotesAtASentenceStart() {
        // The first capital is the shift's, the inner ones are not: a company name written first
        // in a message, or in an empty field, is the user's spelling.
        assertEquals(CaseVote(1, "FakeCompanyName"), vote("FakeCompanyName", "fakecompanyname", before = ""))
        assertEquals(CaseVote(1, "GitHub"), vote("GitHub", "github", before = "Done. "))
        assertEquals(CaseVote(1, "iPhone"), vote("iPhone", "iphone", before = "\n"))
        // Still only against the keyboard: the settled capital proposed and written votes nothing.
        assertEquals(CaseVote.NONE, vote("FakeCompanyName", "FakeCompanyName", before = ""))
    }

    @Test
    fun aTitleCaseWordAtASentenceStartDoesNot() {
        assertEquals(CaseVote.NONE, vote("Fakecompanyname", "fakecompanyname", before = ""))
        assertEquals(CaseVote.NONE, vote("NASA", "nasa", before = ""))
        assertEquals(CaseVote.NONE, vote("I'm", "i'm", before = ""))
        assertFalse(hasInnerCapital("Hello"))
        assertFalse(hasInnerCapital("NASA"))
        assertTrue(hasInnerCapital("FakeCompanyName"))
        assertTrue(hasInnerCapital("iPhone"))
    }

    // The shift's capital after `Done. (` is the sentence's, not a learned `He`.
    @Test
    fun aCapitalAfterAnOpenerAtASentenceStartVotesNothing() {
        assertEquals("sentence", vote("He", "he", before = "Done. (").why)
        assertEquals(CaseVote(1, "He"), vote("He", "he", before = "see ("))
    }

    @Test
    fun aVoteOfNothingNamesItsRule() {
        assertEquals("sentence", vote("Dennis", "dennis", before = "").why)
        assertEquals("unread", vote("Dennis", "dennis", before = null).why)
        assertEquals("short", vote("A", "a").why)
        assertEquals("caps", vote("NASA", "nasa").why)
        assertEquals("auto", vote("I'm", "i'm", before = "so ").why)
        assertEquals("held", vote("Haus", null, held = true, before = "das ", lang = "de").why)
        assertEquals("proposed", vote("Dennis", "Dennis", learned = "Dennis").why)
        assertEquals("lower", vote("mark", "mark").why)
        // A vote carries no reason.
        assertEquals("", vote("Dennis", "dennis").why)
    }

    @Test
    fun capitalsThatAreNotTheUsersChoiceSayNothing() {
        // The dictionary's own spellings: a German noun, and `Sie` beside `sie`.
        assertEquals(CaseVote.NONE, vote("Haus", null, held = true, before = "das ", lang = "de"))
        assertEquals(CaseVote.NONE, vote("Sie", "sie", held = true, before = "dass ", lang = "de"))
        // Shouting, and English I.
        assertEquals(CaseVote.NONE, vote("NASA", "nasa"))
        assertEquals(CaseVote.NONE, vote("I'm", "i'm", before = "so "))
    }

    @Test
    fun aNewSpellingContestsASettledCapitalInsteadOfTakingItsPlace() {
        val mark = LearnedCase("Mark", 3)
        assertEquals(LearnedCase("Mark", 2), nextCase(mark, CaseVote(1, "MArk")))
        // An unsettled one is replaced.
        assertEquals(LearnedCase("GitHub", 1), nextCase(LearnedCase("Github", 1), CaseVote(1, "GitHub")))
        assertEquals(LearnedCase("Dennis", 1), nextCase(null, CaseVote(1, "Dennis")))
        assertEquals(LearnedCase("Dennis", 2), nextCase(LearnedCase("Dennis", 1), CaseVote(1, "Dennis")))
        // A vote against a word with no capital changes nothing.
        assertNull(nextCase(null, CaseVote(-1, null)))
    }

    @Test
    fun theLeadChangesOnlyWhenABarIsCrossedOrTheSpellingMoves() {
        assertTrue(leadChanged(LearnedCase("Dennis", 1), LearnedCase("Dennis", 2)))
        assertTrue(leadChanged(LearnedCase("Dennis", 2), LearnedCase("Dennis", 1)))
        // Past every bar: nothing the load reads has moved.
        assertFalse(leadChanged(LearnedCase("Dennis", 3), LearnedCase("Dennis", 4)))
        assertFalse(leadChanged(null, LearnedCase("Dennis", 1)))
        // A lock on a capital still second moves it to the lead; on one leading, nothing moves.
        assertTrue(leadChanged(LearnedCase("Dennis", 2), LearnedCase("Dennis", KineticaConstants.CASE_VOTES_LOCKED)))
        assertFalse(leadChanged(LearnedCase("Dennis", 4), LearnedCase("Dennis", KineticaConstants.CASE_VOTES_LOCKED)))
    }

    @Test
    fun aTierChangeReloads() {
        // A list word's capital moves from second to the lead at its own bar, so the vote reloads.
        val bar = KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES
        assertTrue(leadChanged(LearnedCase("Will", bar - 1), LearnedCase("Will", bar)))
        assertTrue(leadChanged(LearnedCase("Will", bar), LearnedCase("Will", bar - 1)))
    }

    @Test
    fun aListWordCapitalNeedsTheListBarToLead() {
        val bar = KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES
        assertNull(learnedCapital("done", LearnedCase("Done", bar - 1), listWord = true))
        assertEquals(CapitalTier.SECOND, LearnedCase("Done", bar - 1).tier(listWord = true))
        assertEquals("Done", learnedCapital("done", LearnedCase("Done", bar), listWord = true))
        assertEquals(CapitalTier.NONE, LearnedCase("Done", KineticaConstants.LEARNED_CAPITAL_MIN_VOTES - 1).tier(true))
    }

    @Test
    fun aNewWordCapitalLeadsAtTwo() {
        val two = KineticaConstants.LEARNED_CAPITAL_MIN_VOTES
        assertEquals("Zorbetta", learnedCapital("zorbetta", LearnedCase("Zorbetta", two), listWord = false))
        assertEquals(CapitalTier.LEADS, LearnedCase("Zorbetta", two).tier(listWord = false))
    }

    @Test
    fun aSecondCapitalPickedVotesUp() {
        // `Will` is a form of `will` in the trie once it is offered second: still the user's pick.
        val held = heldAsWritten("Will", holdsExactly = true, learned = "Will")
        assertFalse(held)
        assertEquals(CaseVote(1, "Will"), vote("Will", "will", held = held, learned = "Will"))
        // A spelling the list holds as written still says nothing: German `Haus`.
        assertTrue(heldAsWritten("Haus", holdsExactly = true, learned = null))
    }

    @Test
    fun aLowercaseCommitCountsAgainstAnUnsettledCapital() {
        // Not proposed, since it has not settled: the lowercase is still a use of the word.
        assertEquals(CaseVote(-1, null), vote("ma", "ma", before = "nulla, ", learned = "Ma", lang = "it"))
        assertEquals(LearnedCase("Ma", 0), nextCase(LearnedCase("Ma", 1), CaseVote(-1, null)))
        // A sentence start still says nothing either way.
        assertEquals(CaseVote.NONE, vote("ma", "ma", before = "Ok. ", learned = "Ma", lang = "it"))
    }

    @Test
    fun strayCapitalsAmongLowercaseUseNeverSettle() {
        // A common word: a stray capital now and then (a shift kept by a fragment), `ma` in between.
        var case: LearnedCase? = null
        fun commit(word: String) {
            val v = vote(word, "ma", before = "quel ", learned = case?.display, lang = "it")
            case = nextCase(case, v) ?: case
        }
        commit("Ma")
        commit("ma")
        commit("ma")
        commit("Ma")
        assertFalse(settled(case))
        assertNull(learnedCapital("ma", case))
        // A name written with its capital twice, nothing lowercase between, still settles.
        case = null
        commit("Ma")
        commit("Ma")
        assertTrue(settled(case))
    }

    @Test
    fun forgetDropsALearnedCapitalToTheFloor() {
        val floor = LearnedCase("Ma", KineticaConstants.CASE_VOTES_LOW)
        assertEquals(floor, nextCase(LearnedCase("Ma", KineticaConstants.CASE_VOTES_HIGH), CaseVote.FORGET))
        assertEquals(floor, nextCase(LearnedCase("Ma", 2), CaseVote.FORGET))
        // Already there, or nothing learned: nothing to write.
        assertNull(nextCase(floor, CaseVote.FORGET))
        assertNull(nextCase(null, CaseVote.FORGET))
    }

    @Test
    fun aVoteThatChangesNothingIsNoChange() {
        val top = LearnedCase("Dennis", KineticaConstants.CASE_VOTES_HIGH)
        assertNull(nextCase(top, CaseVote(1, "Dennis")))
        assertNull(nextCase(LearnedCase("Ma", KineticaConstants.CASE_VOTES_LOW), CaseVote(-1, null)))
    }

    @Test
    fun aRecasedWordKeepsItsCase() {
        assertNull(learnedCapital("ma", LearnedCase("Ma", 3), chosen = true))
        assertEquals("Ma", learnedCapital("ma", LearnedCase("Ma", 3), chosen = false))
    }

    @Test
    fun maStaysLowercaseAfterShiftDown() {
        // Italian `ma` with a settled `Ma`: shift-down on it, then `ma` tapped again.
        val forgotten = nextCase(LearnedCase("Ma", 2), CaseVote.FORGET)
        assertFalse(settled(forgotten))
        assertNull(learnedCapital("ma", forgotten))
        // Coming back takes more capital commits than lowercase ones, from the floor.
        var case = forgotten
        repeat(KineticaConstants.LEARNED_CAPITAL_MIN_VOTES - KineticaConstants.CASE_VOTES_LOW - 1) {
            case = nextCase(case, CaseVote(1, "Ma"))
        }
        assertFalse(settled(case))
    }

    @Test
    fun aLockedCapitalIgnoresVotes() {
        val locked = LearnedCase("Will", KineticaConstants.CASE_VOTES_LOCKED)
        assertTrue(locked.locked)
        assertNull(nextCase(locked, CaseVote(-1, null)))
        assertNull(nextCase(locked, CaseVote(1, "Will")))
        assertNull(nextCase(locked, CaseVote(1, "WIll")))
        assertEquals("Will", learnedCapital("will", locked))
    }

    @Test
    fun aLockedLowercaseIgnoresVotes() {
        // Set lowercase by hand: two capitals mid-sentence do not bring the capital back.
        var case: LearnedCase? = LearnedCase("done", KineticaConstants.CASE_VOTES_LOCKED)
        repeat(3) {
            val v = vote("Done", "done", learned = case?.display)
            case = nextCase(case, v) ?: case
        }
        assertEquals(LearnedCase("done", KineticaConstants.CASE_VOTES_LOCKED), case)
        assertNull(learnedCapital("done", case))
        assertNull(nextCase(case, CaseVote.FORGET))
    }

    @Test
    fun shiftDownDropsALockedCapital() {
        val locked = LearnedCase("Will", KineticaConstants.CASE_VOTES_LOCKED)
        assertEquals(LearnedCase("Will", KineticaConstants.CASE_VOTES_LOW), nextCase(locked, CaseVote.FORGET))
    }

    @Test
    fun aTappedWordTakesItsSettledCapital() {
        assertEquals("Dennis", learnedCapital("dennis", LearnedCase("Dennis", 2)))
        assertNull(learnedCapital("dennis", LearnedCase("Dennis", 1)))
        assertNull(learnedCapital("Dennis", LearnedCase("Dennis", 3)))
        assertNull(learnedCapital("dennis", null))
    }
}
