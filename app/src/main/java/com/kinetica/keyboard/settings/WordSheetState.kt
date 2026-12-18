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

import com.kinetica.keyboard.engine.DictionaryLoader.CapitalTier
import com.kinetica.keyboard.engine.DictionaryLoader.LearnedCase
import com.kinetica.keyboard.engine.DictionaryLoader.ListHit
import com.kinetica.keyboard.ime.learnable

/**
 * What the word sheet says about one word in one language, and what it offers to do. Pure: the
 * activity reads the lists and the database on a background thread and draws this.
 *
 * Every write it offers goes through [WordWrites]: an add raises a count and never lowers it, so a
 * lower weight is Forget, which sends a list word back to the list's own weight.
 */
internal object WordSheetState {

    /** What was read for the word: its list and tail rows, its learned row, its block. */
    data class Input(
        val typed: String,
        val list: ListHit?,
        val tail: ListHit?,
        val imported: Boolean,
        /** The learned count, null with no row. */
        val count: Int?,
        val capital: String?,
        val capitalVotes: Int,
        val blocked: Boolean,
    )

    enum class Where { LIST, TAIL, NONE }

    enum class Offer { ADD, CAPITAL, LOWERCASE, FORGET, BLOCK, UNBLOCK }

    data class State(
        /** The lowercase key every row is stored by. */
        val word: String,
        /** The spelling typed, when it carries a capital the row could take. */
        val typedCapital: String?,
        /** The spelling the keyboard writes the word with, as the Learned words row shows it. */
        val written: String,
        /** The capital [Offer.CAPITAL] writes: the typed one, else the stored, the list's, or a first capital. */
        val capitalTarget: String?,
        /** The case was set by hand: votes no longer move it. */
        val caseLocked: Boolean,
        val learnable: Boolean,
        val where: Where,
        /** The list or tail row the key is on, and its spellings; 0 and none for [Where.NONE]. */
        val rank: Int,
        val spellings: List<String>,
        val imported: Boolean,
        val count: Int?,
        val rowState: PersonalWordRows.RowState?,
        val capital: String?,
        val capitalSettled: Boolean,
        val blocked: Boolean,
        val offers: Set<Offer>,
    )

    fun of(input: Input): State? {
        val spelled = input.typed.trim()
        if (spelled.isEmpty()) return null
        val word = spelled.lowercase()
        val ok = learnable(word)
        val where = when {
            input.list != null -> Where.LIST
            input.tail != null -> Where.TAIL
            else -> Where.NONE
        }
        val hit = input.list ?: input.tail
        // A lowercase set by hand is stored as the case, but it is no capital.
        val capital = input.capital?.takeIf { it != it.lowercase() }
        val listWord = input.list?.spellings?.contains(word) == true
        val settled = capital != null && LearnedCase(capital, input.capitalVotes).tier(listWord) == CapitalTier.LEADS
        val typedCapital = spelled.takeIf { it != word }
        // As the row on Learned words reads it, so the sheet and the row's case button agree.
        val listCapital = input.list?.let { PersonalWordRows.listCapital(word, it.spellings) }
            ?: input.tail?.takeIf { input.list == null }?.let { PersonalWordRows.listCapital(word, it.spellings) }
        val row = PersonalWordRows.Row(
            word, input.count ?: 0, 0L, 0L,
            capital = input.capital, caseVotes = input.capitalVotes, listLowercase = listWord, listCapital = listCapital,
        )
        val written = PersonalWordRows.written(row)
        val writtenCapital = written != written.lowercase()
        // The typed capital where it is not already written, else on a word written lowercase the
        // one its case button would take: a word opened from its row has a capital to offer too.
        val capitalTarget = typedCapital?.takeIf { it != written }
            ?: if (writtenCapital) null else PersonalWordRows.caseToggle(row).takeIf { it != it.lowercase() }
        val offers = LinkedHashSet<Offer>()
        if (ok && !input.blocked) {
            offers.add(Offer.ADD)
            if (capitalTarget != null) offers.add(Offer.CAPITAL)
        }
        // A word with no row takes one to hold its lowercase, as an add would.
        if (writtenCapital && (input.count != null || (ok && !input.blocked))) offers.add(Offer.LOWERCASE)
        if (input.count != null) offers.add(Offer.FORGET)
        offers.add(if (input.blocked) Offer.UNBLOCK else Offer.BLOCK)
        return State(
            word = word,
            typedCapital = typedCapital,
            written = written,
            capitalTarget = capitalTarget,
            caseLocked = PersonalWordRows.caseLocked(row),
            learnable = ok,
            where = where,
            rank = hit?.rank ?: 0,
            spellings = hit?.spellings.orEmpty(),
            imported = input.imported && where == Where.LIST,
            count = input.count,
            rowState = input.count?.let(PersonalWordRows::rowState),
            capital = capital,
            capitalSettled = settled,
            blocked = input.blocked,
            offers = offers,
        )
    }

    /**
     * The count an Add or a capital writes: what the field asks, or for a capital the row's own
     * count (the floor with no row), so taking a capital never moves the weight.
     */
    fun capitalCount(count: Int?): Int = maxOf(count ?: 0, LearnedWordAdd.DEFAULT_COUNT)
}
