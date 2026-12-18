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

import com.kinetica.keyboard.data.UserWordDao
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.ime.learnable

/**
 * A word added by hand on Learned words: its spelling as typed and a count. Pure apart from the
 * write, which goes through [UserWordDao.addTyped], so the screen's rules are testable off the phone.
 *
 * The count defaults to the merge floor, so the word is suggested at the next load instead of
 * waiting out the gate a commit must pass. A spelling with a capital is stored as the row's
 * settled capital, as an import writes one.
 */
internal object LearnedWordAdd {

    enum class Problem { BLANK, NOT_A_WORD, COUNT }

    /** A row to write: [word] the lowercase key, [display] the typed capital or null. */
    data class Add(val word: String, val display: String?, val count: Int)

    /** The count field's text when nothing is typed there. */
    val DEFAULT_COUNT: Int = KineticaConstants.PERSONAL_MERGE_MIN_COUNT

    /** The add [typed] and [countText] ask for, or the problem shown under the field. */
    fun read(typed: String, countText: String): Pair<Add?, Problem?> {
        val spelled = typed.trim()
        if (spelled.isEmpty()) return null to Problem.BLANK
        val word = spelled.lowercase()
        if (!learnable(word)) return null to Problem.NOT_A_WORD
        val count = if (countText.isBlank()) DEFAULT_COUNT else countText.trim().toIntOrNull()
        if (count == null || count < 1) return null to Problem.COUNT
        return Add(word, spelled.takeIf { it != word }, count.coerceAtMost(BackupRun.MAX_IMPORT_COUNT)) to null
    }

    /** Writes [add] into [lang]: a count already higher is kept, a capital typed is set by hand, locked. */
    fun write(dao: UserWordDao, lang: String, add: Add, now: Long) {
        dao.addTyped(add.word, lang, add.count, add.display, KineticaConstants.CASE_VOTES_LOCKED, now)
    }
}
