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
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * The lean load against the load it replaced ([LegacyDictionaryLoader]): the same packed nodes bit
 * for bit, the same spellings in the same order, the same learned set, the same pairs. Decoding reads
 * nothing else, so a match here leaves every decode as it was.
 *
 * Six lists by default; `KINETICA_EQUIV=1` runs every bundled list.
 */
class DictionaryLoaderEquivalenceTest {

    private val langs = if (System.getenv("KINETICA_EQUIV") != null) {
        listOf("ar", "cs", "de", "en", "es", "fr", "he", "it", "nl", "no", "pl", "pt", "pt_pt", "ro", "ru", "uk")
    } else {
        listOf("ar", "de", "en", "it", "pl", "uk")
    }

    @Test
    fun everyBundledListLoadsAsBefore() {
        for (lang in langs) {
            val text = String(Files.readAllBytes(assetPath("${lang}_wordlist.txt")), Charsets.UTF_8)
            val alphabet = Alphabet.forLanguage(lang)
            compare("$lang plain", text, alphabet = alphabet)
            val rows = rowsOf(text)
            val rnd = Random(lang.hashCode())
            val learned = learnedRows(rows, rnd)
            compare(
                "$lang learned", text, learned.first, blockedRows(rows, learned.first, rnd), swapsFor(lang, rows, rnd),
                alphabet, learned.second,
            )
            // The phone's path: merge-floor rows, scaled.
            compare(
                "$lang merged", text, DictionaryLoader.userWordsForMerge(learned.first), alphabet = alphabet,
                cases = learned.second,
            )
        }
    }

    @Test
    fun randomListsLoadAsBefore() {
        for (seed in 1..12) {
            val rnd = Random(seed)
            val latin = seed % 3 != 0
            val alphabet = if (latin) Alphabet.LATIN else Alphabet.forLanguage("uk")
            val text = randomList(rnd, if (latin) LATIN_POOL else CYRILLIC_POOL, 3_000)
            val rows = rowsOf(text)
            val learned = learnedRows(rows, rnd)
            compare("random $seed plain", text, alphabet = alphabet)
            compare(
                "random $seed learned", text, learned.first, blockedRows(rows, learned.first, rnd),
                randomSwaps(rows, rnd), alphabet, learned.second,
            )
        }
    }

    /**
     * The spellings' frequencies scale against every row's count, the trie's against the keys it
     * holds: a top count on a row the trie drops (too long, a letter outside the alphabet) parts
     * the two.
     */
    @Test
    fun aTopCountOnARowTheTrieDropsScalesTheFormsAsBefore() {
        val forms = "Haus\t40\nhaus\t20\nperché\t30\nperche\t10\nsentì\t9\n"
        for (top in listOf("x".repeat(KineticaConstants.MAX_WORD_LEN + 3), "top-row", "zwölf9")) {
            compare("top $top", "$top\t5000000\n$forms")
            compare("top $top learned", "$top\t5000000\n$forms", listOf("haus" to 7, "neu" to 3))
        }
    }

    @Test
    fun aLargeCompoundListLoadsAsBefore() {
        val base = rowsOf(String(Files.readAllBytes(assetPath("de_wordlist.txt")), Charsets.UTF_8))
        val text = compounds(base, 200_000)
        val learned = learnedRows(rowsOf(text), Random(7), 6_000)
        compare("de 200k", text, DictionaryLoader.userWordsForMerge(learned.first), cases = learned.second)
    }

    @Test
    fun pairsLoadAsBefore() {
        for (lang in langs) {
            val text = String(Files.readAllBytes(assetPath("${lang}_wordlist.txt")), Charsets.UTF_8)
            val alphabet = Alphabet.forLanguage(lang)
            val old = LegacyDictionaryLoader.load(BufferedReader(StringReader(text)), alphabet = alphabet)
            val new = DictionaryLoader.load(BufferedReader(StringReader(text)), alphabet = alphabet)
            val pairs = String(Files.readAllBytes(assetPath("${lang}_bigrams.txt")), Charsets.UTF_8)
            val a = LegacyDictionaryLoader.loadBigrams(BufferedReader(StringReader(pairs)), old.trie)
            val b = DictionaryLoader.loadBigrams(BufferedReader(StringReader(pairs)), new.trie)
            assertArrayEquals("$lang pair keys", a.keys, b.packedKeys())
            assertArrayEquals("$lang pair boosts", a.boosts, b.packedBoosts())
        }
        // Spellings that fold onto one pair, bad lines, counts past Int.
        val text = "Haus\t50\nhaus\t20\nist\t90\nißt\t3\nisst\t4\ngroß\t30\ngross\t2\n"
        val pairs = "Haus\tist\t5\nhaus\tist\t7\nhaus\tgroß\t9000000000\nhaus\tgross\t1\nist\t\t3\n\tist\t4\nist\thaus\tx\n" +
            "ist\thaus\t-2\nist\thaus\t0\nißt\thaus\t12\nfehlt\thaus\t3\n"
        val old = LegacyDictionaryLoader.load(BufferedReader(StringReader(text)))
        val new = DictionaryLoader.load(BufferedReader(StringReader(text)))
        val a = LegacyDictionaryLoader.loadBigrams(BufferedReader(StringReader(pairs)), old.trie)
        val b = DictionaryLoader.loadBigrams(BufferedReader(StringReader(pairs)), new.trie)
        assertArrayEquals("folded pair keys", a.keys, b.packedKeys())
        assertArrayEquals("folded pair boosts", a.boosts, b.packedBoosts())
    }

    @Test
    fun aTrieBuiltFromPairsMatchesTheOldBuild() {
        for (seed in 1..20) {
            val rnd = Random(seed)
            val words = ArrayList<Pair<String, Int>>()
            repeat(2_000) {
                val w = randomWord(rnd, LATIN_POOL)
                words.add(w to COUNTS[rnd.nextInt(COUNTS.size)])
                // Keys given twice, as only tests do: the stronger frequency holds, the word counts once.
                if (rnd.nextInt(10) == 0) words.add(w to COUNTS[rnd.nextInt(COUNTS.size)])
            }
            words.add("" to 5)
            words.add("a".repeat(KineticaConstants.MAX_WORD_LEN) to 9)
            words.add("b".repeat(KineticaConstants.MAX_WORD_LEN + 1) to Int.MAX_VALUE)
            val old = LegacyDictionaryLoader.build(words)
            val new = Trie.build(words)
            sameNodes("pairs $seed", old.nodes, new)
            assertEquals("pairs $seed words", old.wordCount, new.wordCount)
        }
        sameNodes("empty", LegacyDictionaryLoader.build(emptyList()).nodes, Trie.build(emptyList()))
        sameNodes("one", LegacyDictionaryLoader.build(listOf("a" to 1)).nodes, Trie.build(listOf("a" to 1)))
    }

    private fun compare(
        label: String,
        text: String,
        extraWords: List<Pair<String, Int>> = emptyList(),
        blocked: Set<String> = emptySet(),
        swaps: Map<String, String> = emptyMap(),
        alphabet: Alphabet = Alphabet.LATIN,
        cases: Map<String, DictionaryLoader.LearnedCase> = emptyMap(),
    ) {
        val old = LegacyDictionaryLoader.load(BufferedReader(StringReader(text)), extraWords, blocked, swaps, alphabet, cases)
        val new = DictionaryLoader.load(BufferedReader(StringReader(text)), extraWords, blocked, swaps, alphabet, cases)
        sameNodes(label, old.trie.nodes, new.trie)
        assertEquals("$label words", old.trie.wordCount, new.trie.wordCount)
        assertEquals("$label alphabet", old.trie.alphabet, new.trie.alphabet)
        assertEquals("$label forms", old.forms, new.forms)
        assertEquals("$label learned", old.learned, new.learned)
    }

    private fun sameNodes(label: String, old: IntArray, trie: Trie) {
        val new = trie.packedNodes()
        if (old.contentEquals(new)) return
        val i = (0 until minOf(old.size, new.size)).firstOrNull { old[it] != new[it] }
        if (i == null) fail("$label: ${old.size / 2} nodes before, ${new.size / 2} now")
        val node = i!! / 2
        fail(
            "$label: node $node (${trie.wordOf(node)}) int${i % 2} was ${Integer.toHexString(old[i])}, " +
                "now ${Integer.toHexString(new[i])}",
        )
    }

    private fun rowsOf(text: String): List<Pair<String, Int>> = text.lineSequence().mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab <= 0) return@mapNotNull null
        val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@mapNotNull null
        line.substring(0, tab) to count
    }.toList()

    /**
     * Learned rows that walk every branch of the merge: list words in lowercase (a German noun's
     * count goes to its capital), new words, plain spellings of accented words, the same word twice,
     * odd counts; capitals at, below and above the vote floor, one that is no spelling of its word.
     */
    private fun learnedRows(
        rows: List<Pair<String, Int>>,
        rnd: Random,
        n: Int = 400,
    ): Pair<List<Pair<String, Int>>, Map<String, DictionaryLoader.LearnedCase>> {
        if (rows.isEmpty()) return emptyList<Pair<String, Int>>() to emptyMap()
        val out = ArrayList<Pair<String, Int>>()
        val cases = HashMap<String, DictionaryLoader.LearnedCase>()
        val floor = KineticaConstants.LEARNED_CAPITAL_MIN_VOTES
        repeat(n) { k ->
            val w = rows[rnd.nextInt(rows.size)].first
            val count = COUNTS[rnd.nextInt(COUNTS.size)]
            when (k % 8) {
                0, 1 -> out.add(w.lowercase() to count)
                2 -> out.add((w.lowercase() + rows[rnd.nextInt(rows.size)].first.lowercase()) to count)
                3 -> out.add(AccentFolder.fold(w) to count)
                4 -> {
                    out.add(w.lowercase() to count)
                    out.add(w.lowercase() to 2)
                }
                5 -> {
                    out.add(w.lowercase() to count)
                    val display = w.lowercase().replaceFirstChar { it.uppercase() }
                    cases[w.lowercase()] = DictionaryLoader.LearnedCase(display, floor - 1 + rnd.nextInt(3))
                }
                6 -> {
                    out.add(w.lowercase() to count)
                    cases[w.lowercase()] = DictionaryLoader.LearnedCase(w.uppercase(), floor + 2)
                }
                else -> {
                    out.add(w to count)
                    cases[w.lowercase()] = DictionaryLoader.LearnedCase("x$w", floor + 1)
                }
            }
        }
        return out to cases
    }

    private fun blockedRows(rows: List<Pair<String, Int>>, learned: List<Pair<String, Int>>, rnd: Random): Set<String> {
        val out = HashSet<String>()
        if (rows.isNotEmpty()) repeat(60) { out.add(rows[rnd.nextInt(rows.size)].first.lowercase()) }
        if (learned.isNotEmpty()) repeat(20) { out.add(learned[rnd.nextInt(learned.size)].first.lowercase()) }
        return out
    }

    private fun swapsFor(lang: String, rows: List<Pair<String, Int>>, rnd: Random): Map<String, String> {
        if (lang != "en") return randomSwaps(rows, rnd)
        return Files.newBufferedReader(assetPath("en_gb_variants.txt")).use { DictionaryLoader.loadSpellingSwaps(it) }
    }

    /** Pairs of list spellings, chains (a to b, b to c) and an end the list lacks. */
    private fun randomSwaps(rows: List<Pair<String, Int>>, rnd: Random): Map<String, String> {
        if (rows.size < 3) return emptyMap()
        val out = LinkedHashMap<String, String>()
        repeat(40) {
            val a = rows[rnd.nextInt(rows.size)].first
            val b = rows[rnd.nextInt(rows.size)].first
            val c = rows[rnd.nextInt(rows.size)].first
            if (a != b) out[a] = b
            if (b != c) out[b] = c
        }
        out[rows[0].first] = "missing-end"
        return out
    }

    private fun randomWord(rnd: Random, pool: String): String {
        val len = when (rnd.nextInt(20)) {
            0 -> 0
            1 -> KineticaConstants.MAX_WORD_LEN + rnd.nextInt(6)
            else -> 1 + rnd.nextInt(14)
        }
        val sb = StringBuilder(len)
        repeat(len) { sb.append(pool[rnd.nextInt(pool.length)]) }
        return sb.toString()
    }

    /** Lines of a list with duplicates, bad lines and counts that wrap an Int when summed. */
    private fun randomList(rnd: Random, pool: String, n: Int): String {
        val sb = StringBuilder()
        val made = ArrayList<String>()
        repeat(n) {
            val w = if (made.isNotEmpty() && rnd.nextInt(8) == 0) made[rnd.nextInt(made.size)] else randomWord(rnd, pool)
            made.add(w)
            when (rnd.nextInt(40)) {
                0 -> sb.append(w).append('\n')
                1 -> sb.append(w).append("\tx\n")
                2 -> sb.append('\t').append(w).append('\n')
                else -> sb.append(w).append('\t').append(COUNTS[rnd.nextInt(COUNTS.size)]).append('\n')
            }
        }
        // Equal counts for one word's three cases: the order of first sight decides.
        sb.append("Haus\t40\nhaus\t40\nHAUS\t40\n")
        return sb.toString()
    }

    /** [base] then compounds of two of its words below its weakest count, to [n] rows. */
    private fun compounds(base: List<Pair<String, Int>>, n: Int): String {
        val parts = base.map { it.first }.filter { w -> w.length >= 3 && w.all { it.isLetter() } }
        val seen = base.mapTo(HashSet()) { it.first.lowercase() }
        val sb = StringBuilder(n * 16)
        for ((w, c) in base) sb.append(w).append('\t').append(c).append('\n')
        val rnd = Random(11)
        var rows = base.size
        while (rows < n) {
            val w = parts[rnd.nextInt(minOf(parts.size, 20_000))] + parts[rnd.nextInt(parts.size)].lowercase()
            if (w.length > 20 || !seen.add(w.lowercase())) continue
            sb.append(w).append('\t').append(1 + rnd.nextInt(40)).append('\n')
            rows++
        }
        return sb.toString()
    }

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private companion object {
        const val LATIN_POOL = "abcdefghijklmnopqrstuvwxyzaeiou''ABCDÄÖÜàéèìòùäöüßœçñłąęż’ʼ- 0"
        const val CYRILLIC_POOL = "абвгдежзийклмнопрстуфхцчшщьюяєіїґ'АБВ’ʼ- 0"
        val COUNTS = intArrayOf(0, -1, -5, 1, 2, 3, 7, 40, 127, 128, 1_000, 1_000_000, Int.MAX_VALUE - 3, Int.MAX_VALUE)
    }
}
