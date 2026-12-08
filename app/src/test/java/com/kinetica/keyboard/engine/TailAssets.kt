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


package com.kinetica.keyboard.engine

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap

/**
 * The tails probes and goldens decode with, as the keyboard loads them: `<lang>_tail.txt` where the
 * language ships one. `KINETICA_TAILS=off` decodes every list alone; `KINETICA_TAIL_<lang>=<path>` reads
 * another file, `none` no tail.
 */
object TailAssets {

    fun path(lang: String): Path? {
        if (System.getenv("KINETICA_TAILS") == "off") return null
        val own = System.getenv("KINETICA_TAIL_$lang")
        if (own == "none") return null
        if (own != null) return Paths.get(own)
        return listOf(
            Paths.get("src/main/assets/dictionaries/${lang}_tail.txt"),
            Paths.get("app/src/main/assets/dictionaries/${lang}_tail.txt"),
        ).firstOrNull { Files.exists(it) }
    }

    /** [lang]'s tail as a predictor on [g], its candidates stamped [language] as its list's are. */
    fun predictor(
        lang: String,
        g: KeyboardGeometry?,
        language: String = lang,
        personalCounts: Map<String, Int> = emptyMap(),
        blocked: Set<String> = emptySet(),
    ): WordPredictor? {
        val p = path(lang) ?: return null
        val d = loaded.getOrPut(p to blocked) { Files.newBufferedReader(p).use { DictionaryLoader.load(it, blocked = blocked) } }
        return WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, personalCounts, language = language)
    }

    /** A tail is read once per file and blocked set; each predictor keeps its own matcher. */
    private val loaded = ConcurrentHashMap<Pair<Path, Set<String>>, LoadedDictionary>()
}
