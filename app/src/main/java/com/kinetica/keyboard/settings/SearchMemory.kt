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

/**
 * What the settings search keeps across a result opened from it: the query, the depth of the
 * screen stack the search ran over and the depth the result opened at. Back from the result's
 * screen goes back to the results, the query still in the field. Pure, so the rules have a test.
 */
internal class SearchMemory(
    query: String = "",
    searchDepth: Int = NONE,
    resultDepth: Int = NONE,
) {
    var query: String = query
        private set
    var searchDepth: Int = searchDepth
        private set
    var resultDepth: Int = resultDepth
        private set

    /** The field's text changed. A collapse blanks the field on its way out: that is no query typed. */
    fun typed(text: String, collapsing: Boolean) {
        if (!collapsing) query = text
    }

    /** A result was opened from a search over the stack at [searchAt], its screen at [resultAt]. */
    fun opened(searchAt: Int, resultAt: Int) {
        searchDepth = searchAt
        resultDepth = resultAt
    }

    /** Whether Back at stack depth [depth] goes back to the results instead of up a screen. */
    fun backReturns(depth: Int): Boolean = query.isNotBlank() && resultDepth != NONE && depth == resultDepth

    /** The screen to pop to on the way back to the results: the search's own, never below the top. */
    fun returnDepth(depth: Int): Int = if (searchDepth in 0..depth) searchDepth else depth

    /** Back went to the results: the next Back is Back again. */
    fun settle() {
        searchDepth = NONE
        resultDepth = NONE
    }

    internal companion object {
        const val NONE = -1
    }
}
