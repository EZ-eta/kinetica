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
    fun theListShowsOnlyTheRowsTheKeysHaveRoomFor() {
        assertEquals(4, WordChips.rows(4, room = 600f, rowHeight = 100f))
        assertEquals(3, WordChips.rows(8, room = 350f, rowHeight = 100f))
        assertEquals(0, WordChips.rows(3, room = 50f, rowHeight = 100f))
    }

    @Test
    fun theListStaysOnTheBar() {
        assertEquals(100f, WordChips.listLeft(100f, 200f, 1000f))
        assertEquals(800f, WordChips.listLeft(900f, 200f, 1000f))
        assertEquals(0f, WordChips.listLeft(100f, 1200f, 1000f))
    }

    @Test
    fun aTouchPicksTheRowItIsOn() {
        assertEquals(0, WordChips.rowAt(10f, 0f, 100f, 3))
        assertEquals(2, WordChips.rowAt(299f, 0f, 100f, 3))
        assertEquals(-1, WordChips.rowAt(300f, 0f, 100f, 3))
        assertEquals(-1, WordChips.rowAt(-1f, 0f, 100f, 3))
    }
}
