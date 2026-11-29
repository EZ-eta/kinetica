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
 * A mark that takes back the keyboard's space writes it after itself (#61): swiped `hello`, `.`,
 * swiped `world` reads `hello. World`, never `hello.World`. Tapped text never had the space.
 */
class SpaceAfterMarkTest {

    @Test
    fun aMarkAfterASwipedWordTakesItsSpace() {
        for (mark in listOf(".", "!", "?", ",", ";", ":", ")", "…")) {
            assertTrue(mark, spaceFollowsMark(on = true, owned = true, mark = mark, after = ""))
        }
        assertTrue(spaceFollowsMark(on = true, owned = true, mark = ".", after = null))
        // Text after the cursor that starts a word still gets its space.
        assertTrue(spaceFollowsMark(on = true, owned = true, mark = ".", after = "Wo"))
    }

    @Test
    fun tappedTextStaysAsTyped() {
        // `e.g.`, `3.14`, `example.com`: no keyboard space before the mark, none after it.
        assertFalse(spaceFollowsMark(on = true, owned = false, mark = ".", after = ""))
    }

    @Test
    fun theSwitchOffLeavesTheMarkAlone() {
        assertFalse(spaceFollowsMark(on = false, owned = true, mark = ".", after = ""))
    }

    @Test
    fun onlyAMarkThatHugsTheWordMovesTheSpace() {
        // A dash or an opening bracket keeps the space before it; nothing moves.
        for (mark in listOf("-", "(", "\"", "a", "..")) {
            assertFalse(mark, spaceFollowsMark(on = true, owned = true, mark = mark, after = ""))
        }
        // The user's own list decides.
        assertFalse(spaceFollowsMark(on = true, owned = true, mark = ":", after = "", hugging = ".!?"))
        assertTrue(spaceFollowsMark(on = true, owned = true, mark = "-", after = "", hugging = ".-"))
    }

    @Test
    fun noSpaceBeforeWhitespaceOrAnotherMark() {
        assertFalse(spaceFollowsMark(on = true, owned = true, mark = ".", after = " w"))
        assertFalse(spaceFollowsMark(on = true, owned = true, mark = ".", after = "\nw"))
        assertFalse(spaceFollowsMark(on = true, owned = true, mark = ".", after = ")"))
        assertFalse(spaceFollowsMark(on = true, owned = true, mark = ".", after = "!"))
    }

    private fun body(src: String, declaration: String): String {
        val start = src.indexOf(declaration)
        assertTrue("$declaration not found", start >= 0)
        return src.substring(start, src.indexOf("\n    }\n", start))
    }

    @Test
    fun bothMarkPathsMoveTheSpaceAndATapTakesIt() {
        // The service has no JVM reach: the wiring is read from its source.
        val src = ImeSources.declaring("private fun spaceAfterMark(").text
        for (fn in listOf("private fun onPunctuation(", "private fun finalizeThenCommitText(")) {
            val b = body(src, fn)
            val owned = b.indexOf("val owned = autospace.ownsSpace()")
            val eat = b.indexOf("autospace.eatBefore(text)")
            val write = b.indexOf("commitTracked(text)")
            val moved = b.indexOf("spaceAfterMark(text, owned)")
            assertTrue(fn, owned in 0 until eat && eat < write && write < moved)
        }
        val helper = body(src, "private fun spaceAfterMark(")
        assertTrue(helper, helper.contains("config.spaceAfterMark, owned, mark"))
        assertTrue(helper, helper.indexOf("commitTracked(\" \")") < helper.indexOf("autospace.afterMark = true"))
        // The key down remembers a swiped word's waiting space before it is cut short.
        assertTrue(body(src, "override fun onKeyPressFeedback(").contains("autospace.cancelAtKeyDown()"))
        // One space tap after the moved space is taken, so a habit of tapping one gives one.
        val space = body(src, "private fun onSpace(")
        val take = space.indexOf("if (autospace.afterMark")
        assertTrue(space, take in 0 until space.indexOf("val keyboardSpace"))
        assertTrue(space, space.contains("spaceRun.record(SpaceTap.SWALLOW, null, cursorExpected())"))
        // Every write clears it, as a user move and a new field do.
        assertTrue(body(src, "internal fun commitTracked(").contains("autospace.afterMark = false"))
    }
}
