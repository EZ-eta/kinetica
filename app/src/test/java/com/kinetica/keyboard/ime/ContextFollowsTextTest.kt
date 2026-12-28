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

import com.kinetica.keyboard.ime.SelectionLedger.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The previous word of a decode is the one in the text. Held as the last commit alone, `little`, deleted, still made
 * `help` out of a stroke of `hello` in an empty field.
 */
class ContextFollowsTextTest {

    @Test
    fun aClearedFieldAndADeleteAreAskedAndTypingIsNot() {
        // The app clears a sent message: as the user's move, or as drift right after the keyboard's own edit.
        assertTrue(contextMayLag(Verdict.USER, 12, 0))
        assertTrue(contextMayLag(Verdict.DRIFT, 12, 0))
        // The keyboard's own delete, and the commit and space of ordinary typing.
        assertTrue(contextMayLag(Verdict.OWN, 12, 5))
        assertFalse(contextMayLag(Verdict.OWN, 5, 12))
        assertFalse(contextMayLag(Verdict.OWN, 5, 5))
    }

    @Test
    fun theWordBeforeIsReadPastAWordInProgress() {
        assertNull(wordBefore("", ""))
        assertNull(wordBefore("hel", "hel"))
        assertEquals("little", wordBefore("A little ", ""))
        assertEquals("little", wordBefore("A little hel", "hel"))
        // Punctuation keeps the previous word, as committing past it does.
        assertEquals("hello", wordBefore("Hello, ", ""))
    }

    @Test
    fun theHandlerAsksOnBothBranchesAndTheReloadBeforeItsDecode() {
        val handler = ImeSources.declaring("override fun onUpdateSelection(").text.substringAfter("override fun onUpdateSelection(")
        val own = handler.substringBefore("The user moved the cursor themselves")
        assertTrue(own.contains("if (contextMayLag(verdict, oldSelEnd, newSelEnd)) reopen.followText()\n            return"))
        val user = handler.substringAfter("The user moved the cursor themselves").substringBefore("private fun calibrationDelete(")
        val asks = user.indexOf("reopen.followText()")
        assertTrue(asks > user.indexOf("reopen.reloadWordUnderCursor()") && asks < user.indexOf("barContents.refreshPredictions()"))
        val reload = ImeSources.declaring("fun reloadWordUnderCursor(").text.substringAfter("fun reloadWordUnderCursor(")
        val follows = reload.indexOf("comp.followText(wordBefore(before, fragment")
        assertTrue(follows > reload.indexOf("comp.reopenLastCommit(") && follows < reload.indexOf("comp.seed(taps)"))
    }

    @Test
    fun aPrivateFieldIsNotReadForIt() {
        val body = ImeSources.declaring("fun followText() {").text.substringAfter("fun followText() {")
        val guard = body.indexOf("if (ime.editorState.privateMode || ime.editorState.raw) return")
        assertTrue(guard >= 0 && guard < body.indexOf("textBeforeCursor("))
        assertTrue(body.substringBefore("textBeforeCursor(").contains("ime.wordState.tentativeLength > 0 || comp.hasPendingWord) return"))
    }
}
