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

import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * What a longer list does to the words the bundled list already has, and what it adds, in a
 * language with no labelled rows. The bundled list's commonest words and a sample of the rows each
 * band adds are written as a sloppy stroke and as taps on the language's board; the lead is read
 * against the word. Decodes rotate between the lists word by word, so their timings share one JIT.
 *
 * `KINETICA_LISTS=1` to run; `KINETICA_LISTS_LANG=de`; `KINETICA_LISTS_ARMS=n100=<path>,n200=<path>`,
 * the last the largest; `KINETICA_LISTS_TIER=1` adds `tier`, the bundled list with the tail it ships, as
 * the keyboard decodes them, its rows sampled past the list's. `KINETICA_LISTS_PER_BAND` rows a band (150);
 * `KINETICA_LISTS_NAMED=diz-me,bem-vindo` the words read by name. Prints `LISTS` lines.
 */
class ListSizeProbe {

    private class Arm(val name: String, val path: Path, val predictor: WordPredictor, val keys: Set<String>)

    @Test
    fun reportWhatALongerListDoes() {
        assumeTrue("set KINETICA_LISTS=1 to run", System.getenv("KINETICA_LISTS") != null)
        val lang = System.getenv("KINETICA_LISTS_LANG") ?: "de"
        val g = if (lang == "de") TestData.qwertzGeometry() else TestData.qwertyGeometry()
        val paths = listOf("base" to assetPath("${lang}_wordlist.txt")) +
            System.getenv("KINETICA_LISTS_ARMS").orEmpty().split(',').filter { it.contains('=') }
                .map { it.substringBefore('=') to Paths.get(it.substringAfter('=')) }
        val tierPath = if (System.getenv("KINETICA_LISTS_TIER") != null) TailAssets.path(lang) else null
        val arms = paths.map { (name, path) -> arm(name, path, lang, g) } + listOfNotNull(tierPath?.let { tier(it, paths.first().second, lang, g) })
        for (a in arms) {
            println("LISTS arm lang=$lang ${a.name} words=${a.predictor.trie.wordCount} nodes=${a.predictor.trie.nodeCount}")
        }

        val base = arms.first()
        val baseKeys = keysInOrder(base.path)
        val common = baseKeys.filter { it.length >= 2 }.take(COMMON)
        // Rows the largest list adds, sampled per band of its rank.
        val largest = if (tierPath != null) keysInOrder(paths.first().second) + keysInOrder(tierPath) else keysInOrder(arms.last().path)
        // 0-50k: rows a list of the same length adds inside it (pt_pt's hyphenated words); empty for a longer list.
        val bands = listOf(0 to 50_000, 50_000 to 75_000, 75_000 to 100_000, 100_000 to 150_000, 150_000 to 200_000, 200_000 to 300_000)
        val perBand = System.getenv("KINETICA_LISTS_PER_BAND")?.toIntOrNull() ?: PER_BAND
        val rnd = Random(lang.hashCode())
        val tail = bands.associateWith { (lo, hi) ->
            largest.withIndex().filter { (i, w) -> i in lo until hi && w !in base.keys }.map { it.value }
                .shuffled(rnd).take(perBand)
        }.filterValues { it.isNotEmpty() }
        val named = System.getenv("KINETICA_LISTS_NAMED")?.split(',')?.map { AccentFolder.fold(it.lowercase()) }
        val four = named ?: if (lang == "de") listOf("vollstandigkeit", "wirkungsgrad", "fernsehauftritt", "steuerreform") else emptyList()

        val modes = listOf("stroke25", "taps")
        // word -> mode -> arm -> rank of the word in the candidates, -1 when absent
        val ranks = HashMap<String, HashMap<String, IntArray>>()
        val leads = HashMap<String, HashMap<String, Array<String>>>()
        val ns = Array(arms.size) { ArrayList<Long>() }
        val words = (common + tail.values.flatten() + four).distinct()
        // Warm the JIT on every list first.
        repeat(3) { for (a in arms) a.predictor.decode(tokens(common.first(), "stroke25", g), emptyList()) }
        for ((wi, w) in words.withIndex()) {
            for (mode in modes) {
                val t = tokens(w, mode, g)
                val r = IntArray(arms.size)
                val l = Array(arms.size) { "" }
                for (k in arms.indices) {
                    val ai = (wi + k) % arms.size
                    val t0 = System.nanoTime()
                    val out = arms[ai].predictor.decode(t, emptyList())
                    val dt = System.nanoTime() - t0
                    if (mode == "stroke25" && wi < common.size) ns[ai].add(dt)
                    val read = out.map { AccentFolder.fold(it.word.lowercase()) }
                    r[ai] = read.indexOf(w)
                    l[ai] = read.firstOrNull() ?: "-"
                }
                ranks.getOrPut(w) { HashMap() }[mode] = r
                leads.getOrPut(w) { HashMap() }[mode] = l
            }
        }

        for (mode in modes) {
            val baseTop = common.count { ranks.getValue(it).getValue(mode)[0] == 0 }
            for ((ai, a) in arms.withIndex()) {
                if (ai == 0) {
                    println("LISTS common lang=$lang mode=$mode arm=${a.name} n=${common.size} top1=$baseTop")
                    continue
                }
                val lost = common.filter { ranks.getValue(it).getValue(mode)[0] == 0 && ranks.getValue(it).getValue(mode)[ai] != 0 }
                val gained = common.filter { ranks.getValue(it).getValue(mode)[0] != 0 && ranks.getValue(it).getValue(mode)[ai] == 0 }
                val top = common.count { ranks.getValue(it).getValue(mode)[ai] == 0 }
                println(
                    "LISTS common lang=$lang mode=$mode arm=${a.name} n=${common.size} top1=$top lost=${lost.size} " +
                        "gained=${gained.size}",
                )
                for (w in lost.take(60)) println("LISTS lost lang=$lang mode=$mode arm=${a.name} $w -> ${leads.getValue(w).getValue(mode)[ai]}")
            }
            for ((band, ws) in tail) {
                val cells = arms.indices.joinToString(" ") { ai ->
                    val held = ws.count { it in arms[ai].keys }
                    val top = ws.count { it in arms[ai].keys && ranks.getValue(it).getValue(mode)[ai] == 0 }
                    val bar = ws.count { it in arms[ai].keys && ranks.getValue(it).getValue(mode)[ai] in 0 until PAGE }
                    val any = ws.count { it in arms[ai].keys && ranks.getValue(it).getValue(mode)[ai] >= 0 }
                    "${arms[ai].name}=$held/$top/$bar/$any"
                }
                println("LISTS tail lang=$lang mode=$mode band=${band.first / 1000}-${band.second / 1000}k n=${ws.size} held/top1/page1/any $cells")
            }
            for (w in four) {
                println("LISTS four lang=$lang mode=$mode $w ranks=" + arms.indices.joinToString(",") { "${arms[it].name}:${ranks.getValue(w).getValue(mode)[it]}" })
            }
        }
        for ((ai, a) in arms.withIndex()) {
            val sorted = ns[ai].sorted()
            fun at(q: Double) = sorted[((sorted.size - 1) * q).toInt()] / 1e6
            println("LISTS latency lang=$lang arm=${a.name} decodes=${sorted.size} p50=${"%.3f".format(at(0.5))}ms p99=${"%.3f".format(at(0.99))}ms")
        }
    }

    private fun arm(name: String, path: Path, lang: String, g: KeyboardGeometry): Arm {
        val d = Files.newBufferedReader(path).use { DictionaryLoader.load(it, alphabet = Alphabet.forLanguage(lang)) }
        val p = WordPredictor(d.trie, BigramTable.EMPTY, g, d.forms, emptyMap(), language = lang)
        return Arm(name, path, p, keysInOrder(path).toHashSet())
    }

    /** [list] with its [tailPath] as a tier: the keyboard's decode, the list's lead kept. */
    private fun tier(tailPath: Path, list: Path, lang: String, g: KeyboardGeometry): Arm {
        val base = arm("tier", list, lang, g)
        val t = Files.newBufferedReader(tailPath).use { DictionaryLoader.load(it, alphabet = Alphabet.forLanguage(lang)) }
        val d = Files.newBufferedReader(list).use { DictionaryLoader.load(it, alphabet = Alphabet.forLanguage(lang)) }
        val p = WordPredictor(
            d.trie, BigramTable.EMPTY, g, d.forms, emptyMap(), language = lang,
            tail = WordPredictor(t.trie, BigramTable.EMPTY, g, t.forms, emptyMap(), language = lang),
        )
        return Arm("tier", tailPath, p, base.keys + keysInOrder(tailPath))
    }

    /** The list's keys, folded and lowercase as the trie holds them, in list order, each once; a stroke needs two letters. */
    private fun keysInOrder(path: Path): List<String> = Files.readAllLines(path).mapNotNull { line ->
        val w = line.substringBefore('\t')
        if (w.isEmpty() || !line.contains('\t')) null else AccentFolder.fold(w.lowercase())
    }.filter { k -> k.all { it in 'a'..'z' } && k.toSet().size >= 2 }.distinct()

    private fun tokens(w: String, mode: String, g: KeyboardGeometry): List<InputToken> = when (mode) {
        "stroke25" -> listOf(TestData.sloppySwipe(w, g, 0, 60L * w.length, 0.25f))
        else -> w.filter { it != '\'' }.mapIndexed { i, ch ->
            val code = g.alphabet.codeOf(ch)
            val stream = if (g.centerX(code) < g.centerX(g.alphabet.codeOf('g'))) StreamId.LEFT else StreamId.RIGHT
            TestData.tap(ch, g, 150L * i, stream)
        }
    }

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private companion object {
        const val COMMON = 2_000
        const val PER_BAND = 150

        /** The bar's first page: SuggestionBarView.MAX_ZONES words. */
        const val PAGE = 5
    }
}
