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

package com.kinetica.keyboard.settings

import android.annotation.SuppressLint
import android.content.SharedPreferences

/**
 * What a held shift does to the spacebar and backspace slides: nothing, swap the step (letters
 * for words), or select. One list, since `?123`'s hold is taken and shift can carry only one.
 */
enum class ShiftSlide(val value: String) {
    OFF("off"),
    STEP("step"),
    SELECT("select"),
    ;

    companion object {
        fun fromPref(value: String?): ShiftSlide = entries.firstOrNull { it.value == value } ?: OFF

        /** The choice [stored] stands for. The old switch is read only while the new key is absent. */
        fun from(stored: Map<String, *>): ShiftSlide {
            (stored[Prefs.SHIFT_SLIDE] as? String)?.let { return fromPref(it) }
            return if (stored[Prefs.SHIFT_SWAPS_SLIDES] as? Boolean == true) STEP else OFF
        }

        /** Writes the new key from the old switch and removes it; nothing when the switch is absent. */
        @SuppressLint("ApplySharedPref") // the config read right after must see the choice
        fun migrate(prefs: SharedPreferences) {
            val stored = prefs.all
            if (Prefs.SHIFT_SWAPS_SLIDES !in stored) return
            val e = prefs.edit()
            if (Prefs.SHIFT_SLIDE !in stored) e.putString(Prefs.SHIFT_SLIDE, from(stored).value)
            e.remove(Prefs.SHIFT_SWAPS_SLIDES).commit()
        }
    }
}
