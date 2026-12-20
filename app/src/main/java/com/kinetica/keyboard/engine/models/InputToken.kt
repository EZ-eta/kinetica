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

package com.kinetica.keyboard.engine.models

/** Which thumb a pointer belongs to, assigned from its initial X position. */
enum class StreamId { LEFT, RIGHT }

/** One raw touch sample in kw coordinates. */
data class PathPoint(val x: Float, val y: Float, val t: Long)

/** Interval during which a swipe path rested on one letter key. */
data class KeyContact(val code: Int, val tEnter: Long, val tExit: Long)

/**
 * A stretch of a swipe where the pointer stopped moving.
 *
 * The user's own letter-boundary signal: in alternating dual-thumb typing, a
 * thumb parks while the other one produces letters. With it a merge can
 * interleave gesture legs by when they happened instead of inferring
 * boundaries from path shape.
 *
 * [enterIdx]/[exitIdx] index the owning token's `rawPath`; the times are the
 * run's real endpoints. A run qualifies as a dwell by staying within
 * DWELL_RADIUS_KW of its first sample for at least DWELL_MIN_MS, so its start
 * may sit up to that radius before the pointer settled (and its end the same
 * distance into the resumed leg). Harmless: either side of the boundary still
 * lands on the rest key, well inside the matcher's endpoint radius.
 */
data class Dwell(val enterIdx: Int, val exitIdx: Int, val tEnter: Long, val tExit: Long)

/**
 * The merge-ready unit of input. A word in progress is a list of tokens from
 * both streams; sorting by [tStart] yields the primary letter order because a
 * gesture's letters begin being produced when the gesture starts.
 */
sealed class InputToken {
    abstract val streamId: StreamId
    abstract val tStart: Long
    abstract val tEnd: Long
    abstract val contactSegment: ContactSegment?
}

/**
 * Pointer lifted quickly without travelling: a literal letter. [code] is the
 * key under the down position. [x]/[y] (kw) keep the exact touch point for the
 * fuzzy-substitution fallback pass.
 */
data class TapToken(
    override val streamId: StreamId,
    val code: Int,
    val x: Float,
    val y: Float,
    val longPress: Boolean,
    override val tStart: Long,
    override val tEnd: Long,
    override val contactSegment: ContactSegment? = null,
) : InputToken() {
    companion object {
        /** Far from every key, kw: a reader that measures a keyless tap against a letter finds it out of reach. */
        const val NO_KEY_KW = -1000f

        /** A tapped apostrophe, [code] the alphabet's: no key in the letter geometry, so it carries no position. */
        fun apostrophe(streamId: StreamId, code: Int, t: Long): TapToken =
            TapToken(streamId, code, NO_KEY_KW, NO_KEY_KW, longPress = false, tStart = t, tEnd = t + 1)
    }
}

/**
 * A swipe gesture. Carries both the resampled raw path (DTW input: quantizing
 * to key centers would destroy the corner geometry that separates near-tie
 * words) and the hysteresis-deduped key contacts (pruning and UI callbacks).
 *
 * [softStart] marks the second half of a mid-swipe split (see
 * MergeAlternatives.splitSwipe): such a half resumes mid-word after a rest, so
 * its first letter may sit anywhere along the resumed path rather than at the
 * path's start point, and the matcher relaxes its start-letter gate accordingly.
 *
 * [softEnd] is the symmetric flag on the first half of a split: the cut lands
 * at the raw sample nearest the interrupting tap, which is mid-travel whenever
 * the thumb was moving when the other thumb tapped ("quindi"), so the half's
 * last letter may sit anywhere along its path, and the matcher relaxes its
 * end-letter gate.
 *
 * [dwells] are the pauses GestureStream observed inside this gesture, in time
 * order. Populated for whole gestures only; split halves inherit none, since
 * their boundaries are explicit. The decode path does not read this directly:
 * DecodeTrace reports the on-device dwell timings, and the merge uses them as
 * a secondary cut source.
 */
class SwipeToken(
    override val streamId: StreamId,
    val rawPath: List<PathPoint>,
    val resampled: FloatArray,       // RESAMPLE_N (x, y) pairs, kw
    val keyContacts: List<KeyContact>,
    val arcLen: Float,               // kw
    override val tStart: Long,
    override val tEnd: Long,
    val softStart: Boolean = false,
    val softEnd: Boolean = false,
    val dwells: List<Dwell> = emptyList(),
    override val contactSegment: ContactSegment? = null,
) : InputToken()
