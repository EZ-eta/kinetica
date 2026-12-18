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
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The daily backup's Android half, read off disk: the field-open hook on the database thread and a
 * run that turns every failure into a line for the Backup screen.
 */
class DailyBackupSourceTest {

    private val ime by lazy { ImeSources.declaring("class KineticaIME").text }
    private fun settings(file: String): String {
        val rel = "src/main/java/com/kinetica/keyboard/settings/$file"
        val p = listOf(Paths.get(rel), Paths.get("app/$rel")).first { Files.exists(it) }
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private val runner by lazy { settings("DailyBackupRunner.kt") }
    private val run by lazy { settings("BackupRun.kt") }
    private val screen by lazy { settings("BackupSettingsActivity.kt") }

    @Test
    fun aFieldOpeningChecksTheDailyBackupOnTheDatabaseThread() {
        val start = ime.indexOf("override fun onStartInputView(")
        val body = ime.substring(start, ime.indexOf("\n    }\n", start))
        assertTrue(body.contains("DailyBackupRunner.maybeRun(this, dbExecutor)"))
    }

    @Test
    fun everyFailureIsStoredNeverThrown() {
        val run = runner.substring(runner.indexOf("private fun runNow("))
        for (caught in listOf("SecurityException", "IOException", "RuntimeException")) {
            assertTrue(caught, run.contains("catch (e: $caught)"))
        }
        assertTrue(run.contains("putString(Prefs.DAILY_BACKUP_FAILURE"))
        assertTrue(runner.contains("catch (e: RejectedExecutionException)"))
    }

    @Test
    fun aDayWithoutPairsNeverEmptiesThePairsInUse() {
        assertTrue(run.contains("val clearPairs = replace && (source !is Source.Daily || result.data.phrases.isNotEmpty())"))
        val apply = run.substring(run.indexOf("private fun apply("))
        val guard = apply.indexOf("if (clearPairs) {")
        assertTrue(guard >= 0)
        assertTrue(apply.indexOf("db.userBigrams().clearLanguage(lang)") > guard)
        assertTrue(apply.indexOf("db.nextPasses().clearLanguage(lang)") > guard)
    }

    @Test
    fun thePickedFolderIsKeptAcrossReboots() {
        val keep = screen.substring(screen.indexOf("private fun keepFolder("))
        assertTrue(keep.contains("takePersistableUriPermission(uri, flags)"))
        assertTrue(keep.contains("releasePersistableUriPermission(old, flags)"))
    }
}
