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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The word the bar's word sheet opens on, and the language it opens in (#65). */
class WordSheetTargetTest {

    @Test
    fun theWordInHandComesFirstInTheActiveLanguage() {
        assertEquals(SheetTarget("Dennis", "tentative", "en"), wordSheetTarget("Dennis", "casa", true, "Dennis", "en", "it"))
    }

    @Test
    fun theLastCommitWhileTheEditorHoldsItTakesItsFiling() {
        // Marks the keyboard put around it are not the word; the commit is filed where it was learned.
        assertEquals(SheetTarget("casa", "commit", "it"), wordSheetTarget("", "casa.", true, "", "en", "it"))
        assertEquals(SheetTarget("don't", "commit", "en"), wordSheetTarget("", "don't", true, "", "en", null))
    }

    @Test
    fun aCommitTheEditorLostFallsToTheLettersAtTheCursor() {
        assertEquals(SheetTarget("qd", "cursor", "en"), wordSheetTarget("", "casa", false, "qd", "en", "it"))
    }

    @Test
    fun nothingToReadOpensTheSheetEmpty() {
        assertEquals(SheetTarget("", "none", "en"), wordSheetTarget("", null, false, "", "en", "it"))
        assertEquals("none", wordSheetTarget("", "...", true, "", "en", "it").source)
    }

    @Test
    fun aPrivateFieldNeverOpensTheSheet() {
        // The word may be a password: refused before anything is read, and the trace holds a length only.
        val body = ImeSources.declaring("private fun openWordSheet()").text
            .substringAfter("private fun openWordSheet()").substringBefore("\n    }\n")
        val refusal = body.indexOf("if (ime.editorState.privateMode)")
        assertTrue("the private refusal must come first", refusal in 0 until body.indexOf("textAfterCursor"))
        assertTrue(body.indexOf("ime.refusedRaw(\"word sheet\")") in 0 until refusal)
        assertTrue(body.contains("len=\${target.word.length}"))
        assertTrue("the trace must not hold the word", !body.contains("\${target.word}"))
    }
}
