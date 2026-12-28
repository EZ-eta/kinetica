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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The published palettes: every flavour readable as drawn, light where its authors made it light. */
class ThemePaletteTest {

    private fun file(rel: String): Path? =
        listOf(Paths.get(rel), Paths.get("app").resolve(rel)).firstOrNull { Files.exists(it) }

    private fun items(xml: String, name: String): List<String> =
        Regex("<item>([^<]*)</item>").findAll(xml.substringAfter("name=\"$name\"").substringBefore("</string-array>"))
            .map { it.groupValues[1] }.toList()

    @Test
    fun theLabelsReadOnTheKeysOfEveryPalette() {
        // The golden: 4.5:1 is WCAG's body text bar, and a key label is the one text a user must read.
        for (p in ThemePalette.values()) {
            val t = KeyboardTheme.fromPalette(p)
            val ratio = Hsv.contrast(t.keyText, t.key)
            assertTrue("${p.id} labels on keys ${"%.2f".format(ratio)}", ratio >= 4.5)
        }
    }

    @Test
    fun theOtherTextClearsTheWarningLineOfEveryPalette() {
        // Special keys, the bar's words and its lead: at least TextContrast's 3:1, under which the
        // own text colour row warns. Tokyo Night Day's labels reach 4.5:1 on its lightest colour only.
        for (p in ThemePalette.values()) {
            val t = KeyboardTheme.fromPalette(p)
            for ((what, text, on) in listOf(
                Triple("special keys", t.keyText, t.keySpecial),
                Triple("bar words", t.suggestionText, t.suggestionBg),
                Triple("lead word", t.suggestionPrimary, t.suggestionBg),
            )) {
                val ratio = Hsv.contrast(text, on)
                assertTrue("${p.id} $what ${"%.2f".format(ratio)}", ratio >= TextContrast.MIN_RATIO)
            }
        }
    }

    @Test
    fun aLightFlavourHasALightBoard() {
        // Catches a light flavour mapped through the dark roles, or the reverse.
        for (p in ThemePalette.values()) {
            assertEquals(p.id, p.light, Hsv.luminance(p.base) > 0.5)
            assertEquals("${p.id} text against the board", p.light, Hsv.luminance(p.text) < Hsv.luminance(p.base))
        }
    }

    @Test
    fun theKeysStandOutFromTheBoard() {
        for (p in ThemePalette.values()) {
            val ratio = Hsv.contrast(p.surface, p.base)
            assertTrue("${p.id} keys on board ${"%.2f".format(ratio)}", ratio >= 1.1)
            if (p.light) assertTrue("${p.id}: light keys sit brighter", Hsv.luminance(p.surface) > Hsv.luminance(p.base))
        }
    }

    @Test
    fun theFlavoursAreTheOnesAgreed() {
        val byFamily = ThemePalette.values().groupBy { it.family }.mapValues { (_, v) -> v.map { it.id } }
        assertEquals(listOf("catppuccin_latte", "catppuccin_frappe", "catppuccin_macchiato", "catppuccin_mocha"), byFamily[ThemePalette.Family.CATPPUCCIN])
        assertEquals(listOf("rose_pine", "rose_pine_moon", "rose_pine_dawn"), byFamily[ThemePalette.Family.ROSE_PINE])
        assertEquals(listOf("kanagawa_wave", "kanagawa_dragon", "kanagawa_lotus"), byFamily[ThemePalette.Family.KANAGAWA])
        assertEquals(listOf("nord"), byFamily[ThemePalette.Family.NORD])
        assertEquals(listOf("dracula", "alucard"), byFamily[ThemePalette.Family.DRACULA])
        assertEquals(listOf("gruvbox_dark", "gruvbox_light"), byFamily[ThemePalette.Family.GRUVBOX])
        assertEquals(listOf("tokyo_night", "tokyo_night_storm", "tokyo_night_moon", "tokyo_night_day"), byFamily[ThemePalette.Family.TOKYO_NIGHT])
        assertEquals(19, ThemePalette.values().map { it.id }.toSet().size)
        // Spot values against the projects' files, one per family.
        assertEquals(0xFF1E1E2E.toInt(), ThemePalette.CATPPUCCIN_MOCHA.special)
        assertEquals(0xFFC4A7E7.toInt(), ThemePalette.ROSE_PINE.accent)
        assertEquals(0xFFDCD7BA.toInt(), ThemePalette.KANAGAWA_WAVE.text)
        assertEquals(0xFF88C0D0.toInt(), ThemePalette.NORD.accent)
        assertEquals(0xFF282A36.toInt(), ThemePalette.DRACULA.special)
        assertEquals(0xFFFBF1C7.toInt(), ThemePalette.GRUVBOX_LIGHT.surface)
        assertEquals(0xFF3760BF.toInt(), ThemePalette.TOKYO_NIGHT_DAY.text)
    }

    @Test
    fun anUnknownIdDrawsTheDefault() {
        assertEquals(ThemePalette.CATPPUCCIN_MOCHA, ThemePalette.fromId(null))
        assertEquals(ThemePalette.CATPPUCCIN_MOCHA, ThemePalette.fromId("solarized"))
        assertEquals(ThemePalette.NORD, ThemePalette.fromId("nord"))
    }

    @Test
    fun theRowListsThePalettesInOrder() {
        val f = file("src/main/res/values/arrays.xml")
        assumeTrue("arrays.xml not found", f != null)
        val xml = String(Files.readAllBytes(f!!))
        assertEquals(ThemePalette.values().map { it.title }, items(xml, "theme_palette_entries"))
        assertEquals(ThemePalette.values().map { it.id }, items(xml, "theme_palette_values"))
        assertTrue(KeyboardTheme.MODE_PALETTE in items(xml, "theme_mode_values"))
    }

    @Test
    fun theSourcesShipWithTheApp() {
        val f = file("../THIRD_PARTY_NOTICES") ?: file("THIRD_PARTY_NOTICES")
        assumeTrue("THIRD_PARTY_NOTICES not found", f != null)
        val notices = String(Files.readAllBytes(f!!))
        for (source in listOf(
            "github.com/catppuccin/palette", "github.com/rose-pine/rose-pine-palette", "github.com/rebelot/kanagawa.nvim",
            "github.com/nordtheme/nord", "draculatheme.com/spec", "github.com/morhetz/gruvbox", "github.com/folke/tokyonight.nvim",
        )) assertTrue(source, notices.contains(source))
        assertTrue(notices.contains("ui/ThemePalette.kt"))
    }
}
