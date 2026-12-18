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
import com.kinetica.keyboard.engine.KineticaConstants

/**
 * Ordering and classification for the per-word personal-dictionary list.
 *
 * Pure so it can be tested; the activity around it is Android-only.
 *
 * A learned word can be harmful: a misfire gets committed, learned, and then wins the same
 * gesture again ("cuñado" at 6, Italian "sonore" in the Spanish rows, "quinndi", "qd"). This
 * screen removes one word without resetting the language.
 */
object PersonalWordRows {

    /**
     * True when this row reaches the decoder. Counts below
     * [KineticaConstants.PERSONAL_MERGE_MIN_COUNT] are recorded but never merged into the trie,
     * and a de-reinforced row sits at 0 while still existing.
     *
     * Shown in the UI because it is invisible otherwise: a count-1 row cannot cause a bad decode,
     * and a count-0 row is already inert.
     */
    fun isInDecode(count: Int): Boolean = count >= KineticaConstants.PERSONAL_MERGE_MIN_COUNT

    /** What a row's count means, for its label (the old one said only "merge floor"). */
    enum class RowState { SUGGESTED, BELOW_FLOOR, TAKEN_BACK }

    fun rowState(count: Int): RowState = when {
        isInDecode(count) -> RowState.SUGGESTED
        count > 0 -> RowState.BELOW_FLOOR
        else -> RowState.TAKEN_BACK
    }

    /**
     * Highest count first, then alphabetical.
     *
     * Not the DAO's alphabetical order: the word being hunted is the one distorting the ranking,
     * and count measures influence (`PERSONAL_BOOST * ln(1 + count)`). Alphabetical order hides a
     * self-reinforced misfire among harmless rows.
     */
    fun sortedForDisplay(rows: List<Pair<String, Int>>): List<Pair<String, Int>> =
        rows.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })

    /** The list's orders, in the order the picker shows them. [MOST_USED] first: it finds a misfire. */
    enum class Order { MOST_USED, A_TO_Z, ADDED, USED }

    /**
     * One learned word: its shown spelling, its count, when it was first learned and last learned,
     * and the capital spelling stored for it, settled or not (null when it has none).
     */
    data class Row(
        val word: String,
        val count: Int,
        val addedAt: Long,
        val usedAt: Long,
        val capital: String? = null,
        /** The list row of the word's key, for a list word reweighted; 0 for none. */
        val rank: Int = 0,
        /** The tail row of the word's key, when the list lacks it; 0 for none. */
        val tailRank: Int = 0,
        /** The votes on [capital]; [KineticaConstants.CASE_VOTES_LOCKED] for a case set by hand. */
        val caseVotes: Int = 0,
        /** The bundled list holds the word lowercase, so its capital has the higher bar to lead. */
        val listLowercase: Boolean = false,
        /** The list's or tail's only spelling of the word, a capital ([listCapital]); null for none. */
        val listCapital: String? = null,
    )

    /**
     * The rows that hold a stored capital, each shown by it. Unsettled ones too: a capital
     * learned from a few sentence starts is the one to clean, and it may settle later. A lowercase
     * set by hand is no capital.
     */
    fun capitalsOnly(rows: List<Row>): List<Row> =
        rows.mapNotNull { row -> row.capital?.takeIf(::hasCapital)?.let { row.copy(word = it) } }

    private fun hasCapital(s: String): Boolean = s != s.lowercase()

    /**
     * The spelling [row]'s word is written with, as the load places it: a leading learned case
     * (a lowercase set by hand too), the lowercase under a second capital, else the list's own
     * capital for a word it holds only capitalized (`Paris`), else the word.
     */
    fun written(row: Row): String {
        val key = row.word.lowercase()
        val case = row.capital?.takeIf { it.lowercase() == key }?.let { LearnedCase(it, row.caseVotes) }
        val tier = case?.tier(row.listLowercase) ?: CapitalTier.NONE
        return when {
            case != null && tier == CapitalTier.LEADS -> case.display
            tier == CapitalTier.SECOND -> key
            else -> row.listCapital ?: row.word
        }
    }

    /** Whether the user set [row]'s case by hand: votes no longer move it. */
    fun caseLocked(row: Row): Boolean = row.caseVotes == KineticaConstants.CASE_VOTES_LOCKED

    /** [row] shown by the spelling it is written with ([written]). */
    fun shown(row: Row): Row = row.copy(word = written(row))

    /**
     * The case button's mark, `Aa` or `aa`, read off the spelling the row shows, so a tap flips
     * what is on screen: [shown] in the lists, the stored capital under Capitals only. Null for a
     * word whose letters have no case.
     */
    fun caseMark(row: Row): String? = when {
        row.word.none { it.isUpperCase() || it.isLowerCase() } -> null
        hasCapital(row.word) -> CASE_MARK_CAPITAL
        else -> CASE_MARK_LOWER
    }

    /**
     * The spelling a tap on [row]'s case button writes, locked: lowercase when the row shows a
     * capital, else the stored capital (`GitHub` kept), the list's own (`iPhone`), or the word with
     * its first letter capitalized.
     */
    fun caseToggle(row: Row): String {
        val key = row.word.lowercase()
        if (hasCapital(row.word)) return key
        return row.capital?.takeIf(::hasCapital) ?: row.listCapital ?: key.replaceFirstChar { it.titlecase() }
    }

    /**
     * The list's own capital for [key] when the list holds the word only capitalized (`Paris`,
     * a German noun), which the load writes for it; null when the list holds it lowercase.
     */
    fun listCapital(key: String, spellings: List<String>): String? =
        if (key in spellings) null else spellings.firstOrNull { it != key && it.lowercase() == key }

    const val CASE_MARK_CAPITAL = "Aa"
    const val CASE_MARK_LOWER = "aa"

    /**
     * [rows] in [order]: [Order.MOST_USED] as [sortedForDisplay]; [Order.ADDED] and [Order.USED] the
     * newest first, to review what was learned lately. Ties go alphabetical in every order, so the list
     * never reshuffles between two opens.
     */
    fun ordered(rows: List<Row>, order: Order): List<Row> {
        val byWord = compareBy<Row> { it.word }
        return when (order) {
            Order.MOST_USED -> rows.sortedWith(compareByDescending<Row> { it.count }.then(byWord))
            Order.A_TO_Z -> rows.sortedWith(byWord)
            Order.ADDED -> rows.sortedWith(compareByDescending<Row> { it.addedAt }.then(byWord))
            Order.USED -> rows.sortedWith(compareByDescending<Row> { it.usedAt }.then(byWord))
        }
    }

    /** The date a row shows in [order]: none for the count and word orders, or for a row with no date. */
    fun shownDate(row: Row, order: Order): Long? = when (order) {
        Order.ADDED -> row.addedAt.takeIf { it > 0 }
        Order.USED -> row.usedAt.takeIf { it > 0 }
        else -> null
    }

    /**
     * Rows of [rows] whose word contains [query], in the order [rows] already has: count order,
     * so the most influential row stays first, as [sortedForDisplay] intends.
     *
     * Matching folds accents and case through [AccentFolder], the decoder's fold, so "perche"
     * finds "perché". A blank or whitespace-only query, which the field produces mid-edit, is the
     * whole list.
     *
     * Substring, not prefix: the words worth hunting are the ones remembered partially, and a
     * linear scan per keystroke is cheap at this size (the caller holds every row in memory).
     */
    fun filtered(rows: List<Pair<String, Int>>, query: String): List<Pair<String, Int>> =
        WordListRows.filtered(rows, query) { it.first }

    /**
     * Which of [shown] carry a tick, given the set of ticked WORDS.
     *
     * The selection is held as words, not list positions: a position is in the filtered list, so
     * after the query changes position 0 is a different word, and reading positions back would
     * delete whatever moved under the tick. The test
     * `tappingAFilteredRowResolvesToTheWordUnderTheFinger` pins the same defect for a single tap.
     *
     * Ticks on words the query hides are kept, so a user can filter, tick, filter again, tick
     * more, and delete the lot in one action.
     */
    fun checkedPositions(shown: List<Pair<String, Int>>, checked: Set<String>): List<Int> =
        WordListRows.checkedPositions(shown, checked) { it.first }

    /**
     * The words a batch delete should remove: everything ticked, in the order [rows] holds,
     * and nothing that is not a row.
     *
     * Filtered through [rows], not returned as the raw tick set, because a tick can outlive its
     * row (the list is rebuilt after every delete), and asking the DAO to drop a missing word is
     * a silent no-op.
     */
    fun wordsToDelete(rows: List<Pair<String, Int>>, checked: Set<String>): List<String> =
        WordListRows.ticked(rows, checked) { it.first }
}
