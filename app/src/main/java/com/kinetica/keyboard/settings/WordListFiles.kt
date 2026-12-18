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

import android.content.Context
import com.kinetica.keyboard.data.DictionaryStore
import com.kinetica.keyboard.data.ImportGuard
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.KineticaConstants
import java.io.BufferedReader
import java.io.IOException

/**
 * The lists the keyboard loads for a language, read for the word screens: the import when the
 * load would open it, else the bundled list; the tail only with no import, as the load builds it.
 * Off the main thread only: a list is 50 000 rows and a tail 100 000.
 */
internal object WordListFiles {

    /** Whether the load opens [lang]'s import: the rule `ResidentDictionaries.importInUse` keeps. */
    fun importInUse(context: Context, lang: String): Boolean {
        val file = DictionaryStore.wordlistOverride(context, lang)
        return ImportGuard.opensImport(
            file.exists(), DictionaryStore.failure(context, lang),
            DictionaryStore.readInfo(context, lang)?.added, KineticaConstants.IMPORT_MAX_ADDED_ROWS,
        )
    }

    /** [words]' keys in [lang]'s list, by key; none when the list cannot be read. */
    fun listHits(context: Context, lang: String, words: Collection<String>, imported: Boolean): Map<String, DictionaryLoader.ListHit> =
        read(words) {
            if (imported) {
                DictionaryStore.wordlistOverride(context, lang).bufferedReader()
            } else {
                context.assets.open("dictionaries/${lang}_wordlist.txt").bufferedReader()
            }
        }

    /** [words]' keys in [lang]'s tail; none under an import or where no tail ships. */
    fun tailHits(context: Context, lang: String, words: Collection<String>, imported: Boolean): Map<String, DictionaryLoader.ListHit> =
        if (imported) emptyMap() else read(words) { context.assets.open("dictionaries/${lang}$TAIL_SUFFIX").bufferedReader() }

    private fun read(words: Collection<String>, open: () -> BufferedReader): Map<String, DictionaryLoader.ListHit> {
        if (words.isEmpty()) return emptyMap()
        return try {
            open().use { DictionaryLoader.listHits(it, words) }
        } catch (e: IOException) {
            emptyMap()
        }
    }

    // As the load names a tail (`ResidentDictionaries`); a language with none has no such asset.
    private const val TAIL_SUFFIX = "_tail.txt"
}
