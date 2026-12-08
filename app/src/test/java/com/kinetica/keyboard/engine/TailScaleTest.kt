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
import org.junit.Test

/** A tail's frequency bytes read on its list's scale: the same count, the same byte, trie and forms alike. */
class TailScaleTest {

    private fun load(text: String): LoadedDictionary = DictionaryLoader.load(BufferedReader(StringReader(text)))

    private fun byteOf(d: LoadedDictionary, word: String): Int = d.trie.frequency(d.trie.nodeFor(word))

    @Test
    fun aTailRowScoresAsAListRowOfTheSameCount() {
        val list = load("ich\t5890279\nhaus\t50\n")
        val tail = load("#top\t5890279\nsteuerreform\t50\n")
        assertEquals(byteOf(list, "haus"), byteOf(tail, "steuerreform"))
        assertEquals(Trie.freqByteFor(50, 5_890_279L), byteOf(tail, "steuerreform"))
    }

    @Test
    fun aTailsSpellingsScoreOnTheListsScaleToo() {
        val tail = load("#top\t5890279\nSteuerreform\t50\nsteuerreform\t20\n")
        val forms = tail.forms.getValue(tail.trie.nodeFor("steuerreform"))
        assertEquals(listOf("Steuerreform", "steuerreform"), forms.map { it.display })
        assertEquals(Trie.freqByteFor(50, 5_890_279L), forms[0].freqByte)
        assertEquals(Trie.freqByteFor(20, 5_890_279L), forms[1].freqByte)
    }

    @Test
    fun theTopLineIsNoWord() {
        val tail = load("#top\t5890279\nsteuerreform\t50\n")
        assertEquals(1, tail.trie.wordCount)
        assertFalse(tail.forms.values.flatten().any { it.display.startsWith("#") })
    }

    @Test
    fun withoutTheTopLineATailReadsItsOwnTop() {
        // The line is the only scale a tail has: its commonest row would otherwise read as the list's.
        assertEquals(255, byteOf(load("steuerreform\t50\n"), "steuerreform"))
    }
}
