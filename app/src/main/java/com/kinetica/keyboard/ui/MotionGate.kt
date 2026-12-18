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

import kotlin.math.roundToLong

/**
 * Whether a Look > Motion effect runs, and how long it lasts. Off with its switch, off when the
 * phone's animations are off (animator scale 0), in zen mode and in a private field, where a ring or
 * a pill would show the key typed. Otherwise its time follows the phone's animator scale.
 *
 * No Android imports, so the rule is testable without a device.
 */
object MotionGate {

    fun runs(switchOn: Boolean, animatorScale: Float, zen: Boolean, trailsEnabled: Boolean): Boolean =
        switchOn && animatorScale > 0f && !zen && trailsEnabled

    /** [ms] at the phone's [animatorScale]; at least 1 ms while motion runs, so a life still ends. */
    fun scaled(ms: Long, animatorScale: Float): Long =
        if (animatorScale <= 0f) 0L else (ms * animatorScale).roundToLong().coerceAtLeast(1L)
}
