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
 * The written word flying into the bar: once a swipe's word is in the text, a copy rises from
 * where the stroke lifted, on an arc, to its cell in the bar, shrinking to the bar's size and
 * fading as it lands. One flight at a time; a newer word takes over.
 *
 * Positions are the container's, which holds both the bar and the keys. No Android imports, so the
 * path is testable without a device.
 */
class WordFlight {

    var word: String = ""
        private set
    private var fromX = 0f
    private var fromY = 0f
    private var toX = 0f
    private var toY = 0f
    private var born = NEVER

    /** The word that flew last for the word in progress; a new word in hand resets it ([wordEnded]). */
    private var flown: String? = null

    /** The flight's life, ms; the view sets it at the phone's animator scale ([MotionGate.scaled]). */
    var lifeMs = LIFE_MS

    /**
     * Whether [written] flies now: no thumb down (a two-thumb word in the middle of its strokes flies
     * once, at its last lift), and not the word that flew already for this word in hand.
     */
    fun shouldFly(written: String, thumbsDown: Boolean): Boolean =
        written.isNotEmpty() && !thumbsDown && !written.equals(flown, ignoreCase = true)

    fun start(written: String, fx: Float, fy: Float, tx: Float, ty: Float, now: Long) {
        word = written
        flown = written
        fromX = fx
        fromY = fy
        toX = tx
        toY = ty
        born = now
    }

    /** The word in hand ended: the next one flies even when it is spelled the same. */
    fun wordEnded() {
        flown = null
    }

    fun clear() {
        born = NEVER
        flown = null
    }

    /** 0 at the start to 1 at landing; -1 when nothing flies. */
    fun progress(now: Long): Float {
        if (born == NEVER || lifeMs <= 0L) return -1f
        val age = now - born
        if (age < 0L || age >= lifeMs) return -1f
        return age / lifeMs.toFloat()
    }

    fun alive(now: Long): Boolean = progress(now) >= 0f

    /**
     * Where the word is at [p], into [out] (x, y): a quadratic arc whose control point rises above
     * the higher end by [ARC_SHARE] of the distance, eased out, so it leaves the thumb fast and
     * settles into the cell.
     */
    fun positionInto(out: FloatArray, p: Float) {
        val t = easeOut(p)
        val dx = toX - fromX
        val dy = toY - fromY
        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
        val cx = (fromX + toX) / 2f
        val cy = minOf(fromY, toY) - ARC_SHARE * dist
        val u = 1f - t
        out[0] = u * u * fromX + 2f * u * t * cx + t * t * toX
        out[1] = u * u * fromY + 2f * u * t * cy + t * t * toY
    }

    companion object {
        /** Quick: the word is already in the text and the bar; the flight only shows where it went. */
        const val LIFE_MS = 260L

        /**
         * Where a word flies in the bar: its own cell at [cell], or with none on the page shown the middle
         * of the words, [wordsLeft] to [wordsLeft] + [wordsWidth]; NaN with no words shown (actions, chips).
         */
        fun target(cell: Float, wordsShown: Boolean, wordsLeft: Float, wordsWidth: Float): Float = when {
            !cell.isNaN() -> cell
            wordsShown && wordsWidth > 0f -> wordsLeft + wordsWidth / 2f
            else -> Float.NaN
        }

        /** The glow under the flying word: its stroke as a share of the text size, and its alpha share. Set by eye. */
        const val GLOW_STROKE = 0.22f
        const val GLOW_ALPHA = 0.35f

        /** How high the arc rises over its chord. */
        const val ARC_SHARE = 0.25f

        /** The word starts this much larger than the bar's text and lands at its size. */
        const val START_SCALE = 1.35f

        /** The share of the flight past which it fades into the bar's own word. */
        const val FADE_FROM = 0.6f

        fun easeOut(p: Float): Float {
            val q = 1f - p.coerceIn(0f, 1f)
            return 1f - q * q
        }

        /** Text size over the bar's at [p]. */
        fun scale(p: Float): Float = START_SCALE + (1f - START_SCALE) * easeOut(p)

        /** Alpha share at [p]: whole until [FADE_FROM], then fading to nothing at landing. */
        fun alpha(p: Float): Float =
            if (p <= FADE_FROM) 1f else (1f - (p - FADE_FROM) / (1f - FADE_FROM)).coerceIn(0f, 1f)

        private const val NEVER = Long.MIN_VALUE / 2
    }
}
