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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A spacebar slide moved the cursor into the next field of a form. The arrow it sends at a
 * field's end is not handled there, and the focus moves on. A step with no text on its side holds.
 */
class CursorEdgeTest {

    @Test
    fun aStepPastTheEndOfTheTextHolds() {
        assertTrue(CursorEdge.holds(+1, "name", ""))
        assertTrue(CursorEdge.holds(-1, "", "name"))
        assertTrue(CursorEdge.holds(+1, "", ""))
        assertTrue(CursorEdge.holds(-1, "", ""))
    }

    @Test
    fun aStepWithTextOnItsSideGoes() {
        assertFalse(CursorEdge.holds(+1, "", "name"))
        assertFalse(CursorEdge.holds(-1, "name", ""))
        assertFalse(CursorEdge.holds(+1, "na", "me"))
        assertFalse(CursorEdge.holds(-1, "na", "me"))
    }

    @Test
    fun anEditorThatGivesNoTextKeepsTheArrow() {
        assertFalse(CursorEdge.holds(+1, "name", null))
        assertFalse(CursorEdge.holds(-1, null, "name"))
        assertFalse(CursorEdge.holds(+1, null, null))
    }

    @Test
    fun inRightToLeftTextTheVisualStepIsTurnedRound() {
        // At the logical end of Hebrew text the cursor stands at the left: the left step leaves.
        assertTrue(CursorEdge.holds(-1, "שלום", ""))
        assertFalse(CursorEdge.holds(+1, "שלום", ""))
        assertTrue(CursorEdge.holds(+1, "", "שלום"))
    }

    @Test
    fun everySlideArrowAsksTheEdgeFirst() {
        val src = ImeSources.declaring("override fun onCursorMove(").text
        val start = src.indexOf("override fun onCursorMove(")
        val body = src.substring(start, src.indexOf("\n        }\n", start))
        val held = body.indexOf("if (slideArrowLeavesField(direction)) return")
        val arrow = body.indexOf("sendDownUpKeyEvents(")
        assertTrue("the letter step's arrow does not ask the edge", held in 0 until arrow)
        val select = ImeSources.declaring("private fun selectStep(").text
        val selStart = select.indexOf("private fun selectStep(")
        val selBody = select.substring(selStart, select.indexOf("\n    }\n", selStart))
        val selHeld = selBody.indexOf("if (slideArrowLeavesField(direction)) return")
        val selArrow = selBody.indexOf("ich.sendKey(")
        assertTrue("the select step's Shift and arrow do not ask the edge", selHeld in 0 until selArrow)
        val rule = ImeSources.declaring("private fun slideArrowLeavesField(").text
        assertTrue("a raw field's arrow is held", rule.contains("if (editorState.raw) return false"))
    }
}
