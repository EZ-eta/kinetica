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

import android.annotation.SuppressLint
import android.content.SharedPreferences
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.ui.BarMetrics

/**
 * A large screen's sizes, filled once from the nearest posture the first time it is shown, so
 * unfolding or a tablet starts from what that screen read before and nothing moves.
 */
object PosturePrefs {

    /** Whether [posture] exists: the outer two always, a large-screen one once filled. */
    fun seen(prefs: SharedPreferences, posture: Posture): Boolean =
        !posture.inner || prefs.getBoolean(Prefs.postureSeenKey(posture), false)

    /**
     * Fills [posture] from [Posture.nearest] on its first visit and marks it. Every key is
     * written, defaults too: the source's default is not always the target's (a square screen
     * starts from landscape's height). Run before anything reads the posture's sizes or the
     * settings inflate. Returns the source, or null when nothing was copied.
     */
    @SuppressLint("ApplySharedPref") // the config read right after must see the copies
    fun visit(prefs: SharedPreferences, posture: Posture, landscapeTreated: Boolean): Posture? {
        if (seen(prefs, posture)) return null
        val from = Posture.nearest(posture, { seen(prefs, it) }, landscapeTreated) ?: return null
        val e = prefs.edit()
        for (key in Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS) {
            when (val value = effective(prefs, key, from)) {
                is Int -> e.putInt(Prefs.postureKey(key, posture), value)
                is String -> e.putString(Prefs.postureKey(key, posture), value)
            }
        }
        e.putBoolean(Prefs.postureSeenKey(posture), true)
        e.commit()
        DecodeTrace.log { "  posture copied to=${posture.traceName} from=${from.traceName}" }
        return from
    }

    /**
     * What [posture] reads for [key]: its own stored copy, else the outer copy of the same way of
     * holding, else the upright one, else the code's default for that way of holding. The height
     * never falls back to upright: landscape's always had a default of its own. The outer screen
     * upright never arranges, so its arrangement is the sideways one.
     */
    fun effective(prefs: SharedPreferences, key: String, posture: Posture): Any {
        val outer = Posture.of(inner = false, sideways = posture.sideways)
        val chain = if (key == Prefs.KEYBOARD_HEIGHT_PCT) listOf(posture, outer) else listOf(posture, outer, Posture.OUTER_UPRIGHT)
        for (p in chain) {
            val v = stored(prefs, Prefs.postureKey(key, p))
            if (v != null) return v
        }
        return defaultOf(key, posture.sideways, prefs.getBoolean(Prefs.DRAG_HANDLE, Prefs.DEFAULT_DRAG_HANDLE))
    }

    /** An Int or String stored under [key], or null; a value of another type is not ours. */
    private fun stored(prefs: SharedPreferences, key: String): Any? {
        if (!prefs.contains(key)) return null
        return prefs.all[key]?.takeIf { it is Int || it is String }
    }

    fun intOf(prefs: SharedPreferences, key: String, posture: Posture): Int = effective(prefs, key, posture) as? Int
        ?: defaultOf(key, posture.sideways, prefs.getBoolean(Prefs.DRAG_HANDLE, Prefs.DEFAULT_DRAG_HANDLE)) as Int

    fun stringOf(prefs: SharedPreferences, key: String, posture: Posture): String = effective(prefs, key, posture) as? String
        ?: defaultOf(key, posture.sideways, prefs.getBoolean(Prefs.DRAG_HANDLE, Prefs.DEFAULT_DRAG_HANDLE)) as String

    /** The code default of one of [Prefs.POSTURE_KEYS] or [Prefs.ARRANGEMENT_KEYS]. */
    fun defaultOf(key: String, sideways: Boolean, legacyHandleOn: Boolean): Any = when (key) {
        Prefs.KEYBOARD_HEIGHT_PCT -> if (sideways) Prefs.DEFAULT_HEIGHT_PCT_LANDSCAPE else Prefs.DEFAULT_HEIGHT_PCT
        Prefs.LAYOUT_MODE -> Prefs.DEFAULT_LAYOUT_MODE
        Prefs.LANDSCAPE_ARRANGEMENT -> Prefs.DEFAULT_LANDSCAPE_ARRANGEMENT
        Prefs.LANDSCAPE_SPLIT_GAP_PCT -> Prefs.DEFAULT_LANDSCAPE_SPLIT_GAP_PCT
        Prefs.SIDE_PAD_DP -> Prefs.DEFAULT_SIDE_PAD_DP
        Prefs.BOTTOM_PAD_DP -> Prefs.DEFAULT_BOTTOM_PAD_DP
        Prefs.HOME_ROW_SPREAD_PCT -> Prefs.DEFAULT_HOME_ROW_SPREAD_PCT
        Prefs.SPACELESS_WIDTH_PCT -> Prefs.DEFAULT_SPACELESS_WIDTH_PCT
        Prefs.DRAG_HANDLE_DP -> KeyboardHeights.handleDp(null, legacyHandleOn)
        Prefs.SUGGESTION_BAR_DP -> Prefs.DEFAULT_SUGGESTION_BAR_DP
        Prefs.BAR_TEXT_PCT -> BarMetrics.TEXT_PCT_DEFAULT
        Prefs.RECENT_TEXT_PCT -> BarMetrics.RECENT_PCT_DEFAULT
        else -> throw IllegalArgumentException("not a posture key: $key")
    }
}
