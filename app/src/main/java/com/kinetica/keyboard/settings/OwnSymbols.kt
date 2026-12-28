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
 * The kaomoji and symbols the user adds, in the order added, each with optional search words.
 *
 * One preference holds the list, so a backup, the copy kept before an import and the daily
 * backup carry it as they do any setting, and an import replaces it as it does the symbol rows.
 * Pure; the screen around it is [OwnSymbolsActivity].
 */
object OwnSymbols {

    /** A tap types [text]; the pane's search finds it by [words]. */
    data class Entry(val text: String, val words: String = "")

    /** Long enough for a row of small signs, short enough to stay one line of a cell. */
    const val MAX_LENGTH = 100

    enum class Problem { BLANK, TAKEN, TOO_LONG }

    /** A field's text as it is saved: one line, no space at either end. */
    fun clean(raw: String): String = raw.replace(BREAKS, " ").trim()

    /** What keeps [raw] from being saved over [editing] (null for a new entry), or null. */
    fun problem(entries: List<Entry>, raw: String, editing: Entry? = null): Problem? {
        val text = clean(raw)
        return when {
            text.isEmpty() -> Problem.BLANK
            text.length > MAX_LENGTH -> Problem.TOO_LONG
            entries.any { it.text == text && it.text != editing?.text } -> Problem.TAKEN
            else -> null
        }
    }

    /** [entries] with a new one last, or [editing] changed in its place. The caller has asked [problem]. */
    fun saved(entries: List<Entry>, editing: Entry?, text: String, words: String): List<Entry> {
        val entry = Entry(clean(text), clean(words))
        return if (editing == null) entries + entry else entries.map { if (it.text == editing.text) entry else it }
    }

    fun without(entries: List<Entry>, entry: Entry): List<Entry> = entries.filter { it.text != entry.text }

    /** One line, separators written out ([Backup.esc]): a backup drops a value holding a tab or a newline. */
    fun serialize(entries: List<Entry>): String =
        Backup.esc(entries.joinToString("\n") { "${clean(it.text)}\t${clean(it.words)}" })

    /** What [stored] holds; a line that names nothing, or repeats another, is left out. */
    fun parse(stored: String?): List<Entry> {
        if (stored.isNullOrEmpty()) return emptyList()
        return Backup.unesc(stored).split('\n')
            .map { line -> Entry(clean(line.substringBefore('\t')), clean(line.substringAfter('\t', ""))) }
            .filter { it.text.isNotEmpty() }
            .distinctBy { it.text }
    }

    private val BREAKS = Regex("[\\t\\n\\r]+")
}
