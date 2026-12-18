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

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The key press spring: a pressed key pops up past its size and settles, a released one sinks
 * back without bouncing.
 *
 * Press is an under-damped spring, so the pop overshoots once; release is critically damped, so the
 * key never goes below its size: a key drawn smaller than the one in the static layer under it
 * would show that key's edge. Per key, the press and release times, in arrays sized once per
 * layout, as [KeyWake]. No Android imports, so the curves are testable without a device.
 */
class KeySprings {

    private var pressedAt = LongArray(0)
    private var releasedAt = LongArray(0)
    private var releaseScale = FloatArray(0)
    private var lastEvent = NEVER

    /** Real ms per spring ms: the phone's animator scale ([MotionGate.scaled]). */
    var timeScale = 1f

    val size: Int
        get() = pressedAt.size

    fun resize(keys: Int) {
        if (keys != pressedAt.size) {
            pressedAt = LongArray(keys)
            releasedAt = LongArray(keys)
            releaseScale = FloatArray(keys)
        }
        clear()
    }

    fun clear() {
        pressedAt.fill(NEVER)
        releasedAt.fill(NEVER)
        lastEvent = NEVER
    }

    fun press(key: Int, now: Long) {
        if (key !in pressedAt.indices) return
        pressedAt[key] = now
        releasedAt[key] = NEVER
        lastEvent = now
    }

    fun release(key: Int, now: Long) {
        if (key !in pressedAt.indices || pressedAt[key] == NEVER || releasedAt[key] != NEVER) return
        releaseScale[key] = scale(key, now)
        releasedAt[key] = now
        lastEvent = now
    }

    private fun springMs(since: Long): Float = if (timeScale <= 0f) Float.MAX_VALUE else since / timeScale

    /** The key's drawn size over its rest size, 1 at rest. */
    fun scale(key: Int, now: Long): Float {
        if (key !in pressedAt.indices || pressedAt[key] == NEVER) return 1f
        val r = releasedAt[key]
        if (r == NEVER) return pressCurve(springMs(now - pressedAt[key]))
        return 1f + (releaseScale[key] - 1f) * releaseCurve(springMs(now - r))
    }

    /** 1 while held, falling to 0 as a released key settles: the pressed fill's share. */
    fun held(key: Int, now: Long): Float {
        if (key !in pressedAt.indices || pressedAt[key] == NEVER) return 0f
        val r = releasedAt[key]
        if (r == NEVER) return 1f
        val t = springMs(now - r)
        return if (t >= RELEASE_MS) 0f else releaseCurve(t)
    }

    /** Whether [key] is released and still sinking back. */
    fun settling(key: Int, now: Long): Boolean = held(key, now) > 0f && releasedAt[key] != NEVER

    /** True while any key's spring still moves: a key held past its settle needs no frames. */
    fun anyMoving(now: Long): Boolean =
        lastEvent != NEVER && springMs(now - lastEvent) < maxOf(PRESS_MS, RELEASE_MS)

    companion object {
        /** The pop's height over the key: 8%, a press that reads without covering its neighbours. */
        const val POP = 0.08f

        /** Damping ratio of the press: one overshoot of about 16%, then still. */
        const val PRESS_DAMPING = 0.5f

        /** Rad per ms: the press settles in about 250 ms (4 / (damping x omega)). */
        const val PRESS_OMEGA = 0.032f

        /** Rad per ms of the release: back within 2% by about 190 ms. */
        const val RELEASE_OMEGA = 0.03f

        /** How long the press and the release move, in spring ms. */
        const val PRESS_MS = 250f
        const val RELEASE_MS = 200f

        /** The press: from 1 to 1 + [POP], one overshoot. */
        fun pressCurve(t: Float): Float {
            if (t <= 0f) return 1f
            val z = PRESS_DAMPING
            val wd = PRESS_OMEGA * sqrt(1f - z * z)
            val decay = exp(-z * PRESS_OMEGA * t)
            val step = 1f - decay * (cos(wd * t) + z / sqrt(1f - z * z) * sin(wd * t))
            return 1f + POP * step
        }

        /** The release's remaining share, 1 at the lift falling to 0, never below. */
        fun releaseCurve(t: Float): Float {
            if (t <= 0f) return 1f
            val wt = RELEASE_OMEGA * t
            return (1f + wt) * exp(-wt)
        }

        private const val NEVER = Long.MIN_VALUE / 2
    }
}
