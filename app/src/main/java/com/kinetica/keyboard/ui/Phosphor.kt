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

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToLong

/**
 * The phosphor beam: a near-white core inside a wide faint glow, both decaying exponentially, the
 * core faster, so the glow is left behind as an afterglow. The beam burns brighter where the thumb
 * dwells, slow or turning, which is where the decoder reads a letter.
 *
 * A glow is a wide low-alpha stroke under the core: a hardware canvas ignores a blur mask. No Android
 * imports, so the decay and the dwell map are testable without a device.
 */
object Phosphor {

    /** The core's time constant, ms: about as long as a key press lasts on screen. */
    const val CORE_TAU_MS = 70f

    /** The glow's, ms: the afterglow lingers past the 250 ms line, not past the next word. */
    const val GLOW_TAU_MS = 110f

    /** The dwell gain at its strongest: the beam nearly twice as bright on a held turn. */
    const val MAX_GAIN = 1.8f

    /**
     * Below [SLOW_KW_S] the thumb dwells; past [FAST_KW_S] it does not. A careful stroke runs a few
     * key widths a second, so a letter's turn reads as dwell and a straight run between keys does not.
     */
    const val SLOW_KW_S = 2f
    const val FAST_KW_S = 10f

    /** A quarter turn or sharper is full dwell. */
    const val FULL_TURN_RAD = (PI / 2).toFloat()

    /** The glow's width and alpha at no dwell, as a share of the trail's width and of opaque. */
    const val GLOW_WIDTH = 2.4f
    const val GLOW_ALPHA = 0.3f

    /** The core's width as a share of the trail's, at no dwell and at full. */
    const val CORE_WIDTH = 0.4f
    const val CORE_WIDTH_FULL = 0.6f

    /** How far a fresh core is mixed toward white. */
    const val CORE_WHITE = 0.6f

    /** Until the brightest glow is below one step of alpha. */
    val LIFE_MS: Long = (GLOW_TAU_MS * ln(255f * GLOW_ALPHA * MAX_GAIN)).roundToLong()

    /** 1 when laid, falling by e every [CORE_TAU_MS]. */
    fun core(ageMs: Long): Float = decay(ageMs, CORE_TAU_MS)

    /** 1 when laid, falling by e every [GLOW_TAU_MS]. */
    fun glow(ageMs: Long): Float = decay(ageMs, GLOW_TAU_MS)

    fun decay(ageMs: Long, tauMs: Float): Float = if (ageMs <= 0L) 1f else exp(-ageMs / tauMs)

    /** From 1, a straight fast run, to [MAX_GAIN], a slow or sharp turn: whichever dwells more. */
    fun dwell(speedKwS: Float, turnRad: Float): Float {
        val slow = 1f - ((speedKwS - SLOW_KW_S) / (FAST_KW_S - SLOW_KW_S)).coerceIn(0f, 1f)
        val turn = (turnRad / FULL_TURN_RAD).coerceIn(0f, 1f)
        return 1f + (MAX_GAIN - 1f) * maxOf(slow, turn)
    }

    /**
     * A point's dwell gain from its own and its neighbours' ([prev], [cur], [next]), weighted 1-2-1:
     * one jittery sample's turn no longer steps the beam's width from piece to piece.
     */
    fun blend(prev: Float, cur: Float, next: Float): Float = (prev + 2f * cur + next) / 4f

    /** The glow's alpha share at [ageMs] and dwell [gain]. */
    fun glowAlpha(ageMs: Long, gain: Float): Float = (GLOW_ALPHA * gain * glow(ageMs)).coerceIn(0f, 1f)

    /**
     * The core's alpha share: never below the glow's, or the core drawn over it would cut a dark line
     * through the afterglow.
     */
    fun coreAlpha(ageMs: Long, gain: Float): Float = maxOf(core(ageMs), glowAlpha(ageMs, gain))

    /** How far the core is mixed toward white: it cools into the glow's colour as it fades. */
    fun coreWhite(ageMs: Long): Float = CORE_WHITE * core(ageMs)

    fun glowWidthPx(fullPx: Float, gain: Float): Float = fullPx * GLOW_WIDTH * (0.75f + 0.25f * gain)

    fun coreWidthPx(fullPx: Float, gain: Float): Float =
        fullPx * (CORE_WIDTH + (CORE_WIDTH_FULL - CORE_WIDTH) * ((gain - 1f) / (MAX_GAIN - 1f)).coerceIn(0f, 1f))

    /** The widest the beam is drawn, for the layer's bounds. */
    fun widestPx(fullPx: Float): Float = glowWidthPx(fullPx, MAX_GAIN)
}
