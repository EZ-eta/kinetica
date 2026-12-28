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

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Surface: at rest keys rise and settle, as if something moved under the board. Two wanderers, one
 * per half of the board, drift one step per tick; each tick the key nearest each rises with its
 * neighbours until [MIN_UP] of that patch are up, sometimes one more, never more than [MAX_PER_PATCH]
 * at once. Now and then both head for the middle, pass each other and take the other half.
 *
 * A rise lifts and settles back critically damped, so a key is never drawn under its static look.
 * The view ticks it from a delayed post; its frames run at the ambient effects' cap while a rise lives.
 * [tempo] runs the whole surface faster or slower. Slots fixed at [MAX_RISES], so a tick allocates
 * nothing. No Android imports, so the walk and the curve are testable without a device; [seed] makes
 * a walk repeatable.
 */
class SurfaceRises(seed: Long = DEFAULT_SEED) {

    private val random = Random(seed)
    private val keys = IntArray(MAX_RISES) { NO_KEY }
    private val owner = IntArray(MAX_RISES)
    private val born = LongArray(MAX_RISES) { NEVER }
    private var lastBorn = NEVER

    // Each patch's wanderer, px (NaN until the first tick places it), its heading, the half it keeps to.
    private val wx = FloatArray(PATCHES) { Float.NaN }
    private val wy = FloatArray(PATCHES) { Float.NaN }
    private val heading = FloatArray(PATCHES)
    private val home = IntArray(PATCHES) { it }
    private val crossing = BooleanArray(PATCHES)
    private val crossTicks = IntArray(PATCHES)

    /** A rise's life at speed 100%, ms; the view sets it at the phone's animator scale ([MotionGate.scaled]). */
    var lifeMs = RISE_MS

    /** Look > Motion > Surface speed as a factor ([tempo] of the percent): ticks and rises run this much faster. */
    var tempo = 1f

    private fun life(): Long = if (tempo <= 0f) 0L else (lifeMs / tempo).toLong()

    fun wanderX(patch: Int): Float = wx[patch]
    fun wanderY(patch: Int): Float = wy[patch]

    /** The half [patch] keeps to: 0 the left, 1 the right. */
    fun home(patch: Int): Int = home[patch]

    /** True while [patch] heads across the middle for the other half. */
    fun crossing(patch: Int): Boolean = crossing[patch]

    fun key(i: Int): Int = keys[i]

    /** The patch slot [i]'s key rose for. */
    fun patch(i: Int): Int = owner[i]

    /** From 0 at the rise to 1 when settled; -1 for an empty or finished slot. */
    fun progress(i: Int, now: Long): Float {
        val life = life()
        if (born[i] == NEVER || life <= 0L) return -1f
        val age = now - born[i]
        if (age < 0L || age >= life) return -1f
        return age / life.toFloat()
    }

    /** Slot [i]'s lift at [now], 0 at rest to 1 risen; 0 for an empty slot. */
    fun lift(i: Int, now: Long): Float {
        val p = progress(i, now)
        return if (p < 0f) 0f else liftAt(p)
    }

    fun rising(key: Int, now: Long): Boolean {
        for (i in 0 until MAX_RISES) if (keys[i] == key && progress(i, now) >= 0f) return true
        return false
    }

    fun alive(now: Long): Int {
        var n = 0
        for (i in 0 until MAX_RISES) if (progress(i, now) >= 0f) n++
        return n
    }

    /** Keys up for [patch] at [now]. */
    fun alive(now: Long, patch: Int): Int {
        var n = 0
        for (i in 0 until MAX_RISES) if (owner[i] == patch && progress(i, now) >= 0f) n++
        return n
    }

    /** True while any key is still rising or settling. */
    fun anyAlive(now: Long): Boolean {
        val life = life()
        return lastBorn != NEVER && life > 0L && now - lastBorn < life
    }

    fun clear() {
        born.fill(NEVER)
        keys.fill(NO_KEY)
        lastBorn = NEVER
    }

    /**
     * One step of each wanderer over a [widthPx] x [heightPx] board, then for each the key nearest it
     * rises, and its nearest neighbours within [NEIGHBOUR_KW] while fewer than [MIN_UP] of the patch
     * are up, then one more with [NEIGHBOUR_CHANCE]; [MAX_PER_TICK] a patch at most. Keys are [xs],
     * [ys] centres, px; only those [eligible] rise. Returns how many keys rose.
     */
    fun tick(
        now: Long,
        xs: FloatArray,
        ys: FloatArray,
        eligible: BooleanArray,
        widthPx: Float,
        heightPx: Float,
        pxPerKw: Float,
    ): Int {
        if (widthPx <= 0f || heightPx <= 0f || pxPerKw <= 0f) return 0
        // Both set off together, so they meet in the middle and pass.
        if (!crossing.any { it } && !wx[0].isNaN() && random.nextFloat() < SWAP_CHANCE) {
            crossing.fill(true)
            crossTicks.fill(0)
        }
        var rose = 0
        for (patch in 0 until PATCHES) {
            walk(patch, widthPx, heightPx, pxPerKw)
            rose += raise(patch, now, xs, ys, eligible, pxPerKw)
        }
        return rose
    }

    /** The wait before the next tick, ms, at [tempo]. */
    fun nextDelayMs(): Long {
        val base = MIN_DELAY_MS + random.nextInt((MAX_DELAY_MS - MIN_DELAY_MS + 1).toInt())
        return if (tempo <= 0f) base else (base / tempo).toLong().coerceAtLeast(1L)
    }

    private fun raise(patch: Int, now: Long, xs: FloatArray, ys: FloatArray, eligible: BooleanArray, pxPerKw: Float): Int {
        val first = nearest(wx[patch], wy[patch], xs, ys, eligible, now, Float.MAX_VALUE)
        if (first == NO_KEY || !spawn(first, patch, now)) return 0
        val reach = NEIGHBOUR_KW * pxPerKw
        var rose = 1
        var extra = false
        while (rose < MAX_PER_TICK) {
            // A group, not a lone key: neighbours until the floor, then one more now and then.
            if (alive(now, patch) >= MIN_UP) {
                if (extra || random.nextFloat() >= NEIGHBOUR_CHANCE) break
                extra = true
            }
            val next = nearest(xs[first], ys[first], xs, ys, eligible, now, reach * reach)
            if (next == NO_KEY || !spawn(next, patch, now)) break
            rose++
        }
        return rose
    }

    private fun walk(patch: Int, w: Float, h: Float, pxPerKw: Float) {
        val half = w / 2f
        if (wx[patch].isNaN() || wy[patch].isNaN()) {
            wx[patch] = (home[patch] + random.nextFloat()) * half
            wy[patch] = random.nextFloat() * h
            heading[patch] = random.nextFloat() * TWO_PI
        }
        val targetX = (1 - home[patch] + 0.5f) * half
        if (crossing[patch]) {
            // Toward the other half's middle, wavering, across the whole board.
            heading[patch] = atan2(h / 2f - wy[patch], targetX - wx[patch]) + (random.nextFloat() * 2f - 1f) * CROSS_TURN_RAD
        } else {
            heading[patch] += (random.nextFloat() * 2f - 1f) * MAX_TURN_RAD
        }
        val lo = if (crossing[patch]) 0f else home[patch] * half
        val hi = if (crossing[patch]) w else lo + half
        val step = (STEP_MIN_KW + random.nextFloat() * (STEP_MAX_KW - STEP_MIN_KW)) * pxPerKw
        var x = wx[patch] + cos(heading[patch]) * step
        var y = wy[patch] + sin(heading[patch]) * step
        // Off its bounds it turns back in, as a ball off a cushion.
        if (x < lo || x > hi) {
            x = if (x < lo) 2f * lo - x else 2f * hi - x
            heading[patch] = PI.toFloat() - heading[patch]
        }
        if (y < 0f || y > h) {
            y = if (y < 0f) -y else 2f * h - y
            heading[patch] = -heading[patch]
        }
        wx[patch] = x.coerceIn(lo, hi)
        wy[patch] = y.coerceIn(0f, h)
        if (crossing[patch]) {
            crossTicks[patch]++
            val there = abs(wx[patch] - targetX) <= ARRIVE_KW * pxPerKw
            if (there || crossTicks[patch] >= MAX_CROSS_TICKS) {
                home[patch] = 1 - home[patch]
                crossing[patch] = false
                val newLo = home[patch] * half
                wx[patch] = wx[patch].coerceIn(newLo, newLo + half)
            }
        }
    }

    private fun nearest(
        x: Float,
        y: Float,
        xs: FloatArray,
        ys: FloatArray,
        eligible: BooleanArray,
        now: Long,
        maxDistSq: Float,
    ): Int {
        var best = NO_KEY
        var bestD = maxDistSq
        val n = minOf(xs.size, ys.size, eligible.size)
        for (k in 0 until n) {
            if (!eligible[k] || rising(k, now)) continue
            val dx = xs[k] - x
            val dy = ys[k] - y
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = k
            }
        }
        return best
    }

    private fun spawn(key: Int, patch: Int, now: Long): Boolean {
        if (alive(now, patch) >= MAX_PER_PATCH) return false
        for (i in 0 until MAX_RISES) {
            if (progress(i, now) >= 0f) continue
            keys[i] = key
            owner[i] = patch
            born[i] = now
            lastBorn = now
            return true
        }
        return false
    }

    companion object {
        const val NO_KEY = -1
        const val DEFAULT_SEED = 0x5EAL

        /** Two patches, one per half of the board (one patch read as one area only). */
        const val PATCHES = 2

        /** At most eight keys up in a patch: a part of the board, never all of it. */
        const val MAX_PER_PATCH = 8
        const val MAX_RISES = PATCHES * MAX_PER_PATCH

        /** A tick tops each patch up to three keys: one key alone read as nothing moving. */
        const val MIN_UP = 3

        /** Keys one tick may raise in a patch: the floor from nothing, so a group appears together. */
        const val MAX_PER_TICK = 3

        /** The chance a tick sends both patches across, about every 12 s at the ticks' pace. Set by eye. */
        const val SWAP_CHANCE = 0.04f

        /** A crossing ends this near the other half's middle, kw, or after so many ticks whatever its luck. */
        const val ARRIVE_KW = 1.6f
        const val MAX_CROSS_TICKS = 12

        /** The waver of a crossing's heading: it goes across, not straight. Set by eye. */
        const val CROSS_TURN_RAD = (25.0 * PI / 180.0).toFloat()

        /** Surface speed, percent: a quarter of the shipped pace up to three times it. */
        const val MIN_SPEED = 25
        const val MAX_SPEED = 300
        const val DEFAULT_SPEED = 100

        /** The factor a speed in percent applies to the ticks and the rises. */
        fun tempo(percent: Int): Float = percent.coerceIn(MIN_SPEED, MAX_SPEED) / 100f

        /** A rise's whole life, ms: long enough to overlap the next ticks' keys. Set by eye. */
        const val RISE_MS = 1_600L

        /** The share of the life spent rising, then held to [HOLD_END]; the rest settles. Set by eye. */
        const val RISE_END = 0.3f
        const val HOLD_END = 0.6f

        /** The settle's damping, per share of its span: fast at first, landing without a dip. */
        const val SETTLE_K = 5f

        /** A risen key's size over its rest size: 6%, a lift seen from across the board. Set by eye. */
        const val LIFT_SCALE = 0.06f

        /** How far a risen key moves up, dp, so its shadow shows below it. Set by eye. */
        const val LIFT_DP = 2f

        /** The shadow's drop under a risen key, dp, its soft edge, dp, and its alpha at full lift. Set by eye. */
        const val SHADOW_DP = 4f
        const val SHADOW_SPREAD_DP = 3f
        const val SHADOW_ALPHA = 0.32f

        /** Rings drawn for the soft edge: a hardware canvas has no blur, so the edge is stacked. */
        const val SHADOW_LAYERS = 4

        /** The border a risen key shows when the board draws none, dp. */
        const val BORDER_DP = 1f

        /** The wait between ticks, ms: irregular, so no beat is heard in it. Set by eye. */
        const val MIN_DELAY_MS = 300L
        const val MAX_DELAY_MS = 700L

        /** The wanderer's step, kw, and its largest turn per step: the patch travels, it does not jump. Set by eye. */
        const val STEP_MIN_KW = 0.8f
        const val STEP_MAX_KW = 1.6f
        const val MAX_TURN_RAD = (50.0 * PI / 180.0).toFloat()

        /** How often one key past the floor rises, and how near a neighbour must be, kw. Set by eye. */
        const val NEIGHBOUR_CHANCE = 0.4f
        const val NEIGHBOUR_KW = 1.6f

        private const val TWO_PI = (2.0 * PI).toFloat()
        private const val NEVER = Long.MIN_VALUE / 2

        /** The lift at [p] of the life: eased up, held, settled back to exactly 0, never below. */
        fun liftAt(p: Float): Float {
            if (p <= 0f || p >= 1f) return 0f
            if (p < RISE_END) {
                val q = 1f - p / RISE_END
                return 1f - q * q * q
            }
            if (p < HOLD_END) return 1f
            val t = (p - HOLD_END) / (1f - HOLD_END)
            val end = (1f + SETTLE_K) * exp(-SETTLE_K)
            val now = (1f + SETTLE_K * t) * exp(-SETTLE_K * t)
            return ((now - end) / (1f - end)).coerceIn(0f, 1f)
        }

        /** The drawn size over the rest size at [lift]; never under 1. */
        fun scale(lift: Float): Float = 1f + LIFT_SCALE * lift.coerceIn(0f, 1f)

        /** The border's alpha share: it fades in with the lift and out as the key settles. */
        fun borderAlpha(lift: Float): Float = lift.coerceIn(0f, 1f)
    }
}
