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

import com.kinetica.keyboard.engine.DictionaryLoader.ListHit
import com.kinetica.keyboard.settings.PersonalWordRows.Row
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Learned words split into new words and list words reweighted (#75): `the`, typed a
 * thousand times, sat first among the words learning added.
 */
class LearnedSplitTest {

    private fun row(word: String, count: Int = 3) = Row(word, count, 0L, 0L)

    private val list = mapOf(
        "the" to ListHit(1, listOf("the"), 500_000),
        "perche" to ListHit(3, listOf("perché"), 40_000),
        "kyra" to ListHit(27_341, listOf("kyra"), 12),
    )
    private val tail = mapOf("steuerreform" to ListHit(812, listOf("Steuerreform"), 3))

    private val split = LearnedSplit.split(
        listOf(row("the", 1200), row("quinndi"), row("perche"), row("Steuerreform"), row("kyra"), row("Dennis")),
        list, tail,
    )

    @Test
    fun aListWordIsReweightedWithItsRowAndAMadeUpWordIsNew() {
        assertEquals(listOf("quinndi", "Dennis"), split.newWords.map { it.word })
        assertEquals(listOf("the", "perche", "Steuerreform", "kyra"), split.reweighted.map { it.word })
        assertEquals(1, split.reweighted.first { it.word == "the" }.rank)
    }

    @Test
    fun anAccentLeftOffAndACapitalFoldOntoTheListsKey() {
        assertEquals(3, split.reweighted.first { it.word == "perche" }.rank)
        val tailed = split.reweighted.first { it.word == "Steuerreform" }
        assertEquals(0, tailed.rank)
        assertEquals(812, tailed.tailRank)
    }

    @Test
    fun aListWordHeldLowercaseIsMarkedForTheCapitalBar() {
        assertEquals(true, split.reweighted.first { it.word == "the" }.listLowercase)
        // `perche` is held only as `perché`, a tail noun only by the tail: neither has the higher bar.
        assertEquals(false, split.reweighted.first { it.word == "perche" }.listLowercase)
        assertEquals(false, split.reweighted.first { it.word == "Steuerreform" }.listLowercase)
        assertEquals(false, split.newWords.first { it.word == "quinndi" }.listLowercase)
    }

    @Test
    fun aWordHeldOnlyCapitalizedCarriesThatCapital() {
        assertEquals("Steuerreform", split.reweighted.first { it.word == "Steuerreform" }.listCapital)
        assertEquals(null, split.reweighted.first { it.word == "the" }.listCapital)
        assertEquals(null, split.reweighted.first { it.word == "perche" }.listCapital)
    }

    @Test
    fun aBlockedListWordStaysAListWord() {
        // The hits ignore the block: a learned row of a blocked list word is still a list word.
        assertEquals(27_341, split.reweighted.first { it.word == "kyra" }.rank)
    }
}
