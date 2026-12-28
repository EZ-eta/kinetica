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

import com.kinetica.keyboard.keys.DeleteSpan
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

/** One list for where word slides stop, read from the old switch only while the list is unset. */
class WordSlideStopsTest {

    private fun migrated(vararg stored: Pair<String, Any>): EditablePrefs =
        EditablePrefs(mapOf(*stored)).also { WordSlideStops.migrate(it) }

    @Test
    fun theOldSwitchOnIsPiecesOffOrMissingIsWholeWords() {
        assertEquals(WordSlideStops.PIECES, MapPrefs.config(mapOf(Prefs.BACKSPACE_PUNCTUATION_STOPS to true)).wordSlideStops)
        assertEquals(WordSlideStops.WORDS, MapPrefs.config(mapOf(Prefs.BACKSPACE_PUNCTUATION_STOPS to false)).wordSlideStops)
        assertEquals(WordSlideStops.WORDS, MapPrefs.config().wordSlideStops)
    }

    @Test
    fun theNewKeyWinsOverTheOldSwitch() {
        val stored = mapOf(Prefs.WORD_SLIDE_STOPS to "marks", Prefs.BACKSPACE_PUNCTUATION_STOPS to true)
        assertEquals(WordSlideStops.MARKS, MapPrefs.config(stored).wordSlideStops)
        assertEquals("marks", migrated(*stored.toList().toTypedArray()).values[Prefs.WORD_SLIDE_STOPS])
    }

    @Test
    fun migrateWritesTheChoiceAndRemovesTheSwitch() {
        val p = migrated(Prefs.BACKSPACE_PUNCTUATION_STOPS to true)
        assertEquals("pieces", p.values[Prefs.WORD_SLIDE_STOPS])
        assertFalse(p.contains(Prefs.BACKSPACE_PUNCTUATION_STOPS))
        assertEquals("words", migrated(Prefs.BACKSPACE_PUNCTUATION_STOPS to false).values[Prefs.WORD_SLIDE_STOPS])
        // Nothing to migrate writes nothing: the list shows its default.
        assertFalse(migrated(Prefs.AUTOSPACE to true).contains(Prefs.WORD_SLIDE_STOPS))
    }

    @Test
    fun eachChoiceMapsToItsWalkAndAnUnknownValueIsWholeWords() {
        assertEquals(DeleteSpan.Granularity.WORDS, WordSlideStops.WORDS.granularity)
        assertEquals(DeleteSpan.Granularity.PIECES, WordSlideStops.PIECES.granularity)
        assertEquals(DeleteSpan.Granularity.MARKS, WordSlideStops.MARKS.granularity)
        for (c in WordSlideStops.entries) {
            assertEquals(c, MapPrefs.config(mapOf(Prefs.WORD_SLIDE_STOPS to c.value)).wordSlideStops)
        }
        assertEquals(WordSlideStops.WORDS, MapPrefs.config(mapOf(Prefs.WORD_SLIDE_STOPS to "all")).wordSlideStops)
    }

    @Test
    fun theListOffersEveryChoiceAndShipsTheCodeDefault() {
        val arrays = res("values/arrays.xml")
        val values = items(arrays, "word_slide_stops_values")
        assertEquals(WordSlideStops.entries.map { it.value }, values)
        assertEquals(values.size, items(arrays, "word_slide_stops_entries").size)
        for (dir in listOf("values-it", "values-pt-rBR")) {
            assertEquals(dir, values.size, items(res("$dir/arrays.xml"), "word_slide_stops_entries").size)
        }
        val prefs = res("xml/keyboard_prefs.xml")
        val default = Regex("""android:key="${Prefs.WORD_SLIDE_STOPS}"[^>]*?android:defaultValue="([^"]+)"""")
            .find(prefs)?.groupValues?.get(1)
        assertEquals(Prefs.DEFAULT_WORD_SLIDE_STOPS, default)
        assertEquals(WordSlideStops.WORDS.value, Prefs.DEFAULT_WORD_SLIDE_STOPS)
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
