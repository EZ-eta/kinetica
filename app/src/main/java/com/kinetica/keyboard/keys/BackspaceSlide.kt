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
 * Where a backspace slide's steps fall: the unit of each step is read when it is taken, a
 * character or a word (a piece, with punctuation stops), so a held shift changes the next one.
 *
 * The anchor is the last step's boundary. A step forward lands one unit's travel past it; a step
 * back as the thumb crosses it going right, and the anchor moves by the travel of what came
 * back. With one unit all along these are the crossings of a count from the down point. Pure, so
 * the rule is testable without the controller's Handler.
 */
class BackspaceSlide {

    /** The setting: single characters instead of whole words. */
    var charMode = false

    /** A staged word stops at punctuation, so a link goes a piece at a time. Ignored for characters. */
    var stopsAtPunctuation = false

    /** A held shift, with its switch on (Prefs.SHIFT_SWAPS_SLIDES). */
    var flipped = false

    /** Whether the next step is a character. */
    val chars: Boolean get() = charMode != flipped

    /** The unit of the next step. */
    val granularity: DeleteSpan.Granularity
        get() = when {
            chars -> DeleteSpan.Granularity.CHARS
            stopsAtPunctuation -> DeleteSpan.Granularity.PIECES
            else -> DeleteSpan.Granularity.WORDS
        }

    private var anchorX = 0f

    fun down(x: Float) {
        anchorX = x
    }

    /**
     * Takes the steps [x] reaches; true when any was taken. [travel] is a unit's travel in px;
     * [step] stages one step (forward) or returns one, and answers the unit the step covered,
     * null when nothing was staged to return: the anchor then stays, so travel right of it earns
     * nothing.
     */
    fun move(
        x: Float,
        travel: (DeleteSpan.Granularity) -> Float,
        step: (forward: Boolean, unit: DeleteSpan.Granularity) -> DeleteSpan.Granularity?,
    ): Boolean {
        var any = false
        while (true) {
            val next = granularity
            val t = travel(next)
            if (t <= 0f) return any
            if (x <= anchorX - t) {
                step(true, next)
                anchorX -= t
                any = true
                continue
            }
            if (x > anchorX) {
                val back = step(false, next) ?: return any
                anchorX += travel(back)
                any = true
                continue
            }
            return any
        }
    }
}
