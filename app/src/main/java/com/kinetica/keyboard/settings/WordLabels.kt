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

import android.content.res.Resources
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.KineticaConstants

/** A learned word's count line, the same on the lists and on the word sheet. */
internal object WordLabels {

    fun countLabel(res: Resources, word: String, count: Int): String = when (PersonalWordRows.rowState(count)) {
        PersonalWordRows.RowState.SUGGESTED ->
            res.getQuantityString(R.plurals.dict_word_row_suggested, count, word, count)
        PersonalWordRows.RowState.BELOW_FLOOR -> res.getQuantityString(
            R.plurals.dict_word_row_below_floor, count, word, count, KineticaConstants.PERSONAL_MERGE_MIN_COUNT,
        )
        PersonalWordRows.RowState.TAKEN_BACK -> res.getString(R.string.dict_word_row_taken_back, word)
    }
}
