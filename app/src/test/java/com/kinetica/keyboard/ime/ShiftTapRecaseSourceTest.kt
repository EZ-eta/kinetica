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
 * A shift tap under its switch re-cases the selection or the word the cursor is inside; the word
 * in hand and a cursor between words keep shift's own tap.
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

    @Test
    fun theWordInHandKeepsShiftsTap() {
        val edits = ImeSources.declaring("internal class WordEdits(").text
        val on = body(edits, "fun recaseOnShiftTap(): Boolean")
        val selection = on.indexOf("recaseSelection(WordCase.nextOnTap(text))")
        val inHand = on.indexOf("if (ime.wordState.tentativeLength != 0) return false")
        assertTrue(selection > 0 && inHand > selection)
        assertTrue(on.indexOf("if (!cursorInsideWord(before, after)) return false") > inHand)
        assertTrue(on.contains("recaseAroundCursor(WordCase.nextOnTap(word.head + word.tail))"))
    }
}
