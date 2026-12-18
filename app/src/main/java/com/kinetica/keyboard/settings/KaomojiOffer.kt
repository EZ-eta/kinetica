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
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.ui.ExtraCatalog

/**
 * What the settings lists offer of the kaomoji action and key mode. Under Keys > Kaomoji and
 * symbols off they are hidden, except where they are the stored value: an editor opening on a
 * choice its list lacks would save it back as text. Pure; the screens have no JVM reach.
 */
object KaomojiOffer {

    const val KEY_MODE = "kaomoji"

    fun mode(prefs: SharedPreferences): String = ExtraCatalog.mode(prefs.getString(Prefs.KAOMOJI, Prefs.DEFAULT_KAOMOJI))

    /** The indexes of [values] (the comma and period modes) a list shows under [mode]. */
    fun keyModes(values: List<String>, mode: String, stored: String?): List<Int> =
        values.indices.filter { i -> values[i] != KEY_MODE || ExtraCatalog.offered(mode) || stored == KEY_MODE }

    /** [kinds] for a shortcut editor, the kaomoji action dropped under off unless [stored]. */
    fun shortcutKinds(kinds: List<ShortcutKind>, mode: String, stored: String?): List<ShortcutKind> =
        if (ExtraCatalog.offered(mode) || stored == EditorAction.KAOMOJI.output) {
            kinds
        } else {
            kinds.filter { it != ShortcutKind.Action(EditorAction.KAOMOJI) }
        }

    /** Whether a shortcut set's screen lists the action: on, or already chosen and to be turned off. */
    fun listed(action: EditorAction, mode: String, chosen: Boolean): Boolean =
        action != EditorAction.KAOMOJI || ExtraCatalog.offered(mode) || chosen
}
