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

import com.kinetica.keyboard.settings.EnterCorrects
import com.kinetica.keyboard.settings.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bar's bold names the word a space writes. A bold head that space did not write was the
 * report: tapped letters are kept unless autocorrect fires, so the decode's lead was bold while the
 * letters went in.
 */
class SpaceCommitWordTest {

    private fun space(
        tentative: String = "teh",
        swipeLead: String? = null,
        hasSwipe: Boolean = false,
        literal: String = "teh",
        privateMode: Boolean = false,
        addressField: Boolean = false,
        selection: Int = 0,
        asWritten: Boolean = false,
        target: String? = null,
    ): String = spaceCommitWord(tentative, swipeLead, hasSwipe, literal, privateMode, addressField, selection, asWritten) { target }

    private fun gate(
        hasSwipe: Boolean = false,
        literal: String = "teh",
        privateMode: Boolean = false,
        addressField: Boolean = false,
        selection: Int = 0,
        enterAllows: Boolean = true,
    ): Boolean = tapCommitMayCorrect(hasSwipe, literal, privateMode, addressField, selection, enterAllows)

    @Test
    fun tappedLettersAreWrittenAsTypedUnlessAutocorrectFires() {
        assertEquals("teh", space())
        assertEquals("the", space(target = "the"))
    }

    @Test
    fun aSwipeWritesItsLeadOrTheWordOnScreen() {
        assertEquals("then", space(tentative = "th", swipeLead = "then", hasSwipe = true, literal = "", target = "x"))
        // No lead: the stale partial on screen is what a space leaves.
        assertEquals("th", space(tentative = "th", swipeLead = null, hasSwipe = true, literal = ""))
    }

    @Test
    fun aReloadedWordAndAPrivateFieldAreNeverCorrected() {
        assertEquals("teh", space(asWritten = true, target = "the"))
        assertEquals("teh", space(privateMode = true, target = "the"))
        assertEquals("teh", space(literal = "", target = "the"))
    }

    @Test
    fun theCommitGateIsTheBoldsGate() {
        assertTrue(gate())
        assertFalse(gate(hasSwipe = true))
        assertFalse(gate(literal = ""))
        assertFalse(gate(privateMode = true))
        assertFalse(gate(addressField = true))
        assertFalse(gate(selection = 7))
        assertFalse(gate(enterAllows = false))
    }

    @Test
    fun enterLetsACorrectionInByTheSetting() {
        // #78: a search ran on the correction. Any other delimiter still corrects.
        for (choice in EnterCorrects.entries) assertTrue(enterMayCorrect(choice, EnterKind.NONE))
        assertTrue(enterMayCorrect(EnterCorrects.ALWAYS, EnterKind.ACTION))
        assertTrue(enterMayCorrect(EnterCorrects.ALWAYS, EnterKind.NEWLINE))
        assertTrue(enterMayCorrect(EnterCorrects.NEW_LINE, EnterKind.NEWLINE))
        assertFalse(enterMayCorrect(EnterCorrects.NEW_LINE, EnterKind.ACTION))
        assertFalse(enterMayCorrect(EnterCorrects.NEVER, EnterKind.NEWLINE))
        assertFalse(enterMayCorrect(EnterCorrects.NEVER, EnterKind.ACTION))
        assertEquals(EnterCorrects.ALWAYS, EnterCorrects.fromPref(Prefs.DEFAULT_ENTER_CORRECTS))
        assertEquals(EnterCorrects.ALWAYS, EnterCorrects.fromPref("sometimes"))
        assertEquals(EnterCorrects.NEW_LINE, EnterCorrects.fromPref("newline"))
    }

    @Test
    fun everyEnterNamesItsKindBeforeTheWordIsCommitted() {
        // The service has no JVM reach: each Enter path passes what it does to the commit.
        val ime = ImeSources.declaring("internal fun onEnter(").text
        val onEnter = ime.substring(ime.indexOf("internal fun onEnter("), ime.indexOf("\n    }\n", ime.indexOf("internal fun onEnter(")))
        val tap = onEnter.indexOf("val r = EnterBehavior.tap(")
        val fin = onEnter.indexOf("commit.finalizePendingWord(if (r is EnterBehavior.Result.Action) EnterKind.ACTION else EnterKind.NEWLINE)")
        assertTrue("the tap reads what enter does first", tap in 0 until fin)
        assertTrue("the hold's action", ime.contains("EnterBehavior.holdAction(editorState, config.enterHoldSends)?.let {\n                    commit.finalizePendingWord(EnterKind.ACTION)"))
        assertTrue("the hold's newline", ime.contains("NEWLINE_ALTERNATE) {\n                commit.finalizePendingWord(EnterKind.NEWLINE)"))
        val commit = ImeSources.declaring("fun finalizePendingWord(").text
        assertTrue(commit.contains("val enterAllows = enterMayCorrect(ime.config.enterCorrects, enter)"))
        assertTrue(commit.contains("ime.editorState.addressField, selection, enterAllows,"))
    }

    @Test
    fun anAddressOrASelectedCompletionIsWrittenAsTyped() {
        // Firefox's address bar: `eb` typed, the app selects `ay.com/` after the cursor, the
        // decode leads `be`. Enter must leave `eb` and the completion for the app (#52).
        assertEquals("eb", space(tentative = "eb", literal = "eb", addressField = true, target = "be"))
        assertEquals("eb", space(tentative = "eb", literal = "eb", selection = 7, target = "be"))
        // An email field is an address field too; a plain field with no selection still corrects.
        assertEquals("be", space(tentative = "eb", literal = "eb", target = "be"))
        assertFalse(commitMayRewrite(addressField = true, selection = 0))
        assertFalse(commitMayRewrite(addressField = false, selection = 1))
        assertTrue(commitMayRewrite(addressField = false, selection = 0))
        // A swipe's lead is the decode, not a correction: it still writes in an address field.
        assertEquals("ebay", space(tentative = "eb", swipeLead = "ebay", hasSwipe = true, literal = "", addressField = true))
    }

    @Test
    fun theCommitAndTheBoldReadTheFieldAndTheSelection() {
        // The service has no JVM reach: both callers pass the field's kind and the live selection,
        // and the commit leaves the case alone where it may not rewrite.
        val commit = ImeSources.declaring("fun finalizePendingWord(").text
        assertTrue(commit.contains("commitMayRewrite(ime.editorState.addressField, selection)"))
        assertTrue(commit.contains("ime.editorState.addressField, selection,"))
        assertTrue(commit.contains("ime.wordState.caseChosen || !rewrites"))
        val bar = ImeSources.declaring("private fun spaceWord(").text
        assertTrue(bar.contains("addressField = ime.editorState.addressField,"))
        assertTrue(bar.contains("selection = ime.selectionLength(),"))
    }

    @Test
    fun boldFindsTheWordCaseAsideOrNothing() {
        val bar = listOf("the", "teh", "then")
        assertEquals(1, boldIndex(bar, "teh"))
        assertEquals(0, boldIndex(bar, "The"))
        assertEquals(-1, boldIndex(bar, "tea"))
        assertEquals(-1, boldIndex(bar, null))
        assertEquals(-1, boldIndex(bar, ""))
    }
}
