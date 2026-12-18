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

package com.kinetica.keyboard.ui

import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.PrefsXml
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trail style setting: the default draws as before, each style is read, the rows match the code. */
class TrailStyleTest {

    @Test
    fun anUpgradeDrawsTheClassicTrail() {
        assertEquals(TrailStyle.CLASSIC, KeyboardConfig.from(MapPrefs(emptyMap())).trailStyle)
        assertEquals(TrailStyle.CLASSIC, TrailStyle.fromPref("junk"))
        assertEquals(TrailStyle.CLASSIC, TrailStyle.fromPref(null))
        for (s in TrailStyle.values()) {
            assertEquals(s, KeyboardConfig.from(MapPrefs(mapOf(Prefs.TRAIL_STYLE to s.pref))).trailStyle)
        }
    }

    @Test
    fun onlyTheBeamOutlastsTheLine() {
        assertEquals(TrailLife.LIFE_MS, TrailStyle.CLASSIC.lifeMs)
        assertEquals(TrailLife.LIFE_MS, TrailStyle.WAVE.lifeMs)
        assertEquals(Phosphor.LIFE_MS, TrailStyle.PHOSPHOR.lifeMs)
        assertTrue(TrailStyle.PHOSPHOR.lifeMs > TrailLife.LIFE_MS)
    }

    @Test
    fun aStyleIsALookWithARowInEachGroup() {
        assertTrue(Prefs.TRAIL_STYLE in Prefs.NIGHT_TWINS)
        val xml = PrefsXml.read()
        for (key in listOf(Prefs.TRAIL_STYLE, Prefs.nightTwin(Prefs.TRAIL_STYLE))) {
            val tag = PrefsXml.openTag(xml, key)
            assertTrue(tag, tag.contains("android:defaultValue=\"${Prefs.DEFAULT_TRAIL_STYLE}\""))
            assertTrue(tag, tag.contains("@array/trail_style_values"))
        }
        assertEquals(Prefs.DEFAULT_TRAIL_STYLE, TrailStyle.CLASSIC.pref)
        val arrays = String(Files.readAllBytes(PrefsXml.resource("values/arrays.xml")))
        val values = arrays.substringAfter("name=\"trail_style_values\"").substringBefore("</string-array>")
        assertEquals(TrailStyle.values().map { it.pref }, Regex("<item>([^<]+)</item>").findAll(values).map { it.groupValues[1] }.toList())
    }
}
