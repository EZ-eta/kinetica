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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The word screens write through [WordWrites] only, and it touches the database through the
 * paths the screen always used: an add through LearnedWordAdd (raise, never lower), one
 * commit more, the capital dropped, the row deleted, the block set or lifted.
 */
class WordSheetSourceTest {

    private fun source(name: String): String {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/settings/$name")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/settings/$name")
        assumeTrue("$name not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private val daoWrite = Regex("""\b(dao|userWords\(\)|blockedWords\(\))\.(upsertAdd|addTyped|addWeight|setCase|delete|block|unblock|insertIfAbsent|clearLanguage)\(""")

    @Test
    fun theSheetAndTheListsWriteNoRowThemselves() {
        val sheet = source("WordSheetActivity.kt")
        assertFalse("the sheet writes a row itself", daoWrite.containsMatchIn(sheet))
        assertFalse("the sheet bumps the generation itself", sheet.contains("DICT_GENERATION"))
        val lists = source("DictionarySettingsActivity.kt").substringAfter("// ------------------------------------------------- per-word lists")
            .substringBefore("// -------------------------------------------------------- base import")
        assertFalse("a list writes a row itself", daoWrite.containsMatchIn(lists))
    }

    @Test
    fun wordWritesUsesOnlyTheScreensOwnPaths() {
        val writes = source("WordWrites.kt")
        val used = daoWrite.findAll(writes).map { it.groupValues[2] }.toSet()
        assertEquals(setOf("upsertAdd", "setCase", "delete", "block", "unblock"), used)
        assertTrue("an add goes through LearnedWordAdd", writes.contains("LearnedWordAdd.write(db.userWords(), lang, add, System.currentTimeMillis())"))
        assertFalse("no count is ever lowered by hand", writes.contains("addWeight("))
    }
}
