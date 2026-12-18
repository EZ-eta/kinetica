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

import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The daily backup's files: a weekly full and daily diffs, each in the [Backup] line format.
 *
 * Pure, so the chain rules are tested on the JVM: names, diff, replay, retention and when a run is
 * due. A diff holds only the records that changed since the file before it, which keeps a day's
 * file to a few lines when a few words were learned.
 *
 * A full is a plain backup with two more lines (`daily`, `end`), so Restore a backup reads it. A
 * diff has a header of its own, so a diff alone is never imported as half a keyboard.
 */
object BackupChain {

    const val DIFF_FORMAT = "kinetica-daily-diff"
    private const val NAME_PREFIX = "kinetica_daily_"
    private val NAME = Regex("^kinetica_daily_(\\d{4}-\\d{2}-\\d{2})_(full|diff)\\.txt$")

    /** A run waits a day: the data only changes while typing, and one file a day is enough to go back to. */
    const val DAY_MS = 24L * 60 * 60 * 1000

    /** After a failure: soon enough that a folder put back is used the same day, rare enough to cost nothing. */
    const val RETRY_MS = 60L * 60 * 1000

    /** A new full each week, so a restore replays six diffs at most and a lost diff costs a week at worst. */
    const val FULL_EVERY_DAYS = 7L

    /** Four weekly chains: about a month of days to go back to. */
    const val KEEP_FULLS = 4

    enum class Kind { FULL, DIFF }

    data class Entry(val date: LocalDate, val kind: Kind) {
        val name: String get() = nameOf(date, kind)
    }

    /** One file read back and checked: its records (a full) or changes (a diff), and the diff's link. */
    class File(val entry: Entry, val prev: String?, val lines: List<String>)

    fun nameOf(date: LocalDate, kind: Kind): String = "$NAME_PREFIX${date}_${kind.name.lowercase()}.txt"

    /** A daily file's date and kind, or null for any other name: nothing else in the folder is touched. */
    fun parseName(name: String): Entry? {
        val m = NAME.matchEntire(name) ?: return null
        val date = try {
            LocalDate.parse(m.groupValues[1])
        } catch (e: DateTimeParseException) {
            return null
        }
        return Entry(date, if (m.groupValues[2] == "full") Kind.FULL else Kind.DIFF)
    }

    /**
     * What a record is about, so a later line for the same thing replaces it. A pref by its key,
     * a word or its capital by language and word, an expansion by trigger and position, a pair by
     * its two words; a blocked word or an imported list is the whole line.
     */
    fun identity(line: String): String {
        val f = line.split('\t')
        val n = when (f[0]) {
            "pref" -> return if (f.size >= 3) "pref\t${f[2]}" else line
            "word", "wcase", "expand" -> 3
            "chord" -> 2
            "phrase" -> 4
            else -> return line
        }
        return if (f.size >= n) f.subList(0, n).joinToString("\t") else line
    }

    /** The image records: written in a full only, so a day's diff never carries a photo again. */
    fun isImage(line: String): Boolean = line.startsWith("backdrop")

    private const val UNSET = "unset\t"

    /** Lines that are new or changed in [new], then an `unset` for each record [old] had and [new] lacks. */
    fun diff(old: Collection<String>, new: List<String>): List<String> {
        val before = HashMap<String, String>()
        for (l in old) if (!isImage(l)) before[identity(l)] = l
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (l in new) {
            if (isImage(l)) continue
            val id = identity(l)
            seen.add(id)
            if (before[id] != l) out.add(l)
        }
        for (id in before.keys) if (id !in seen) out.add(UNSET + id)
        return out
    }

    /** [changes] laid over [state], in place. */
    fun apply(state: LinkedHashMap<String, String>, changes: List<String>) {
        for (c in changes) {
            if (c.startsWith(UNSET)) state.remove(c.substring(UNSET.length)) else state[identity(c)] = c
        }
    }

    fun fullFile(date: LocalDate, records: List<String>): List<String> =
        listOf("${Backup.FORMAT}\t${Backup.VERSION}", "daily\tfull\t$date") + records + "end\t${records.size}"

    fun diffFile(date: LocalDate, prev: String, changes: List<String>): List<String> =
        listOf("$DIFF_FORMAT\t${Backup.VERSION}", "daily\tdiff\t$date\t$prev") + changes + "end\t${changes.size}"

    /**
     * A file read back, or null if it is not whole: the header, the `daily` line naming the same day
     * and kind as the file name, and an `end` line counting what is between. A write cut short has
     * no `end`, so it is never replayed.
     */
    fun parse(entry: Entry, lines: List<String>): File? {
        if (lines.size < 3) return null
        val h = lines[0].split('\t')
        val format = if (entry.kind == Kind.FULL) Backup.FORMAT else DIFF_FORMAT
        if (h.size < 2 || h[0] != format) return null
        val v = h[1].toIntOrNull() ?: return null
        if (v > Backup.VERSION) return null
        val d = lines[1].split('\t')
        if (d.size < 3 || d[0] != "daily" || d[1] != entry.kind.name.lowercase() || d[2] != entry.date.toString()) {
            return null
        }
        val prev = if (entry.kind == Kind.DIFF) d.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: return null else null
        val e = lines.last().split('\t')
        if (e.size != 2 || e[0] != "end") return null
        val body = lines.subList(2, lines.size - 1)
        if (e[1].toIntOrNull() != body.size) return null
        return File(entry, prev, body)
    }

    /**
     * The files that rebuild [day]: the newest whole full on or before it, then each diff up to [day]
     * whose link names the file before it. A missing or broken diff ends the chain there; a stray
     * file is stepped over. Null when no full is whole. [read] returns a file's lines, or null.
     */
    fun chainFor(day: LocalDate, entries: List<Entry>, read: (Entry) -> List<String>?): List<File>? {
        val fulls = entries.filter { it.kind == Kind.FULL && !it.date.isAfter(day) }.sortedByDescending { it.date }
        val head = fulls.firstNotNullOfOrNull { e -> read(e)?.let { parse(e, it) } } ?: return null
        val chain = arrayListOf(head)
        val diffs = entries
            .filter { it.kind == Kind.DIFF && it.date.isAfter(head.entry.date) && !it.date.isAfter(day) }
            .sortedBy { it.date }
        for (e in diffs) {
            val f = read(e)?.let { parse(e, it) } ?: continue
            if (f.prev == chain.last().entry.name) chain.add(f)
        }
        return chain
    }

    /** The records a chain rebuilds, in the full's order, new ones after. Image lines come from the full. */
    fun state(chain: List<File>): LinkedHashMap<String, String> {
        val state = LinkedHashMap<String, String>()
        for (l in chain.first().lines) state[identity(l)] = l
        for (f in chain.drop(1)) apply(state, f.lines)
        return state
    }

    /** A plain backup of [day], for [Backup.decode]; null when no chain reaches back to a full. */
    fun replay(day: LocalDate, entries: List<Entry>, read: (Entry) -> List<String>?): List<String>? {
        val chain = chainFor(day, entries, read) ?: return null
        return listOf("${Backup.FORMAT}\t${Backup.VERSION}") + state(chain).values
    }

    /** Every day a chain rebuilds exactly, newest first. [read] is called once per file at most. */
    fun restoreDays(entries: List<Entry>, read: (Entry) -> List<String>?): List<LocalDate> {
        val cache = HashMap<Entry, List<String>?>()
        val once: (Entry) -> List<String>? = { e -> cache.getOrPut(e) { read(e) } }
        return entries.map { it.date }.distinct().sortedDescending().filter { d ->
            chainFor(d, entries, once)?.last()?.entry?.date == d
        }
    }

    /** A new full when no chain is whole or the one in use began [FULL_EVERY_DAYS] or more ago. */
    fun fullDue(head: Entry?, today: LocalDate): Boolean =
        head == null || !head.date.plusDays(FULL_EVERY_DAYS).isAfter(today)

    /** The files older than the [keep]th newest full, which no kept chain reads. */
    fun prune(entries: List<Entry>, keep: Int = KEEP_FULLS): List<Entry> {
        val fulls = entries.filter { it.kind == Kind.FULL }.map { it.date }.distinct().sortedDescending()
        if (fulls.size <= keep) return emptyList()
        val oldest = fulls[keep - 1]
        return entries.filter { it.date.isBefore(oldest) }
    }

    /**
     * Whether a run is due at [now]: never run, a day since the last, or a clock set back. A failed
     * try ([lastTried] after [lastRun]) waits [RETRY_MS] first.
     */
    fun due(lastRun: Long, lastTried: Long, now: Long): Boolean {
        if (lastTried > lastRun && now >= lastTried && now - lastTried < RETRY_MS) return false
        if (lastRun <= 0L || now < lastRun) return true
        return now - lastRun >= DAY_MS
    }
}
