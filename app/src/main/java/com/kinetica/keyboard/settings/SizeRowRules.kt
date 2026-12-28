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

import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.Posture

/**
 * Size and layout rows whose value nothing reads under the posture's other settings, and why.
 * A tablet user moved sliders that could not act and lost good values; such a row is shown
 * disabled with the reason, its value kept. Each rule mirrors the code path that reads the value.
 */
object SizeRowRules {

    enum class Reason {
        /** The arrangement is taken only under Layout mode Full width (`LayoutTransforms.project`). */
        LAYOUT_NOT_FULL,
        /** The gap tears the block only under Keys Split to the edges. */
        KEYS_NOT_SPLIT,
        /** An upright large screen arranges like landscape only with that switch on. */
        WIDE_ARRANGEMENT_OFF,
        /** The zone exists only with Spaceless space on. */
        SPACELESS_OFF,
        /** The columns are drawn only with Recent words on. */
        RECENT_WORDS_OFF,
        /** Word dropdowns replace the recent columns (`KeyboardConfig.recentColumns`). */
        DROPDOWNS_ON,
    }

    /**
     * One posture's values the rules read, from its `KeyboardConfig`. [arrangementApplies] is the
     * posture's `LandscapeArrangement.appliesTo` answer: always true sideways.
     */
    data class Reading(
        val layoutMode: LayoutMode,
        val arrangement: LandscapeArrangement,
        val arrangementApplies: Boolean,
        val spacelessSpace: Boolean,
        val recentWords: Boolean,
        val wordDropdowns: Boolean,
    )

    /** The base keys a rule covers. */
    val KEYS: List<String> = listOf(
        Prefs.LANDSCAPE_ARRANGEMENT, Prefs.LANDSCAPE_SPLIT_GAP_PCT, Prefs.SPACELESS_WIDTH_PCT, Prefs.RECENT_TEXT_PCT,
    )

    /**
     * Every row a rule covers, as its stored key to its base key and posture. The outer upright
     * posture has no arrangement rows: its key is the sideways one's (`Prefs.postureKey`).
     */
    fun rows(): Map<String, Pair<String, Posture>> {
        val out = LinkedHashMap<String, Pair<String, Posture>>()
        for (posture in Posture.values()) {
            for (base in KEYS) {
                if (base in Prefs.ARRANGEMENT_KEYS && posture == Posture.OUTER_UPRIGHT) continue
                out[Prefs.postureKey(base, posture)] = base to posture
            }
        }
        return out
    }

    /** Why [baseKey] does nothing under [r], or null when it acts. */
    fun reason(baseKey: String, r: Reading): Reason? = when (baseKey) {
        Prefs.LANDSCAPE_ARRANGEMENT -> arrangementReason(r)
        Prefs.LANDSCAPE_SPLIT_GAP_PCT -> arrangementReason(r)
            ?: Reason.KEYS_NOT_SPLIT.takeIf { r.arrangement != LandscapeArrangement.SPLIT }
        Prefs.SPACELESS_WIDTH_PCT -> Reason.SPACELESS_OFF.takeIf { !r.spacelessSpace }
        Prefs.RECENT_TEXT_PCT -> when {
            !r.recentWords -> Reason.RECENT_WORDS_OFF
            r.wordDropdowns -> Reason.DROPDOWNS_ON
            else -> null
        }
        else -> null
    }

    private fun arrangementReason(r: Reading): Reason? = when {
        !r.arrangementApplies -> Reason.WIDE_ARRANGEMENT_OFF
        r.layoutMode != LayoutMode.FULL -> Reason.LAYOUT_NOT_FULL
        else -> null
    }
}
