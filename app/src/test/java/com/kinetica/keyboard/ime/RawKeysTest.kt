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

import android.view.KeyEvent
import com.kinetica.keyboard.ime.RawKeys.Mappable
import com.kinetica.keyboard.ime.RawKeys.Press
import com.kinetica.keyboard.ime.RawKeys.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a raw field (input class 0) is sent per character. A bank app took no typing at all:
 * every key went in as committed text, which a field that reads key events ignores.
 */
class RawKeysTest {

    @Test
    fun eachDigitIsItsOwnKey() {
        for (d in 0..9) {
            assertEquals(listOf(Press(KeyEvent.KEYCODE_0 + d)), RawKeys.plan(d.toString()))
        }
    }

    @Test
    fun spaceEnterAndTabAreKeys() {
        assertEquals(listOf(Press(KeyEvent.KEYCODE_SPACE)), RawKeys.plan(" "))
        assertEquals(listOf(Press(KeyEvent.KEYCODE_ENTER)), RawKeys.plan("\n"))
        assertEquals(listOf(Press(KeyEvent.KEYCODE_TAB)), RawKeys.plan("\t"))
    }

    @Test
    fun printableAsciiIsLeftToTheCharacterMap() {
        for (c in listOf('a', 'z', 'A', 'Z', '@', '.', ',', '~', '!', '\'', '-')) {
            assertEquals("$c", listOf(Mappable(c)), RawKeys.plan(c.toString()))
        }
    }

    @Test
    fun whatNoKeyTypesIsCommittedWhole() {
        assertEquals(listOf(Text("é")), RawKeys.plan("é"))
        assertEquals(listOf(Text("ß")), RawKeys.plan("ß"))
        assertEquals(listOf(Text("😀")), RawKeys.plan("😀"))
        // A family: four people joined by ZWJ, one run, never cut between its code points.
        val family = "👨‍👩‍👧‍👦"
        assertEquals(listOf(Text(family)), RawKeys.plan(family))
        // A control character is not printable: no key, committed as it is.
        assertEquals(listOf(Text("\u0007")), RawKeys.plan("\u0007"))
    }

    @Test
    fun aMixedStringKeepsItsOrder() {
        assertEquals(
            listOf(
                Mappable('a'), Press(KeyEvent.KEYCODE_1), Press(KeyEvent.KEYCODE_SPACE),
                Text("é😀"), Press(KeyEvent.KEYCODE_ENTER),
            ),
            RawKeys.plan("a1 é😀\n"),
        )
        // A key between two runs splits them.
        assertEquals(listOf(Text("é"), Press(KeyEvent.KEYCODE_SPACE), Text("è")), RawKeys.plan("é è"))
    }

    @Test
    fun nothingIsSentForNothing() {
        assertTrue(RawKeys.plan("").isEmpty())
    }

    @Test
    fun aBackspaceIsTheDeleteKey() {
        assertEquals(KeyEvent.KEYCODE_DEL, RawKeys.DELETE_KEY)
    }
}
