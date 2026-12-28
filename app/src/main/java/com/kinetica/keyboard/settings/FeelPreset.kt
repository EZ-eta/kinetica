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

/**
 * A feel: one name for the timing, haptics and motion a user would otherwise set row by row. Every
 * preset writes the same keys and nothing else, so picking one after another leaves no trace of
 * the first. Standard is the keyboard as it ships.
 *
 * Which preset is in force is read off the values, never stored as a mode: any later change to one
 * of its keys reads as Custom with no listener writing anything. [Prefs.FEEL] keeps only the last
 * one picked, for Changed settings.
 *
 * Pure, so the bundles and the matching are tested on maps.
 */
enum class FeelPreset(val pref: String, val values: Map<String, Any>) {
    /** The defaults: the autospace at 300 ms, a key press felt, nothing moving. */
    STANDARD("standard", feel(300, 300, intensity = 2, ticks = null, motion = emptySet(), style = "classic")),

    /** Unhurried: the space waits longer, the vibration is soft, nothing moves. */
    CALM("calm", feel(400, 400, intensity = 1, ticks = null, motion = emptySet(), style = "classic")),

    /** Quick: the space comes sooner, a light tick per key crossed, a ring per tap. */
    SWIFT("swift", feel(200, 250, intensity = 1, ticks = 30, motion = setOf(Prefs.MOTION_RINGS), style = "classic")),

    /** Everything on: every motion but the surface, the phosphor trail, ticks and the rhythm meter. */
    LIVELY("lively", feel(300, 300, intensity = 2, ticks = 50, motion = Prefs.FEEL_MOTION_KEYS.toSet(), style = "phosphor"));

    /** Whether every key of this preset holds its value in [stored]; an absent key reads as its default. */
    fun holds(stored: Map<String, *>): Boolean =
        values.all { (key, value) -> (stored[key] ?: STANDARD.values[key]) == value }

    companion object {
        /** The keys every preset writes. */
        val KEYS: Set<String> get() = STANDARD.values.keys

        fun fromPref(value: String?): FeelPreset? = values().firstOrNull { it.pref == value }

        /** The preset [stored] holds now, or null: Custom. */
        fun matching(stored: Map<String, *>): FeelPreset? = values().firstOrNull { it.holds(stored) }

        /**
         * The last preset picked, while its name is still stored; null once it was reset or never
         * picked. Not [matching]: a row changed after the pick still resets back to the pick.
         */
        fun picked(stored: Map<String, *>): FeelPreset? = fromPref(stored[Prefs.FEEL] as? String)
    }
}

/**
 * One preset's values. [ticks] is the swipe tick's strength, null for no ticks; the tick gap stays
 * at its default in every preset. The trail style goes to both looks, so a night look shows it too.
 */
private fun feel(
    swipeDelayMs: Int,
    tapDelayMs: Int,
    intensity: Int,
    ticks: Int?,
    motion: Set<String>,
    style: String,
): Map<String, Any> {
    val out = LinkedHashMap<String, Any>()
    out[Prefs.AUTOSPACE_DELAY_MS] = swipeDelayMs
    out[Prefs.AUTOSPACE_TAP_DELAY_MS] = tapDelayMs
    out[Prefs.VIBRATION] = true
    out[Prefs.VIBRATION_INTENSITY] = intensity
    out[Prefs.SWIPE_TICKS] = ticks != null
    out[Prefs.SWIPE_TICK_STRENGTH] = ticks ?: SwipeTicks.DEFAULT_STRENGTH
    out[Prefs.SWIPE_TICK_GAP_MS] = SwipeTicks.DEFAULT_GAP_MS
    for (key in Prefs.FEEL_MOTION_KEYS) out[key] = key in motion
    out[Prefs.TRAIL_STYLE] = style
    out[Prefs.nightTwin(Prefs.TRAIL_STYLE)] = style
    return out
}
