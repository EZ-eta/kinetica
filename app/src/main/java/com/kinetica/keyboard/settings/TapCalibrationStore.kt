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

/**
 * Each orientation's tap calibration, kept on this device only: its own preference file, left out of
 * Android's backup and device transfer by both rule files and never read by the export. Its own
 * file also keeps the live check's writes off the keyboard's settings listener.
 */
class TapCalibrationStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(landscape: Boolean): CalibrationRecord? = CalibrationRecord.decode(prefs.getString(key(landscape), null))

    fun save(landscape: Boolean, record: CalibrationRecord) {
        prefs.edit().putString(key(landscape), record.encode()).apply()
    }

    companion object {
        /** The preference file's name; the rule files exclude `$FILE.xml`. */
        const val FILE = "tap_calibration"

        fun key(landscape: Boolean): String = if (landscape) "landscape" else "portrait"
    }
}
