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

package com.kinetica.keyboard.engine

import com.kinetica.keyboard.engine.models.ContactEnd
import com.kinetica.keyboard.engine.models.ContactSegment
import com.kinetica.keyboard.engine.models.Dwell
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.KeyContact
import com.kinetica.keyboard.engine.models.LaneId
import com.kinetica.keyboard.engine.models.PathPoint
import com.kinetica.keyboard.engine.models.PointerSample
import com.kinetica.keyboard.engine.models.SegmentId
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import kotlin.math.sqrt

/**
 * Accumulates one pointer's path (kw coordinates) and classifies it on lift.
 *
 * Key contacts use sticky-bounds hysteresis: the current key keeps ownership
 * until the pointer exits its rect inflated by STICKY_INFLATE_KW, so a finger
 * wobbling on the G/H border cannot emit G,H,G,H spam. Consecutive duplicates
 * are structurally impossible in the contact list.
 */
class GestureStream(
    val streamId: StreamId,
    val pointerId: Int,
    private val geometry: KeyboardGeometry,
    tapDispKw: Float,
    downXPx: Float,
    downYPx: Float,
    val downTime: Long,
    val downCode: Int,
    /** The tap calibration in force when the pointer landed; read for a tap only. */
    internal val fit: TapCalibration.Fit? = null,
    internal val segmentId: SegmentId? = null,
    downIsNormalized: Boolean = false,
    private val onKeyTransition: (Int) -> Unit,
) {
    private val points = ArrayList<PathPoint>(128)
    private val samples = segmentId?.let { ArrayList<PointerSample>(128) }
    private val contacts = ArrayList<KeyContact>(16)
    private val downX = if (downIsNormalized) downXPx else downXPx / geometry.keyWidthPx
    private val downY = if (downIsNormalized) downYPx else downYPx / geometry.keyWidthPx
    private val tapDispSqKw = tapDispKw * tapDispKw
    private var maxDispSqKw = 0f
    private var currentKey = downCode
    private var currentEnter = downTime
    private var arcLen = 0f

    // Current candidate stationary run: the samples since the pointer last
    // travelled more than DWELL_RADIUS_KW from where the run started.
    private val dwells = ArrayList<Dwell>(KineticaConstants.MAX_DWELL_SEGMENTS)
    private var runAnchorIdx = 0
    private var runAnchorX = downX
    private var runAnchorY = downY
    private var runAnchorT = downTime
    private var runLastIdx = 0
    private var runLastT = downTime

    init {
        points.add(PathPoint(downX, downY, downTime))
        samples?.add(PointerSample(downX, downY, downTime))
    }

    /** True once displacement rules out a tap (the UI uses this to start the trail). */
    val isSwipeCommitted: Boolean get() = maxDispSqKw >= tapDispSqKw

    /**
     * Key contacts so far, including the one under the finger right now.
     *
     * [contacts] is appended only when the pointer leaves a key, so the current one is not in
     * it yet; for an engine-owned stream `currentKey` is never -1, since it is seeded from the
     * down key and a transition never assigns -1. Hence the plus one.
     *
     * Counts intervals, not distinct keys: a path that returns to an earlier key counts it
     * twice. The caller asks whether the pointer has been travelling, not which keys it saw.
     */
    val contactCount: Int get() = contacts.size + if (currentKey != -1) 1 else 0

    /** Where the pointer is now, in kw. */
    val lastX: Float get() = points[points.size - 1].x
    val lastY: Float get() = points[points.size - 1].y

    /** How far the pointer got from where it landed, kw: what the tap test compared. */
    val peakDispKw: Float get() = sqrt(maxDispSqKw)

    /** Samples kept, the down point included. */
    val sampleCount: Int get() = points.size

    fun addPoint(xPx: Float, yPx: Float, t: Long) {
        addPointKw(xPx / geometry.keyWidthPx, yPx / geometry.keyWidthPx, t)
    }

    internal fun addPointKw(x: Float, y: Float, t: Long) {
        recordSampleKw(x, y, t)
        val last = points[points.size - 1]
        val dxl = x - last.x
        val dyl = y - last.y
        val stepSq = dxl * dxl + dyl * dyl
        if (stepSq < MIN_STEP_SQ_KW && t == last.t) return
        if (stepSq > TELEPORT_STEP_SQ_KW) {
            DecodeTrace.log { "pointer jump stream=$streamId step=${"%.2f".format(sqrt(stepSq))}kw dt=${t - last.t}ms" }
        }
        points.add(PathPoint(x, y, t))
        arcLen += sqrt(stepSq)

        // Tap classification and dwell membership only need radius comparisons.
        // Keeping both sides squared removes two square roots from every raw
        // touch sample on the UI thread; boundary behavior is locked by tests.
        val dx = x - downX
        val dy = y - downY
        val dispSq = dx * dx + dy * dy
        if (dispSq > maxDispSqKw) maxDispSqKw = dispSq

        // Before the key-contact early-outs below: a dwell must be seen on every
        // sample, including the ones that change no key.
        trackDwell(points.size - 1, x, y, t)

        if (currentKey != -1 &&
            geometry.insideInflated(x, y, currentKey, KineticaConstants.STICKY_INFLATE_KW)
        ) return
        val newKey = geometry.keyAt(x, y)
        if (newKey == -1 || newKey == currentKey) return
        if (currentKey != -1) contacts.add(KeyContact(currentKey, currentEnter, t))
        currentKey = newKey
        currentEnter = t
        onKeyTransition(newKey)
    }

    /** Also used for platform samples which must not change the tap/swipe classifier. */
    internal fun recordSampleKw(x: Float, y: Float, t: Long) {
        val samples = samples ?: return
        require(t >= samples.last().timeMs) { "Contact timestamps must be non-decreasing" }
        samples.add(PointerSample(x, y, t))
    }

    internal fun lastSample(): PointerSample? = samples?.last()

    fun contactSnapshot(end: ContactEnd? = null): ContactSegment? = segmentId?.let {
        ContactSegment(it, pointerId, LaneId(streamId.ordinal), checkNotNull(samples), end)
    }

    /**
     * Extends the current stationary run, or closes it and re-anchors here.
     * The radius is measured from the run's first sample, so a pointer creeping
     * slower than DWELL_RADIUS_KW / DWELL_MIN_MS never escapes a run and counts
     * as parked; that speed produces no letters.
     */
    private fun trackDwell(idx: Int, x: Float, y: Float, t: Long) {
        val dx = x - runAnchorX
        val dy = y - runAnchorY
        if (dx * dx + dy * dy <= DWELL_RADIUS_SQ_KW) {
            runLastIdx = idx
            runLastT = t
            return
        }
        closeRun()
        runAnchorIdx = idx
        runAnchorX = x
        runAnchorY = y
        runAnchorT = t
        runLastIdx = idx
        runLastT = t
    }

    /**
     * Records the open run as a dwell if it lasted long enough. On overflow the
     * shortest recorded dwell is dropped, not the newest, so a gesture with many
     * small hesitations still surfaces its real boundaries; removal keeps the
     * list in time order for path slicing.
     */
    private fun closeRun() {
        if (runLastT - runAnchorT < KineticaConstants.DWELL_MIN_MS) return
        dwells.add(Dwell(runAnchorIdx, runLastIdx, runAnchorT, runLastT))
        if (dwells.size < KineticaConstants.MAX_DWELL_SEGMENTS) return
        var shortest = 0
        for (i in 1 until dwells.size) {
            if (dwells[i].tExit - dwells[i].tEnter < dwells[shortest].tExit - dwells[shortest].tEnter) {
                shortest = i
            }
        }
        dwells.removeAt(shortest)
    }

    fun finish(t: Long): InputToken {
        val contact = contactSnapshot(ContactEnd.UP)
        // A trailing rest has no following leg, so it is not an internal word boundary.
        if (currentKey != -1) contacts.add(KeyContact(currentKey, currentEnter, t))
        val dur = t - downTime
        if (maxDispSqKw < tapDispSqKw) {
            // Spec-literal taps are <150 ms; a stationary dwell decodes like a
            // zero-length swipe would, and the flag is the UI's long-press hook.
            // The point stays where it landed: the decode's reach and the trace measure from it.
            return TapToken(
                streamId, TapCalibration.tapCode(fit, streamId, downX, downY, downCode, geometry), downX, downY,
                longPress = dur >= KineticaConstants.TAP_MAX_MS,
                tStart = downTime, tEnd = t,
                contactSegment = contact,
            )
        }
        val resampled = FloatArray(2 * KineticaConstants.RESAMPLE_N)
        RESAMPLER.resample(points, resampled)
        return SwipeToken(
            streamId, ArrayList(points), resampled, ArrayList(contacts),
            arcLen, downTime, t, dwells = ArrayList(dwells),
            contactSegment = contact,
        )
    }

    private companion object {
        private const val TELEPORT_STEP_SQ_KW =
            KineticaConstants.TELEPORT_STEP_KW * KineticaConstants.TELEPORT_STEP_KW

        const val MIN_STEP_SQ_KW = 1e-8f
        val DWELL_RADIUS_SQ_KW =
            KineticaConstants.DWELL_RADIUS_KW * KineticaConstants.DWELL_RADIUS_KW

        // Resampling touches no DTW row state, so one shared instance is safe
        // here as long as streams are finished on a single (UI) thread.
        val RESAMPLER = DtwMatcher()
    }
}
