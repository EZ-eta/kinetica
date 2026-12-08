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

import java.io.BufferedReader
import java.util.PriorityQueue

/**
 * On-device port of `tools/generate_assets.py --merge-aosp`: merges an AOSP
 * LatinIME `wordlist.combined` file (HeliBoard/OpenBoard mirror format) into
 * the primary wordlist. Runs once at import time; the result is written to
 * app-internal storage and loaded instead of the bundled asset.
 */
object DictionaryMerger {

    // Mirror of the generator's per-language word shapes (WORD_RE in tools/generate_assets.py).
    // A language missing here silently loses its accented words from an AOSP import, so every
    // registered language needs an entry (ADDING_A_LANGUAGE.md §4); unknown codes fall back to the
    // plain ASCII shape.
    private val WORD_RES = mapOf(
        "en" to Regex("^[a-z]+(?:'[a-z]+)*$"),
        "it" to Regex("^[a-zàèéìíîòóùú]+(?:'[a-zàèéìíîòóùú]+)*$"),
        "es" to Regex("^[a-záéíóúüñ]+(?:'[a-záéíóúüñ]+)*$"),
        "pl" to Regex("^[a-ząćęłńóśźż]+(?:'[a-ząćęłńóśźż]+)*$"),
        "cs" to Regex("^[a-záčďéěíňóřšťúůýž]+(?:'[a-záčďéěíňóřšťúůýž]+)*$"),
        "nl" to Regex("^[a-zäëïöüáéíóúè]+(?:'[a-zäëïöüáéíóúè]+)*$"),
        "de" to Regex("^[a-zäöüß]+(?:'[a-zäöüß]+)*$"),
        "fr" to Regex("^[a-zàâäçéèêëîïôöùûüÿœæ]+(?:'[a-zàâäçéèêëîïôöùûüÿœæ]+)*$"),
        "no" to Regex("^[a-zæøåé]+(?:'[a-zæøåé]+)*$"),
        "ro" to Regex("^[a-zăâîșț]+(?:'[a-zăâîșț]+)*$"),
        "pt" to Regex("^[a-záâãàçéêíóôõúü]+(?:'[a-záâãàçéêíóôõúü]+)*$"),
        "pt_pt" to Regex("^[a-záâãàçéêíóôõúü]+(?:'[a-záâãàçéêíóôõúü]+)*$"),
        "ru" to Regex("^[а-яё]+$"),
        "he" to Regex("^[\u05D0-\u05EA]+(?:'[\u05D0-\u05EA]+)*$"),
        "ar" to Regex("^[\u0621-\u063A\u0641-\u064A\u0671]+$"),
        "uk" to Regex("^[абвгґдеєжзиіїйклмнопрстуфхцчшщьюя]+(?:'[абвгґдеєжзиіїйклмнопрстуфхцчшщьюя]+)*$"),
    )

    /** The generator caps at 20 even though the engine trie accepts 24. */
    private const val MAX_WORD_LEN = 20

    private val AOSP_WORD = Regex("\\bword=([^,]+),f=(\\d+)")

    class MergeResult(
        /** Full merged list, sorted by count descending. */
        val rows: List<Pair<String, Int>>,
        /** How many words the AOSP list contributed beyond the primary. */
        val added: Int,
        /** How many parsable word lines the AOSP file contained. */
        val aospParsed: Int,
        /** Words that passed every filter but fell past the cap, the weakest first. */
        val dropped: Int = 0,
    )

    /** One addition in waiting; [seq] keeps file order on ties and in the output. */
    private class Addition(val word: String, val count: Int, val seq: Int)

    fun wordPattern(lang: String): Regex = WORD_RES[lang] ?: WORD_RES.getValue("en")

    /** Whether [word] is a key of [keys] written without the accents every spelling in [spellings] has. */
    internal fun leavesAccentsOff(word: String, spellings: Set<String>, keys: Set<String>): Boolean =
        AccentFolder.fold(word) == word && word !in spellings && word in keys

    /** Primary wordlist lines of "word&lt;TAB&gt;count"; invalid lines skipped. */
    fun readPrimary(reader: BufferedReader): List<Pair<String, Int>> {
        val rows = ArrayList<Pair<String, Int>>(50_000)
        reader.forEachLine { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEachLine
            val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@forEachLine
            rows.add(line.substring(0, tab) to count)
        }
        return rows
    }

    /**
     * Merges [aosp] (wordlist.combined lines) into [primary]. AOSP stores
     * log-quantized frequencies f in 0..255; they de-quantize onto the
     * primary raw-count scale via count = M^(f/255) (the inverse of the
     * quantizer, M = max primary count) so merged words rank sensibly
     * against OpenSubtitles counts. Abbreviations and possibly-offensive
     * entries are dropped: they would surface in suggestions with no way to
     * filter them later.
     *
     * At most [maxAdded] words are added, the most frequent, whatever the file's order: an
     * uncapped list ran the keyboard out of memory at every start. A bounded heap holds them, so
     * the merge's own memory stays bounded by the cap, not by the file.
     */
    fun merge(
        primary: List<Pair<String, Int>>,
        aosp: BufferedReader,
        lang: String,
        maxAdded: Int = KineticaConstants.IMPORT_MAX_ADDED_ROWS,
    ): MergeResult {
        val wordRe = wordPattern(lang)
        val primaryWords = HashSet<String>(primary.size * 2)
        val primarySpellings = HashSet<String>(primary.size * 2)
        val primaryKeys = HashSet<String>(primary.size * 2)
        var maxCount = 1
        for ((w, c) in primary) {
            primaryWords.add(w)
            primarySpellings.add(w.lowercase())
            primaryKeys.add(AccentFolder.fold(w))
            if (c > maxCount) maxCount = c
        }

        // The weakest addition at the head: lowest count, then the latest seen.
        val kept = PriorityQueue<Addition>(compareBy<Addition>({ it.count }, { -it.seq }))
        var seq = 0
        var dropped = 0
        var parsed = 0
        aosp.forEachLine { raw ->
            val line = raw.trim()
            if (!line.startsWith("word=")) return@forEachLine
            if (line.contains("abbreviation") || line.contains("possibly_offensive=true")) {
                return@forEachLine
            }
            val m = AOSP_WORD.find(line) ?: return@forEachLine
            parsed++
            val word = m.groupValues[1].lowercase()
            val f = m.groupValues[2].toIntOrNull() ?: return@forEachLine
            if (word in primaryWords) return@forEachLine
            if (word.length > MAX_WORD_LEN || !wordRe.matches(word)) return@forEachLine
            // AOSP's Italian list carries `perche` and `cosi`: a plain spelling of a word the
            // bundled list holds only with its accents would bring back pseudo-words the bundled
            // lists drop.
            if (leavesAccentsOff(word, primarySpellings, primaryKeys)) return@forEachLine
            val count = Math.max(
                1.0,
                Math.pow(maxCount.toDouble(), f.coerceIn(0, 255) / 255.0),
            ).toInt()
            primaryWords.add(word)
            val next = Addition(word, count, seq++)
            when {
                kept.size < maxAdded -> kept.add(next)
                // A tie keeps the word seen first.
                maxAdded > 0 && count > kept.peek().count -> {
                    kept.poll()
                    kept.add(next)
                    dropped++
                }
                else -> dropped++
            }
        }
        // File order among the added words, as before the cap, so an uncapped merge writes the
        // same file.
        val merged = kept.sortedBy { it.seq }.map { it.word to it.count }
        val rows = (primary + merged).sortedByDescending { it.second }
        return MergeResult(rows, merged.size, parsed, dropped)
    }
}
