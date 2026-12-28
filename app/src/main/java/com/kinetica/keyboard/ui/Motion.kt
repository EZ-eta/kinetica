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

package com.kinetica.keyboard.ui

/**
 * Which Look > Motion effects are switched on, and their own settings. Each still passes [MotionGate]
 * where it is drawn.
 */
data class Motion(
    /** A ring from each tap and each swipe's end; a second tap on the key fills it. */
    val rings: Boolean = false,
    /** A tap's circle from its key's centre, so a double letter nests; off, from where the thumb lifted. */
    val ringsOnKey: Boolean = false,
    /** Each engine lift sends a wave through the keys, each key a swipe crosses a smaller one ([Ripples]). */
    val ripple: Boolean = false,
    /** The ripple's strength, percent: push and reach ([Ripples.gain]). */
    val rippleStrength: Int = Ripples.DEFAULT_STRENGTH,
    /** A pressed key pops up and settles; released, it sinks back ([KeySprings]). */
    val spring: Boolean = false,
    /** A magnified key over each thumb, showing the letter under it ([TouchPills]). */
    val pill: Boolean = false,
    /** A swipe's trail drawn again after the lift, drifting off ([Wind]). */
    val wind: Boolean = false,
    /** The wind's strength, percent ([Wind.gain]). */
    val windStrength: Int = Wind.DEFAULT_STRENGTH,
    /** The written word flying from the lift into its bar cell ([WordFlight]). */
    val flight: Boolean = false,
    /** The keys of each written word glow in turn ([WordGlow]); stored as the old flash's switch. */
    val flash: Boolean = false,
    /** A band on the spacebar pulsing with each word ([RhythmMeter]). */
    val meter: Boolean = false,
    /** At rest a key now and then rises and settles ([SurfaceRises]); the only effect that moves with no touch. */
    val surface: Boolean = false,
    /** The surface's speed, percent: its ticks and rises ([SurfaceRises.tempo]). */
    val surfaceSpeed: Int = SurfaceRises.DEFAULT_SPEED,
    /** The border colours travel across the board ([KeyBorder.shifted]); nothing under One colour. */
    val drift: Boolean = false,
) {
    companion object {
        /** The stored value of [Prefs.MOTION_RINGS_AT][com.kinetica.keyboard.settings.Prefs.MOTION_RINGS_AT] for [ringsOnKey]. */
        const val RINGS_ON_KEY = "key"
    }
}
