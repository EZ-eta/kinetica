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

import com.kinetica.keyboard.layout.Posture

/**
 * The posture groups of Size and layout, each a header row over a category of rows. Only the
 * screen in hand's two are shown, the outer screen's or the large screen's: the other's preview
 * would draw on the wrong panel. The group of the posture held starts open, its twin closed.
 */
object SizeGroups {

    const val PORTRAIT_HEADER = "pref_size_portrait"
    const val PORTRAIT_ROWS = "pref_size_portrait_rows"
    const val LANDSCAPE_HEADER = "pref_size_landscape"
    const val LANDSCAPE_ROWS = "pref_size_landscape_rows"
    const val INNER_HEADER = "pref_size_inner"
    const val INNER_ROWS = "pref_size_inner_rows"
    const val INNER_LANDSCAPE_HEADER = "pref_size_inner_landscape"
    const val INNER_LANDSCAPE_ROWS = "pref_size_inner_landscape_rows"

    /** Header key to the key of the rows it opens and closes. */
    val GROUPS: Map<String, String> = mapOf(
        PORTRAIT_HEADER to PORTRAIT_ROWS,
        LANDSCAPE_HEADER to LANDSCAPE_ROWS,
        INNER_HEADER to INNER_ROWS,
        INNER_LANDSCAPE_HEADER to INNER_LANDSCAPE_ROWS,
    )

    /** Rows key to the posture its rows set. */
    val POSTURES: Map<String, Posture> = mapOf(
        PORTRAIT_ROWS to Posture.OUTER_UPRIGHT,
        LANDSCAPE_ROWS to Posture.OUTER_SIDEWAYS,
        INNER_ROWS to Posture.INNER_UPRIGHT,
        INNER_LANDSCAPE_ROWS to Posture.INNER_SIDEWAYS,
    )

    /** Each posture's size preview. */
    fun previewKey(posture: Posture): String = "pref_size_preview" + posture.suffix

    /** Switches that act on a large screen held upright only, in its group. */
    val INNER_UPRIGHT_ONLY: List<String> = listOf(Prefs.WIDE_ARRANGEMENT, Prefs.SQUARE_AS_LANDSCAPE)

    /** Whether [rows] starts open with the settings held in [inHand]. */
    fun startsOpen(rows: String, inHand: Posture): Boolean = POSTURES[rows] == inHand

    /**
     * Every row key of the other screen's two postures, headers, groups and previews included:
     * hidden, out of the search and out of Changed settings while [inHand] is shown. Outside
     * Size and layout this hides the upright bar sizes of the Suggestion bar screen on a large
     * screen, which hold its own, and the setup's other height.
     */
    fun hiddenOn(inHand: Posture): Set<String> {
        val other = Posture.values().filter { it.inner != inHand.inner }
        val keys = mutableSetOf<String>()
        for ((header, rows) in GROUPS) {
            if (POSTURES.getValue(rows).inner != inHand.inner) keys += listOf(header, rows)
        }
        for (posture in other) {
            keys += previewKey(posture)
            for (key in Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS) keys += Prefs.postureKey(key, posture)
        }
        if (!inHand.inner) keys += INNER_UPRIGHT_ONLY
        return keys
    }

    /**
     * [key] as the screen in hand shows it: a tip or a link naming the other screen's row opens
     * this screen's row for the same posture held the same way.
     */
    fun shownKey(key: String, inHand: Posture): String {
        for (posture in Posture.values()) {
            if (posture.inner == inHand.inner) continue
            for (base in Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS) {
                if (Prefs.postureKey(base, posture) == key) {
                    return Prefs.postureKey(base, Posture.of(inHand.inner, posture.sideways))
                }
            }
        }
        return key
    }
}
