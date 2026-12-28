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

import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.keys.NOT_HELD

/**
 * The last few committed words and the candidates each one beat, for the recent-words bar.
 * A word is acted on only where the editor still holds it: [alignRecent] finds
 * each one again in the text before the cursor, never by a remembered offset.
 */
class RecentWords(private val max: Int) {

    /**
     * A commit as written, and the candidates it beat, best first, never itself. [filed] is the
     * language its word was learned in, null when nothing was: a swap takes the count back there,
     * since a shared word can be filed away from the list the decode drew it from.
     */
    class Entry(
        val word: String,
        val alternatives: List<String>,
        val languages: Map<String, String>,
        val filed: String?,
    )

    private val entries = ArrayDeque<Entry>()

    /** Oldest first. */
    fun entries(): List<Entry> = entries.toList()

    fun onCommit(word: String, alternatives: List<String>, languages: Map<String, String>, filed: String?) {
        entries.addLast(Entry(word, distinctOthers(word, alternatives), languages, filed))
        while (entries.size > max) entries.removeFirst()
    }

    /**
     * The word [back] commits before the newest (0 is the newest) now reads [word], learned in
     * [filed]. The word it replaced leads the alternatives, so one more tap puts it back, and that
     * swap takes [word] back from [filed].
     */
    fun onReplaced(back: Int, word: String, filed: String?) {
        val i = entries.size - 1 - back
        if (i !in entries.indices) return
        val e = entries[i]
        entries[i] = Entry(word, distinctOthers(word, listOf(e.word) + e.alternatives), e.languages, filed)
    }

    /** The language [word] was decoded in, newest entry first, or null when no entry names it. */
    fun languageOf(word: String): String? {
        val w = word.lowercase()
        for (e in entries.reversed()) e.languages[w]?.let { return it }
        return null
    }

    /**
     * How many commits before the newest [entry] now is, or -1 once it has been dropped: a commit
     * after it was read moves it back one, so an index taken before that would name another word.
     */
    fun backOf(entry: Entry): Int {
        val i = entries.indexOfFirst { it === entry }
        return if (i < 0) -1 else entries.size - 1 - i
    }

    /**
     * Starts over from [words] (oldest first), words already in the field that this keyboard did
     * not write here: none has alternatives or a language it was filed in.
     */
    fun seedFromText(words: List<String>) {
        entries.clear()
        for (w in words.takeLast(max)) entries.addLast(Entry(w, emptyList(), emptyMap(), null))
    }

    /**
     * Gives [entry] the [alternatives] a decode of its spelling found, while it is still kept.
     * False once it has been dropped or replaced, since a later commit or swap knows better.
     */
    fun fillAlternatives(entry: Entry, alternatives: List<String>): Boolean {
        val i = entries.indexOfFirst { it === entry }
        if (i < 0) return false
        entries[i] = Entry(entry.word, distinctOthers(entry.word, alternatives), entry.languages, entry.filed)
        return true
    }

    /** The newest commit was taken back out of the editor, by a retype. */
    fun dropNewest() {
        if (entries.isNotEmpty()) entries.removeLast()
    }

    fun clear() = entries.clear()

    private fun distinctOthers(word: String, words: List<String>): List<String> {
        val out = ArrayList<String>(words.size)
        for (w in words) {
            if (w.equals(word, ignoreCase = true) || out.any { it.equals(w, ignoreCase = true) }) continue
            out.add(w)
        }
        return out
    }
}

/**
 * Where each of [words] (oldest first) sits in [before], newest first, as the distance from
 * the word's first letter to the cursor. The last [pending] characters are the word being
 * typed and are skipped. Words may be separated by at most [maxGap] characters that are not
 * letters. The walk stops at the first word the text does not hold where expected, so only the
 * run the editor still agrees with is offered. No hyphen joins here: each word is compared whole,
 * and `diz` and `me` typed around a `-` stay the two words they were committed as.
 */
internal fun alignRecent(
    before: CharSequence,
    pending: Int,
    words: List<String>,
    maxGap: Int = RECENT_MAX_GAP,
    curly: Boolean = false,
): List<Int> {
    val out = ArrayList<Int>(words.size)
    var i = before.length - pending
    if (i < 0) return out
    for (w in words.asReversed()) {
        if (w.isEmpty()) break
        var gap = 0
        // As in commitSpan: a word's own last `’` is no separator.
        val curlyEnd = w.last() == CURLY_APOSTROPHE
        while (i > 0 && gap < maxGap && !isWordCharAt(before, i - 1, curly) &&
            !(curlyEnd && before[i - 1] == CURLY_APOSTROPHE)
        ) {
            i--
            gap++
        }
        // A word flush against what follows it is part of a longer run.
        if (gap == 0 && i < before.length) break
        val start = i - w.length
        if (start < 0) break
        if (!before.subSequence(start, i).toString().equals(w, ignoreCase = true)) break
        if (start > 0 && isWordCharAt(before, start - 1, curly)) break
        out.add(before.length - start)
        i = start
    }
    return out
}

/**
 * The last [max] words of [before], oldest first, as [alignRecent] finds them again: the words a
 * field already holds when the keyboard opens on it, or the cursor moves somewhere it wrote
 * nothing. The last [pending] characters are the word being typed and are skipped. With
 * [letterAfter], a word the cursor sits against is cut by it and left out. With [cut], [before]
 * may start mid-word, so a word reaching its start is left out.
 */
internal fun wordsBefore(
    before: CharSequence,
    pending: Int,
    max: Int,
    letterAfter: Boolean = false,
    cut: Boolean = false,
    maxGap: Int = RECENT_MAX_GAP,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): List<String> {
    val out = ArrayList<String>(max)
    var i = before.length - pending
    if (i < 0) return out
    if (pending == 0 && letterAfter) {
        while (i > 0 && isWordCharAt(before, i - 1, curly, held)) i--
    }
    while (out.size < max) {
        var gap = 0
        while (i > 0 && gap < maxGap && !isWordCharAt(before, i - 1, curly, held)) {
            // A number between two words is not a separator: the words before it are another run.
            if (before[i - 1].isDigit()) return out
            i--
            gap++
        }
        // As in alignRecent: a word flush against what follows it is part of a longer run.
        if (gap == 0 && i < before.length) break
        var start = i
        while (start > 0 && isWordCharAt(before, start - 1, curly, held)) start--
        if (start == i || (start == 0 && cut)) break
        val word = before.subSequence(start, i).toString()
        if (word.none { it.isLetter() }) break
        out.add(0, word)
        i = start
    }
    return out
}

/**
 * [wordsBefore], kept only when [alignRecent] places every word it found; else none. A seed the
 * chips cannot place is seeded again at the next push, and its decode's fill pushes again: a word
 * the cursor cuts looped decodes for as long as the cursor stayed there.
 */
internal fun seedableWords(
    before: CharSequence,
    pending: Int,
    max: Int,
    letterAfter: Boolean = false,
    cut: Boolean = false,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): List<String> {
    val found = wordsBefore(before, pending, max, letterAfter, cut, curly = curly, held = held)
    return if (alignRecent(before, pending, found, curly = curly).size == found.size) found else emptyList()
}

/**
 * What replaces the last [span] characters of [before] when the word starting there, [oldLength]
 * long, becomes [replacement]: the replacement and everything after the old word, unchanged.
 */
internal fun recentRewrite(before: CharSequence, span: Int, oldLength: Int, replacement: String): String {
    val start = before.length - span
    return replacement + before.subSequence(start + oldLength, before.length)
}

/**
 * [alternatives] in [word]'s own language, by [languages] (word to language, lowercase keys)
 * with [default] for a word it does not name; all of them when none share it. Another
 * language's reading of the same gesture is rarely the swap anyone wants.
 */
internal fun sameLanguage(
    alternatives: List<String>,
    languages: Map<String, String>,
    word: String,
    default: String,
): List<String> {
    fun lang(w: String) = languages[w.lowercase()] ?: default
    val own = lang(word)
    val kept = alternatives.filter { lang(it) == own }
    return kept.ifEmpty { alternatives }
}

/**
 * [alternatives] with those in [word]'s own language first, by [languages] as in [sameLanguage],
 * each group in its own order. A list has room for both, but the other language's readings are
 * rarely the one wanted.
 */
internal fun ownLanguageFirst(
    alternatives: List<String>,
    languages: Map<String, String>,
    word: String,
    default: String,
): List<String> {
    fun lang(w: String) = languages[w.lowercase()] ?: default
    val own = lang(word)
    val (same, other) = alternatives.partition { lang(it) == own }
    return same + other
}

/** One learned pair moved by a swap: (previous, word, change). */
internal data class PairMove(val prev: String, val word: String, val delta: Int)

/**
 * The language a swap's pair move is filed under: a pair taken back was learned with the old word,
 * in its language; a pair added belongs to the new word's.
 */
internal fun pairMoveLanguage(move: PairMove, oldLang: String, newLang: String): String =
    if (move.delta < 0) oldLang else newLang

/**
 * The language a swap takes [entry]'s word back from, its pairs too: where its commit or the last
 * swap filed it, else where the decode drew it, else [default].
 */
internal fun swapTakeBackLanguage(entry: RecentWords.Entry, default: String): String =
    entry.filed ?: entry.languages[entry.word.lowercase()] ?: default

/** One stored spelling of a learned pair and its count. */
internal data class StoredPair(val prev: String, val next: String, val count: Int)

/**
 * How much to take from each stored spelling of the pair [key] to take back [amount], largest
 * first. The live count adds every spelling up under the folded key, so a decrement aimed at one
 * spelling could miss the row that holds the count.
 */
internal fun pickPairRows(rows: List<StoredPair>, key: String, amount: Int): List<Pair<StoredPair, Int>> {
    var left = amount
    val out = ArrayList<Pair<StoredPair, Int>>()
    for (r in rows.filter { it.count > 0 && WordPredictor.pairKey(it.prev, it.next) == key }.sortedByDescending { it.count }) {
        if (left <= 0) break
        val take = minOf(left, r.count)
        out.add(r to take)
        left -= take
    }
    return out
}

/**
 * What a recent-word swap does to the learned pairs around it: the pairs with [old] give their
 * count to the same pairs with [new], on each side that has a neighbour. [prev] is the word
 * before, [next] the committed word after, either null when there is none to read.
 */
internal fun recentPairMoves(prev: String?, old: String, new: String, next: String?): List<PairMove> {
    if (old.equals(new, ignoreCase = true)) return emptyList()
    val out = ArrayList<PairMove>(4)
    if (prev != null) {
        out.add(PairMove(prev, old, -1))
        out.add(PairMove(prev, new, 1))
    }
    if (next != null) {
        out.add(PairMove(old, next, -1))
        out.add(PairMove(new, next, 1))
    }
    return out
}

/** [word] cased like [written]: all capitals, a leading capital, or as it is. */
internal fun matchCase(written: CharSequence, word: String): String = when {
    written.length > 1 && written.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
    written.isNotEmpty() && written[0].isUpperCase() -> word.replaceFirstChar { it.uppercaseChar() }
    else -> word
}

/** Separators allowed between two recent words: a space, punctuation, a quote. */
private const val RECENT_MAX_GAP = 4
