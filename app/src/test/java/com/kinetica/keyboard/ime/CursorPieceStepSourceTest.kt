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
 * The spacebar's word step follows the backspace slide's punctuation stop: with it on, a link goes
 * a piece at a time both ways. `moveCursorByWord` needs a live editor, so the wiring is a source
 * scan; the walks are `DeleteSpan.pieces` and `piecesForward`, covered by `DeleteSpanTest`. Read
 * off disk ([ImeSources]), so a fail-first check here needs `--rerun-tasks`.
 */
class CursorPieceStepSourceTest {

    @Test
    fun theSpacebarWordStepFollowsThePunctuationStop() {
        val src = ImeSources.declaring("private fun moveCursorByWord(").text
        val start = src.indexOf("private fun moveCursorByWord(")
        val body = src.substring(start, src.indexOf("\n    }\n", start))
        assertTrue(
            "the forward step ignores the switch",
            body.contains("if (config.backspacePunctuationStops) DeleteSpan.piecesForward(after, 1) else DeleteSpan.wordsForward(after, 1)"),
        )
        assertTrue(
            "the back step ignores the switch",
            body.contains("if (config.backspacePunctuationStops) DeleteSpan.pieces(before, 1) else DeleteSpan.words(before, 1)"),
        )
    }
}
