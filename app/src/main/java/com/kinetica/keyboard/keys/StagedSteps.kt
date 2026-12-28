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
 * The text a backspace slide has staged, as a stack of steps over one snapshot: [before] is the
 * text before the selection, [selectionLength] the selection the user had, which is the first
 * step whatever the unit. [held] says which hyphenated words are one step ([heldHyphen]).
 *
 * Each step keeps its own unit and length, so shift can change the unit of the next one, and a
 * step back in letters returns a staged word one letter at a time. Pure: no editor, no view.
 */
class StagedSteps(
    private val before: CharSequence,
    private val selectionLength: Int,
    private val held: (String) -> Boolean = NOT_HELD,
) {

    private class Step(val unit: DeleteSpan.Granularity, val selection: Boolean, var chars: Int)

    private val steps = ArrayList<Step>()

    /** Characters staged out of [before], counted back from its end. */
    var tail = 0
        private set

    /** Whether the user's selection is staged. */
    val selectionStaged: Boolean get() = steps.firstOrNull()?.selection == true

    /** Characters staged in all, the selection included. */
    val span: Int get() = tail + if (selectionStaged) selectionLength else 0

    val depth: Int get() = steps.size

    /** One step of [unit] further back; the characters it adds (0 past the snapshot's start). */
    fun forward(unit: DeleteSpan.Granularity): Int {
        if (steps.isEmpty() && selectionLength > 0) {
            steps.add(Step(unit, selection = true, chars = selectionLength))
            return selectionLength
        }
        val n = DeleteSpan.step(before, before.length - tail, unit, held)
        steps.add(Step(unit, selection = false, chars = n))
        tail += n
        return n
    }

    /**
     * One step back in [unit]. In letters the first letter of the last step comes back, the step
     * popped when it is empty; in words or pieces the last step comes back whole. The selection
     * always comes back whole. Returns the unit the travel back is measured in, null when nothing
     * was staged.
     */
    fun back(unit: DeleteSpan.Granularity): DeleteSpan.Granularity? {
        val top = steps.lastOrNull() ?: return null
        if (top.selection || unit != DeleteSpan.Granularity.CHARS) {
            steps.removeAt(steps.lastIndex)
            if (!top.selection) tail -= top.chars
            return top.unit
        }
        val start = before.length - tail
        val g = DeleteSpan.firstGrapheme(before, start, start + top.chars)
        top.chars -= g
        tail -= g
        if (top.chars <= 0) steps.removeAt(steps.lastIndex)
        return DeleteSpan.Granularity.CHARS
    }

    /** The staged text as the chip shows it: the staged tail, then the selection. */
    fun text(selectedText: String): String =
        before.subSequence(before.length - tail, before.length).toString() + if (selectionStaged) selectedText else ""
}
