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

package com.kinetica.keyboard.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface NextPassDao {
    // Two statements, not an upsert, for the reason UserBigramDao gives (SQLite 3.18 on API 26).
    @Query(
        "INSERT OR IGNORE INTO next_passes (prev, next, lang, passes, updatedAt) " +
            "VALUES (:prev, :next, :lang, 0, :now)",
    )
    fun insertIfAbsent(prev: String, next: String, lang: String, now: Long)

    @Query(
        "UPDATE next_passes SET passes = MIN(:max, passes + 1), updatedAt = :now " +
            "WHERE prev = :prev AND next = :next AND lang = :lang",
    )
    fun addPass(prev: String, next: String, lang: String, max: Int, now: Long)

    /** One more pass, at most [max]. */
    @Transaction
    fun pass(prev: String, next: String, lang: String, max: Int, now: Long) {
        insertIfAbsent(prev, next, lang, now)
        addPass(prev, next, lang, max, now)
    }

    /** The pair was typed: its passes go, in every language. */
    @Query("DELETE FROM next_passes WHERE prev = :prev AND next = :next")
    fun clear(prev: String, next: String)

    @Query("SELECT * FROM next_passes WHERE lang = :lang ORDER BY updatedAt DESC LIMIT :limit")
    fun recent(lang: String, limit: Int): List<NextPass>

    /** Reset with the learned phrases of one language. */
    @Query("DELETE FROM next_passes WHERE lang = :lang")
    fun clearLanguage(lang: String)
}
