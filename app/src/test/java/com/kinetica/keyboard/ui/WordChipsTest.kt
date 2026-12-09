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

package com.kinetica.keyboard.ui

import com.kinetica.keyboard.keys.WordCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The word-dropdown chips: which show, what each list offers, and where a touch lands. */
class WordChipsTest {

    @Test
    fun aCommittedChipListsItsWordFirstThenEachAlternativeOnce() {
        val chip = WordChips.committed("Their", listOf("there", "They're", "THERE", "", "their"), back = 1)
        assertEquals(listOf("Their", "there", "They're"), chip.options)
        assertEquals(0, chip.selected)
        assertEquals(1, chip.back)
        assertEquals(WordChips.Kind.COMMITTED, chip.kind)
    }

    @Test
    fun theTypingChipShowsTheBoldWordAndListsEveryCandidate() {
        val chip = WordChips.current(listOf("hello", "help", "helo"), bold = 1, pending = true)!!
        assertEquals("help", chip.label)
        assertEquals(1, chip.selected)
        assertEquals(listOf("hello", "help", "helo"), chip.options)
        assertEquals(WordChips.CURRENT, chip.back)
        assertEquals(WordChips.Kind.TYPING, chip.kind)
    }

    @Test
    fun aTypingChipWithNoBoldFallsBackToTheFirstWord() {
        assertEquals("hello", WordChips.current(listOf("hello", "help"), bold = -1, pending = true)!!.label)
    }

    @Test
    fun aTypingChipHoldsItsPlaceWhileTheDecodeIsOut() {
        val chip = WordChips.current(emptyList(), bold = 0, pending = true)!!
        assertEquals(WordChips.PENDING_LABEL, chip.label)
        assertEquals(-1, chip.selected)
    }

    @Test
    fun withNoWordInProgressTheLiveChipOffersTheNextWords() {
        val chip = WordChips.current(listOf("you", "the"), bold = 0, pending = false)!!
        assertEquals(WordChips.Kind.NEXT, chip.kind)
        assertEquals("you", chip.label)
        assertEquals(-1, chip.selected)
        assertNull(WordChips.current(emptyList(), bold = 0, pending = false))
    }

    @Test
    fun theBarShowsTheTwoNewestCommittedWordsBeforeTheLiveOne() {
        val committed = listOf("a", "b", "c").mapIndexed { i, w -> WordChips.committed(w, emptyList(), 2 - i) }
        val live = WordChips.current(listOf("d"), 0, pending = true)
        assertEquals(listOf("b", "c", "d"), WordChips.shown(committed, live).map { it.label })
        assertEquals(listOf("a", "b", "c"), WordChips.shown(committed, null).map { it.label })
        assertEquals(listOf("d"), WordChips.shown(emptyList(), live).map { it.label })
    }

    @Test
    fun chipsAreFixedThirdsSoTheyDoNotMoveAsWordsArrive() {
        // Two chips on a 300 px run from x = 20: each a third, the last third empty.
        assertEquals(0, WordChips.chipAt(25f, 20f, 300f, 2))
        assertEquals(1, WordChips.chipAt(125f, 20f, 300f, 2))
        assertEquals(-1, WordChips.chipAt(225f, 20f, 300f, 2))
        assertEquals(-1, WordChips.chipAt(10f, 20f, 300f, 2))
        assertEquals(-1, WordChips.chipAt(320f, 20f, 300f, 3))
    }

    @Test
    fun aShortListWithNoButtonShowsWholeWithNoFooter() {
        assertEquals(WordChips.Shape(4, footer = false, maxScroll = 0f), WordChips.shape(4, room = 600f, rowHeight = 100f, button = false))
    }

    @Test
    fun theRetypeButtonTakesARowBelowTheWords() {
        assertEquals(WordChips.Shape(4, footer = true, maxScroll = 0f), WordChips.shape(4, room = 600f, rowHeight = 100f, button = true))
    }

    @Test
    fun aLongListScrollsAndGetsAFooterForItsArrows() {
        // Ten words, room for four rows: three words and the footer, seven rows to scroll.
        assertEquals(WordChips.Shape(3, footer = true, maxScroll = 700f), WordChips.shape(10, room = 450f, rowHeight = 100f, button = false))
        assertEquals(WordChips.Shape(3, footer = true, maxScroll = 700f), WordChips.shape(10, room = 450f, rowHeight = 100f, button = true))
    }

    @Test
    fun anArrowMovesAPageAndStopsAtEitherEnd() {
        val shape = WordChips.Shape(3, footer = true, maxScroll = 700f)
        assertEquals(200f, WordChips.pageScroll(0f, shape, 100f, down = true))
        assertEquals(700f, WordChips.pageScroll(600f, shape, 100f, down = true))
        assertEquals(0f, WordChips.pageScroll(100f, shape, 100f, down = false))
    }

    @Test
    fun theFooterIsAllButtonUnlessTheListScrolls() {
        assertEquals(WordChips.FooterPart.BUTTON, WordChips.footerPartAt(5f, 0f, 300f, 60f, scrolls = false))
        assertEquals(WordChips.FooterPart.UP, WordChips.footerPartAt(5f, 0f, 300f, 60f, scrolls = true))
        assertEquals(WordChips.FooterPart.BUTTON, WordChips.footerPartAt(150f, 0f, 300f, 60f, scrolls = true))
        assertEquals(WordChips.FooterPart.DOWN, WordChips.footerPartAt(290f, 0f, 300f, 60f, scrolls = true))
    }

    @Test
    fun aRightwardDragOpensTheMenuButAScrollDoesNot() {
        assertEquals(true, WordChips.isMenuSwipe(dx = 80f, dy = 10f, threshold = 60f))
        assertEquals(false, WordChips.isMenuSwipe(dx = 40f, dy = 0f, threshold = 60f))
        assertEquals(false, WordChips.isMenuSwipe(dx = 80f, dy = 70f, threshold = 60f))
        assertEquals(false, WordChips.isMenuSwipe(dx = -80f, dy = 0f, threshold = 60f))
    }

    @Test
    fun onlyTheWordWrittenNowCanLeaveTheTextWhenBlocked() {
        val newest = WordChips.committed("teh", listOf("the"), back = 0)
        assertEquals(BarAdjust.BlockSource.NEWEST_RECENT, WordChips.blockSource(newest, 0))
        assertEquals(BarAdjust.BlockSource.OTHER, WordChips.blockSource(newest, 1))
        assertEquals(BarAdjust.BlockSource.OTHER, WordChips.blockSource(WordChips.committed("teh", emptyList(), back = 1), 0))
        val typing = WordChips.current(listOf("hello", "help"), bold = 0, pending = true)!!
        assertEquals(BarAdjust.BlockSource.LIVE, WordChips.blockSource(typing, 0))
        val next = WordChips.current(listOf("the", "a"), bold = 0, pending = false)!!
        assertEquals(BarAdjust.BlockSource.OTHER, WordChips.blockSource(next, 0))
    }

    @Test
    fun theMenuOffersBlockUnlearnAndTheThreeCases() {
        assertEquals(
            listOf(null, null, WordCase.TITLE, WordCase.LOWER, WordCase.UPPER),
            WordChips.Action.entries.map { it.case },
        )
        assertEquals(false, WordChips.hasRetype(WordChips.Kind.NEXT))
        assertEquals(true, WordChips.hasRetype(WordChips.Kind.COMMITTED))
        assertEquals(true, WordChips.hasRetype(WordChips.Kind.TYPING))
    }

    @Test
    fun retypeTakesTheChosenWordNotTheWordInProgress() {
        // The word in progress, and the newest commit with nothing in progress, are the action's.
        assertEquals(true, WordChips.retypesAsAction(WordChips.CURRENT, wordInProgress = true))
        assertEquals(true, WordChips.retypesAsAction(0, wordInProgress = false))
        // The action would take the word in progress, so the newest commit is taken where it
        // stands while one is: the bug where Retype on it retyped the word in progress.
        assertEquals(false, WordChips.retypesAsAction(0, wordInProgress = true))
        assertEquals(false, WordChips.retypesAsAction(1, wordInProgress = false))
        assertEquals(false, WordChips.retypesAsAction(1, wordInProgress = true))
    }

    @Test
    fun theListStaysOnTheBar() {
        assertEquals(100f, WordChips.listLeft(100f, 200f, 1000f))
        assertEquals(800f, WordChips.listLeft(900f, 200f, 1000f))
        assertEquals(0f, WordChips.listLeft(100f, 1200f, 1000f))
    }

    @Test
    fun aTouchPicksTheWordUnderItWhereverTheListIsScrolled() {
        val shape = WordChips.Shape(3, footer = true, maxScroll = 700f)
        assertEquals(0, WordChips.itemAt(10f, 0f, 100f, shape, scroll = 0f, items = 10))
        assertEquals(2, WordChips.itemAt(299f, 0f, 100f, shape, scroll = 0f, items = 10))
        assertEquals(5, WordChips.itemAt(10f, 0f, 100f, shape, scroll = 500f, items = 10))
        // The footer's row and above the list are no word.
        assertEquals(-1, WordChips.itemAt(300f, 0f, 100f, shape, scroll = 0f, items = 10))
        assertEquals(-1, WordChips.itemAt(-1f, 0f, 100f, shape, scroll = 0f, items = 10))
    }
}
