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
 * A backspace tap that takes a sentence end back takes its capital too: `this is the great. `,
 * two taps and `est` gave `greatEst`.
 *
 * `Backspace.onKey` needs a live editor, so the wiring is a source scan; the decision is
 * `startsNewSentence`, pinned here on the reported text. Read off disk ([ImeSources]), so a
 * fail-first check here needs `--rerun-tasks`.
 */
class BackspaceShiftSourceTest {

    @Test
    fun aBackspaceTapRedecidesTheShift() {
        val src = ImeSources.declaring("fun onKey(tap: Boolean").text
        val start = src.indexOf("fun onKey(tap: Boolean")
        val onKey = src.substring(start, src.indexOf("\n    }\n", start))
        val reload = onKey.indexOf("reloadWordUnderCursor(")
        assertTrue("onKey no longer reloads the word", reload >= 0)
        // After the reload: the reopened word is in hand when the shift is read.
        assertTrue(
            "onKey's plain delete never calls updateAutoShift",
            onKey.indexOf("updateAutoShift()", reload) > reload,
        )
    }

    @Test
    fun thePeriodTakenBackEndsNoSentence() {
        assertTrue(startsNewSentence("this is the great. "))
        assertTrue(startsNewSentence("this is the great."))
        assertFalse(startsNewSentence("this is the great"))
    }
}
