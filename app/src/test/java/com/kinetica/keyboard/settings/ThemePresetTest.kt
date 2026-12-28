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

import com.kinetica.keyboard.ui.KeyBorder
import com.kinetica.keyboard.ui.KeyboardTheme
import com.kinetica.keyboard.ui.ThemePalette
import com.kinetica.keyboard.ui.TrailGradient
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The theme presets: Kinetica is the shipped look, a palette writes its own colours, Custom is read off the values. */
class ThemePresetTest {

    private fun rgb(c: Int) = c and 0xFFFFFF

    @Test
    fun kineticaIsTheLookAsItShips() {
        val xml = PrefsXml.read()
        for ((key, value) in ThemePreset.KINETICA.values) {
            if (key in Prefs.COLOR_HEX_KEYS) {
                assertEquals(key, Prefs.colorHexDefault(key), value)
            } else {
                assertTrue("$key: ${PrefsXml.openTag(xml, key)}", PrefsXml.openTag(xml, key).contains("android:defaultValue=\"$value\""))
            }
        }
        assertEquals(KeyboardConfig.from(MapPrefs(emptyMap())), KeyboardConfig.from(MapPrefs(ThemePreset.KINETICA.values)))
        assertEquals(ThemePreset.KINETICA, ThemePreset.matching(emptyMap<String, Any>(), night = false))
        assertEquals(ThemePreset.KINETICA, ThemePreset.matching(emptyMap<String, Any>(), night = true))
    }

    @Test
    fun everyPresetWritesTheSameKeysAndOnlyThose() {
        val expected = setOf(
            Prefs.THEME_MODE, Prefs.THEME_PALETTE, Prefs.KEY_TEXT_OWN,
            Prefs.KEY_BORDERS, Prefs.KEY_BORDER_OWN, Prefs.KEY_BORDER_STYLE, Prefs.KEY_BORDER_COLOR_HEX, Prefs.KEY_BORDER_COLOR2_HEX,
            Prefs.TRAIL_COLOR, Prefs.TRAIL_COLOR_HEX, Prefs.TRAIL_GRADIENT, Prefs.TRAIL_GRADIENT_HEX,
        )
        assertEquals(expected, ThemePreset.KEYS)
        for (preset in ThemePreset.ALL) assertEquals(preset.toString(), expected, preset.values.keys)
        // Every key is a look key, so the night look has a twin of each.
        assertTrue((ThemePreset.KEYS - Prefs.NIGHT_TWINS.toSet()).isEmpty())
        assertTrue("the row is never stored", Prefs.THEME_PRESET !in ThemePreset.KEYS)
    }

    @Test
    fun aPalettePresetDrawsItsPaletteWithItsAccents() {
        for (p in ThemePalette.values()) {
            val c = KeyboardConfig.from(MapPrefs(ThemePreset(p).values))
            assertEquals(KeyboardTheme.MODE_PALETTE, c.themeMode)
            assertEquals(p.id, c.themePalette)
            assertNull("${p.id}: the palette's own labels show", c.keyTextColor)
            assertTrue(c.keyBorderDp > 0)
            assertEquals(rgb(p.accent), c.keyBorderColor?.let(::rgb))
            assertEquals(KeyBorder.Style.GRADIENT, c.keyBorderStyle)
            assertEquals(rgb(p.accent2), rgb(c.keyBorderColor2))
            assertEquals("custom", c.trailColorMode)
            assertEquals(TrailGradient.LENGTH, c.trailGradient)
            assertEquals(rgb(p.accent2), rgb(c.trailGradientColor))
            assertEquals(rgb(p.accent), HexColor.colorOr(ThemePreset(p).values[Prefs.TRAIL_COLOR_HEX] as String, 0).let(::rgb))
        }
    }

    @Test
    fun anyLaterChangeReadsAsCustom() {
        val nord = ThemePreset(ThemePalette.NORD)
        assertEquals(nord, ThemePreset.matching(nord.values, night = false))
        assertNull(ThemePreset.matching(nord.values + (Prefs.KEY_BORDER_STYLE to "rainbow"), night = false))
        assertNull(ThemePreset.matching(nord.values + (Prefs.KEY_TEXT_OWN to true), night = false))
        assertNull(ThemePreset.matching(mapOf(Prefs.KEY_BORDERS to true), night = false))
        // A colour typed in lower case is the same colour.
        val typed = nord.values + (Prefs.TRAIL_COLOR_HEX to (nord.values[Prefs.TRAIL_COLOR_HEX] as String).lowercase())
        assertEquals(nord, ThemePreset.matching(typed, night = false))
        // A key outside the presets changes nothing.
        assertEquals(nord, ThemePreset.matching(nord.values + (Prefs.TRAIL_WIDTH to 4) + (Prefs.KEY_SPECIAL_SHADE to 0), night = false))
        // Two palettes never share every value.
        assertEquals(ThemePreset.ALL.size, ThemePreset.ALL.map { it.values }.toSet().size)
    }

    @Test
    fun theDayAndNightLooksAreMatchedApart() {
        val latte = ThemePreset(ThemePalette.CATPPUCCIN_LATTE)
        val mocha = ThemePreset(ThemePalette.CATPPUCCIN_MOCHA)
        val night = mocha.values(night = true)
        assertTrue(night.keys.all { it.endsWith(Prefs.NIGHT_SUFFIX) && Prefs.dayKey(it) in ThemePreset.KEYS })
        val stored = latte.values + night
        assertEquals(latte, ThemePreset.matching(stored, night = false))
        assertEquals(mocha, ThemePreset.matching(stored, night = true))
        assertEquals(ThemePreset.KINETICA, ThemePreset.matching(night, night = false))
    }

    @Test
    fun theListIsKineticaThenThePalettes() {
        assertEquals(ThemePreset.KINETICA, ThemePreset.ALL.first())
        assertEquals(ThemePalette.values().toList(), ThemePreset.ALL.drop(1).map { it.palette })
    }

    @Test
    fun aPickWritesItsLookAndReadsTheRowsAgain() {
        // RowSync sets the rows without their listeners: the pick runs the look's rules again.
        val src = String(Files.readAllBytes(
            listOf("src/main/java", "app/src/main/java").map { Paths.get(it, "com/kinetica/keyboard/settings/KeyboardPrefsFragment.kt") }
                .first { Files.exists(it) },
        ))
        assertTrue(src.contains("prefs.edit().putEach(ThemePreset.ALL[which].values(night)).apply()\n                    lookResync[night]?.invoke()"))
        assertTrue(src.contains("if (key != null && Prefs.dayKey(key) in ThemePreset.KEYS) refreshThemePresets()"))
        // The night look copied from the day's at its first switch-on is a write of the same kind.
        val seeded = src.substringAfter("LookSets.seed(prefs)").substringBefore("showLookSets(")
        assertTrue(seeded, seeded.contains("lookResync[true]?.invoke()"))
    }
}
