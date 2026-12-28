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

package com.kinetica.keyboard.ui

/**
 * What a bar word is to the dictionaries, drawn beside it when the marks are on: a bundled word has
 * none, a learned or added one `C`, an unknown one `+` when its commit learns it, else `?`. A
 * calculator result is marked `=`, or `≈` when rounded, whatever the switch.
 */
enum class BarMark(val glyph: String?) {
    NONE(null),
    LEARN("+"),
    UNKNOWN("?"),
    PERSONAL("C"),
    RESULT("="),
    ROUNDED("≈"),
    ;

    /** A calculator result, drawn in the accent colour and never weighted. */
    val result: Boolean get() = this == RESULT || this == ROUNDED
}
