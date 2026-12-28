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

import java.util.Base64

/**
 * The whole of a user's keyboard, as lines of text.
 *
 * A line format, not one JSON document, encoded and decoded a record at a time so a large
 * personal dictionary cannot exhaust memory. Nothing is held whole but the caller's own
 * collections.
 *
 * Pure, with no `org.json`: the JVM test runtime stubs Android's JSON classes, so a document
 * built on them could not be tested. Everything here is `String` in, `String` out; the activity
 * does the file picking and the database reads.
 *
 * Tabs separate fields and newlines separate records. Expansion targets are escaped ([esc]);
 * any other value holding either is refused.
 */
object Backup {

    const val FORMAT = "kinetica-backup"

    /**
     * Suggested export filename, stamped with [at].
     *
     * Stamped so a second export does not overwrite the first under the same name. Minutes, not
     * seconds: two exports in the same minute are the same export, and the name stays readable
     * enough to sort by eye in a file picker.
     */
    fun filename(at: java.time.LocalDateTime): String =
        "kinetica_backup_" +
            at.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm")) +
            ".txt"

    /** Bump when a record type changes meaning. A reader refuses what it does not know. */
    const val VERSION = 1

    /** Preference value types, spelled out so a restore writes the right one. */
    enum class PrefType { BOOL, INT, STRING, SET }

    data class Pref(val key: String, val type: PrefType, val value: String)

    data class Word(val lang: String, val word: String, val count: Int)

    /**
     * A learned word's capital and its votes, beside its [Word] row. A record type of its own, so
     * an older build skips it and keeps the word, lowercase, and [VERSION] stays 1.
     */
    data class Capital(val lang: String, val word: String, val display: String, val votes: Int)

    data class Blocked(val lang: String, val word: String)

    data class Chord(val chord: String, val expansion: String)

    data class Expand(val trigger: String, val position: Int, val target: String)

    data class Phrase(val lang: String, val prev: String, val next: String, val count: Int)

    /**
     * The background image as stored (JPEG) and its portrait and landscape cuts, as the prefs
     * hold them. One record, base64 on one line: an older build skips it and restores the rest.
     * The large screen's two cuts ride a line of their own (`<tag>_inner`), so a build that reads
     * four fields still restores the image.
     */
    class Backdrop(
        val jpeg: ByteArray,
        val crop: String,
        val cropLandscape: String,
        val cropInner: String = "",
        val cropInnerLandscape: String = "",
    ) {
        /** Each posture's cut, in [Prefs.BACKDROP_CROPS] order. */
        val cuts: List<String> get() = listOf(crop, cropLandscape, cropInner, cropInnerLandscape)
    }

    data class Data(
        val prefs: List<Pref> = emptyList(),
        val words: List<Word> = emptyList(),
        val blocked: List<Blocked> = emptyList(),
        val chords: List<Chord> = emptyList(),
        val expansions: List<Expand> = emptyList(),
        /** Empty unless the user ticked the box; see [Data.phrases] at the call site. */
        val phrases: List<Phrase> = emptyList(),
        /**
         * Imported base dictionaries present on the source device, by language. Recorded but not
         * carried: a merged wordlist is tens of megabytes and the user still has the file it came
         * from, so the restore names what is missing instead of moving it.
         */
        val importedBase: List<String> = emptyList(),
        val capitals: List<Capital> = emptyList(),
        /** Null unless the user ticked the box; a restore without one keeps the image in use. */
        val backdrop: Backdrop? = null,
        /** The night look's image, the same way; a record of its own, so an older build skips it. */
        val backdropNight: Backdrop? = null,
    )

    /**
     * Whether a setting travels in a backup, out and back in. The background image's stamp and
     * cuts do not: alone they would point at no file. The cuts ride in the image's own record
     * ([Backdrop]), and a restore of it writes a new stamp. The night look's the same. Nor does
     * the setup's progress, which belongs to the install, nor the clipboard history switch: an
     * import never starts keeping copies on another phone. Nor the tap calibration switch: the
     * calibration stays on the phone it was made on. Nor the daily backup's switch, folder and run
     * marks: a restored folder grant would not hold, and every day's diff would carry yesterday's run.
     */
    fun carried(key: String): Boolean = key !in NOT_CARRIED

    private val IMAGE_KEYS = listOf(Prefs.BACKDROP) + Prefs.BACKDROP_CROPS

    /** The daily backup's switch, folder and run marks. Before [NOT_CARRIED], which reads it at init. */
    private val DAILY_KEYS = listOf(
        Prefs.DAILY_BACKUP, Prefs.DAILY_BACKUP_PHRASES, Prefs.DAILY_BACKUP_TREE,
        Prefs.DAILY_BACKUP_LAST, Prefs.DAILY_BACKUP_TRIED, Prefs.DAILY_BACKUP_FAILURE,
    )

    private val NOT_CARRIED = (IMAGE_KEYS + IMAGE_KEYS.map(Prefs::nightTwin) + Prefs.SETUP_STEP + Prefs.SETUP_DONE +
        Prefs.CLIP_HISTORY + Prefs.TAP_CALIBRATION + DAILY_KEYS).toSet()

    /**
     * The settings of an import's undo file: [prefs], and an empty own-symbols list where the phone never
     * had one. A restore removes no setting, so without the line an undone import left its symbols behind.
     * Never in a backup the user keeps: there it would empty another phone's list.
     */
    internal fun undoPrefs(prefs: List<Pref>): List<Pref> =
        if (prefs.any { it.key == Prefs.OWN_SYMBOLS }) prefs
        else prefs + Pref(Prefs.OWN_SYMBOLS, PrefType.STRING, "")

    /** True when [s] can survive a round trip: no separator, no newline. */
    fun encodable(s: String): Boolean = s.none { it == '\t' || it == '\n' || it == '\r' }

    /**
     * A value with its separators written out, for the one record type that may hold them.
     *
     * An expansion target may be several lines, a bullet block for example, which the line
     * format cannot carry. Every other record still refuses instead of escaping, so nothing
     * already written changes meaning and [VERSION] stays at 1. [decode] refuses a newer file
     * outright, so a bump would make every new backup unreadable in full by every installed
     * build; a new record type is skipped and counted instead, and the rest of the file restores.
     */
    fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\t", "\\t")
        .replace("\n", "\\n")
        .replace("\r", "\\r")

    /** Inverse of [esc]. An unknown escape keeps its backslash. */
    fun unesc(s: String): String {
        if (!s.contains('\\')) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i == s.length - 1) {
                out.append(c)
                i++
                continue
            }
            when (val next = s[i + 1]) {
                '\\' -> out.append('\\')
                't' -> out.append('\t')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                else -> out.append(c).append(next)
            }
            i += 2
        }
        return out.toString()
    }

    /**
     * The backup as lines, header first. A record whose fields cannot survive the separators is
     * dropped, not mangled; that is the only loss here, and [unencodable] counts it.
     */
    fun encode(data: Data): Sequence<String> = sequence {
        yield("$FORMAT\t$VERSION")
        for (p in data.prefs) {
            if (encodable(p.key) && encodable(p.value)) {
                yield("pref\t${p.type.name.lowercase()}\t${p.key}\t${p.value}")
            }
        }
        for (w in data.words) {
            if (encodable(w.lang) && encodable(w.word)) yield("word\t${w.lang}\t${w.word}\t${w.count}")
        }
        for (b in data.blocked) {
            if (encodable(b.lang) && encodable(b.word)) yield("block\t${b.lang}\t${b.word}")
        }
        for (c in data.chords) {
            if (encodable(c.chord) && encodable(c.expansion)) yield("chord\t${c.chord}\t${c.expansion}")
        }
        for (e in data.expansions) {
            // The target is escaped, so only a trigger with a separator drops a row, and the
            // editor refuses to save one.
            if (encodable(e.trigger)) {
                yield("expand\t${e.trigger}\t${e.position}\t${esc(e.target)}")
            }
        }
        for (p in data.phrases) {
            if (encodable(p.lang) && encodable(p.prev) && encodable(p.next)) {
                yield("phrase\t${p.lang}\t${p.prev}\t${p.next}\t${p.count}")
            }
        }
        for (lang in data.importedBase) {
            if (encodable(lang)) yield("basedict\t$lang")
        }
        for (c in data.capitals) {
            if (encodable(c.lang) && encodable(c.word) && encodable(c.display)) {
                yield("wcase\t${c.lang}\t${c.word}\t${c.display}\t${c.votes}")
            }
        }
        for ((tag, b) in listOf("backdrop" to data.backdrop, "backdrop_night" to data.backdropNight)) {
            if (b != null && encodable(b.crop) && encodable(b.cropLandscape) && b.jpeg.isNotEmpty()) {
                yield("$tag\t${b.crop}\t${b.cropLandscape}\t${Base64.getEncoder().encodeToString(b.jpeg)}")
                if ((b.cropInner.isNotEmpty() || b.cropInnerLandscape.isNotEmpty()) &&
                    encodable(b.cropInner) && encodable(b.cropInnerLandscape)
                ) {
                    yield("${tag}$INNER_TAG\t${b.cropInner}\t${b.cropInnerLandscape}")
                }
            }
        }
    }

    /** How many records [encode] would drop, so the export can say so. */
    fun unencodable(data: Data): Int =
        data.prefs.count { !encodable(it.key) || !encodable(it.value) } +
            data.words.count { !encodable(it.lang) || !encodable(it.word) } +
            data.blocked.count { !encodable(it.lang) || !encodable(it.word) } +
            data.chords.count { !encodable(it.chord) || !encodable(it.expansion) } +
            data.expansions.count { !encodable(it.trigger) } +
            data.phrases.count { !encodable(it.lang) || !encodable(it.prev) || !encodable(it.next) }

    /** What a file turned out to be. */
    sealed class Result {
        data class Ok(val data: Data, val skipped: Int) : Result()

        /** Not a Kinetica backup at all. */
        object NotABackup : Result()

        /** A backup, from a newer version than this build understands. */
        data class TooNew(val version: Int) : Result()
    }

    /**
     * Reads a backup back.
     *
     * The version is checked, unlike `kinetica-personal-1`'s `format` field: a restore rewrites
     * every setting the user has, so it refuses a version it does not know.
     *
     * Unknown record types and malformed lines are skipped and counted, not fatal: a line this
     * build has no use for should not lose the user their dictionary.
     */
    fun decode(lines: Sequence<String>): Result {
        val it = lines.iterator()
        var header: String? = null
        while (it.hasNext()) {
            val l = it.next()
            if (l.isNotBlank()) { header = l; break }
        }
        val h = header?.split("\t") ?: return Result.NotABackup
        if (h.size < 2 || h[0] != FORMAT) return Result.NotABackup
        val v = h[1].toIntOrNull() ?: return Result.NotABackup
        if (v > VERSION) return Result.TooNew(v)

        val prefs = ArrayList<Pref>()
        val words = ArrayList<Word>()
        val blocked = ArrayList<Blocked>()
        val chords = ArrayList<Chord>()
        val expansions = ArrayList<Expand>()
        val phrases = ArrayList<Phrase>()
        val base = ArrayList<String>()
        val capitals = ArrayList<Capital>()
        var backdrop: Backdrop? = null
        var backdropNight: Backdrop? = null
        var innerCuts: List<String>? = null
        var innerCutsNight: List<String>? = null
        var skipped = 0
        while (it.hasNext()) {
            val line = it.next()
            if (line.isBlank()) continue
            val f = line.split("\t")
            val ok = when (f[0]) {
                "pref" -> parsePref(f)?.also { p -> prefs.add(p) } != null
                "word" -> parseWord(f)?.also { w -> words.add(w) } != null
                "block" -> if (f.size == 3 && f[1].isNotEmpty() && f[2].isNotEmpty()) {
                    blocked.add(Blocked(f[1], f[2])); true
                } else {
                    false
                }
                "chord" -> if (f.size == 3 && f[1].isNotEmpty() && f[2].isNotEmpty()) {
                    chords.add(Chord(f[1], f[2])); true
                } else {
                    false
                }
                "expand" -> parseExpand(f)?.also { e -> expansions.add(e) } != null
                "phrase" -> parsePhrase(f)?.also { p -> phrases.add(p) } != null
                "basedict" -> if (f.size == 2 && f[1].isNotEmpty()) { base.add(f[1]); true } else false
                "wcase" -> parseCapital(f)?.also { c -> capitals.add(c) } != null
                "backdrop" -> parseBackdrop(f)?.also { b -> backdrop = b } != null
                "backdrop_night" -> parseBackdrop(f)?.also { b -> backdropNight = b } != null
                "backdrop$INNER_TAG" -> (f.size == 3).also { if (it) innerCuts = f.subList(1, 3) }
                "backdrop_night$INNER_TAG" -> (f.size == 3).also { if (it) innerCutsNight = f.subList(1, 3) }
                else -> false
            }
            if (!ok) skipped++
        }
        return Result.Ok(
            Data(
                prefs, words, blocked, chords, expansions, phrases, base, capitals,
                withInner(backdrop, innerCuts), withInner(backdropNight, innerCutsNight),
            ),
            skipped,
        )
    }

    private fun parseExpand(f: List<String>): Expand? {
        // The target is the last field and is escaped, so it never looks like extra fields and
        // an exact size check is safe here, unlike for a pref.
        if (f.size != 4 || f[1].isEmpty()) return null
        val position = f[2].toIntOrNull() ?: return null
        if (position < 0) return null
        val target = unesc(f[3])
        if (target.isEmpty()) return null
        return Expand(f[1], position, target)
    }

    private fun parsePref(f: List<String>): Pref? {
        // A pref value may be empty (pref_comma_custom), so only the key is required. Fields
        // after the key are joined back, so a value is never mistaken for extra fields.
        if (f.size < 3) return null
        val type = PrefType.entries.firstOrNull { it.name.equals(f[1], ignoreCase = true) } ?: return null
        if (f[2].isEmpty()) return null
        return Pref(f[2], type, if (f.size >= 4) f.subList(3, f.size).joinToString("\t") else "")
    }

    private fun parseWord(f: List<String>): Word? {
        if (f.size != 4 || f[1].isEmpty() || f[2].isEmpty()) return null
        val n = f[3].toIntOrNull() ?: return null
        if (n < 1) return null
        return Word(f[1], f[2], n)
    }

    private fun parseCapital(f: List<String>): Capital? {
        if (f.size != 5 || f[1].isEmpty() || f[2].isEmpty() || f[3].isEmpty()) return null
        if (f[3].lowercase() != f[2]) return null
        val votes = f[4].toIntOrNull() ?: return null
        return Capital(f[1], f[2], f[3], votes)
    }

    /** The large screen's cuts, read from their own line, joined to the image they belong to. */
    private fun withInner(b: Backdrop?, inner: List<String>?): Backdrop? =
        if (b == null || inner == null) b else Backdrop(b.jpeg, b.crop, b.cropLandscape, inner[0], inner[1])

    /** Added to an image record's tag for the line holding the large screen's two cuts. */
    private const val INNER_TAG = "_inner"

    private fun parseBackdrop(f: List<String>): Backdrop? {
        if (f.size != 4 || f[3].isEmpty()) return null
        val jpeg = try {
            Base64.getDecoder().decode(f[3])
        } catch (e: IllegalArgumentException) {
            return null
        }
        return if (jpeg.isEmpty()) null else Backdrop(jpeg, f[1], f[2])
    }

    private fun parsePhrase(f: List<String>): Phrase? {
        if (f.size != 5 || f[1].isEmpty() || f[2].isEmpty() || f[3].isEmpty()) return null
        val n = f[4].toIntOrNull() ?: return null
        if (n < 1) return null
        return Phrase(f[1], f[2], f[3], n)
    }
}
