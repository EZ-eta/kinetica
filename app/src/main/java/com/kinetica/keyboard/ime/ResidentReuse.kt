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

package com.kinetica.keyboard.ime

import com.kinetica.keyboard.engine.DictionaryLoader

/**
 * The residents a reload keeps: one whose load inputs are the ones it was built from is reused as
 * built, so a learn in one language rebuilds that language alone. The same inputs build the same
 * trie, forms and pairs, so decodes are unchanged; the reload's peak drops by the lists not rebuilt.
 *
 * Load threads read, the main thread writes at install: one volatile snapshot, never mutated.
 */
internal class ResidentReuse<D : Any> {

    /**
     * What every resident shares; any change rebuilds them all. Not the dictionary generation:
     * every Learned-words edit bumps it, an added word included, and the inputs below tell those
     * apart. [lists] stamps each resident's list, `bundled` or the import's size and time.
     */
    data class Scope(
        val language: String,
        val mode: String,
        val enabled: List<String>,
        val phrases: Boolean,
        val strokes: Boolean,
        val british: Boolean,
        val lists: Map<String, String>,
    )

    /** The arguments one resident's list is built from, and whether its import was opened. */
    data class Inputs(
        val lang: String,
        val opened: Boolean,
        val extraWords: List<Pair<String, Int>>,
        val blocked: Set<String>,
        val swaps: Map<String, String>,
        val cases: Map<String, DictionaryLoader.LearnedCase>,
    )

    /** A resident ready to install: [kept] when it is the installed one, reused. */
    class Taken<D : Any>(val inputs: Inputs, val built: D, val kept: Boolean)

    private class Installed<D : Any>(val scope: Scope, val byLang: Map<String, Taken<D>>)

    @Volatile private var installed: Installed<D>? = null

    /** The installed resident when [scope] and [inputs] are the ones it was built from, else [build]'s. */
    fun take(scope: Scope, inputs: Inputs, build: () -> D?): Taken<D>? {
        val have = installed?.takeIf { it.scope == scope }?.byLang?.get(inputs.lang)
        if (have != null && have.inputs == inputs) return Taken(inputs, have.built, kept = true)
        return build()?.let { Taken(inputs, it, kept = false) }
    }

    /**
     * The residents an install put in replace the last set: a language that left is not
     * kept. Main thread, only once an install has gone in; a dropped or held load changes nothing.
     */
    fun installed(scope: Scope, residents: List<Taken<D>>) {
        installed = Installed(scope, residents.associateBy { it.inputs.lang })
    }

    /** The installed residents' languages. */
    fun languages(): Set<String> = installed?.byLang?.keys.orEmpty()

    companion object {
        /** Every tail's scope: no setting changes how a tail is built, so a setting reload keeps it. */
        val TAIL_SCOPE = Scope("", "tail", emptyList(), false, false, false, emptyMap())

        /** A tail's inputs: [list]'s language and blocked set. Learned words and capitals go into the list. */
        fun tailInputs(list: Inputs) = Inputs(list.lang, false, emptyList(), list.blocked, emptyMap(), emptyMap())
    }
}
