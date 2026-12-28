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

/**
 * The rules every word list on the Dictionary screen shares: search, ticks, and the block list's
 * orders. Pure, so the lists' behaviour is testable off the phone; [WordListDialog] draws them.
 *
 * A row is [PersonalWordRows.Row] for every list: a blocked word is a row with no count, dated by
 * when it was blocked.
 */
internal object WordListRows {

    /** The block list's orders, in the order the picker shows them. */
    enum class BlockedOrder { A_TO_Z, NEWEST }

    /** [rows] in [order]: [BlockedOrder.NEWEST] the latest block first, ties alphabetical. */
    fun orderedBlocked(rows: List<PersonalWordRows.Row>, order: BlockedOrder): List<PersonalWordRows.Row> {
        val byWord = compareBy<PersonalWordRows.Row> { it.word }
        return when (order) {
            BlockedOrder.A_TO_Z -> rows.sortedWith(byWord)
            BlockedOrder.NEWEST -> rows.sortedWith(compareByDescending<PersonalWordRows.Row> { it.addedAt }.then(byWord))
        }
    }

    /** The date a blocked row shows: its block date in [BlockedOrder.NEWEST] only. */
    fun shownBlockedDate(row: PersonalWordRows.Row, order: BlockedOrder): Long? =
        if (order == BlockedOrder.NEWEST) row.addedAt.takeIf { it > 0 } else null

    /**
     * Rows of [rows] whose word contains [query], in [rows]' own order. Accents and case fold
     * through [AccentFolder], the decoder's fold, so "perche" finds "perché"; a blank query is the
     * whole list. Substring, not prefix: a word worth hunting is often remembered in part.
     */
    fun <T> filtered(rows: List<T>, query: String, word: (T) -> String): List<T> {
        val q = AccentFolder.foldText(query.trim().lowercase())
        if (q.isEmpty()) return rows
        return rows.filter { AccentFolder.foldText(word(it).lowercase()).contains(q) }
    }

    /**
     * Which of [shown] carry a tick. Ticks are words, not positions: a position is in the
     * filtered list, so after the query changes it holds another word.
     */
    fun <T> checkedPositions(shown: List<T>, checked: Set<String>, word: (T) -> String): List<Int> =
        shown.indices.filter { word(shown[it]) in checked }

    /**
     * The ticked words a bulk action takes, in [rows]' order, and only words still in [rows]: a
     * tick can outlive its row, as the list is rebuilt after every write.
     */
    fun <T> ticked(rows: List<T>, checked: Set<String>, word: (T) -> String): List<String> =
        rows.map(word).filter { it in checked }
}
