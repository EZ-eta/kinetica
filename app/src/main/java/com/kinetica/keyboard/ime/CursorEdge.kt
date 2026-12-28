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

/**
 * Whether a spacebar slide step sent as an arrow key would leave the field. An arrow with no text
 * left on its side is not handled by the editor, and Android moves focus to the next field in that
 * direction, as Tab would in a form; so that step is held, and nothing is sent.
 */
internal object CursorEdge {

    /**
     * True when the step [direction] (visual: positive is right) has no text on its side of the
     * cursor. [before] and [after] are what the editor holds there; null is no answer, and the
     * arrow goes as before. The visual step is turned to text order as the word step is.
     */
    fun holds(direction: Int, before: CharSequence?, after: CharSequence?): Boolean {
        if (before == null || after == null) return false
        val dir = wordStepDirection(direction, before, after)
        return if (dir > 0) after.isEmpty() else before.isEmpty()
    }
}
