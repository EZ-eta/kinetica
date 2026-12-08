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

package com.kinetica.keyboard.data

import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.LoadedDictionary
import java.io.BufferedReader
import java.io.Reader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportGuardTest {

    private val bundled = "Haus\t900\nauto\t800\nreform\t100\n"

    /** An imported list too large for the heap: reading it runs out of memory, as on the phone. */
    private class OutOfMemoryReader : Reader() {
        override fun read(cbuf: CharArray, off: Int, len: Int): Int = throw OutOfMemoryError("probe heap")
        override fun close() = Unit
    }

    private fun open(lang: String, imports: Set<String>): BufferedReader =
        BufferedReader(if (lang in imports) OutOfMemoryReader() else StringReader(bundled))

    @Test
    fun aLoadThatRunsOutOfMemoryFallsBackToTheBundledList() {
        val marked = ArrayList<Pair<String, ImportGuard.Failure>>()
        val opened = ArrayList<Set<String>>()
        val guarded = ImportGuard.withFallback(setOf("de"), { l, f -> marked.add(l to f) }) { imports ->
            opened.add(imports)
            open("de", imports).use { DictionaryLoader.load(it) }
        }
        val dict: LoadedDictionary? = guarded.value
        assertNotNull(dict)
        assertTrue(dict!!.trie.contains("haus"))
        assertTrue(dict.trie.contains("reform"))
        assertEquals(listOf("de" to ImportGuard.Failure.MEMORY), marked)
        assertEquals(listOf(setOf("de"), emptySet<String>()), opened)
        assertEquals(setOf("de"), guarded.fellBack)
        assertNull(guarded.error)
    }

    @Test
    fun everyImportOfTheLoadIsMarkedWhicheverListRanOut() {
        // The third, bundled, list fails behind a large first one: both imports are dropped.
        val marked = ArrayList<String>()
        val guarded = ImportGuard.withFallback(setOf("de", "nl"), { l, _ -> marked.add(l) }) { imports ->
            if (imports.isNotEmpty()) throw OutOfMemoryError("third list")
            "bundled"
        }
        assertEquals("bundled", guarded.value)
        assertEquals(setOf("de", "nl"), marked.toSet())
    }

    @Test
    fun anOutOfMemoryWithNoImportIsAFailedLoadNotAThrow() {
        val marked = ArrayList<String>()
        var runs = 0
        val guarded = ImportGuard.withFallback(emptySet(), { l, _ -> marked.add(l) }) { _ ->
            runs++
            throw OutOfMemoryError("bundled lists alone")
        }
        assertNull(guarded.value)
        assertNotNull(guarded.error)
        assertEquals(1, runs)
        assertTrue(marked.isEmpty())
    }

    @Test
    fun aSecondFailureIsAFailedLoadWithTheImportsMarked() {
        val err = OutOfMemoryError("both")
        val guarded = ImportGuard.withFallback<String>(setOf("de"), { _, _ -> }) { throw err }
        assertNull(guarded.value)
        assertSame(err, guarded.error)
        assertEquals(setOf("de"), guarded.fellBack)
    }

    @Test
    fun aLoadThatFitsOpensTheImportAndMarksNothing() {
        val marked = ArrayList<String>()
        val guarded = ImportGuard.withFallback(setOf("de"), { l, _ -> marked.add(l) }) { it }
        assertEquals(setOf("de"), guarded.value)
        assertTrue(guarded.fellBack.isEmpty())
        assertTrue(marked.isEmpty())
    }

    @Test
    fun aMarkedImportIsNeverOpened() {
        for (f in ImportGuard.Failure.values()) assertFalse(ImportGuard.opensImport(true, f, 10, 100))
    }

    @Test
    fun anImportOverTheCapIsNeverOpened() {
        // The reported German file: made before the cap, its additions past it.
        assertFalse(ImportGuard.opensImport(true, null, 101, 100))
        assertTrue(ImportGuard.opensImport(true, null, 100, 100))
        // No info: opened, the memory fallback still covers it.
        assertTrue(ImportGuard.opensImport(true, null, null, 100))
        assertFalse(ImportGuard.opensImport(false, null, 10, 100))
    }
}
