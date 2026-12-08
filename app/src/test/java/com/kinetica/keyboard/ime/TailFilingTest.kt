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

import com.kinetica.keyboard.engine.BigramTable
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.SharedWordFiling
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.WordPredictor
import org.junit.Assert.assertEquals
import org.junit.Test

/** Under Follow a word no list holds files by the tail that holds it; a word a list holds, as before. */
class TailFilingTest {

    private val g = TestData.qwertyGeometry()

    private fun predictor(lang: String, list: String, tail: String?): WordPredictor {
        val t = tail?.let { DictionaryLoader.load(it.reader().buffered()) }
        val d = DictionaryLoader.load(list.reader().buffered())
        return WordPredictor(
            d.trie, BigramTable.EMPTY, g, d.forms, language = lang,
            tail = t?.let { WordPredictor(it.trie, BigramTable.EMPTY, g, it.forms, language = lang) },
        )
    }

    private val de = predictor("de", "und\t100000\nsteuer\t5000\n", "#top\t100000\nSteuerreform\t13\nfiets\t5\n")
    private val nl = predictor("nl", "en\t100000\nfiets\t8000\n", "#top\t100000\nfietsenstalling\t40\n")
    private val residents = listOf(de to "de", nl to "nl")

    @Test
    fun underFollowATailWordFilesByItsTail() {
        val f = SharedWordFiling()
        f.languageFor(heldByResidents("fiets", residents, listsOnly = true), "nl", listOf("de", "nl"))
        assertEquals(mapOf("de" to de.tailFrequencyByte("Steuerreform")), heldByResidents("Steuerreform", residents, listsOnly = true))
        assertEquals("de", f.languageFor(heldByResidents("Steuerreform", residents, listsOnly = true), "nl", listOf("de", "nl")))
        assertEquals("nl", f.languageFor(heldByResidents("fietsenstalling", residents, listsOnly = true), "de", listOf("de", "nl")))
    }

    @Test
    fun aWordAListHoldsNeverAsksTheTails() {
        // `fiets` is a nl list word and a de tail row: the list decides alone.
        assertEquals(setOf("nl"), heldByResidents("fiets", residents, listsOnly = true).keys)
    }

    @Test
    fun withAPrimaryLanguageTheTailsAreNotAsked() {
        // Provenance files it there: the tail candidate carries its language.
        assertEquals(emptyMap<String, Int>(), heldByResidents("Steuerreform", residents, listsOnly = false))
    }
}
