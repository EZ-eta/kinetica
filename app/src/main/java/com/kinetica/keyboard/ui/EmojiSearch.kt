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

import com.kinetica.keyboard.engine.AccentFolder

/**
 * Ranks the emoji for a typed query. Pure, so the ranking is pinned by tests on the real assets.
 *
 * Every query word must start some word of the emoji's, in any searched language. A whole word
 * beats a prefix (`lol` finds the laughing faces before the lollipop); within each, a word the
 * project wrote beats a CLDR name word, which beats a CLDR keyword.
 */
object EmojiSearch {

    /** Cells in the panel's row: three screens of eight, enough to scroll a little. */
    const val RESULTS = 24

    private val SPLIT = Regex("[\\s\\p{Punct}\\p{IsPunctuation}]+")

    private const val HAND = 3
    private const val NAME = 2
    private const val OTHER = 1

    /** Added to a whole-word match, so the weakest whole word still beats the strongest prefix. */
    private const val WHOLE = 3

    /** The query as folded words: lowercase, accents off, punctuation dropped. */
    fun words(query: String): List<String> =
        AccentFolder.foldText(query.lowercase()).split(SPLIT).filter { it.isNotEmpty() }

    /**
     * One searched set: its [entries] and, per searched language, its words indexed by
     * [EmojiCatalog.Entry.index]. The emoji are one source, kaomoji, the common
     * symbols and the rest of them one each.
     */
    class Source(val entries: List<EmojiCatalog.Entry>, val words: List<List<EmojiCatalog.Words>>)

    /**
     * [words] holds one list per searched language, each indexed by [EmojiCatalog.Entry.index].
     * Ties go to the emoji this user picks more ([uses]), then the shorter name, the more
     * generic emoji (`red heart` before `heart with arrow`), then Unicode order. An emoji's uses
     * count its plain form and its form [shown] in the set skin tone, the one a pick records.
     */
    fun rank(
        query: String,
        entries: List<EmojiCatalog.Entry>,
        words: List<List<EmojiCatalog.Words>>,
        uses: Map<String, Int> = emptyMap(),
        limit: Int = RESULTS,
        shown: (EmojiCatalog.Entry) -> String = { it.ch },
    ): List<EmojiCatalog.Entry> = rank(query, listOf(Source(entries, words)), uses, limit, shown)

    /**
     * Every source ranked on one score, so a kaomoji whose word is whole beats an emoji whose
     * word only starts with the query. On an equal score the sources keep their order, before
     * the name's length: `cat` lists the cat emoji, then the cat kaomoji.
     */
    fun rank(
        query: String,
        sources: List<Source>,
        uses: Map<String, Int> = emptyMap(),
        limit: Int = RESULTS,
        shown: (EmojiCatalog.Entry) -> String = { it.ch },
    ): List<EmojiCatalog.Entry> {
        val q = words(query)
        if (q.isEmpty()) return emptyList()
        class Hit(val entry: EmojiCatalog.Entry, val source: Int, val score: Int, val nameSize: Int) {
            val used: Int = (uses[entry.ch] ?: 0) + shown(entry).let { if (it == entry.ch) 0 else uses[it] ?: 0 }
        }
        val hits = ArrayList<Hit>()
        for ((si, source) in sources.withIndex()) {
            for (e in source.entries) {
                var best = 0
                var nameSize = Int.MAX_VALUE
                for (lang in source.words) {
                    val w = lang.getOrNull(e.index) ?: continue
                    val s = score(q, w)
                    val size = nameSize(w)
                    if (s > best || (s == best && s > 0 && size < nameSize)) {
                        best = s
                        nameSize = size
                    }
                }
                if (best > 0) hits.add(Hit(e, si, best, nameSize))
            }
        }
        hits.sortWith(
            compareByDescending<Hit> { it.score }
                .thenByDescending { it.used }
                .thenBy { it.source }
                .thenBy { it.nameSize }
                .thenBy { it.entry.index },
        )
        return hits.take(limit).map { it.entry }
    }

    /**
     * The name's length for the generic-first tie. A set searched on its own lines has its words
     * in the keyword tier only, so there the whole list counts: `half` finds ½ before the circles
     * with a half black. Every emoji has a name, so its order is the one it had.
     */
    private fun nameSize(w: EmojiCatalog.Words): Int = if (w.name.isEmpty()) w.other.size else w.name.size

    /** Sum over the query words of each one's best match, or 0 when any word matches nothing. */
    private fun score(query: List<String>, w: EmojiCatalog.Words): Int {
        var total = 0
        for (q in query) {
            val s = maxOf(tier(q, w.hand, HAND), tier(q, w.name, NAME), tier(q, w.other, OTHER))
            if (s == 0) return 0
            total += s
        }
        return total
    }

    /** [field] plus [WHOLE] for a whole word, [field] for a word [q] only starts, 0 for none. */
    private fun tier(q: String, list: List<String>, field: Int): Int {
        var best = 0
        for (word in list) {
            if (word == q) return field + WHOLE
            if (word.startsWith(q)) best = field
        }
        return best
    }
}
