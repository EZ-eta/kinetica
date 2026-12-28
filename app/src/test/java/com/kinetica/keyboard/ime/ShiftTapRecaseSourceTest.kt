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

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A shift tap under its switch re-cases the selection, the word the cursor is inside or the one it
 * touches from the left; the word in hand and a cursor between words keep shift's own tap.
 *
 * Needs a live editor, so a source scan ([ImeSources]); a fail-first check needs `--rerun-tasks`.
 */
class ShiftTapRecaseSourceTest {

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        assertTrue("$signature not found", start >= 0)
        return src.substring(start, src.indexOf("\n    }\n", start))
    }

    @Test
    fun aShiftTapRecasesOnlyUnderItsSwitch() {
        val ime = ImeSources.declaring("class KineticaIME").text
        val tap = body(ime, "override fun onKeyTap(key: Key, repeat: Boolean)")
        val shift = tap.substring(tap.indexOf("KeyType.SHIFT -> {"))
        val recase = shift.indexOf("if (config.shiftTapRecases && edits.recaseOnShiftTap()) return")
        assertTrue("the switch never reaches the tap", recase > 0)
        assertTrue("shift's own tap runs first", recase < shift.indexOf("shift.onShiftKey()"))
    }

    // The rule itself is pure (RecaseAroundCursorTest); this pins its wiring.
    @Test
    fun theWordInHandKeepsShiftsTapUnlessAWordFollows() {
        val edits = ImeSources.declaring("internal class WordEdits(").text
        val on = body(edits, "fun recaseOnShiftTap(): Boolean")
        val selection = on.indexOf("recaseSelection(WordCase.nextOnTap(text))")
        val act = on.indexOf("when (shiftTapAct(inHand, before, after, ime.config.apostropheStrokes, ime.reopen::holdsHyphenated)) {")
        assertTrue(selection > 0 && act > selection)
        assertTrue(on.contains("ShiftTapAct.SHIFT -> return false"))
        assertTrue(on.contains("ShiftTapAct.AFTER -> return recaseAfterCursor(before, after) { WordCase.nextOnTap(it) }"))
        // A word in hand glued to the word after is closed before the re-case, or its decode
        // writes the old case back.
        val close = on.indexOf("ime.commit.abandonWord()")
        val recase = on.indexOf("recaseAroundCursor(WordCase.nextOnTap(word.head + word.tail))")
        assertTrue("the word in hand is closed first", close > act && recase > close)
        assertTrue(on.contains("if (inHand != 0) {"))
    }

    // The word after `␣|` takes the tap and the slide, only under the switch.
    @Test
    fun theWordAfterTheCursorRecasesOnlyUnderTheSwitch() {
        val edits = ImeSources.declaring("internal class WordEdits(").text
        val inHand = body(edits, "fun recaseWordInHand(want: WordCase)")
        val guard = inHand.substring(inHand.indexOf("if (after != null && after.isNotEmpty() && after[0].isLetter()) {"))
        val branch = guard.substring(0, guard.indexOf("return\n"))
        assertTrue(
            "the slide re-cases the word after only under the switch",
            branch.contains("if (ime.wordState.tentativeLength == 0 && ime.config.shiftTapRecases) recaseAfterCursor { want }"),
        )
        // The tap is under the switch at its one caller (aShiftTapRecasesOnlyUnderItsSwitch).
        val after = body(edits, "private fun recaseAfterCursor(")
        assertTrue(after.contains("wordAfterCursor(before, after, KineticaConstants.MAX_WORD_LEN, ime.config.apostropheStrokes, ime.reopen::holdsHyphenated) ?: return false"))
        assertTrue("lowercase forgets", after.contains("forgetsCapital(case, recased)\n        if (recased == word) return true"))
        assertTrue("the cursor stays before the word", after.contains("ime.ich.replaceAroundCursor(0, word.length, \"\", recased)"))
        val ich = ImeSources.declaring("fun replaceAroundCursor(").text
        assertTrue("an empty head writes nothing", ich.contains("if (head.isNotEmpty() || tail.isEmpty()) ic.commitText(head, 1)"))
    }
}
