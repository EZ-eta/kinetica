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
import org.junit.Assume.assumeTrue
import org.junit.Test

/** What a held shift does to the slides, read from the old swap switch only while the list is unset. */
class ShiftSlideTest {

    private fun migrated(vararg stored: Pair<String, Any>): EditablePrefs =
        EditablePrefs(mapOf(*stored)).also { ShiftSlide.migrate(it) }

    @Test
    fun theOldSwitchOnIsSwapTheStepOffOrMissingIsNothing() {
        assertEquals(ShiftSlide.STEP, MapPrefs.config(mapOf(Prefs.SHIFT_SWAPS_SLIDES to true)).shiftSlide)
        assertEquals(ShiftSlide.OFF, MapPrefs.config(mapOf(Prefs.SHIFT_SWAPS_SLIDES to false)).shiftSlide)
        assertEquals(ShiftSlide.OFF, MapPrefs.config().shiftSlide)
    }

    @Test
    fun theNewKeyWinsOverTheOldSwitch() {
        val stored = mapOf(Prefs.SHIFT_SLIDE to "select", Prefs.SHIFT_SWAPS_SLIDES to true)
        assertEquals(ShiftSlide.SELECT, MapPrefs.config(stored).shiftSlide)
        assertEquals("select", migrated(*stored.toList().toTypedArray()).values[Prefs.SHIFT_SLIDE])
    }

    @Test
    fun migrateWritesTheChoiceAndRemovesTheSwitch() {
        val p = migrated(Prefs.SHIFT_SWAPS_SLIDES to true)
        assertEquals("step", p.values[Prefs.SHIFT_SLIDE])
        assertFalse(p.contains(Prefs.SHIFT_SWAPS_SLIDES))
        assertEquals("off", migrated(Prefs.SHIFT_SWAPS_SLIDES to false).values[Prefs.SHIFT_SLIDE])
        // Nothing to migrate writes nothing: the list shows its default.
        assertFalse(migrated(Prefs.AUTOSPACE to true).contains(Prefs.SHIFT_SLIDE))
    }

    @Test
    fun eachChoiceReadsBackAndAnUnknownValueIsNothing() {
        for (c in ShiftSlide.entries) {
            assertEquals(c, MapPrefs.config(mapOf(Prefs.SHIFT_SLIDE to c.value)).shiftSlide)
        }
        assertEquals(ShiftSlide.OFF, MapPrefs.config(mapOf(Prefs.SHIFT_SLIDE to "both")).shiftSlide)
    }

    @Test
    fun theListOffersEveryChoiceAndShipsTheCodeDefault() {
        val arrays = res("values/arrays.xml")
        val values = items(arrays, "shift_slide_values")
        assertEquals(ShiftSlide.entries.map { it.value }, values)
        assertEquals(values.size, items(arrays, "shift_slide_entries").size)
        for (dir in listOf("values-it", "values-pt-rBR")) {
            assertEquals(dir, values.size, items(res("$dir/arrays.xml"), "shift_slide_entries").size)
        }
        val prefs = res("xml/keyboard_prefs.xml")
        val default = Regex("""android:key="${Prefs.SHIFT_SLIDE}"[^>]*?android:defaultValue="([^"]+)"""")
            .find(prefs)?.groupValues?.get(1)
        assertEquals(Prefs.DEFAULT_SHIFT_SLIDE, default)
        assertEquals(ShiftSlide.OFF.value, Prefs.DEFAULT_SHIFT_SLIDE)
    }

    @Test
    fun everyStoreThatReadsOldSettingsMigratesIt() {
        // The service at start, the settings before inflation, and a restored backup from before the list.
        for (rel in listOf("ime/KineticaIME.kt", "settings/KeyboardPrefsFragment.kt", "settings/BackupRun.kt")) {
            assertEquals(rel, true, src(rel).contains("ShiftSlide.migrate("))
        }
    }

    private fun src(rel: String): String {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/$rel")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/$rel")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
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
}
