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
import com.kinetica.keyboard.keys.DeleteSpan

/**
 * Where the backspace and spacebar word slides stop: at whole words, at pieces of a link, or at
 * every mark. One list, since a quote or bracket as its own step was a third case the old switch
 * could not hold.
 */
enum class WordSlideStops(val value: String, val granularity: DeleteSpan.Granularity) {
    WORDS("words", DeleteSpan.Granularity.WORDS),
    PIECES("pieces", DeleteSpan.Granularity.PIECES),
    MARKS("marks", DeleteSpan.Granularity.MARKS),
    ;

    companion object {
        fun fromPref(value: String?): WordSlideStops = entries.firstOrNull { it.value == value } ?: WORDS

        /**
         * The choice [stored] stands for. The old switch is read only while the new key is absent:
         * on, pieces; off or missing, whole words.
         */
        fun from(stored: Map<String, *>): WordSlideStops {
            (stored[Prefs.WORD_SLIDE_STOPS] as? String)?.let { return fromPref(it) }
            return if (stored[Prefs.BACKSPACE_PUNCTUATION_STOPS] as? Boolean == true) PIECES else WORDS
        }

        /** Writes the new key from the old switch and removes it; nothing when the new key is there. */
        @SuppressLint("ApplySharedPref") // the config read right after must see the choice
        fun migrate(prefs: SharedPreferences) {
            val stored = prefs.all
            if (Prefs.BACKSPACE_PUNCTUATION_STOPS !in stored) return
            val e = prefs.edit()
            if (Prefs.WORD_SLIDE_STOPS !in stored) e.putString(Prefs.WORD_SLIDE_STOPS, from(stored).value)
            e.remove(Prefs.BACKSPACE_PUNCTUATION_STOPS).commit()
        }
    }
}
