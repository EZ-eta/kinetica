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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a list holds a word, read for the word screens with the load's own parse and fold. */
class ListHitsTest {

    private val list = """
        #top	500000
        the	500000
        The	900
        perché	40000
        casa	30000
        not a row
        Haus	20000
        haus	10
        tab	no count
        gaa	1
    """.trimIndent()

    private fun hits(vararg words: String) = DictionaryLoader.listHits(BufferedReader(StringReader(list)), words.toList())

    @Test
    fun theRankIsTheRowOfTheKeysFirstSpellingAndTopIsNoRow() {
        val h = hits("the", "casa", "gaa")
        assertEquals(1, h.getValue("the").rank)
        assertEquals(4, h.getValue("casa").rank)
        // Rows only: the #top line and lines that parse as no row are not counted.
        assertEquals(7, h.getValue("gaa").rank)
    }

    @Test
    fun keysFoldCaseAndAccentsAsTheLoadDoes() {
        val h = hits("The", "perche", "HAUS")
        assertEquals(listOf("the", "The"), h.getValue("the").spellings)
        assertEquals(listOf("perché"), h.getValue("perche").spellings)
        assertEquals(3, h.getValue("perche").rank)
        assertEquals(listOf("Haus", "haus"), h.getValue("haus").spellings)
        assertEquals(20000, h.getValue("haus").count)
    }

    @Test
    fun onlyTheAskedKeysAreKept() {
        val h = hits("casa", "zzyzx")
        assertEquals(setOf("casa"), h.keys)
        assertNull(h["zzyzx"])
        assertTrue(hits().isEmpty())
        assertFalse("a non-row line is no word", hits("not a row").containsKey("not a row"))
    }
}
