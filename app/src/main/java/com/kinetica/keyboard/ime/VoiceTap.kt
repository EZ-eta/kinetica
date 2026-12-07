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
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.settings.Prefs

/**
 * Presses a button the user named in the keyboard the voice key switches to, such as its
 * microphone, so dictation starts at once; then brings this keyboard back when it stops, the way
 * a voice keyboard hands back on its own. The voice key arms it; [VoiceTapService] does the
 * pressing and watching, only while armed and only in that keyboard. All the decisions are here,
 * without Android, so they can be tested.
 */
internal object VoiceTap {

    const val TAG = "KineticaVoiceTap"

    /** How long after the voice key the button may take to show. */
    const val ARM_MS = 5_000L

    /** A dictation longer than this is left alone: no switch back. */
    const val WATCH_MS = 10 * 60_000L

    /** A click on the button this soon after the press is the press itself. */
    const val OWN_CLICK_MS = 800L

    /** After the user presses the button again to stop, the keyboard gets this long to finish. */
    const val STOP_WAIT_MS = 1_500L

    /** The wait between a finished dictation and the switch back, for its last words to land. */
    const val RETURN_DELAY_MS = 800L

    /** The keyboard to press in, the button's view id and when the voice key asked. */
    data class Arm(val packageName: String, val button: String, val at: Long)

    @Volatile private var armed: Arm? = null

    /** Set while the service runs, so arming wakes it. */
    @Volatile var listener: (() -> Unit)? = null

    /**
     * The button's view id as typed: a bare name, `id/name` or `package:id/name` all mean the
     * name. Anything else, or nothing, means the voice key presses nothing.
     */
    fun button(stored: String?): String? {
        val name = stored?.trim()?.substringAfterLast("id/")?.trim() ?: return null
        return name.takeIf { NAME.matches(it) }
    }

    /** The stored button, if any. */
    fun saved(context: Context): String? =
        button(PreferenceManager.getDefaultSharedPreferences(context).getString(Prefs.VOICE_TAP_BUTTON, null))

    /** Stores [name], or with null or blank stops pressing. */
    fun save(context: Context, name: String?) {
        val edit = PreferenceManager.getDefaultSharedPreferences(context).edit()
        val b = button(name)
        if (b == null) edit.remove(Prefs.VOICE_TAP_BUTTON) else edit.putString(Prefs.VOICE_TAP_BUTTON, b)
        edit.apply()
    }

    /** Called by the voice key just before it switches to [packageName]. */
    fun arm(packageName: String, button: String, now: Long) {
        armed = Arm(packageName, button, now)
        listener?.invoke()
    }

    /** The pending press, once: null when none, or when it waited too long. */
    fun take(now: Long): Arm? {
        val a = armed ?: return null
        armed = null
        return a.takeIf { now - it.at in 0..ARM_MS }
    }

    /** Whether a view's id names [button], in whatever package the keyboard's resources live. */
    fun matches(viewId: String?, button: String): Boolean =
        viewId != null && (viewId == button || viewId.endsWith(":id/$button"))

    /**
     * What the button shows: when it changes and comes back, the keyboard has stopped listening.
     * The same view in both states can still differ in its description, text or state.
     */
    fun signature(
        description: CharSequence?,
        text: CharSequence?,
        selected: Boolean,
        checked: Boolean,
        enabled: Boolean,
        state: CharSequence?,
    ): String = listOf(
        description ?: "", text ?: "", state ?: "",
        if (selected) "selected" else "", if (checked) "checked" else "", if (enabled) "" else "disabled",
    ).joinToString("|")

    enum class Step { WAIT, DONE, ABORT }

    /**
     * One dictation, from the press at [begun]: done when the button, having looked different
     * or gone, looks as it did at the press; or shortly after the user presses it again.
     */
    class Watch(private val start: String, private val begun: Long) {
        private var changed = false
        private var stopAt: Long? = null

        /** The button as it looks now: null when the keyboard shows it no longer. */
        fun seen(signature: String?, now: Long): Step {
            if (signature != start) {
                changed = true
            } else if (changed) {
                return Step.DONE
            }
            return tick(now)
        }

        /** The button was clicked: the press itself, or the user stopping. */
        fun clicked(now: Long): Step {
            if (now - begun >= OWN_CLICK_MS && stopAt == null) stopAt = now
            return tick(now)
        }

        /** Another keyboard took over: the user went elsewhere. */
        fun gone(): Step = Step.ABORT

        fun tick(now: Long): Step {
            if (now - begun > WATCH_MS) return Step.ABORT
            val stop = stopAt
            if (stop != null && now - stop >= STOP_WAIT_MS) return Step.DONE
            return Step.WAIT
        }
    }

    private val NAME = Regex("[A-Za-z_][A-Za-z0-9_.]*")
}
