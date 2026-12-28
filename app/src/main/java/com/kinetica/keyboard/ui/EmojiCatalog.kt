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
 * A bundled set: the emoji from `assets/emoji/emoji.tsv`, the text symbols from `symbols.tsv`
 * and `symbols_more.tsv` (all by `tools/generate_emoji.py`), or the hand-written `kaomoji.tsv`. Pure, so the parser
 * and the search run against the real assets on the JVM, where `org.json` is a stub.
 */
class EmojiCatalog(val groups: List<Group>) {

    /**
     * [index] is the emoji's line among all emoji in the file, the line of its search words.
     * [toned] is its light skin tone form, null when it takes no tone ([EmojiTone]).
     */
    class Entry(val ch: String, val name: String, val index: Int, val toned: String? = null)

    /** [columns] cells to a grid row: eight emoji, three kaomoji, which run wide. */
    class Group(val name: String, val icon: String, val entries: List<Entry>, val columns: Int = COLUMNS) {
        /**
         * Cells of text, not of one glyph: smaller, and cut with a mark when longer than the cell. An emoji is
         * never cut: at a large font size it is wider than its cell, and the mark alone was left of it.
         */
        val wide: Boolean get() = columns < COLUMNS
    }

    /**
     * One emoji's search words in one language, folded: [hand] written for this project,
     * [name] from the CLDR name, [other] the rest of the CLDR keywords. [whole] holds the name,
     * keywords and hand words that are one word as written: the bar's lookup ([EmojiForWord]).
     */
    class Words(
        val hand: List<String>,
        val name: List<String>,
        val other: List<String>,
        val whole: List<String> = emptyList(),
    )

    val entries: List<Entry> = groups.flatMap { it.entries }

    /** Every entry's text, for the panes to tell which set a recorded pick came from. */
    val texts: Set<String> by lazy { entries.mapTo(HashSet()) { it.ch } }

    private val plainTexts: Set<String> by lazy { entries.mapTo(HashSet()) { plain(it.ch) } }

    /**
     * Whether [text] is one of this set's emoji, toned or not, with or without its emoji selector:
     * a pick recorded from another set of forms is still that emoji.
     */
    fun holdsEmoji(text: String): Boolean = plain(text) in plainTexts

    /**
     * Search words from the set's own lines, for a set with no `kw_<lang>.tsv`: the name field,
     * then the group's name, so `happy` finds the whole Happy tab. In the keyword tier, the
     * lowest: beside the emoji a kaomoji's `smile` must not outrank the smiling faces.
     * Indexed by [Entry.index]; a line the font could not draw keeps an empty slot.
     */
    fun ownWords(): List<Words> {
        val out = ArrayList<Words>()
        for (g in groups) {
            val group = fold(g.name)
            for (e in g.entries) {
                while (out.size <= e.index) out.add(NONE)
                out[e.index] = Words(emptyList(), emptyList(), (fold(e.name) + group).distinct())
            }
        }
        return out
    }

    /** The whole set as one tab, in its groups' order, then [more]'s: kaomoji or symbols beside the emoji tabs. */
    fun folded(name: String, icon: String, more: EmojiCatalog? = null): Group? {
        val all = entries + more?.entries.orEmpty()
        return if (all.isEmpty()) null else Group(name, icon, all, groups.firstOrNull()?.columns ?: COLUMNS)
    }

    companion object {
        private const val GROUP_MARK = '@'

        /** The emoji grid's width, and any set's that names none. */
        const val COLUMNS = 8

        private val NONE = Words(emptyList(), emptyList(), emptyList())

        private val WORD_SPLIT = Regex("[\\s\\p{Punct}\\p{IsPunctuation}]+")

        private fun fold(text: String): List<String> =
            AccentFolder.foldText(text.lowercase()).split(WORD_SPLIT).filter { it.isNotEmpty() }.distinct()

        /**
         * [drawable] decides per emoji and per tab icon, so a set newer than the phone's font
         * loses what it cannot draw and a group left empty loses its tab. A group whose icon alone
         * is missing takes its first entry's: it still has something to show.
         */
        fun parse(lines: Sequence<String>, drawable: (String) -> Boolean = { true }): EmojiCatalog {
            val groups = ArrayList<Group>()
            var name = ""
            var icon = ""
            var columns = COLUMNS
            var entries = ArrayList<Entry>()
            var index = 0
            fun close() {
                if (entries.isNotEmpty()) groups.add(Group(name, if (drawable(icon)) icon else entries.first().ch, entries, columns))
                entries = ArrayList()
            }
            for (line in lines) {
                if (line.isEmpty()) continue
                val tab = line.indexOf('\t')
                if (tab < 0) continue
                if (line[0] == GROUP_MARK) {
                    close()
                    name = line.substring(1, tab)
                    val colTab = line.indexOf('\t', tab + 1)
                    icon = if (colTab < 0) line.substring(tab + 1) else line.substring(tab + 1, colTab)
                    columns = if (colTab < 0) COLUMNS else line.substring(colTab + 1).toIntOrNull()?.coerceIn(1, COLUMNS) ?: COLUMNS
                    continue
                }
                val ch = line.substring(0, tab)
                val toneTab = line.indexOf('\t', tab + 1)
                val name = if (toneTab < 0) line.substring(tab + 1) else line.substring(tab + 1, toneTab)
                val toned = if (toneTab < 0) null else line.substring(toneTab + 1).ifEmpty { null }
                if (drawable(ch)) entries.add(Entry(ch, name, index, toned))
                index++
            }
            close()
            return EmojiCatalog(groups)
        }

        /**
         * Whether [text] drawn as text has a glyph for each character. A kaomoji is a run of
         * glyphs, and the font check answers a run that is no ligature false: asked whole, every
         * kaomoji and its tab went missing. Joiners, variation selectors and spaces draw nothing
         * of their own and are skipped.
         */
        fun drawsAsText(text: String, canDraw: (String) -> Boolean): Boolean {
            var i = 0
            var seen = false
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                if (cp == ZWJ || cp == ZWNJ || cp in VS_FIRST..VS_LAST || Character.getType(cp) == Character.SPACE_SEPARATOR.toInt()) continue
                if (!canDraw(String(Character.toChars(cp)))) return false
                seen = true
            }
            return seen
        }

        /** Three to a row, the width of a kaomoji's cell. Frequently used never shows fewer. */
        const val WIDE_COLUMNS = 3

        private const val LONG_COLUMNS = 2
        private const val WIDE_MAX = 12

        /**
         * The user's own entries, text to search words, as a set of one tab named [name]. Not asked
         * of the font: they typed them, and a missing one would look lost. The cells fit the longest
         * entry. The text joins the search words, so `uwu` finds itself with no words given.
         */
        fun own(name: String, icon: String, texts: List<Pair<String, String>>): EmojiCatalog {
            if (texts.isEmpty()) return EmojiCatalog(emptyList())
            val longest = texts.maxOf { (text, _) -> text.codePoints().filter { it !in VS_FIRST..VS_LAST }.count() }
            val columns = when {
                longest <= 2 -> COLUMNS
                longest <= WIDE_MAX -> WIDE_COLUMNS
                else -> LONG_COLUMNS
            }
            return EmojiCatalog(listOf(Group(name, icon, texts.mapIndexed { i, (text, words) -> Entry(text, "$words $text", i) }, columns)))
        }

        private fun plain(text: String): String = EmojiTone.without(text).replace(EMOJI_SELECTOR, "")

        private const val EMOJI_SELECTOR = "\uFE0F"
        private const val ZWJ = 0x200D
        private const val ZWNJ = 0x200C
        private const val VS_FIRST = 0xFE00
        private const val VS_LAST = 0xFE0F

        /** One [Words] per emoji line of `kw_<lang>.tsv`, folded once here, not per keystroke. */
        fun parseWords(lines: Sequence<String>): List<Words> =
            lines.filter { it.isNotEmpty() }.map { line ->
                val f = line.split('\t')
                Words(fields(f, 0), fields(f, 1), fields(f, 2), fields(f, 3))
            }.toList()

        private fun fields(f: List<String>, i: Int): List<String> {
            val s = f.getOrNull(i) ?: return emptyList()
            if (s.isEmpty()) return emptyList()
            return s.split(' ').filter { it.isNotEmpty() }.map { AccentFolder.fold(it.lowercase()) }
        }
    }
}
