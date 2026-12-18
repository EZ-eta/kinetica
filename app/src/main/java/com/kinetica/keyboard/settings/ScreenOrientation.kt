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
import android.content.res.Configuration
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.layout.ScreenShape

/**
 * The one landscape and posture question every screen asks: the keyboard, its settings, the image
 * cut and the tutor all read the same sizes, so they read them by the same rules ([ScreenShape],
 * [Posture]).
 */
object ScreenOrientation {

    fun landscape(config: Configuration, prefs: SharedPreferences): Boolean = ScreenShape.landscape(
        orientationLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE,
        widthDp = config.screenWidthDp,
        heightDp = config.screenHeightDp,
        smallestWidthDp = config.smallestScreenWidthDp,
        squareToo = prefs.getBoolean(Prefs.SQUARE_AS_LANDSCAPE, Prefs.DEFAULT_SQUARE_AS_LANDSCAPE),
    )

    /**
     * The landscape treatment of the screen in hand held [sideways], whichever way it is held now:
     * a square screen upright reads as landscape under its switch.
     */
    fun landscapeHeld(config: Configuration, prefs: SharedPreferences, sideways: Boolean): Boolean {
        val short = minOf(config.screenWidthDp, config.screenHeightDp)
        val long = maxOf(config.screenWidthDp, config.screenHeightDp)
        return ScreenShape.landscape(
            orientationLandscape = sideways,
            widthDp = if (sideways) long else short,
            heightDp = if (sideways) short else long,
            smallestWidthDp = config.smallestScreenWidthDp,
            squareToo = prefs.getBoolean(Prefs.SQUARE_AS_LANDSCAPE, Prefs.DEFAULT_SQUARE_AS_LANDSCAPE),
        )
    }

    /** Which screen and how it is held, by its size ([Posture.of]). */
    fun posture(config: Configuration): Posture = Posture.of(
        orientationLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE,
        smallestWidthDp = config.smallestScreenWidthDp,
    )

    /**
     * The posture shown, filled from its nearest on a first visit (PosturePrefs.visit). Every
     * screen that reads sizes enters first, before it reads or inflates them.
     */
    fun enter(config: Configuration, prefs: SharedPreferences): Posture {
        val posture = posture(config)
        val landscape = landscape(config, prefs)
        DecodeTrace.log {
            "  posture name=${posture.traceName} landscape=$landscape sw=${config.smallestScreenWidthDp}" +
                " w=${config.screenWidthDp} h=${config.screenHeightDp}"
        }
        PosturePrefs.visit(prefs, posture, landscape)
        return posture
    }
}
