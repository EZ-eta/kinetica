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

/**
 * A theme preset: one pick for the look's colours, as [FeelPreset] is for timing and motion. Every
 * preset writes the same [KEYS] and nothing else, so picking one after another leaves no trace of
 * the first; width, shade, image and trail style stay the user's.
 *
 * [KINETICA] writes the shipped look back. A palette preset draws the [ThemePalette], turns the own
 * text colour off so its labels show, and runs the borders and the trail from its accent to its
 * second accent.
 *
 * Which preset is in force is read off the values, never stored: any later change reads as Custom.
 * The day and night looks are matched apart, each under its own keys.
 */
data class ThemePreset(val palette: ThemePalette?) {

    /** The day look's keys and values; [values] with night = true puts them under the night keys. */
    val values: Map<String, Any> = if (palette == null) shipped() else from(palette)

    fun values(night: Boolean): Map<String, Any> =
        if (night) values.mapKeys { (k, _) -> Prefs.nightTwin(k) } else values

    /**
     * Whether every key holds this preset's value in [stored], under the [night] keys or the day's.
     * An absent key reads as shipped; a colour is compared as a colour, so a typed `#cba6f7` holds.
     */
    fun holds(stored: Map<String, *>, night: Boolean): Boolean = values.all { (key, value) ->
        val held = stored[if (night) Prefs.nightTwin(key) else key] ?: KINETICA_VALUES[key]
        if (key in HEX_KEYS) HexColor.parse(held as? String) == HexColor.parse(value as String) else held == value
    }

    companion object {
        private val KINETICA_VALUES: Map<String, Any> = shipped()

        val KINETICA = ThemePreset(null)

        /** Kinetica first, then the palettes in [ThemePalette]'s order: the list's order. */
        val ALL: List<ThemePreset> = listOf(KINETICA) + ThemePalette.values().map { ThemePreset(it) }

        /** The day keys every preset writes. */
        val KEYS: Set<String> get() = KINETICA_VALUES.keys

        private val HEX_KEYS = setOf(
            Prefs.KEY_BORDER_COLOR_HEX, Prefs.KEY_BORDER_COLOR2_HEX, Prefs.TRAIL_COLOR_HEX, Prefs.TRAIL_GRADIENT_HEX,
        )

        /** The preset the [night] or day look holds now, or null: Custom. */
        fun matching(stored: Map<String, *>, night: Boolean): ThemePreset? = ALL.firstOrNull { it.holds(stored, night) }

        /** The rows' defaults, written out so the rows on screen follow (RowSync skips an absent key). */
        private fun shipped(): Map<String, Any> = preset(
            mode = Prefs.DEFAULT_THEME_MODE,
            palette = Prefs.DEFAULT_THEME_PALETTE,
            borders = Prefs.DEFAULT_KEY_BORDERS,
            borderOwn = Prefs.DEFAULT_KEY_BORDER_OWN,
            borderStyle = Prefs.DEFAULT_KEY_BORDER_STYLE,
            border = Prefs.DEFAULT_KEY_BORDER_COLOR_HEX,
            border2 = Prefs.DEFAULT_KEY_BORDER_COLOR2_HEX,
            trail = Prefs.DEFAULT_TRAIL_COLOR,
            trailHex = Prefs.DEFAULT_TRAIL_COLOR_HEX,
            gradient = Prefs.DEFAULT_TRAIL_GRADIENT,
            gradientHex = Prefs.DEFAULT_TRAIL_GRADIENT_HEX,
        )

        private fun from(p: ThemePalette): Map<String, Any> = preset(
            mode = KeyboardTheme.MODE_PALETTE,
            palette = p.id,
            borders = true,
            borderOwn = true,
            borderStyle = KeyBorder.Style.GRADIENT.stored,
            border = HexColor.format(p.accent),
            border2 = HexColor.format(p.accent2),
            trail = CUSTOM_TRAIL,
            trailHex = HexColor.format(p.accent),
            gradient = TrailGradient.LENGTH.pref,
            gradientHex = HexColor.format(p.accent2),
        )

        private const val CUSTOM_TRAIL = "custom"

        private fun preset(
            mode: String,
            palette: String,
            borders: Boolean,
            borderOwn: Boolean,
            borderStyle: String,
            border: String,
            border2: String,
            trail: String,
            trailHex: String,
            gradient: String,
            gradientHex: String,
        ): Map<String, Any> = linkedMapOf(
            Prefs.THEME_MODE to mode,
            Prefs.THEME_PALETTE to palette,
            Prefs.KEY_TEXT_OWN to false,
            Prefs.KEY_BORDERS to borders,
            Prefs.KEY_BORDER_OWN to borderOwn,
            Prefs.KEY_BORDER_STYLE to borderStyle,
            Prefs.KEY_BORDER_COLOR_HEX to border,
            Prefs.KEY_BORDER_COLOR2_HEX to border2,
            Prefs.TRAIL_COLOR to trail,
            Prefs.TRAIL_COLOR_HEX to trailHex,
            Prefs.TRAIL_GRADIENT to gradient,
            Prefs.TRAIL_GRADIENT_HEX to gradientHex,
        )
    }
}
