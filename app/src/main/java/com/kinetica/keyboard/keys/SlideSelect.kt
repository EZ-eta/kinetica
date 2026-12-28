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

package com.kinetica.keyboard.keys

/**
 * The spacebar slide under a held shift that selects (ShiftSlide.SELECT): one end of the selection
 * stays where the slide began, the other moves a step at a time, as Shift and an arrow do on a
 * hardware keyboard. Offsets are absolute; the editor reports a selection sorted, so the moving end
 * is kept here, not read back.
 */
object SlideSelect {

    /**
     * The anchor and focus a step continues from: [anchor] and [focus] while the editor still
     * shows that span, else the live selection [start]..[end] with its start as the anchor, as
     * Shift and an arrow grow a selection from its end.
     */
    fun resume(anchor: Int, focus: Int, start: Int, end: Int): Pair<Int, Int> =
        if (anchor >= 0 && focus >= 0 && minOf(anchor, focus) == start && maxOf(anchor, focus) == end) {
            anchor to focus
        } else {
            start to end
        }

    /**
     * How many chars the focus moves in [direction], given the text [before] and [after] it: a
     * word step walks as the backspace slide does, a letter step keeps a surrogate pair whole.
     * A word walk that finds nothing falls back to a letter. 0 at the text's end.
     */
    fun stepLength(
        direction: Int,
        byWord: Boolean,
        before: CharSequence,
        after: CharSequence,
        granularity: DeleteSpan.Granularity,
        held: (String) -> Boolean = NOT_HELD,
    ): Int {
        val text = if (direction > 0) after else before
        if (text.isEmpty()) return 0
        if (byWord) {
            val n = if (direction > 0) DeleteSpan.forward(after, granularity, held) else DeleteSpan.back(before, granularity, held)
            if (n > 0) return n.coerceAtMost(text.length)
        }
        return if (direction > 0) {
            if (after.length >= 2 && after[0].isHighSurrogate() && after[1].isLowSurrogate()) 2 else 1
        } else {
            val l = before.length
            if (l >= 2 && before[l - 1].isLowSurrogate() && before[l - 2].isHighSurrogate()) 2 else 1
        }
    }

    /**
     * The text before and after a focus at one end of the live selection: the editor gives text
     * around the selection, so the selected text joins the side the focus is not on.
     */
    fun aroundFocus(
        focusAtEnd: Boolean,
        beforeSelection: CharSequence,
        selected: CharSequence,
        afterSelection: CharSequence,
    ): Pair<String, String> =
        if (focusAtEnd) {
            (beforeSelection.toString() + selected) to afterSelection.toString()
        } else {
            beforeSelection.toString() to (selected.toString() + afterSelection)
        }
}
