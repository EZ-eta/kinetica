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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** The calibration store's Android half: its file, its exclusions, and the export that never reads it. */
class TapCalibrationStoreSourceTest {

    @Test
    fun neitherBackupNorDeviceTransferCarriesTheCalibration() {
        assertEquals("tap_calibration", TapCalibrationStore.FILE)
        val exclude = "<exclude domain=\"sharedpref\" path=\"${TapCalibrationStore.FILE}.xml\" />"
        val full = read("app/src/main/res/xml/backup_rules.xml")
        assertTrue(full.contains(exclude))
        val rules = read("app/src/main/res/xml/data_extraction_rules.xml")
        assertTrue(rules.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>").contains(exclude))
        assertTrue(rules.substringAfter("<device-transfer>").substringBefore("</device-transfer>").contains(exclude))
        assertFalse(full.contains("<include"))
        assertFalse(rules.contains("<include"))
    }

    @Test
    fun theStoreIsItsOwnFileAndTheExportNeverReadsIt() {
        val store = read("app/src/main/java/com/kinetica/keyboard/settings/TapCalibrationStore.kt")
        assertTrue(store.contains("getSharedPreferences(FILE, Context.MODE_PRIVATE)"))
        assertFalse(store.contains("getDefaultSharedPreferences"))
        for (rel in listOf("BackupRun.kt", "Backup.kt")) {
            val src = read("app/src/main/java/com/kinetica/keyboard/settings/$rel")
            assertFalse(rel, src.contains("TapCalibrationStore"))
            assertFalse(rel, src.contains("CalibrationRecord"))
        }
    }

    @Test
    fun theScreenNamesEachWordToTheKeyboardAndLetsGoWhenClosed() {
        val screen = read("app/src/main/java/com/kinetica/keyboard/settings/TapCalibrationActivity.kt")
        val show = screen.substringAfter("private fun show() {").substringBefore("private fun clearField()")
        assertTrue(show.contains("field.privateImeOptions = EditorState.calibrationField(due)"))
        // The keyboard reads a field's options only when its input starts.
        val clear = screen.substringAfter("private fun clearField() {").substringBefore("private fun refusal(")
        assertTrue(clear.contains("restartInput(field)"))
        assertTrue(screen.contains("imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING"))
        val destroy = screen.substringAfter("override fun onDestroy() {").substringBefore("override fun onOutcome(")
        assertTrue(destroy.contains("if (CalibrationSession.listener === this) CalibrationSession.listener = null"))
        // An outcome posted before a rotation lands on a screen already gone.
        val outcome = screen.substringAfter("override fun onOutcome(").substringBefore("private fun restart()")
        assertTrue(outcome.indexOf("if (isFinishing || isDestroyed) return") in 0 until outcome.indexOf("when (outcome)"))
        val manifest = read("app/src/main/AndroidManifest.xml")
        val entry = manifest.substringAfter("android:name=\".settings.TapCalibrationActivity\"").substringBefore("/>")
        assertTrue(entry, entry.contains("android:exported=\"false\""))
    }

    private fun read(rel: String): String {
        val direct = Paths.get(rel.removePrefix("app/"))
        val p: Path = if (Files.exists(direct)) direct else Paths.get(rel)
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }
}
