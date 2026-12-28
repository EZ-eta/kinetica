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

import com.kinetica.keyboard.ime.SwipeTicks
import com.kinetica.keyboard.ui.Motion
import com.kinetica.keyboard.ui.TrailStyle
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feel presets: Standard is the shipped keyboard, every preset writes the same keys, Custom is read off the values. */
class FeelPresetTest {

    private fun arrays(path: String): String = String(Files.readAllBytes(PrefsXml.resource(path)))

    private fun items(xml: String, name: String): List<String> =
        Regex("<item>([^<]*)</item>").findAll(xml.substringAfter("name=\"$name\"").substringBefore("</string-array>"))
            .map { it.groupValues[1] }.toList()

    @Test
    fun standardIsTheKeyboardAsItShips() {
        val xml = PrefsXml.read()
        for ((key, value) in FeelPreset.STANDARD.values) {
            val tag = PrefsXml.openTag(xml, key)
            assertTrue("$key: $tag", tag.contains("android:defaultValue=\"$value\""))
        }
        assertEquals(FeelPreset.STANDARD, FeelPreset.matching(emptyMap<String, Any>()))
        val shipped = KeyboardConfig.from(MapPrefs(emptyMap()))
        val standard = KeyboardConfig.from(MapPrefs(FeelPreset.STANDARD.values))
        assertEquals(shipped, standard)
    }

    @Test
    fun everyPresetWritesTheSameKeysAndOnlyThose() {
        for (feel in FeelPreset.values()) assertEquals(feel.name, FeelPreset.KEYS, feel.values.keys)
        val expected = setOf(
            Prefs.AUTOSPACE_DELAY_MS, Prefs.AUTOSPACE_TAP_DELAY_MS, Prefs.VIBRATION, Prefs.VIBRATION_INTENSITY,
            Prefs.SWIPE_TICKS, Prefs.SWIPE_TICK_STRENGTH, Prefs.SWIPE_TICK_GAP_MS,
            Prefs.TRAIL_STYLE, Prefs.nightTwin(Prefs.TRAIL_STYLE),
        ) + Prefs.FEEL_MOTION_KEYS
        assertEquals(expected, FeelPreset.KEYS)
        assertEquals(Prefs.MOTION_KEYS - Prefs.MOTION_SURFACE - Prefs.MOTION_DRIFT, Prefs.FEEL_MOTION_KEYS)
        assertTrue("the drift in no feel: it costs frames at rest", Prefs.MOTION_DRIFT !in FeelPreset.KEYS)
        assertTrue("the surface in no feel: it costs frames at rest", Prefs.MOTION_SURFACE !in FeelPreset.KEYS)
        assertTrue("no key renamed", Prefs.FEEL !in FeelPreset.KEYS)
    }

    @Test
    fun eachPresetIsReadAsWritten() {
        // Every value is a step of its slider and inside the config's clamps, so the screen shows it as set.
        val steps = items(arrays("values/arrays.xml"), "timing_steps_autospace").map { it.trim().toInt() }
        for (feel in FeelPreset.values()) {
            val c = KeyboardConfig.from(MapPrefs(feel.values))
            assertTrue(feel.name, feel.values[Prefs.AUTOSPACE_DELAY_MS] in steps && feel.values[Prefs.AUTOSPACE_TAP_DELAY_MS] in steps)
            assertEquals(feel.values[Prefs.AUTOSPACE_DELAY_MS], c.autospaceDelayMs.toInt())
            assertEquals(feel.values[Prefs.AUTOSPACE_TAP_DELAY_MS], c.autospaceTapDelayMs.toInt())
            assertEquals(feel.values[Prefs.VIBRATION_INTENSITY], c.vibrationIntensity)
            assertEquals(feel.values[Prefs.SWIPE_TICK_STRENGTH], c.swipeTickStrength)
            assertEquals(TrailStyle.fromPref(feel.values[Prefs.TRAIL_STYLE] as String).pref, feel.values[Prefs.TRAIL_STYLE])
        }
    }

    @Test
    fun theFourFeelsAreTheOnesAgreed() {
        fun config(feel: FeelPreset) = KeyboardConfig.from(MapPrefs(feel.values))
        val calm = config(FeelPreset.CALM)
        assertEquals(400L, calm.autospaceDelayMs.toLong())
        assertEquals(1, calm.vibrationIntensity)
        assertEquals(Motion(), calm.motion)
        val swift = config(FeelPreset.SWIFT)
        assertEquals(200L, swift.autospaceDelayMs.toLong())
        assertEquals(250L, swift.autospaceTapDelayMs.toLong())
        assertTrue(swift.swipeTicks)
        assertEquals(30, swift.swipeTickStrength)
        assertEquals(Motion(rings = true), swift.motion)
        val lively = config(FeelPreset.LIVELY)
        assertEquals(Motion(rings = true, ripple = true, spring = true, pill = true, wind = true, flight = true, flash = true, meter = true), lively.motion)
        assertEquals(TrailStyle.PHOSPHOR, lively.trailStyle)
        assertEquals(50, lively.swipeTickStrength)
        assertEquals(SwipeTicks.DEFAULT_GAP_MS, lively.swipeTickGapMs)
        assertEquals("the night look too", "phosphor", FeelPreset.LIVELY.values[Prefs.nightTwin(Prefs.TRAIL_STYLE)])
    }

    @Test
    fun anyLaterChangeReadsAsCustom() {
        assertEquals(FeelPreset.LIVELY, FeelPreset.matching(FeelPreset.LIVELY.values))
        assertEquals(FeelPreset.CALM, FeelPreset.matching(FeelPreset.CALM.values + (Prefs.FEEL to "lively")))
        assertNull(FeelPreset.matching(FeelPreset.LIVELY.values + (Prefs.AUTOSPACE_DELAY_MS to 350)))
        assertNull(FeelPreset.matching(mapOf(Prefs.MOTION_WIND to true)))
        // The surface is left as it is: on, it keeps the feel's name.
        assertEquals(FeelPreset.LIVELY, FeelPreset.matching(FeelPreset.LIVELY.values + (Prefs.MOTION_SURFACE to true)))
        assertEquals(FeelPreset.STANDARD, FeelPreset.matching(mapOf(Prefs.MOTION_SURFACE to true)))
        assertEquals(FeelPreset.LIVELY, FeelPreset.matching(FeelPreset.LIVELY.values + (Prefs.MOTION_DRIFT to true)))
        // A key outside the feels changes nothing.
        assertEquals(FeelPreset.SWIFT, FeelPreset.matching(FeelPreset.SWIFT.values + (Prefs.TRAIL_WIDTH to 4)))
    }

    @Test
    fun thePickIsReadFromItsKey() {
        assertEquals(FeelPreset.SWIFT, FeelPreset.picked(mapOf(Prefs.FEEL to "swift")))
        assertNull(FeelPreset.picked(emptyMap<String, Any>()))
        assertNull(FeelPreset.picked(mapOf(Prefs.FEEL to "junk")))
    }

    @Test
    fun theListMatchesThePresetsInOrder() {
        val en = arrays("values/arrays.xml")
        // The dialog reads each name by the preset's place: the English names are the presets' own.
        assertEquals(FeelPreset.values().map { it.pref.replaceFirstChar(Char::uppercase) }, items(en, "feel_entries"))
        assertEquals(FeelPreset.values().size, items(en, "feel_summaries").size)
        for (dir in listOf("values-it", "values-pt-rBR")) {
            val t = arrays("$dir/arrays.xml")
            assertEquals(dir, FeelPreset.values().size, items(t, "feel_entries").size)
            assertEquals(dir, FeelPreset.values().size, items(t, "feel_summaries").size)
        }
    }

    @Test
    fun aPickWritesOnlyItsOwnKeys() {
        val rel = "src/main/java/com/kinetica/keyboard/settings/KeyboardPrefsFragment.kt"
        val p = Paths.get(rel).let { if (Files.exists(it)) it else Paths.get("app/$rel") }
        val src = String(Files.readAllBytes(p))
        val apply = src.substringAfter("private fun applyFeel(").substringBefore("\n    }\n")
        assertTrue(apply, apply.contains("LinkedHashMap<String, Any?>(feel.values)"))
        assertEquals(apply, 1, Regex("writes\\[").findAll(apply).count())
        assertTrue(apply.contains("writes[Prefs.FEEL] ="))
        val reset = src.substringAfter("private fun reset(keys: List<String>)").substringBefore("\n    }\n")
        assertTrue(reset, reset.contains("ChangedSettings.resetWrites(keys, withXmlDefaults(ctx), FeelPreset.picked(prefs.all))"))
    }
}
