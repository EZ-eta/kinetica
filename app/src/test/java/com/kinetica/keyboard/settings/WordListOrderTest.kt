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

import com.kinetica.keyboard.settings.PersonalWordRows.Row
import com.kinetica.keyboard.settings.WordListRows.BlockedOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The block list's orders and the shared list rules every word list reads. */
class WordListOrderTest {

    private val day = 86_400_000L
    private val blocked = listOf(
        Row("kyra", 0, 3 * day, 0L),
        Row("asd", 0, 9 * day, 0L),
        Row("qd", 0, 9 * day, 0L),
        Row("zzz", 0, 1 * day, 0L),
    )

    private fun words(order: BlockedOrder) = WordListRows.orderedBlocked(blocked, order).map { it.word }

    @Test
    fun aToZIsByWord() {
        assertEquals(listOf("asd", "kyra", "qd", "zzz"), words(BlockedOrder.A_TO_Z))
    }

    @Test
    fun newestBlockedPutsTheLatestFirstAndTiesGoAlphabetical() {
        assertEquals(listOf("asd", "qd", "kyra", "zzz"), words(BlockedOrder.NEWEST))
        assertEquals(words(BlockedOrder.NEWEST), WordListRows.orderedBlocked(blocked.reversed(), BlockedOrder.NEWEST).map { it.word })
    }

    @Test
    fun onlyNewestShowsTheBlockDate() {
        assertEquals(9 * day, WordListRows.shownBlockedDate(blocked[1], BlockedOrder.NEWEST))
        assertNull(WordListRows.shownBlockedDate(blocked[1], BlockedOrder.A_TO_Z))
        // A row with no date shows none rather than 1 January 1970.
        assertNull(WordListRows.shownBlockedDate(Row("x", 0, 0L, 0L), BlockedOrder.NEWEST))
    }

    @Test
    fun theSearchFoldsAccentsAndKeepsTheListsOrder() {
        val rows = listOf(Row("perché", 4, 0L, 0L), Row("casa", 9, 0L, 0L), Row("Perugia", 2, 0L, 0L))
        assertEquals(listOf("perché", "Perugia"), WordListRows.filtered(rows, " PER") { it.word }.map { it.word })
        assertEquals(listOf("perché"), WordListRows.filtered(rows, "perche") { it.word }.map { it.word })
        assertEquals(rows, WordListRows.filtered(rows, "  ") { it.word })
        // A hyphen is searched as written: folded away, it was a blank query and listed every word.
        val hyphen = listOf(Row("diz-me", 1, 0L, 0L), Row("casa", 9, 0L, 0L))
        assertEquals(listOf("diz-me"), WordListRows.filtered(hyphen, "-") { it.word }.map { it.word })
    }

    @Test
    fun ticksAreWordsAndOutliveTheFilterButNotTheirRow() {
        val rows = listOf(Row("asd", 0, 0L, 0L), Row("kyra", 0, 0L, 0L), Row("qd", 0, 0L, 0L))
        val checked = setOf("qd", "gone", "asd")
        val shown = WordListRows.filtered(rows, "q") { it.word }
        assertEquals(listOf(0), WordListRows.checkedPositions(shown, checked) { it.word })
        assertEquals(listOf("asd", "qd"), WordListRows.ticked(rows, checked) { it.word })
    }

    private fun res(rel: String): String {
        val direct = Paths.get("src/main/res/$rel")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/res/$rel")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun items(xml: String, name: String): List<String> {
        val block = Regex("""<string-array name="$name"[^>]*>(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: return emptyList()
        return Regex("""<item>([^<]*)</item>""").findAll(block).map { it.groupValues[1] }.toList()
    }

    @Test
    fun theBlockedPickerNamesEveryOrderInEveryLanguage() {
        for (dir in listOf("values", "values-it", "values-pt-rBR")) {
            assertEquals(dir, BlockedOrder.values().size, items(res("$dir/arrays.xml"), "dict_blocked_order_entries").size)
        }
        assertEquals("Newest blocked", items(res("values/arrays.xml"), "dict_blocked_order_entries")[BlockedOrder.NEWEST.ordinal])
    }
}
