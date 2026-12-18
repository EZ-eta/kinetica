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
 * The colour a thumb's effects are drawn in: tap dots, tap circles, lit keys and the meter take
 * the colour the trail's head has now, so every effect follows the rainbow and the gradient.
 *
 * No Android imports, so the rule is testable without a device.
 */
object EffectColor {

    /**
     * Opaque colour for a thumb drawing in [hue] at [sat] and [value], with [gradient] toward
     * [second]: the trail's head, so length mode gives the trail's own colour, speed mode the
     * thumb's [speedKwS], thumbs mode the second colour for the [right] thumb.
     */
    fun of(
        hue: Float,
        sat: Float,
        value: Float,
        gradient: TrailGradient,
        second: Int,
        speedKwS: Float,
        right: Boolean,
    ): Int {
        val own = Hsv.toColor(hue, sat, value)
        val share = headShare(gradient, speedKwS, right)
        if (share <= 0f) return own
        return TrailGradient.mix(own, second, share) or OPAQUE
    }

    /** The second colour's share at the trail's head. */
    fun headShare(gradient: TrailGradient, speedKwS: Float, right: Boolean): Float = when (gradient) {
        TrailGradient.OFF, TrailGradient.LENGTH -> 0f
        TrailGradient.SPEED -> TrailGradient.speedShare(speedKwS)
        TrailGradient.THUMBS -> if (right) 1f else 0f
    }

    private const val OPAQUE = -0x1000000
}
