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

package com.kinetica.keyboard.layout

/**
 * Which screen the keyboard is on and how it is held. A foldable's two screens differ by more
 * than a turned phone does, so each posture keeps its own layout and sizes, read from size alone.
 */
enum class Posture(
    /** Added to a size's key for this posture's copy; empty for the keys every phone already had. */
    val suffix: String,
    /** The large screen: the short side at [LandscapeArrangement.WIDE_SCREEN_DP] or more. */
    val inner: Boolean,
    /** Held sideways, by the phone's own word. */
    val sideways: Boolean,
) {
    OUTER_UPRIGHT("", inner = false, sideways = false),
    OUTER_SIDEWAYS("_landscape", inner = false, sideways = true),
    INNER_UPRIGHT("_inner", inner = true, sideways = false),
    INNER_SIDEWAYS("_inner_landscape", inner = true, sideways = true),
    ;

    /** The trace's name. */
    val traceName: String get() = name.lowercase()

    /** The other way of holding the same screen. */
    val turned: Posture get() = of(inner, !sideways)

    companion object {

        fun of(inner: Boolean, sideways: Boolean): Posture = when {
            inner && sideways -> INNER_SIDEWAYS
            inner -> INNER_UPRIGHT
            sideways -> OUTER_SIDEWAYS
            else -> OUTER_UPRIGHT
        }

        /**
         * The posture of a screen. A short side Android has not filled in (0) reads as the outer
         * screen, the one every phone has. No device list: a tablet is a large screen too.
         */
        fun of(orientationLandscape: Boolean, smallestWidthDp: Int): Posture =
            of(smallestWidthDp >= LandscapeArrangement.WIDE_SCREEN_DP, orientationLandscape)

        /**
         * The posture a first visit to [target] copies, among those that exist. The outer two are
         * the keys every phone had and copy nothing. A large screen takes its own other way first,
         * the same panel turned; else the outer posture it read until postures existed: sideways,
         * or upright unless [landscapeTreated] (a square screen read as landscape) said otherwise.
         */
        fun nearest(target: Posture, seen: (Posture) -> Boolean, landscapeTreated: Boolean): Posture? {
            if (!target.inner) return null
            if (seen(target.turned)) return target.turned
            return if (target.sideways || landscapeTreated) OUTER_SIDEWAYS else OUTER_UPRIGHT
        }
    }
}
