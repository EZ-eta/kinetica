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

import android.content.SharedPreferences
import com.kinetica.keyboard.layout.Posture

/**
 * Which stored cut of the background image a posture draws. A large screen with no cut of its own
 * draws the one it drew before postures, picked by the landscape rule, until its own is framed.
 */
object BackdropCuts {

    /** [posture]'s cut in [look] (a look's view, LookSets), or empty; [landscape] the old rule's answer. */
    fun of(look: SharedPreferences, posture: Posture, landscape: Boolean): String {
        look.getString(Prefs.backdropCropKey(posture), null)?.takeIf { it.isNotEmpty() }?.let { return it }
        // The outer screen's fallback is its own key: only a large screen reads another.
        return look.getString(Prefs.backdropCropKey(Posture.of(inner = false, sideways = landscape)), "") ?: ""
    }
}
