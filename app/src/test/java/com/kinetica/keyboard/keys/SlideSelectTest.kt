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

package com.kinetica.keyboard.keys

import org.junit.Assert.assertEquals
import org.junit.Test

/** The spacebar slide under a selecting shift: the anchor stays, the focus walks. */
class SlideSelectTest {

    private val words = DeleteSpan.Granularity.WORDS

    @Test
    fun aCursorStartsTheSelectionWhereItStands() {
        assertEquals(5 to 5, SlideSelect.resume(-1, -1, 5, 5))
    }

    @Test
    fun ourOwnSpanContinuesEvenWithTheFocusBeforeTheAnchor() {
        // The editor reports 3..8 sorted; the slide went left from 8, so 8 stays the anchor.
        assertEquals(8 to 3, SlideSelect.resume(8, 3, 3, 8))
        assertEquals(3 to 8, SlideSelect.resume(3, 8, 3, 8))
    }

    @Test
    fun aSelectionMovedElsewhereStartsAgainFromItsStart() {
        assertEquals(10 to 14, SlideSelect.resume(8, 3, 10, 14))
        assertEquals(10 to 10, SlideSelect.resume(8, 3, 10, 10))
    }

    @Test
    fun aLetterStepIsOneCharAndASurrogatePairWhole() {
        assertEquals(1, SlideSelect.stepLength(1, false, "ab", "cd", words))
        assertEquals(1, SlideSelect.stepLength(-1, false, "ab", "cd", words))
        val smile = "😀"
        assertEquals(2, SlideSelect.stepLength(1, false, "", smile + "x", words))
        assertEquals(2, SlideSelect.stepLength(-1, false, "x$smile", "", words))
    }

    @Test
    fun aWordStepWalksAsTheBackspaceSlide() {
        assertEquals(DeleteSpan.forward("hello world", words), SlideSelect.stepLength(1, true, "", "hello world", words))
        assertEquals(DeleteSpan.back("hello world", words), SlideSelect.stepLength(-1, true, "hello world", "", words))
    }

    @Test
    fun theTextsEndStopsTheFocus() {
        assertEquals(0, SlideSelect.stepLength(1, true, "abc", "", words))
        assertEquals(0, SlideSelect.stepLength(-1, false, "", "abc", words))
    }

    @Test
    fun theSelectedTextJoinsTheSideTheFocusIsNotOn() {
        assertEquals("one two" to " three", SlideSelect.aroundFocus(true, "one ", "two", " three"))
        assertEquals("one " to "two three", SlideSelect.aroundFocus(false, "one ", "two", " three"))
    }
}
