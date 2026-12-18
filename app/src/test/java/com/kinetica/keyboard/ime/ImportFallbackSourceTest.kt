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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The resident load and the import run on Android threads with no JVM reach: an error escaping
 * either kills the keyboard, so their catches are read off the source.
 */
class ImportFallbackSourceTest {

    private val residents by lazy { ImeSources.declaring("internal class ResidentDictionaries").text }

    @Test
    fun theLoadThreadCatchesOutOfMemory() {
        val thread = residents.substring(residents.indexOf("Thread({"), residents.indexOf("\"kinetica-dict-load\""))
        assertTrue(thread.contains("catch (e: OutOfMemoryError)"))
    }

    @Test
    fun everyResidentListIsBuiltInsideTheGuard() {
        val guard = residents.indexOf("ImportGuard.withFallback(imports, ::markImportFailed)")
        assertTrue("the load goes through the guard", guard >= 0)
        val end = residents.indexOf("val built = guarded.value", guard)
        val body = residents.substring(guard, end)
        assertTrue(body.contains("reuse.take(scope, main) { buildResident(main, open, tailBy) }"))
        assertTrue(body.contains("loadResident(scope, it.copy(opened = it.lang in open), open, tailBy, \"secondary\")"))
        assertTrue(body.contains("loadResident(scope, it.copy(opened = it.lang in open), open, tailBy, \"third\")"))
        // Outside the guard no list is opened or built: one there escapes the fallback.
        val outside = residents.substring(0, guard) + residents.substring(end)
        val opens = Regex("openWordlist\\(").findAll(outside).count()
        // The declaration and buildResident's own call, which runs inside the guard.
        assertTrue("openWordlist called outside the guard", opens == 2)
        val builds = Regex("buildResident\\(").findAll(outside).count()
        // The declaration and loadResident's call, which runs inside the guard.
        assertTrue("buildResident called outside the guard", builds == 2)
        // The tails too, and none for a language whose import is open.
        assertTrue(body.contains("val lists = listOfNotNull(mainInputs, altInputs, extraInputs)"))
        assertTrue(body.contains("val tails = lists.filter { it.lang !in open }.mapNotNull(::loadTail)"))
        assertTrue("loadTail called outside the guard", Regex("loadTail\\b").findAll(outside).count() == 1)
    }

    @Test
    fun aMarkedOrOversizeImportIsNeverOpened() {
        assertTrue(residents.contains(".filterTo(HashSet()) { importInUse(it) }"))
        assertTrue(residents.contains("ImportGuard.opensImport(true, failure, added, KineticaConstants.IMPORT_MAX_ADDED_ROWS)"))
        assertTrue(residents.contains("if (lang in imports) {\n            DictionaryStore.wordlistOverride(context, lang).inputStream()"))
    }

    @Test
    fun theImportCatchesOutOfMemoryAndWritesWholeFilesOnly() {
        val settings = read("app/src/main/java/com/kinetica/keyboard/settings/DictionarySettingsActivity.kt")
        val import = settings.substring(settings.indexOf("private fun importBase("), settings.indexOf("// ---------------------------------------------------- personal im/export"))
        assertTrue(import.contains("catch (e: OutOfMemoryError)"))
        assertTrue(import.contains("DictionaryStore.pendingOverride(this, lang)"))
        assertTrue(import.contains("renameTo(DictionaryStore.wordlistOverride(this, lang))"))
        assertTrue(import.contains("DictionaryStore.clearFailure(this, lang)"))
        assertTrue(!import.contains("StringBuilder("))
    }

    private fun read(rel: String): String {
        val direct = Paths.get(rel.removePrefix("app/"))
        val p: Path = if (Files.exists(direct)) direct else Paths.get(rel)
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }
}
