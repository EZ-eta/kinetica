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

package com.kinetica.keyboard.speech

/** How what tinyasr heard goes into the field. Pure. */
object SpeechText {

    /**
     * The space dictated text starts with: none at the start of the field or after a space or a
     * line break, one after anything else, so a sentence said after a typed word stays apart.
     */
    fun lead(before: CharSequence?): String =
        if (before.isNullOrEmpty() || before.last().isWhitespace()) "" else " "

    /** The text the recording puts in the field: nothing until a word is heard, then [lead] first. */
    fun written(lead: String, heard: String): String = if (heard.isEmpty()) "" else lead + heard

    /** What the text before the cursor says of the recording's own text. */
    enum class Check { SAME, RECASED, GONE }

    /**
     * [before], the text just before the cursor as long as [written], against [written]: the same,
     * the same but for case (an editor that capitalises as it goes), or something else.
     */
    fun stillOurs(before: String?, written: String): Check = when {
        before == written -> Check.SAME
        before != null && before.length == written.length && before.equals(written, ignoreCase = true) -> Check.RECASED
        else -> Check.GONE
    }
}
