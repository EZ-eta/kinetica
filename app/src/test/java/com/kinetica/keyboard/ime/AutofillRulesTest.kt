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

/** A password manager's pills in strip order, whatever order their inflations answer in. */
class AutofillRulesTest {

    @Test
    fun pinnedPillsGoLastInTheOrderSent() {
        // Bitwarden's shape: its icon pinned first, then two logins.
        assertEquals(listOf(1, 2, 0), AutofillRules.pinnedLast(listOf(true, false, false)))
        assertEquals(listOf(0, 2, 1, 3), AutofillRules.pinnedLast(listOf(false, true, false, true)))
        assertEquals(listOf(0, 1), AutofillRules.pinnedLast(listOf(true, true)))
        assertEquals(listOf(0, 1), AutofillRules.pinnedLast(listOf(false, false)))
        assertEquals(emptyList<Int>(), AutofillRules.pinnedLast(emptyList()))
    }

    @Test
    fun aBatchKeepsStripOrderWhateverOrderItsPillsAnswer() {
        val batch = PillBatch<String>(listOf(true, false, false))
        assertEquals(listOf(1, 2, 0), batch.order)
        // The slots answer backwards: the pinned icon first, the first login last.
        assertFalse(batch.answer(2, "icon"))
        assertFalse(batch.answer(1, "login2"))
        assertTrue(batch.answer(0, "login1"))
        assertEquals(listOf("login1", "login2"), batch.scrolling())
        assertEquals(listOf("icon"), batch.pinned())
        assertEquals(0, batch.failed)
    }

    @Test
    fun aPillThatDidNotInflateIsLeftOutAndCounted() {
        val batch = PillBatch<String>(listOf(false, false, true))
        assertFalse(batch.answer(0, "a"))
        assertFalse(batch.answer(1, null))
        assertTrue(batch.answer(2, "pin"))
        assertEquals(listOf("a"), batch.scrolling())
        assertEquals(listOf("pin"), batch.pinned())
        assertEquals(1, batch.failed)
    }

    /** A slot answers once: a second answer neither completes the batch nor replaces the pill. */
    @Test
    fun aSecondAnswerForASlotIsIgnored() {
        val batch = PillBatch<String>(listOf(false, false))
        assertFalse(batch.answer(0, "a"))
        assertFalse(batch.answer(0, "again"))
        assertTrue(batch.answer(1, "b"))
        assertEquals(listOf("a", "b"), batch.scrolling())
    }
}
