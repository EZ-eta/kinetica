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
 * How the trail is drawn: the line as it always was, a phosphor beam or a wave riding the path. A
 * look, twinned for night; the channel split ([ChannelSplit]) goes with any of them.
 *
 * No Android imports, so the choice is testable without a device.
 */
enum class TrailStyle(val pref: String) {
    /** The trail as before the setting. */
    CLASSIC("classic"),

    /** A bright core in a glow that outlasts it ([Phosphor]). */
    PHOSPHOR("phosphor"),

    /** An oscillator wave along the path, one per thumb ([Waveform]). */
    WAVE("wave");

    /** How long a point is drawn after it was laid or let go, ms. */
    val lifeMs: Long
        get() = if (this == PHOSPHOR) Phosphor.LIFE_MS else TrailLife.LIFE_MS

    companion object {
        fun fromPref(value: String?): TrailStyle = values().firstOrNull { it.pref == value } ?: CLASSIC
    }
}
