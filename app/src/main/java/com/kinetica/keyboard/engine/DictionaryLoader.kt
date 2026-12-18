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
import kotlin.math.max

/** One display spelling of a folded trie word, with its own quantized frequency. */
data class WordForm(val display: String, val freqByte: Int)

/**
 * A trie over folded keys plus, for keys whose spelling differs from the key or that several
 * spellings share ("po" vs "pò", "senti" vs "sentì"), the display variants ordered by frequency.
 * English produces an empty map; accented languages populate it.
 */
class LoadedDictionary(
    val trie: Trie,
    val forms: Map<Int, List<WordForm>>,
    /** Lowercase spellings the trie holds only because the user learned them, none of the list's. */
    val learned: Set<String> = emptySet(),
    /**
     * Folded keys of slip rows the user blocked: list rows at a slip row's byte. Never in the trie, so never
     * offered; the letters still read the slip's reach, so a blocked `jt` still reaches `it`.
     */
    val blockedSlips: Set<String> = emptySet(),
) {
    /** Whether [key], folded, is a word here in any spelling. */
    fun holdsKey(key: String): Boolean = trie.nodeFor(key) != -1

    /** [lower]'s spellings here, case aside: `steuerreform` gives `Steuerreform`. */
    fun spellingsOf(lower: String): List<String> {
        val key = AccentFolder.fold(lower)
        val node = trie.nodeFor(key)
        if (node == -1) return emptyList()
        val variants = forms[node] ?: return if (key == lower) listOf(lower) else emptyList()
        return variants.map { it.display }.filter { it.lowercase() == lower }
    }
}

/**
 * Parses the bundled text assets into the runtime structures. Runs once on a
 * background thread at IME startup (~300 ms for 47k words + 100k bigrams).
 */
object DictionaryLoader {

    /**
     * The capital a learned word is written with, and its votes (`UserWord.caseVotes`). A case set
     * by hand is [locked]; its display may be the lowercase word, which then leads over any capital.
     */
    data class LearnedCase(val display: String, val votes: Int) {
        val locked: Boolean get() = votes == KineticaConstants.CASE_VOTES_LOCKED

        /**
         * Where [display] stands against its word's other spellings. A word the bundled list holds
         * lowercase ([listWord]) needs more votes to lead, and is offered second below that: one
         * stray capital pair (a label, a title) must not capitalize a common word everywhere.
         */
        fun tier(listWord: Boolean): CapitalTier = when {
            locked -> CapitalTier.LEADS
            votes >= if (listWord) KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES else KineticaConstants.LEARNED_CAPITAL_MIN_VOTES ->
                CapitalTier.LEADS
            listWord && votes >= KineticaConstants.LEARNED_CAPITAL_MIN_VOTES -> CapitalTier.SECOND
            else -> CapitalTier.NONE
        }
    }

    /** A learned capital leads its word, is offered behind its lowercase, or is not offered. */
    enum class CapitalTier { LEADS, SECOND, NONE }

    /** Stored votes read back from a file: a lock kept, anything else clamped to the range. */
    fun storedCaseVotes(votes: Int): Int =
        if (votes == KineticaConstants.CASE_VOTES_LOCKED) votes else votes.coerceIn(KineticaConstants.CASE_VOTES_LOW, KineticaConstants.CASE_VOTES_HIGH)

    /**
     * Lines of "word&lt;TAB&gt;count". Invalid lines are skipped, not fatal. A tail list opens with
     * "#top&lt;TAB&gt;count", its list's top count: its words then score on the list's scale, where
     * its own top (105 in Italian) would read as the list's commonest word.
     *
     * [blocked] holds lower-cased spellings the user never wants offered. They are dropped before
     * folding and before the trie is built, so a blocked word leaves no node and cannot be decoded,
     * completed or suggested. The block covers [extraWords] too, since a word typed often enough
     * comes back through them.
     *
     * [spellingSwaps] maps a spelling to the one the user prefers, US to UK for British English.
     * Both spellings are in the list, so their counts are exchanged. A swap, not a multiplier: the
     * measured ratios run 1.0x to 4.2x, so no one constant serves both "realise" and "catalogue",
     * and an exchange leaves the frequency distribution that cross-language auto-detect compares
     * untouched.
     *
     * [tail] is the list's tail: a learned word the list lacks and the tail holds merges in the
     * tail's spelling, by the list's own capital and accent rules.
     */
    fun load(
        reader: BufferedReader,
        extraWords: List<Pair<String, Int>> = emptyList(),
        blocked: Set<String> = emptySet(),
        spellingSwaps: Map<String, String> = emptyMap(),
        alphabet: Alphabet = Alphabet.LATIN,
        cases: Map<String, LearnedCase> = emptyMap(),
        tail: LoadedDictionary? = null,
    ): LoadedDictionary {
        // One phase per call: what a phase builds is freed when it returns, interpreted or not, so
        // the counts by spelling are gone before the trie's arrays exist.
        val keys = keysOf(reader, extraWords, blocked, spellingSwaps, cases, tail)
        val trie = Trie.build(keys, alphabet)
        return LoadedDictionary(trie, keys.forms(trie), keys.learned, keys.blockedSlips())
    }

    /** The list read, the learned rows merged, the swaps made, every spelling grouped by its key. */
    private fun keysOf(
        reader: BufferedReader,
        extraWords: List<Pair<String, Int>>,
        blocked: Set<String>,
        spellingSwaps: Map<String, String>,
        cases: Map<String, LearnedCase>,
        tail: LoadedDictionary?,
    ): Keys {
        // Duplicate displays (corpus word also in the user dictionary) merge
        // by summing counts, so personal use adds to corpus evidence.
        val countByDisplay = LinkedHashMap<String, Int>(50_000 + extraWords.size)
        var scaleTop = 1L
        // The list rows the block drops, by key: a slip row among them keeps its reach.
        var dropped: HashMap<String, Int>? = null
        forEachRow(reader, { scaleTop = it }) { word, count ->
            if (word.lowercase() in blocked) {
                val key = AccentFolder.fold(word)
                val map = dropped ?: HashMap<String, Int>().also { dropped = it }
                map[key] = maxOf(map[key] ?: 0, count)
                return@forEachRow
            }
            countByDisplay[word] = (countByDisplay[word] ?: 0) + count
        }
        val learned = mergeLearned(countByDisplay, extraWords, blocked, cases, tail)

        // After both sources are counted, so a personal commit of either spelling is exchanged
        // too. Only when the preferred spelling trails: four pairs already have it ahead
        // ("dialogue" 5 975 against "dialog" 399), and swapping those would demote it.
        for ((from, to) in spellingSwaps) {
            val fromCount = countByDisplay[from] ?: continue
            val toCount = countByDisplay[to] ?: continue
            if (fromCount <= toCount) continue
            countByDisplay[from] = toCount
            countByDisplay[to] = fromCount
        }
        return Keys.group(countByDisplay, learned, scaleTop, dropped.orEmpty())
    }

    private const val TOP_LINE = "#top\t"

    /**
     * Each row of a list as a spelling and its count, the `#top` line to [top]: the one parse the
     * load and [listHits] share, so a word the screens find is a word the load reads.
     */
    private inline fun forEachRow(reader: BufferedReader, crossinline top: (Long) -> Unit, crossinline row: (String, Int) -> Unit) {
        reader.forEachLine { line ->
            if (line.startsWith(TOP_LINE)) {
                top(line.substring(TOP_LINE.length).trim().toLongOrNull() ?: 1L)
                return@forEachLine
            }
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEachLine
            val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@forEachLine
            row(line.substring(0, tab), count)
        }
    }

    /**
     * Where a list holds a key: [rank] the row of its first spelling (lists run most frequent
     * first), [spellings] strongest first, [count] the strongest one's.
     */
    data class ListHit(val rank: Int, val spellings: List<String>, val count: Int)

    /**
     * The keys of [words] that [reader]'s list holds, by key: folded by [AccentFolder.fold], as the
     * load groups spellings, so `the`, `The` and `perche` all find their row. Reads the list once
     * and keeps only the asked keys, so memory goes with [words], not the list. The block is not
     * applied: a blocked word is still the list's.
     */
    fun listHits(reader: BufferedReader, words: Collection<String>): Map<String, ListHit> {
        if (words.isEmpty()) return emptyMap()
        val keys = words.mapTo(HashSet(words.size * 2)) { AccentFolder.fold(it) }
        val found = HashMap<String, MutableList<Pair<String, Int>>>()
        val rankOf = HashMap<String, Int>()
        var rows = 0
        forEachRow(reader, { }) { word, count ->
            rows++
            val key = AccentFolder.fold(word)
            if (key !in keys) return@forEachRow
            rankOf.getOrPut(key) { rows }
            found.getOrPut(key) { ArrayList(1) }.add(word to count)
        }
        return found.mapValues { (key, spellings) ->
            val strongest = spellings.sortedByDescending { it.second }
            ListHit(rankOf.getValue(key), strongest.map { it.first }, strongest.first().second)
        }
    }

    /**
     * Adds [extraWords] into [countByDisplay] and returns the spellings only learning put there.
     * The list's own spellings are looked up for the learned words alone: a set over every list
     * row cost the phone about 200 bytes a row at each reload.
     */
    private fun mergeLearned(
        countByDisplay: LinkedHashMap<String, Int>,
        extraWords: List<Pair<String, Int>>,
        blocked: Set<String>,
        cases: Map<String, LearnedCase>,
        tail: LoadedDictionary?,
    ): Set<String> {
        if (extraWords.isEmpty()) return emptySet()
        val asked = HashSet<String>(extraWords.size * 2)
        for ((word, _) in extraWords) asked.add(word.lowercase())
        // A learned spelling that only leaves the accents off a bundled word is not merged: as a
        // form it would outrank the word it misspells, and the bundled lists drop theirs for the
        // same reason. Rows learned earlier stay in the database and no longer reach the trie.
        val bundledSpellings = HashSet<String>()
        val bundledKeys = HashSet<String>()
        // Each lowercase spelling's bundled spellings, `haus` -> [Haus], for the capital rules.
        val bundledCases = HashMap<String, MutableList<String>>()
        for (w in countByDisplay.keys) {
            val lower = w.lowercase()
            if (lower in asked) {
                bundledSpellings.add(lower)
                bundledCases.getOrPut(lower) { ArrayList(1) }.add(w)
            }
            val key = AccentFolder.fold(w)
            if (key in asked) bundledKeys.add(key)
        }
        val learned = HashSet<String>()
        for ((word, count) in extraWords) {
            val lower = word.lowercase()
            if (lower in blocked) continue
            // A word the list lacks takes the tail's spellings in their place: `steuerreform`, learned
            // lowercase, merges as `Steuerreform`, and an accent left off a tail word is not merged.
            val fromTail = if (lower in bundledSpellings || tail == null) null else tail.spellingsOf(lower)
            val keyHeld = lower in bundledKeys || (fromTail != null && tail?.holdsKey(AccentFolder.fold(lower)) == true)
            if (AccentFolder.fold(lower) == lower && lower !in bundledSpellings && fromTail.isNullOrEmpty() && keyHeld) continue
            if (lower !in bundledSpellings) learned.add(lower)
            val variants = bundledCases[lower] ?: fromTail.orEmpty()
            val case = cases[lower]?.takeIf { it.display.lowercase() == lower }
            val tier = case?.tier(listWord = bundledCases[lower]?.contains(lower) == true) ?: CapitalTier.NONE
            val target = when {
                // The user's settled capital leads: one count above the strongest spelling of the
                // word, which stays behind it as a form, so `mark` is still offered under `Mark`.
                tier == CapitalTier.LEADS && case != null -> {
                    val strongest = variants.maxOfOrNull { countByDisplay[it] ?: 0 } ?: 0
                    val lead = maxOf(countByDisplay[case.display] ?: 0, strongest) + count
                    countByDisplay[case.display] = lead
                    // On a list's scale one learned count is no frequency byte: `Will` would tie
                    // `will`. The other spellings go behind it, as a second capital goes behind.
                    val behind = (lead * KineticaConstants.LEARNED_CAPITAL_SECOND_SHARE).toInt()
                    for (v in variants) if (v != case.display) countByDisplay[v] = minOf(countByDisplay[v] ?: 0, behind)
                    continue
                }
                // A list word's capital short of its bar: the count stays on the lowercase, the
                // capital goes in behind it, so a pick of either is a vote that moves them.
                tier == CapitalTier.SECOND && case != null -> {
                    val lowercase = (countByDisplay[lower] ?: 0) + count
                    countByDisplay[lower] = lowercase
                    val second = (lowercase * KineticaConstants.LEARNED_CAPITAL_SECOND_SHARE).toInt()
                    countByDisplay[case.display] = maxOf(countByDisplay[case.display] ?: 0, second)
                    continue
                }
                // Learned lowercase, held only with a capital, a German noun: the count goes to
                // the capital. As a lowercase form of its own, two commits put `mitwirkung`
                // ahead of `Mitwirkung`.
                variants.isNotEmpty() && lower !in variants -> variants.maxBy { countByDisplay[it] ?: 0 }
                else -> word
            }
            countByDisplay[target] = (countByDisplay[target] ?: 0) + count
        }
        return learned
    }

    /**
     * Every spelling and its count in list order, grouped by trie key in the order keys first
     * appear: a group is a chain of spelling indices through [next]. The trie reads one key per
     * group at its strongest count; the forms read the chains.
     */
    private class Keys(
        private val displays: Array<String?>,
        private val counts: IntArray,
        private val next: IntArray,
        private val firstOf: IntArray,
        private val tops: IntArray,
        override val size: Int,
        val learned: Set<String>,
        override val scaleTop: Long,
        private val dropped: Map<String, Int>,
    ) : Trie.Input {

        override fun key(i: Int): String = AccentFolder.fold(displays[firstOf[i]]!!)
        override fun count(i: Int): Int = tops[i]

        /** The trie's top count: its bytes are scaled against it. */
        private fun maxCount(): Long {
            var m = max(1L, scaleTop)
            for (g in 0 until size) m = max(m, tops[g].toLong())
            return m
        }

        /** The blocked rows' keys whose byte, scaled as the trie scales, is a slip row's. */
        fun blockedSlips(): Set<String> {
            if (dropped.isEmpty()) return emptySet()
            val top = maxCount()
            return dropped.filterValues { Trie.freqByteFor(it, top) <= KineticaConstants.SLIP_ROW_MAX_FREQ_BYTE }.keys
        }

        /**
         * The display spellings of keys whose spelling differs from the key or that several
         * spellings share, strongest first; the trie node carries the strongest one's count.
         */
        fun forms(trie: Trie): Map<Int, List<WordForm>> {
            val maxCount = maxCount()
            val forms = HashMap<Int, List<WordForm>>()
            for (g in 0 until size) {
                val first = firstOf[g]
                val folded = AccentFolder.fold(displays[first]!!)
                if (next[first] == NONE && displays[first] == folded) continue
                val node = trie.nodeFor(folded)
                if (node == -1) continue    // dropped at build (length/charset)
                val chain = ArrayList<Int>(2)
                var i = first
                while (i != NONE) {
                    chain.add(i)
                    i = next[i]
                }
                forms[node] = chain
                    .sortedByDescending { counts[it] }
                    .map { WordForm(displays[it]!!, Trie.freqByteFor(counts[it], maxCount)) }
            }
            return forms
        }

        companion object {
            const val NONE = -1

            /** Groups [countByDisplay] and clears it, so its entries go before the trie is built. */
            fun group(
                countByDisplay: LinkedHashMap<String, Int>,
                learned: Set<String>,
                scaleTop: Long,
                dropped: Map<String, Int>,
            ): Keys {
                val n = countByDisplay.size
                val displays = arrayOfNulls<String>(n)
                val counts = IntArray(n)
                var k = 0
                for ((word, count) in countByDisplay) {
                    displays[k] = word
                    counts[k] = count
                    k++
                }
                countByDisplay.clear()
                val next = IntArray(n) { NONE }
                val firstOf = IntArray(n)
                val lastOf = IntArray(n)
                val groupOf = HashMap<String, Int>(n * 4 / 3 + 1)
                var groups = 0
                for (i in 0 until n) {
                    val key = AccentFolder.fold(displays[i]!!)
                    val g = groupOf[key]
                    if (g == null) {
                        groupOf[key] = groups
                        firstOf[groups] = i
                        lastOf[groups] = i
                        groups++
                    } else {
                        next[lastOf[g]] = i
                        lastOf[g] = i
                    }
                }
                val tops = IntArray(groups)
                for (g in 0 until groups) {
                    var i = firstOf[g]
                    var top = counts[i]
                    i = next[i]
                    while (i != NONE) {
                        top = maxOf(top, counts[i])
                        i = next[i]
                    }
                    tops[g] = top
                }
                return Keys(displays, counts, next, firstOf, tops, groups, learned, scaleTop, dropped)
            }
        }
    }

    /**
     * Lines of "from<TAB>to", the spelling pair list for [load]'s spellingSwaps. Invalid lines are
     * skipped, not fatal, as in the wordlist parser.
     */
    fun loadSpellingSwaps(reader: BufferedReader): Map<String, String> {
        val out = LinkedHashMap<String, String>(200)
        reader.forEachLine { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0 || tab == line.length - 1) return@forEachLine
            val from = line.substring(0, tab).trim()
            val to = line.substring(tab + 1).trim()
            if (from.isEmpty() || to.isEmpty() || from == to) return@forEachLine
            out[from] = to
        }
        return out
    }

    /**
     * The learned capitals among user rows (word, display, votes), keyed by the lowercase word,
     * for [load]'s cases. A row with no capital is left out.
     */
    fun learnedCases(rows: List<Triple<String, String?, Int>>): Map<String, LearnedCase> {
        val out = HashMap<String, LearnedCase>()
        for ((word, display, votes) in rows) if (display != null) out[word] = LearnedCase(display, votes)
        return out
    }

    /**
     * Raw per-user commit counts (word -> count) filtered by the personal merge floor and scaled
     * for [load]'s extraWords. Rows below PERSONAL_MERGE_MIN_COUNT, including rows de-reinforced
     * to zero, never reach the trie; see the constant's rationale.
     */
    fun userWordsForMerge(rows: List<Pair<String, Int>>): List<Pair<String, Int>> =
        rows.filter { it.second >= KineticaConstants.PERSONAL_MERGE_MIN_COUNT }
            .map { it.first to it.second * KineticaConstants.USER_FREQ_SCALE }

    /** Legacy entry point for callers that only need the trie. */
    fun loadWordlist(
        reader: BufferedReader,
        extraWords: List<Pair<String, Int>> = emptyList(),
        blocked: Set<String> = emptySet(),
    ): Trie = load(reader, extraWords, blocked).trie

    /**
     * Lines of "w1&lt;TAB&gt;w2&lt;TAB&gt;count". Counts exceed Int range ("of the" in a
     * web corpus), hence Long. Pairs with endpoints missing from [trie] are
     * dropped: the table is keyed on trie node ids. Endpoints fold like
     * wordlist entries so accented Italian bigrams resolve; [BigramTable]
     * combines counts for spellings that resolve to the same pair.
     */
    fun loadBigrams(reader: BufferedReader, trie: Trie): BigramTable {
        var keys = LongArray(100_000)
        var counts = LongArray(100_000)
        var n = 0
        reader.forEachLine { line ->
            val t1 = line.indexOf('\t')
            if (t1 <= 0) return@forEachLine
            val t2 = line.indexOf('\t', t1 + 1)
            if (t2 <= t1 + 1) return@forEachLine
            val count = line.substring(t2 + 1).trim().toLongOrNull() ?: return@forEachLine
            val prevId = trie.nodeFor(AccentFolder.fold(line.substring(0, t1)))
            if (prevId == -1) return@forEachLine
            val nextId = trie.nodeFor(AccentFolder.fold(line.substring(t1 + 1, t2)))
            if (nextId == -1) return@forEachLine
            if (n == keys.size) {
                keys = keys.copyOf(n * 2)
                counts = counts.copyOf(n * 2)
            }
            keys[n] = BigramTable.packPair(prevId, nextId)
            counts[n] = count
            n++
        }
        return BigramTable.build(keys, counts, n)
    }
}
