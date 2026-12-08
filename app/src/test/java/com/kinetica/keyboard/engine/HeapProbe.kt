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

import com.kinetica.keyboard.ime.ResidentReuse
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The heap a dictionary load takes, by row count: retained once built, and the peak while building.
 *
 * A resident is what the IME builds per language: the list, its bundled pairs, a predictor. The
 * peak is the least headroom a build succeeds in, found by filling the rest of the heap with
 * ballast, so it is the number an `OutOfMemoryError` reads, not a sampled high-water mark. HotSpot
 * with compressed oops, not ART: object headers run 4 bytes larger here, so read it as a close
 * upper bound of the phone's.
 *
 * Rows past the bundled list are compounds of two bundled words, at most 20 letters, the shape a
 * German import adds. `KINETICA_HEAP=1` to run (a 3 GB test heap, `app/build.gradle`); prints `HEAP`
 * lines in MB. `KINETICA_HEAP_ROWS=50000,100000` sets the steps; `KINETICA_HEAP_LIST_<lang>=<path>`
 * reads a real "word TAB count" list for that language instead of the synthetic rows.
 *
 * The phone always merges learned rows, and with them the loader keeps three more sets over every
 * list row: `KINETICA_HEAP_LEARNED=6000` passes that many per language (half list words, a tenth of
 * them with a settled capital, half new compounds). `KINETICA_HEAP_LANGS=de,nl,pl` sets the three
 * residents; `KINETICA_HEAP_ARMS=one,reload-three` runs only those arms. `load` and `bigrams` split
 * one resident's list from its pairs; `legacy` is the load before it was made lean; `reload-one` holds
 * three and rebuilds one, a learn's reload when only that language changed; `reload-learn` is that
 * reload through the IME's own `ResidentReuse`, one word learned in the first language.
 *
 * `KINETICA_HEAP_TAILS=1` adds the shipped tails beside the lists: `tails-three` the three residents
 * with theirs, cold; `reload-tails` all six rebuilt behind the six in use, the bound; `reload-tails-kept`
 * the lists rebuilt and the tails kept, a setting reload; `reload-tails-learn` one list rebuilt.
 */
class HeapProbe {

    private val langs = System.getenv("KINETICA_HEAP_LANGS")?.split(',')?.map { it.trim() } ?: listOf("de", "it", "en")
    private val learnedRows = System.getenv("KINETICA_HEAP_LEARNED")?.trim()?.toInt() ?: 0
    private val arms = System.getenv("KINETICA_HEAP_ARMS")?.split(',')?.map { it.trim() }?.toSet()
    private val geometry = TestData.qwertzGeometry()
    private val rt = Runtime.getRuntime()

    // Calibration: the headroom an empty build needs (eden regions, the ballast's own list).
    private var floor = 0L

    @Test
    fun reportHeapByRows() {
        assumeTrue("set KINETICA_HEAP=1 to run", System.getenv("KINETICA_HEAP") != null)
        val steps = System.getenv("KINETICA_HEAP_ROWS")?.split(',')?.map { it.trim().toInt() }
            ?: listOf(50_000, 100_000, 200_000, 400_000)
        val bundled = langs.associateWith { readRows(assetPath("${it}_wordlist.txt")) }
        val bundledText = bundled.mapValues { (_, rows) -> text(rows) }
        floor = leastHeadroom(MB) { ByteArray(1) }
        println(
            "HEAP max=${rt.maxMemory() / MB} floor=${mb(floor)} bundled " +
                langs.joinToString(" ") { "$it=${bundled.getValue(it).size}" },
        )

        for (n in steps) {
            val texts = langs.associateWith { lang ->
                val real = System.getenv("KINETICA_HEAP_LIST_$lang")
                if (real != null) text(readRows(Paths.get(real)).take(n)) else text(rowsTo(lang, bundled.getValue(lang), n))
            }
            val first = langs.first()
            val learned = langs.associateWith { learnedFor(it, readRows(texts.getValue(it))) }
            val importSet = {
                listOf(resident(first, texts.getValue(first), learned.getValue(first))) +
                    langs.drop(1).map { resident(it, bundledText.getValue(it), learned.getValue(it)) }
            }
            val threeSet = { langs.map { resident(it, texts.getValue(it), learned.getValue(it)) } }
            val oneSet = { listOf(resident(first, texts.getValue(first), learned.getValue(first))) }
            arm("one", n, build = oneSet)
            arm("load", n) { load(first, texts.getValue(first), learned.getValue(first)) }
            // The load as it stood before it was made lean, in the same run.
            arm("legacy", n) {
                val l = learned.getValue(first)
                LegacyDictionaryLoader.load(
                    BufferedReader(StringReader(texts.getValue(first))), l.words, alphabet = Alphabet.forLanguage(first), cases = l.cases,
                )
            }
            if (wanted("bigrams")) {
                val trie = load(first, texts.getValue(first), learned.getValue(first)).trie
                arm("bigrams", n) { Files.newBufferedReader(assetPath("${first}_bigrams.txt")).use { DictionaryLoader.loadBigrams(it, trie) } }
            }
            arm("import", n, build = importSet)
            arm("three", n, build = threeSet)
            // The install's double: the residents in use stay until the new ones are built.
            for ((name, set) in listOf("reload-import" to importSet, "reload-three" to threeSet, "reload-one" to threeSet)) {
                if (!wanted(name)) continue
                val base = usedAfterGc()
                sinkHeld = set()
                arm(name, n, heldBytes = usedAfterGc() - base, build = if (name == "reload-one") oneSet else set)
                sinkHeld = null
            }
            if (wanted("reload-learn")) {
                // Installed through the reuse, as the IME installs; then a learn in the first language.
                val reuse = ResidentReuse<Pair<LoadedDictionary, BigramTable>>()
                val scope = ResidentReuse.Scope(first, "FOLLOW", langs, false, false, false, langs.associateWith { "bundled" })
                val inputs = langs.associateWith { inputsOf(it, learned.getValue(it)) }
                val lesson = learned.getValue(first)
                val next = inputs + (first to inputsOf(first, Learned(lesson.words + (LESSON to 2 * KineticaConstants.USER_FREQ_SCALE), lesson.cases)))
                val reload = { all: Map<String, ResidentReuse.Inputs> ->
                    langs.map { lang ->
                        val i = all.getValue(lang)
                        checkNotNull(reuse.take(scope, i) { listAndPairs(lang, texts.getValue(lang), i) })
                    }
                }
                val base = usedAfterGc()
                val installed = reload(inputs)
                reuse.installed(scope, installed)
                sinkHeld = installed.map { predictorOver(it.inputs.lang, it.built) }
                val kept = keptOf { reload(next) }
                check(kept == langs.size - 1) { "reload-learn kept $kept" }
                arm("reload-learn", n, heldBytes = usedAfterGc() - base) {
                    reload(next).map { predictorOver(it.inputs.lang, it.built) }
                }
                sinkHeld = null
            }
            if (System.getenv("KINETICA_HEAP_TAILS") != null) tailArms(n, texts, learned)
            if (wanted("merge") || wanted("merge-capped")) {
                val aosp = aospText(rowsTo(first, bundled.getValue(first), n).drop(bundled.getValue(first).size / 2))
                val primaryText = bundledText.getValue(first)
                arm("merge", n) { importFile(primaryText, aosp, Int.MAX_VALUE) }
                arm("merge-capped", n) { importFile(primaryText, aosp, KineticaConstants.IMPORT_MAX_ADDED_ROWS) }
            }
        }
    }

    private fun wanted(name: String): Boolean = arms == null || name in arms

    // Each language's shipped tail as text, read once; null where none ships.
    private val tailTexts by lazy {
        langs.associateWith { l -> TailAssets.path(l)?.let { String(Files.readAllBytes(it), Charsets.UTF_8) } }
    }

    private fun tailOf(lang: String): LoadedDictionary? = tailTexts[lang]?.let {
        DictionaryLoader.load(BufferedReader(StringReader(it)), alphabet = Alphabet.forLanguage(lang))
    }

    /** As the IME builds one language with its tail: the list spelled by the tail, pairs, both predictors. */
    private fun residentWithTail(lang: String, text: String, learned: Learned, tail: LoadedDictionary?): WordPredictor {
        val d = DictionaryLoader.load(
            BufferedReader(StringReader(text)), learned.words, alphabet = Alphabet.forLanguage(lang), cases = learned.cases, tail = tail,
        )
        val b = Files.newBufferedReader(assetPath("${lang}_bigrams.txt")).use { DictionaryLoader.loadBigrams(it, d.trie) }
        val counts = ConcurrentHashMap<String, Int>()
        val pairs = ConcurrentHashMap<String, Int>()
        val t = tail?.let { WordPredictor(it.trie, BigramTable.EMPTY, geometry, it.forms, counts, pairs, language = lang) }
        return WordPredictor(d.trie, b, geometry, d.forms, counts, pairs, language = lang, learnedOnly = d.learned, tail = t)
    }

    private fun tailArms(n: Int, texts: Map<String, String>, learned: Map<String, Learned>) {
        val first = langs.first()
        val cold = { langs.map { residentWithTail(it, texts.getValue(it), learned.getValue(it), tailOf(it)) } }
        arm("tails-three", n, build = cold)
        if (wanted("reload-tails")) {
            val base = usedAfterGc()
            sinkHeld = cold()
            arm("reload-tails", n, heldBytes = usedAfterGc() - base, build = cold)
            sinkHeld = null
        }
        for (name in listOf("reload-tails-kept", "reload-tails-learn")) {
            if (!wanted(name)) continue
            val base = usedAfterGc()
            val tails = langs.associateWith { tailOf(it) }
            val installed = langs.map { residentWithTail(it, texts.getValue(it), learned.getValue(it), tails.getValue(it)) }
            sinkHeld = installed to tails
            val lesson = learned.getValue(first)
            val next = Learned(lesson.words + (LESSON to 2 * KineticaConstants.USER_FREQ_SCALE), lesson.cases)
            val build: () -> Any = if (name == "reload-tails-kept") {
                { langs.map { residentWithTail(it, texts.getValue(it), learned.getValue(it), tails.getValue(it)) } }
            } else {
                { listOf(residentWithTail(first, texts.getValue(first), next, tails.getValue(first))) }
            }
            arm(name, n, heldBytes = usedAfterGc() - base, build = build)
            sinkHeld = null
        }
    }

    /** One `HEAP` line: [build]'s retained and peak heap, above [heldBytes] already held. */
    private fun arm(name: String, n: Int, heldBytes: Long = 0L, build: () -> Any) {
        if (!wanted(name)) return
        val base = usedAfterGc()
        val t0 = System.nanoTime()
        sink = build()
        val ms = (System.nanoTime() - t0) / 1_000_000
        val retained = usedAfterGc() - base
        val shape = describe(sink)
        sink = null
        val peak = leastHeadroom(maxOf(2 * retained, 16 * MB), build)
        println(
            "HEAP arm=$name rows=$n $shape retained=${mb(heldBytes + retained)} " +
                "peak=${mb(heldBytes + peak)} held=${mb(heldBytes)} ms=$ms",
        )
    }

    // The residents a reload arm keeps in use while the next set builds.
    @Volatile private var sinkHeld: Any? = null

    private fun describe(built: Any?): String = when (built) {
        is List<*> -> {
            val ps = built.filterIsInstance<WordPredictor>()
            val tails = ps.mapNotNull { it.tail }
            "words=${ps.sumOf { it.trie.wordCount }} nodes=${ps.sumOf { it.trie.nodeCount }}" +
                (if (tails.isEmpty()) "" else " tailWords=${tails.sumOf { it.trie.wordCount }} tailNodes=${tails.sumOf { it.trie.nodeCount }}")
        }
        is DictionaryMerger.MergeResult -> "words=${built.rows.size} added=${built.added} dropped=${built.dropped}"
        is LoadedDictionary -> "words=${built.trie.wordCount} nodes=${built.trie.nodeCount} trieMB=${mb(built.trie.sizeBytes().toLong())} forms=${built.forms.size} learned=${built.learned.size}"
        is BigramTable -> "pairs=${built.size}"
        is LegacyDictionaryLoader.Loaded -> "words=${built.trie.wordCount} nodes=${built.trie.nodes.size / 2} forms=${built.forms.size}"
        else -> ""
    }

    /** The least headroom, to 2 MB, above [floor], in which [build] completes. */
    private fun leastHeadroom(guess: Long, build: () -> Any): Long {
        var hi = guess
        while (!fits(hi, build)) {
            hi *= 2
            check(hi < rt.maxMemory()) { "no headroom fits" }
        }
        var lo = 0L
        while (hi - lo > 2 * MB) {
            val mid = (lo + hi) / 2
            if (fits(mid, build)) hi = mid else lo = mid
        }
        return (hi - floor).coerceAtLeast(0L)
    }

    private fun fits(headroom: Long, build: () -> Any): Boolean {
        val ballast = ArrayList<ByteArray>(4_096)
        return try {
            var fill = rt.maxMemory() - usedAfterGc() - headroom
            while (fill >= CHUNK) {
                ballast.add(ByteArray(CHUNK))
                fill -= CHUNK
            }
            sink = build()
            true
        } catch (e: OutOfMemoryError) {
            false
        } finally {
            ballast.clear()
            sink = null
        }
    }

    @Volatile private var sink: Any? = null

    private fun usedAfterGc(): Long {
        repeat(3) { System.gc() }
        return rt.totalMemory() - rt.freeMemory()
    }

    /** One language's learned rows as the load passes them: merge-floor rows scaled, and the settled capitals. */
    private class Learned(val words: List<Pair<String, Int>>, val cases: Map<String, DictionaryLoader.LearnedCase>)

    /**
     * [learnedRows] rows for [lang]: half list words (a tenth with a capital the user settled on),
     * half compounds of two list words the list lacks, counts 2 to 31. Seeded per language.
     */
    private fun learnedFor(lang: String, list: List<Pair<String, Int>>): Learned {
        if (learnedRows == 0) return Learned(emptyList(), emptyMap())
        val rnd = Random(lang.hashCode() + 1)
        val seen = list.mapTo(HashSet()) { it.first.lowercase() }
        val parts = list.map { it.first }.filter { w -> w.length >= 3 && w.all { it.isLetter() } }
        val rows = ArrayList<Pair<String, Int>>(learnedRows)
        val cases = HashMap<String, DictionaryLoader.LearnedCase>()
        val taken = HashSet<String>()
        while (rows.size < learnedRows / 2) {
            val w = list[rnd.nextInt(minOf(list.size, 50_000))].first
            val lower = w.lowercase()
            if (!taken.add(lower)) continue
            rows.add(lower to 2 + rnd.nextInt(30))
            if (rnd.nextInt(10) == 0) cases[lower] = DictionaryLoader.LearnedCase(lower.replaceFirstChar { it.uppercase() }, 3)
        }
        while (rows.size < learnedRows) {
            val w = (parts[rnd.nextInt(parts.size)] + parts[rnd.nextInt(parts.size)]).lowercase()
            if (w.length > 20 || w in seen || !taken.add(w)) continue
            rows.add(w to 2 + rnd.nextInt(30))
        }
        return Learned(DictionaryLoader.userWordsForMerge(rows), cases)
    }

    private fun load(lang: String, text: String, learned: Learned): LoadedDictionary =
        DictionaryLoader.load(
            BufferedReader(StringReader(text)), learned.words, alphabet = Alphabet.forLanguage(lang), cases = learned.cases,
        )

    /** As the IME builds one language: list, bundled pairs, predictor. */
    private fun resident(lang: String, text: String, learned: Learned): WordPredictor =
        predictorOver(lang, listAndPairs(lang, text, inputsOf(lang, learned)))

    // In its own frame: an inlined count in the probe's long method left its list live, a resident held twice.
    private fun keptOf(reload: () -> List<ResidentReuse.Taken<*>>): Int = reload().count { it.kept }

    private fun inputsOf(lang: String, learned: Learned) =
        ResidentReuse.Inputs(lang, false, learned.words, emptySet(), emptyMap(), learned.cases)

    private fun listAndPairs(lang: String, text: String, inputs: ResidentReuse.Inputs): Pair<LoadedDictionary, BigramTable> {
        val d = load(lang, text, Learned(inputs.extraWords, inputs.cases))
        val b = Files.newBufferedReader(assetPath("${lang}_bigrams.txt")).use { DictionaryLoader.loadBigrams(it, d.trie) }
        return d to b
    }

    private fun predictorOver(lang: String, built: Pair<LoadedDictionary, BigramTable>): WordPredictor {
        val (d, b) = built
        return WordPredictor(
            d.trie, b, geometry, d.forms, ConcurrentHashMap(), ConcurrentHashMap(), language = lang, learnedOnly = d.learned,
        )
    }

    /** As the import does: the bundled rows, the merge, the file written row by row. */
    private fun importFile(primaryText: String, aosp: String, maxAdded: Int): DictionaryMerger.MergeResult {
        val primary = BufferedReader(StringReader(primaryText)).use { DictionaryMerger.readPrimary(it) }
        val result = BufferedReader(StringReader(aosp)).use { DictionaryMerger.merge(primary, it, "de", maxAdded) }
        val out = File.createTempFile("heapprobe", ".txt")
        try {
            out.bufferedWriter().use { w ->
                for ((word, count) in result.rows) w.append(word).append('\t').append(count.toString()).append('\n')
            }
        } finally {
            out.delete()
        }
        return result
    }

    /** The bundled rows, then compounds below their weakest count, to [n] rows. */
    private fun rowsTo(lang: String, bundled: List<Pair<String, Int>>, n: Int): List<Pair<String, Int>> {
        if (n <= bundled.size) return bundled.take(n)
        val parts = bundled.map { it.first }.filter { w -> w.length >= 3 && w.all { it.isLetter() } }
        val seen = bundled.mapTo(HashSet()) { it.first.lowercase() }
        val out = ArrayList<Pair<String, Int>>(n)
        out.addAll(bundled)
        val tail = bundled.minOf { it.second }.coerceAtLeast(2)
        val extra = n - bundled.size
        val rnd = Random(lang.hashCode())
        val heads = minOf(parts.size, 20_000)
        var i = 0
        while (i < extra) {
            val w = parts[rnd.nextInt(heads)] + parts[rnd.nextInt(parts.size)].lowercase()
            if (w.length > 20 || !seen.add(w.lowercase())) continue
            out.add(w to maxOf(1, (tail - 1).toLong().times(extra - i).div(extra).toInt()))
            i++
        }
        return out
    }

    /** AOSP `wordlist.combined` lines for [rows], frequencies log-quantized as AOSP writes them. */
    private fun aospText(rows: List<Pair<String, Int>>): String {
        val max = rows.maxOf { it.second }.toDouble()
        val sb = StringBuilder(rows.size * 32)
        sb.append("dictionary=main:de,locale=de,description=probe,date=0,version=1\n")
        for ((w, c) in rows) {
            val f = (255 * ln(c.toDouble()) / ln(max)).roundToInt().coerceIn(0, 255)
            sb.append(" word=").append(w.lowercase()).append(",f=").append(f).append('\n')
        }
        return sb.toString()
    }

    private fun text(rows: List<Pair<String, Int>>): String {
        val sb = StringBuilder(rows.size * 14)
        for ((w, c) in rows) sb.append(w).append('\t').append(c).append('\n')
        return sb.toString()
    }

    private fun readRows(path: Path): List<Pair<String, Int>> = Files.newBufferedReader(path).use {
        DictionaryMerger.readPrimary(it)
    }

    private fun readRows(text: String): List<Pair<String, Int>> = BufferedReader(StringReader(text)).use {
        DictionaryMerger.readPrimary(it)
    }

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private fun mb(bytes: Long): String = "%.1f".format(bytes / MB.toDouble())

    private companion object {
        const val MB = 1L shl 20
        // A word no list holds, learned to the merge floor: the one change a learn's reload reads.
        const val LESSON = "lernwortprobe"
        // One whole 1 MB region with the array header: a humongous object, placed straight in a
        // region of its own and never copied, so the free regions left are the headroom. Smaller
        // chunks start in eden, and copying them out costs G1 hundreds of MB of headroom.
        const val CHUNK = (1 shl 20) - 16
    }
}
