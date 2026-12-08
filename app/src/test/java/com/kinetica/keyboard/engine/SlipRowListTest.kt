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
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The bundled lists keep a slip row (a short row one key off a far commoner word) at count 1, and
 * every short word a user means at its own count. `generate_assets.py --short-junk` writes them.
 */
class SlipRowListTest {

    private fun counts(lang: String): Map<String, Long> {
        val path: Path? = listOf(
            Paths.get("src/main/assets/dictionaries/${lang}_wordlist.txt"),
            Paths.get("app/src/main/assets/dictionaries/${lang}_wordlist.txt"),
        ).firstOrNull { Files.exists(it) }
        assumeTrue("$lang wordlist unavailable", path != null)
        return Files.readAllLines(path!!).mapNotNull { line ->
            val p = line.split("\t")
            if (p.size == 2) p[0] to p[1].toLong() else null
        }.toMap()
    }

    @Test
    fun theSlipRowsSitAtCountOne() {
        val en = counts("en")
        val it = counts("it")
        for (w in listOf("kr", "thr", "jt")) assertEquals("en $w", 1L, en[w])
        assertEquals("it jt", 1L, it["jt"])
    }

    @Test
    fun theShortWordsMeantKeepTheirCounts() {
        val en = counts("en")
        val it = counts("it")
        for (w in listOf("mr", "tv", "km", "kg", "dr", "pm", "lf", "id", "yo", "ir", "os", "ut")) {
            assertTrue("en $w ${en[w]}", (en[w] ?: 0L) > 100L)
        }
        for (w in listOf("tv", "km", "kg", "ti", "ne", "ma", "di")) {
            assertTrue("it $w ${it[w]}", (it[w] ?: 0L) > 100L)
        }
    }
}
