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
 * The touch pill: a magnified key over each thumb, following it and showing the letter under it, so
 * a thumb that covers the key still sees what it is on. Along a swipe the letter swaps with a short
 * cross-fade; at the lift the pill fades out.
 *
 * One slot per thumb ([SLOTS]), in arrays, so a move allocates nothing. No Android imports, so the
 * placement and the fades are testable without a device.
 */
class TouchPills {

    private val pids = IntArray(SLOTS) { NONE }
    private val xs = FloatArray(SLOTS)
    private val ys = FloatArray(SLOTS)
    private val keys = IntArray(SLOTS) { NONE }
    private val priorKeys = IntArray(SLOTS) { NONE }
    private val swappedAt = LongArray(SLOTS) { NEVER }
    private val liftedAt = LongArray(SLOTS) { NEVER }
    private val downAt = LongArray(SLOTS) { NEVER }

    /** Real ms per pill ms: the phone's animator scale ([MotionGate.scaled]). */
    var timeScale = 1f

    /** Pointer [pid] went down on letter [key] at [x], [y]; false when both slots are busy. */
    fun down(pid: Int, key: Int, x: Float, y: Float, now: Long): Boolean {
        var slot = NONE
        for (i in 0 until SLOTS) if (pids[i] == pid) slot = i
        // A free slot first, else one fading out: a new touch outranks the last one's fade.
        if (slot == NONE) for (i in 0 until SLOTS) if (pids[i] == NONE || (pids[i] == LIFTED && !shown(i, now))) { slot = i; break }
        if (slot == NONE) for (i in 0 until SLOTS) if (pids[i] == LIFTED) { slot = i; break }
        if (slot == NONE) return false
        pids[slot] = pid
        xs[slot] = x
        ys[slot] = y
        keys[slot] = key
        priorKeys[slot] = NONE
        swappedAt[slot] = NEVER
        liftedAt[slot] = NEVER
        downAt[slot] = now
        return true
    }

    /**
     * [pid] moved to [x], [y] over [key]; a letter other than the one shown swaps in. A key that is
     * not a letter ([NONE]) leaves the last letter. Returns whether the pill follows this pointer.
     */
    fun move(pid: Int, key: Int, x: Float, y: Float, now: Long): Boolean {
        val i = slotOf(pid)
        if (i == NONE) return false
        xs[i] = x
        ys[i] = y
        if (key != NONE && key != keys[i]) {
            priorKeys[i] = keys[i]
            keys[i] = key
            swappedAt[i] = now
        }
        return true
    }

    /** [pid] lifted: its pill fades from [now]. False when [pid] has no pill. */
    fun up(pid: Int, now: Long): Boolean {
        val i = slotOf(pid)
        if (i == NONE) return false
        liftedAt[i] = now
        pids[i] = LIFTED
        return true
    }

    fun clear() {
        pids.fill(NONE)
        liftedAt.fill(NEVER)
    }

    private fun slotOf(pid: Int): Int {
        for (i in 0 until SLOTS) if (pids[i] == pid && pid >= 0) return i
        return NONE
    }

    private fun ms(since: Long): Float = if (timeScale <= 0f) Float.MAX_VALUE else since / timeScale

    /** Whether slot [i] draws at all at [now]. */
    fun shown(i: Int, now: Long): Boolean = pids[i] >= 0 || (pids[i] == LIFTED && ms(now - liftedAt[i]) < FADE_OUT_MS)

    /** The pill's alpha share: rising over [GROW_MS] from the touch, 1 while the thumb is down, fading after the lift. */
    fun alpha(i: Int, now: Long): Float {
        if (pids[i] >= 0) return grown(i, now)
        if (pids[i] != LIFTED) return 0f
        return (1f - ms(now - liftedAt[i]) / FADE_OUT_MS).coerceIn(0f, 1f)
    }

    /** 0 at the touch to 1 at [GROW_MS], eased out. */
    private fun grown(i: Int, now: Long): Float {
        if (downAt[i] == NEVER) return 1f
        val q = 1f - (ms(now - downAt[i]) / GROW_MS).coerceIn(0f, 1f)
        return 1f - q * q * q
    }

    /**
     * The pill's size share: it grows in from [GROW_FROM] as it appears and shrinks toward
     * [SHRINK_TO] as it fades, so it reads as lifted off the key and set back.
     */
    fun scale(i: Int, now: Long): Float {
        if (pids[i] >= 0) return GROW_FROM + (1f - GROW_FROM) * grown(i, now)
        if (pids[i] != LIFTED) return 1f
        return SHRINK_TO + (1f - SHRINK_TO) * alpha(i, now)
    }

    /** The new letter's share of the swap, 0 at the swap, 1 once it is the only one. */
    fun swap(i: Int, now: Long): Float {
        if (swappedAt[i] == NEVER || priorKeys[i] == NONE) return 1f
        return (ms(now - swappedAt[i]) / SWAP_MS).coerceIn(0f, 1f)
    }

    fun key(i: Int): Int = keys[i]
    fun priorKey(i: Int): Int = priorKeys[i]
    fun x(i: Int): Float = xs[i]
    fun y(i: Int): Float = ys[i]

    /** True while a pill is still fading or swapping; a still pill over a held key needs no frames. */
    fun anyMoving(now: Long): Boolean {
        for (i in 0 until SLOTS) {
            if (pids[i] == LIFTED && shown(i, now)) return true
            if (pids[i] >= 0 && (swap(i, now) < 1f || grown(i, now) < 1f)) return true
        }
        return false
    }

    companion object {
        const val SLOTS = 2
        const val NONE = -1
        private const val LIFTED = -2
        private const val NEVER = Long.MIN_VALUE / 2

        /** Size over the key's: big enough to read past the thumb, small enough to leave the row above. */
        const val SCALE = 1.4f

        /** The gap between the pill and the key's top, as a share of the key's height. */
        const val GAP_SHARE = 0.15f

        // Short, so a fast swipe's letters do not smear into each other; the fade-out matches a tap.
        const val SWAP_MS = 60f
        const val FADE_OUT_MS = 90f

        /** The grow-in: about a frame burst, so it reads as motion, not as a lag. Set by eye. */
        const val GROW_MS = 70f
        const val GROW_FROM = 0.85f

        /** The size a fading pill shrinks to. Set by eye. */
        const val SHRINK_TO = 0.92f

        /**
         * The pill's box into [out] (left, top, right, bottom): centred over the finger at [fingerX]
         * and above the key it is on, whose top is [keyTop]; a key [keyW] by [keyH]. Kept inside
         * [viewW] by [margin]. When the room above is short of the pill (the top row), it sits
         * beside the finger instead, on the side towards the middle, its top at [margin].
         */
        fun place(
            out: FloatArray, fingerX: Float, keyTop: Float, keyW: Float, keyH: Float, viewW: Float, margin: Float,
        ) {
            val w = keyW * SCALE
            val h = keyH * SCALE
            var top = keyTop - keyH * GAP_SHARE - h
            var left = fingerX - w / 2f
            if (top < margin) {
                top = margin
                val side = keyW * (0.5f + GAP_SHARE)
                left = if (fingerX > viewW / 2f) fingerX - side - w else fingerX + side
            }
            left = left.coerceIn(margin, maxOf(margin, viewW - margin - w))
            out[0] = left
            out[1] = top
            out[2] = left + w
            out[3] = top + h
        }
    }
}
