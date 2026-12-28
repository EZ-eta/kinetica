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

import com.kinetica.keyboard.settings.PersonalWordRows.Order
import com.kinetica.keyboard.settings.PersonalWordRows.Row
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The learned-words list sorted to review what was learned lately: by when a word was added or
 * last used, newest first, as well as by count and by word.
 */
class PersonalWordOrderTest {

    private val day = 86_400_000L

    // `qd` is a fresh misfire, `casa` an old word typed today, `zorro` old and idle.
    private val rows = listOf(
        Row("casa", 9, addedAt = 1 * day, usedAt = 30 * day),
        Row("qd", 2, addedAt = 29 * day, usedAt = 29 * day),
        Row("zorro", 3, addedAt = 2 * day, usedAt = 5 * day),
        Row("abeja", 3, addedAt = 2 * day, usedAt = 5 * day),
    )

    private fun words(order: Order) = PersonalWordRows.ordered(rows, order).map { it.word }

    @Test
    fun mostUsedIsTheCountOrderTheListAlwaysHad() {
        assertEquals(listOf("casa", "abeja", "zorro", "qd"), words(Order.MOST_USED))
        assertEquals(
            PersonalWordRows.sortedForDisplay(rows.map { it.word to it.count }).map { it.first },
            words(Order.MOST_USED),
        )
    }

    @Test
    fun newestAddedPutsAFreshMisfireFirst() {
        assertEquals(listOf("qd", "abeja", "zorro", "casa"), words(Order.ADDED))
    }

    @Test
    fun lastUsedPutsTodaysWordFirst() {
        assertEquals(listOf("casa", "qd", "abeja", "zorro"), words(Order.USED))
    }

    @Test
    fun aToZIsByWord() {
        assertEquals(listOf("abeja", "casa", "qd", "zorro"), words(Order.A_TO_Z))
    }

    @Test
    fun onlyTheDateOrdersShowADate() {
        val qd = rows[1]
        assertEquals(29 * day, PersonalWordRows.shownDate(qd, Order.ADDED))
        assertEquals(29 * day, PersonalWordRows.shownDate(qd, Order.USED))
        assertNull(PersonalWordRows.shownDate(qd, Order.MOST_USED))
        assertNull(PersonalWordRows.shownDate(qd, Order.A_TO_Z))
        // A row with no date shows none, not 1970.
        assertNull(PersonalWordRows.shownDate(Row("x", 1, 0L, 0L), Order.ADDED))
        assertNull(PersonalWordRows.shownDate(Row("x", 1, 0L, 0L), Order.USED))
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
    fun thePickerNamesEveryOrderInEveryLanguage() {
        // The picker's position is the enum's ordinal: one label per order, in its order.
        for (dir in listOf("values", "values-it", "values-pt-rBR")) {
            assertEquals(dir, Order.values().size, items(res("$dir/arrays.xml"), "dict_words_order_entries").size)
        }
        assertEquals("Newest added", items(res("values/arrays.xml"), "dict_words_order_entries")[Order.ADDED.ordinal])
    }
}
