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

import com.kinetica.keyboard.engine.AccentFolder
import com.kinetica.keyboard.engine.DictionaryLoader.ListHit
import com.kinetica.keyboard.settings.PersonalWordRows.Row

/**
 * Learned words in two lists: new words, which no bundled list or tail holds, and list words the
 * user reweighted. One list put `the`, typed thousands of times, first among the words learning
 * added. Pure; the hits come from [WordListFiles] on a background thread.
 */
internal object LearnedSplit {

    class Split(val newWords: List<Row>, val reweighted: List<Row>)

    /**
     * [rows] split by whether [list] or [tail] holds the row's key, folded as the load folds:
     * `The`, an accent left off (`perche` under `perché`) and a tail word are list words. A
     * reweighted row carries its list row, or its tail row when only the tail holds it.
     */
    fun split(rows: List<Row>, list: Map<String, ListHit>, tail: Map<String, ListHit>): Split {
        val fresh = ArrayList<Row>()
        val reweighted = ArrayList<Row>()
        for (row in rows) {
            val key = AccentFolder.fold(row.word)
            val inList = list[key]
            val inTail = if (inList == null) tail[key] else null
            val lower = row.word.lowercase()
            when {
                inList != null -> reweighted.add(
                    row.copy(
                        rank = inList.rank,
                        listLowercase = lower in inList.spellings,
                        listCapital = PersonalWordRows.listCapital(lower, inList.spellings),
                    ),
                )
                inTail != null -> reweighted.add(row.copy(tailRank = inTail.rank, listCapital = PersonalWordRows.listCapital(lower, inTail.spellings)))
                else -> fresh.add(row)
            }
        }
        return Split(fresh, reweighted)
    }
}
