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

package com.kinetica.keyboard.ui

/**
 * The emoji the bar offers for a typed word: a whole keyword or name only, as CLDR writes it, so
 * `you` from "thank you" offers nothing. Built once per language set, read with one hash lookup
 * at lift. Pure, so the rule is pinned on the real assets.
 */
object EmojiForWord {

    /** Cells the bar shows at most. */
    const val MAX = 2

    /**
     * A word among the first [STOP_RANK] of any enabled list offers nothing. CLDR keeps function
     * words as keywords (`you`, `at`, Italian `a`); 50 drops them in en, it, de and keeps `good`,
     * `yes`, `ok`, `grazie`, `danke`. 100 also lost those.
     */
    const val STOP_RANK = 50

    private const val HAND = 0
    private const val NAME = 1
    private const val KEYWORD = 2

    /**
     * Each folded whole word to its emoji: hand words first, then an emoji whose one-word name is
     * the word, then keywords, each in Unicode order. [langs] holds one list per language, each
     * indexed by [EmojiCatalog.Entry.index]; [stop] words are left out.
     */
    fun build(
        entries: List<EmojiCatalog.Entry>,
        langs: List<List<EmojiCatalog.Words>>,
        stop: Set<String>,
    ): Map<String, List<EmojiCatalog.Entry>> {
        val tiers = HashMap<String, HashMap<EmojiCatalog.Entry, Int>>()
        for (lang in langs) {
            for (e in entries) {
                val w = lang.getOrNull(e.index) ?: continue
                for (word in w.whole) {
                    if (word in stop) continue
                    val tier = when {
                        word in w.hand -> HAND
                        w.name.size == 1 && w.name[0] == word -> NAME
                        else -> KEYWORD
                    }
                    val at = tiers.getOrPut(word) { HashMap() }
                    val had = at[e]
                    if (had == null || tier < had) at[e] = tier
                }
            }
        }
        val out = HashMap<String, List<EmojiCatalog.Entry>>(tiers.size * 2)
        for ((word, at) in tiers) {
            out[word] = at.entries.sortedWith(compareBy({ it.value }, { it.key.index })).map { it.key }
        }
        return out
    }

    /** The first [STOP_RANK] words of a frequency list, `word count` lines, folded. */
    fun stopWords(list: Sequence<String>): Set<String> {
        val out = HashSet<String>()
        for (line in list.take(STOP_RANK)) {
            val token = line.substringBefore(' ').substringBefore('\t')
            out.addAll(EmojiSearch.words(token))
        }
        return out
    }

    /** Up to [max] emoji for [word]; nothing unless it folds to one word. */
    fun lookup(
        index: Map<String, List<EmojiCatalog.Entry>>,
        word: String,
        max: Int = MAX,
    ): List<EmojiCatalog.Entry> {
        val q = EmojiSearch.words(word)
        if (q.size != 1) return emptyList()
        return index[q[0]]?.take(max).orEmpty()
    }
}
