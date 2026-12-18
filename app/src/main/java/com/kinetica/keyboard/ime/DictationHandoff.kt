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

package com.kinetica.keyboard.ime

import android.content.Context
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.settings.Prefs

/**
 * Which installed keyboard the voice key hands the field to.
 *
 * Left automatic, a voice keyboard: the platform marks one by a subtype whose mode is `voice`, the
 * same test the system's own shortcut lookup makes. A keyboard that types and also dictates
 * declares only `keyboard`, so it is never picked automatically: switching to it would not start
 * listening. The user can still choose any keyboard turned on, one whose own voice button they
 * want; it is switched to with its voice subtype when it has one, else its first.
 */
object DictationHandoff {

    /** `InputMethodSubtype.getMode()` of a voice subtype. */
    const val SUBTYPE_MODE = "voice"

    /** The settings screen that names a voice keyboard to install. */
    const val SCREEN = "pref_group_dictation"

    /** Offline and MIT, no network permission, declares a voice subtype. */
    const val SUGGESTED_URL = "https://f-droid.org/packages/org.y20k.voxscribe/"

    /**
     * Offline, declares a voice subtype, but source-available rather than open source and holding
     * network access for its models; the row says both. Its own page, which lists every store.
     */
    const val FUTO_URL = "https://voiceinput.futo.tech/"

    /** An enabled input method as [pick] reads it: its enabled subtypes' modes, in order. */
    data class Enabled(val id: String, val packageName: String, val modes: List<String>)

    /**
     * The input method to switch to, and the index of the subtype to switch with among
     * [Enabled.modes], or -1 for none: an input method may declare no subtype at all.
     */
    data class Target(val id: String, val subtype: Int)

    /**
     * The keyboard the user [chose], when it is still turned on and is not this app; else the
     * first enabled input method, in the system's order, with an enabled voice subtype, or null.
     * This app is skipped by package, so the DEV build never hands off to the release one.
     */
    fun pick(enabled: List<Enabled>, ownPackage: String, chose: String? = null): Target? {
        enabled.firstOrNull { it.id == chose && it.packageName != ownPackage }?.let { ime ->
            val voice = ime.modes.indexOf(SUBTYPE_MODE)
            return Target(ime.id, if (voice >= 0) voice else if (ime.modes.isEmpty()) -1 else 0)
        }
        for (ime in enabled) {
            if (ime.packageName == ownPackage) continue
            val i = ime.modes.indexOf(SUBTYPE_MODE)
            if (i >= 0) return Target(ime.id, i)
        }
        return null
    }

    /** What [find] returns: the platform objects the switch takes. No subtype: switch without one. */
    class Found(val info: InputMethodInfo, val subtype: InputMethodSubtype?)

    /** The keyboard the user chose for the voice key, by input method id, or null for automatic. */
    fun chosen(context: Context): String? =
        PreferenceManager.getDefaultSharedPreferences(context).getString(Prefs.DICTATION_KEYBOARD, null)
            ?.takeIf { it.isNotBlank() }

    /** Stores the keyboard for the voice key, or with null goes back to automatic. */
    fun choose(context: Context, id: String?) {
        val edit = PreferenceManager.getDefaultSharedPreferences(context).edit()
        if (id == null) edit.remove(Prefs.DICTATION_KEYBOARD) else edit.putString(Prefs.DICTATION_KEYBOARD, id)
        edit.apply()
    }

    /** The keyboards turned on that the voice key may switch to: every one but this app. */
    fun keyboards(context: Context): List<InputMethodInfo> {
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return emptyList()
        return imm.enabledInputMethodList.filter { it.packageName != context.packageName }
    }

    /**
     * The keyboard the voice key switches to on this phone, or null. Implicit subtypes count: a
     * voice keyboard may declare no locale, and only the implicit list holds it then.
     */
    fun find(context: Context): Found? {
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return null
        val infos = imm.enabledInputMethodList
        val subtypes = infos.map { imm.getEnabledInputMethodSubtypeList(it, true) }
        val enabled = infos.mapIndexed { i, info -> Enabled(info.id, info.packageName, subtypes[i].map { it.mode }) }
        val target = pick(enabled, context.packageName, chosen(context)) ?: return null
        val i = infos.indexOfFirst { it.id == target.id }
        return Found(infos[i], subtypes[i].getOrNull(target.subtype))
    }
}
