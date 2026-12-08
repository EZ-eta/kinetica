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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tail assets as `generate_assets.py --tail` writes them: the list's top count first, rows past
 * the list only, English left out. A tail key the list holds would be offered twice; a wrong top
 * count rescales every tail word against the list's.
 */
class TailListTest {

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/dictionaries/$name")
        if (Files.exists(direct)) return direct
        return Paths.get("app/src/main/assets/dictionaries/$name")
    }

    private fun rows(name: String): List<Pair<String, Int>> =
        Files.readAllLines(assetPath(name)).filter { it.isNotEmpty() && !it.startsWith("#") }.map {
            val (w, c) = it.split('\t')
            w to c.toInt()
        }

    private fun keys(name: String): Set<String> = rows(name).mapTo(HashSet()) { AccentFolder.fold(it.first) }

    @Test
    fun theFiveLanguagesShipATailAndNoOtherDoes() {
        val dir = assetPath("en_wordlist.txt").parent
        val tails = Files.list(dir).use { s -> s.map { it.fileName.toString() }.filter { it.endsWith("_tail.txt") }.toList() }
        assertEquals(TAILS.keys.map { "${it}_tail.txt" }.toSet(), tails.toSet())
    }

    @Test
    fun aTailOpensWithItsListsTopCount() {
        for (lang in TAILS.keys) {
            val first = Files.readAllLines(assetPath("${lang}_tail.txt")).first()
            val top = rows("${lang}_wordlist.txt").maxOf { it.second }
            assertEquals(lang, "#top\t$top", first)
        }
    }

    @Test
    fun aTailHoldsRowsPastTheListOnlyAtFiveOrMore() {
        val english = keys("en_wordlist.txt")
        for ((lang, size) in TAILS) {
            val tail = rows("${lang}_tail.txt")
            val list = keys("${lang}_wordlist.txt")
            assertEquals(lang, size, tail.size)
            val low = tail.filter { it.second < 5 }
            assertTrue("$lang counts under 5: ${low.take(5)}", low.isEmpty())
            val listed = tail.filter { AccentFolder.fold(it.first) in list }
            assertTrue("$lang tail rows the list holds: ${listed.take(5)}", listed.isEmpty())
            val inEnglish = tail.filter { AccentFolder.fold(it.first) in english }
            assertTrue("$lang tail rows the English list holds: ${inEnglish.take(5)}", inEnglish.isEmpty())
        }
    }

    @Test
    fun germanCompoundsTatoebaNeverSawTakeTheirHeadsCapital() {
        val words = rows("de_tail.txt").mapTo(HashSet()) { it.first }
        for (w in listOf("Steuerreform", "Fernsehauftritt", "Vollständigkeit")) {
            assertTrue("missing $w", w in words)
            assertTrue("$w lowercase too", w.lowercase() !in words)
        }
    }

    private companion object {
        // Norwegian's full list runs out of rows seen 5 times or more at 58 657.
        val TAILS = linkedMapOf("de" to 100_000, "nl" to 100_000, "no" to 58_657, "pl" to 100_000, "it" to 100_000)
    }
}
