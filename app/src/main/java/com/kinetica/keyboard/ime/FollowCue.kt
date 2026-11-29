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
 * Which language the spacebar names under Follow: the one the typing leans to, so a switch
 * from Italian to English shows. Pure: the caller draws the label and the notice. Main thread.
 */
internal class FollowCue {

    /** The language last named by the typing, or null until a word leans away from [active]. */
    var shown: String? = null
        private set

    /** The code the spacebar names: the lean once there is one, else the active language. */
    fun label(active: String): String = shown ?: active

    /**
     * Takes the momentum's front-runner after a word; returns the language to flash on the
     * spacebar when the named one changes, else null. No front yet changes nothing.
     */
    fun onFront(front: String?, active: String): String? {
        if (front == null || front == label(active)) {
            shown = front ?: shown
            return null
        }
        shown = front
        return front
    }

    /** Keeps the lean only while its language stays resident (a dictionary reload). */
    fun retain(languages: Collection<String>) {
        if (shown != null && shown !in languages) shown = null
    }

    /** Back to the active language: a switch by hand or a new language mode. */
    fun reset() {
        shown = null
    }
}
