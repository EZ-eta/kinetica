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


package com.kinetica.keyboard.settings

import com.kinetica.keyboard.engine.DictionaryLoader.ListHit
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.settings.WordSheetState.Input
import com.kinetica.keyboard.settings.WordSheetState.Offer
import com.kinetica.keyboard.settings.WordSheetState.Where
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The word sheet's state for one word in one language, and what it offers. */
class WordSheetStateTest {

    private val settled = KineticaConstants.LEARNED_CAPITAL_MIN_VOTES

    private fun state(
        typed: String,
        list: ListHit? = null,
        tail: ListHit? = null,
        count: Int? = null,
        capital: String? = null,
        votes: Int = 0,
        blocked: Boolean = false,
        imported: Boolean = false,
    ) = WordSheetState.of(Input(typed, list, tail, imported, count, capital, votes, blocked))!!

    @Test
    fun anUnlearnedListWordShowsItsRowAndOffersAddAndBlock() {
        val s = state("casa", list = ListHit(212, listOf("casa"), 30_000))
        assertEquals(Where.LIST, s.where)
        assertEquals(212, s.rank)
        assertNull(s.count)
        assertNull(s.rowState)
        assertEquals(setOf(Offer.ADD, Offer.CAPITAL, Offer.BLOCK), s.offers)
        assertEquals("Casa", s.capitalTarget)
    }

    @Test
    fun theReweightedWithASettledCapitalOffersLowercaseAndForget() {
        val bar = KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES
        val s = state("the", list = ListHit(1, listOf("the", "The"), 500_000), count = 1200, capital = "The", votes = bar)
        assertEquals(PersonalWordRows.RowState.SUGGESTED, s.rowState)
        assertTrue(s.capitalSettled)
        assertEquals(setOf(Offer.ADD, Offer.LOWERCASE, Offer.FORGET, Offer.BLOCK), s.offers)
        // The capital already leading is not offered again.
        assertFalse(Offer.CAPITAL in state("The", list = ListHit(1, listOf("the"), 9), count = 3, capital = "The", votes = bar).offers)
    }

    @Test
    fun aListWordCapitalShortOfItsBarIsNotSettled() {
        // `the` is a list word: two votes put `The` second, so the sheet offers to set it by hand.
        val s = state("The", list = ListHit(1, listOf("the"), 9), count = 3, capital = "The", votes = settled)
        assertFalse(s.capitalSettled)
        assertTrue(Offer.CAPITAL in s.offers)
        // A new word's capital leads at two.
        assertTrue(state("pippo", count = 3, capital = "Pippo", votes = settled).capitalSettled)
    }

    @Test
    fun aLowercaseSetByHandIsNoCapital() {
        val s = state("will", list = ListHit(60, listOf("will"), 9), count = 3, capital = "will", votes = KineticaConstants.CASE_VOTES_LOCKED)
        assertNull(s.capital)
        assertFalse(Offer.LOWERCASE in s.offers)
    }

    @Test
    fun aWordOpenedFromItsRowHasACaseButtonEitherWay() {
        // Opened lowercase from Learned words: no capital typed, the capital still offered (the
        // vc161 gate), the stored one first.
        val done = state("done", list = ListHit(300, listOf("done"), 9), count = 4, capital = "Done", votes = settled)
        assertEquals("done", done.written)
        assertEquals("Done", done.capitalTarget)
        assertTrue(Offer.CAPITAL in done.offers)
        assertFalse(Offer.LOWERCASE in done.offers)
        // A locked lowercase offers its capital back and says the case was set by hand.
        val will = state("will", list = ListHit(60, listOf("will"), 9), count = 3, capital = "will", votes = KineticaConstants.CASE_VOTES_LOCKED)
        assertTrue(will.caseLocked)
        assertEquals("Will", will.capitalTarget)
        // A word the list holds only capitalized is written so: lowercase offered, with no row too.
        val paris = state("paris", list = ListHit(900, listOf("Paris"), 9))
        assertEquals("Paris", paris.written)
        assertTrue(Offer.LOWERCASE in paris.offers)
        assertFalse(Offer.CAPITAL in paris.offers)
        assertFalse(Offer.LOWERCASE in state("paris", list = ListHit(900, listOf("Paris"), 9), blocked = true).offers)
    }

    @Test
    fun aNewWordBelowTheFloorIsInNoList() {
        val s = state("quinndi", count = 1)
        assertEquals(Where.NONE, s.where)
        assertEquals(0, s.rank)
        assertEquals(PersonalWordRows.RowState.BELOW_FLOOR, s.rowState)
        assertTrue(Offer.FORGET in s.offers)
    }

    @Test
    fun aBlockedWordOffersUnblockAndNothingThatWouldBeDropped() {
        val s = state("kyra", list = ListHit(27_341, listOf("kyra"), 12), blocked = true)
        assertEquals(setOf(Offer.UNBLOCK), s.offers)
    }

    @Test
    fun aTailWordShowsItsTailRowAndAnImportItsOwnList() {
        val t = state("steuerreform", tail = ListHit(812, listOf("Steuerreform"), 3))
        assertEquals(Where.TAIL, t.where)
        assertEquals(812, t.rank)
        assertEquals(listOf("Steuerreform"), t.spellings)
        assertFalse(t.imported)
        assertTrue(state("casa", list = ListHit(5, listOf("casa"), 9), imported = true).imported)
        // The list answers first: the load reads a tail word only where the list lacks it.
        val both = state("casa", list = ListHit(5, listOf("casa"), 9), tail = ListHit(40, listOf("Casa"), 1))
        assertEquals(Where.LIST, both.where)
        assertEquals(5, both.rank)
    }

    @Test
    fun aTypedCapitalIsOfferedAndKeepsTheCount() {
        val s = state("GitHub", count = 7)
        assertEquals("github", s.word)
        assertEquals("GitHub", s.typedCapital)
        assertTrue(Offer.CAPITAL in s.offers)
        assertEquals(7, WordSheetState.capitalCount(7))
        assertEquals(LearnedWordAdd.DEFAULT_COUNT, WordSheetState.capitalCount(null))
        assertEquals(LearnedWordAdd.DEFAULT_COUNT, WordSheetState.capitalCount(1))
    }

    @Test
    fun aNonWordIsShownButOffersNoWrite() {
        val s = state("a1b2")
        assertFalse(s.learnable)
        assertEquals(setOf(Offer.BLOCK), s.offers)
        assertNull(WordSheetState.of(Input("  ", null, null, false, null, null, 0, false)))
    }
}
