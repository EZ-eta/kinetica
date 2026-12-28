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

import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * How the calculator reads and writes numbers: its decimal mark and its thousands mark, set
 * together so they never collide. Read strictly: a number written the other way is no number.
 */
enum class CalcFormat(val value: String, val decimal: Char, val groups: String, val outGroup: Char) {
    POINT_COMMA("point_comma", '.', ",", ','),
    COMMA_POINT("comma_point", ',', ".", '.'),

    // A plain space groups too, as typed; the answer takes a no-break space so it stays one number.
    COMMA_SPACE("comma_space", ',', " \u00A0\u202F", '\u00A0'),
    POINT_APOSTROPHE("point_apostrophe", '.', "'\u2019", '\''),
    ;

    companion object {
        /** The stored value that follows the phone's region, the default. */
        const val REGION = "region"

        /** [stored] as a format; [REGION], or anything unknown, the region's. */
        fun fromPref(stored: String?, locale: Locale = Locale.getDefault()): CalcFormat =
            entries.firstOrNull { it.value == stored } ?: ofRegion(locale)

        /** The format [locale] writes: Italy `1.234,5`, Poland `1 234,5`, Switzerland `1'234.5`, else `1,234.5`. */
        fun ofRegion(locale: Locale): CalcFormat {
            val s = DecimalFormatSymbols.getInstance(locale)
            return if (s.decimalSeparator == ',') {
                if (s.groupingSeparator == '.') COMMA_POINT else COMMA_SPACE
            } else {
                if (s.groupingSeparator == '\'' || s.groupingSeparator == '\u2019') POINT_APOSTROPHE else POINT_COMMA
            }
        }
    }
}
