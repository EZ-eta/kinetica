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

import android.content.Context
import android.content.SharedPreferences
import com.kinetica.keyboard.layout.Posture

/**
 * Each posture's tap calibration, kept on this device only: its own preference file, left out of
 * Android's backup and device transfer by both rule files and never read by the export. Its own
 * file also keeps the live check's writes off the keyboard's settings listener. A fit is made on one
 * screen's keys: a foldable's two screens keep one each way up.
 */
class TapCalibrationStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** [posture]'s record; [landscape] is the old landscape rule's answer here, for an upgrade's copy. */
    fun load(posture: Posture, landscape: Boolean): CalibrationRecord? = read(prefs, posture, landscape)

    /** [posture]'s record as stored, nothing copied: the settings row's read. */
    fun peek(posture: Posture): CalibrationRecord? = CalibrationRecord.decode(prefs.getString(key(posture), null))

    fun save(posture: Posture, record: CalibrationRecord) {
        prefs.edit().putString(key(posture), record.encode()).apply()
    }

    companion object {
        /** The preference file's name; the rule files exclude `$FILE.xml`. */
        const val FILE = "tap_calibration"

        /** The outer screen's keys are the ones every record had before postures. */
        fun key(posture: Posture): String = when (posture) {
            Posture.OUTER_UPRIGHT -> "portrait"
            Posture.OUTER_SIDEWAYS -> "landscape"
            Posture.INNER_UPRIGHT -> "inner_portrait"
            Posture.INNER_SIDEWAYS -> "inner_landscape"
        }

        /**
         * [posture]'s record. A large screen with none of its own takes, once, the record kept for it
         * before postures: by the landscape rule ([landscape]), under the outer screen's key. A
         * tablet's fit was made there; a foldable's outer fit is refused on the inner keys by the
         * board match, as before.
         */
        fun read(prefs: SharedPreferences, posture: Posture, landscape: Boolean): CalibrationRecord? {
            prefs.getString(key(posture), null)?.let { return CalibrationRecord.decode(it) }
            if (!posture.inner) return null
            val legacy = prefs.getString(key(Posture.of(inner = false, sideways = landscape)), null) ?: return null
            prefs.edit().putString(key(posture), legacy).apply()
            return CalibrationRecord.decode(legacy)
        }
    }
}
