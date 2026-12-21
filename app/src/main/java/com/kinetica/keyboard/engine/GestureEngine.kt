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
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.PointerAction
import com.kinetica.keyboard.engine.models.PointerEvent
import com.kinetica.keyboard.engine.models.SegmentId
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import java.util.Locale

/**
 * Tracks up to two independent pointer streams and emits classified tokens.
 *
 * Pure Kotlin: the view layer unpacks MotionEvents (including historical
 * samples) into these primitive calls, keyed by pointerId only. Pointer
 * indices shift on every pointer up/down and must never be stored.
 *
 * [maxPointers] defaults to 1 for safety; KineticaIME.onCreate sets 2, the
 * shipping dual-stream configuration. At 1 nothing else changes:
 * single-pointer tokens never overlap in time, so the dual-stream merge
 * machinery downstream degenerates to the identity.
 */
class GestureEngine(private val listener: Listener, private val captureContacts: Boolean = false) {

    /** Observes the accepted normalized input boundary without changing recognition. */
    fun interface InputObserver {
        fun onInput(event: PointerEvent)
    }

    interface Listener {
        /** Main thread, fired at pointer lift. */
        fun onTokenFinalized(token: InputToken)

        /** The swipe path entered a new key: drives hue cycling and bursts. */
        fun onKeyTransition(streamId: StreamId, code: Int)

        /** Last active pointer lifted; a decode snapshot is now consistent. */
        fun onAllPointersUp()

        /** Detached raw contact; cancellation/discard never emits a word token. */
        fun onContactEnded(contact: ContactSegment) {}
    }

    var maxPointers: Int = 1

    /**
     * Where this user's thumbs land on each key, read when a tap's letter is chosen; null reads
     * every tap on the key it landed on. Main thread, as every pointer call.
     */
    var calibration: TapCalibration.Fit? = null
    var inputObserver: InputObserver? = null
    internal val retainContacts: Boolean get() = captureContacts || inputObserver != null

    private var geometry: KeyboardGeometry? = null
    private var tapDispKw = 0.5f
    private val streams = arrayOfNulls<GestureStream>(2)     // UI lanes, not physical hands
    private val slotByPointer = IntArray(MAX_POINTER_ID) { -1 }
    private var nextSegmentId = 0L

    /** Capture replay restores the identifier of this word's first contact. */
    internal fun setFirstSegmentIdForReplay(id: Long) {
        require(id >= 0L && activeCount() == 0)
        nextSegmentId = id
    }

    fun setGeometry(g: KeyboardGeometry, tapMaxDispPx: Float) {
        geometry = g
        tapDispKw = tapMaxDispPx / g.keyWidthPx
    }

    private fun activeCount(): Int =
        (if (streams[0] != null) 1 else 0) + (if (streams[1] != null) 1 else 0)

    /** The letter a touch at the view point means, or -1 ([KeyboardGeometry.letterNear]). */
    fun letterNear(xPx: Float, yPx: Float): Int {
        val g = geometry ?: return -1
        return g.letterNear(xPx / g.keyWidthPx, yPx / g.keyWidthPx)
    }

    /**
     * Returns false when this pointer is outside the letter block, exceeds
     * the pointer budget, or has an unknown id. The caller routes it to a
     * special-key controller.
     */
    fun onPointerDown(pointerId: Int, xPx: Float, yPx: Float, t: Long, snap: Boolean = false): Boolean {
        val g = geometry ?: return false
        return onPointerDownKw(pointerId, xPx / g.keyWidthPx, yPx / g.keyWidthPx, t, g, snap)
    }

    /** Same input boundary as [onPointerDown], already expressed in key-width units. */
    fun onPointerDownKw(pointerId: Int, xKw: Float, yKw: Float, t: Long): Boolean {
        val g = geometry ?: return false
        return onPointerDownKw(pointerId, xKw, yKw, t, g, snap = true)
    }

    private fun onPointerDownKw(
        pointerId: Int,
        xKw: Float,
        yKw: Float,
        t: Long,
        g: KeyboardGeometry,
        snap: Boolean,
    ): Boolean {
        if (pointerId !in 0 until MAX_POINTER_ID) return false
        if (isTracking(pointerId)) return false
        if (activeCount() >= maxPointers) return false
        val code = if (snap) g.letterNear(xKw, yKw) else g.keyAt(xKw, yKw)
        if (code == -1) return false
        if (snap && g.keyAt(xKw, yKw) == -1) {
            DecodeTrace.log { "  tap snapped key=${g.alphabet.charOf(code)} x=${(xKw * g.keyWidthPx).toInt()} y=${(yKw * g.keyWidthPx).toInt()}" }
        }

        // Side padding moves the letter block's centre away from the view's centre.
        var slot = if (xKw < g.midlineKw) 0 else 1
        if (streams[slot] != null) slot = 1 - slot
        if (streams[slot] != null) return false
        val streamId = if (slot == 0) StreamId.LEFT else StreamId.RIGHT
        streams[slot] = GestureStream(
            streamId, pointerId, g, tapDispKw, xKw, yKw, t, code, calibration,
            segmentId = if (retainContacts) SegmentId(nextSegmentId++) else null,
            downIsNormalized = true,
        ) { keyCode -> listener.onKeyTransition(streamId, keyCode) }
        slotByPointer[pointerId] = slot
        streams[1 - slot]?.let { other -> DecodeTrace.log { nearLine("down", streamId, xKw, yKw, other) } }
        observe(PointerAction.DOWN, pointerId, xKw, yKw, t)
        return true
    }

    /**
     * How far a pointer landed or lifted from the other thumb, for a capture to histogram. A
     * digitizer merges or swaps two touches only when they are close; on the captured corpus
     * 24 of 6 990 landings came within a key of the other thumb.
     */
    private fun nearLine(
        what: String,
        streamId: StreamId,
        xKw: Float,
        yKw: Float,
        other: GestureStream,
    ): String {
        val dx = xKw - other.lastX
        val dy = yKw - other.lastY
        return "pointer $what stream=$streamId other=${other.streamId} " +
            "dist=${"%.2f".format(kotlin.math.sqrt(dx * dx + dy * dy))}kw"
    }

    fun onPointerMove(pointerId: Int, xPx: Float, yPx: Float, t: Long) {
        val width = geometry?.keyWidthPx ?: return
        onPointerMoveKw(pointerId, xPx / width, yPx / width, t)
    }

    fun onPointerMoveKw(pointerId: Int, xKw: Float, yKw: Float, t: Long) {
        val stream = streamFor(pointerId) ?: return
        stream.addPointKw(xKw, yKw, t)
        observe(PointerAction.MOVE, pointerId, xKw, yKw, t)
    }

    /** Finishes the pointer's stream; the token it gave, or null when the pointer was not tracked. */
    fun onPointerUp(pointerId: Int, xPx: Float, yPx: Float, t: Long): InputToken? {
        val width = geometry?.keyWidthPx ?: return null
        return onPointerUpKw(pointerId, xPx / width, yPx / width, t)
    }

    fun onPointerUpKw(pointerId: Int, xKw: Float, yKw: Float, t: Long): InputToken? {
        val stream = streamFor(pointerId) ?: return null
        stream.addPointKw(xKw, yKw, t)
        streams[1 - slotByPointer[pointerId]]?.let { other ->
            DecodeTrace.log { nearLine("up", stream.streamId, xKw, yKw, other) }
        }
        observe(PointerAction.UP, pointerId, xKw, yKw, t)
        val token = stream.finish(t)
        if (DecodeTrace.enabled) {
            val g = checkNotNull(geometry)
            if (token is SwipeToken) tracePath(token, g)
            if (token is TapToken) {
                traceTap(token, g, stream.peakDispKw, stream.sampleCount)
                stream.fit?.let { fit ->
                    calibratedTapLine(token, stream.downCode, g, fit)?.let { line -> DecodeTrace.log { line } }
                }
            }
        }
        release(pointerId)
        token.contactSegment?.let(listener::onContactEnded)
        listener.onTokenFinalized(token)
        if (activeCount() == 0) listener.onAllPointersUp()
        return token
    }

    // The decode trace says which keys a stroke crossed, not where it went. A replay drawn
    // through key centres led with another word than the phone on 57% of long strokes, so a
    // capture also carries the raw points and the board they were drawn on.
    private var tracedGeometry: KeyboardGeometry? = null
    private var tracedEpoch = -1

    private fun tracePath(token: SwipeToken, g: KeyboardGeometry) {
        traceBoard(g)
        DecodeTrace.log { pathLine(token) }
    }

    // A tap's letter says which key it took, not where it landed: a replay put every tap on its
    // key's centre, so a tap low on `j` that read the row below could not be shown.
    private fun traceTap(token: TapToken, g: KeyboardGeometry, driftKw: Float, samples: Int) {
        val line = tapLine(token, g, driftKw, samples) ?: return
        traceBoard(g)
        DecodeTrace.log { line }
    }

    /**
     * Where a spacebar tap landed, in the board's kw, with the key's rect: a letter meant and
     * the spacebar hit is decided in the view, before any decode sees it.
     */
    fun traceSpaceTap(xPx: Float, yPx: Float, leftPx: Float, topPx: Float, rightPx: Float, bottomPx: Float) {
        val g = geometry ?: return
        if (!DecodeTrace.enabled) return
        traceBoard(g)
        DecodeTrace.log { spaceTapLine(g.keyWidthPx, xPx, yPx, leftPx, topPx, rightPx, bottomPx) }
    }

    // Once per board and trace epoch, before the first line that is read on it.
    private fun traceBoard(g: KeyboardGeometry) {
        if (g !== tracedGeometry || tracedEpoch != DecodeTrace.epoch) {
            tracedGeometry = g
            tracedEpoch = DecodeTrace.epoch
            DecodeTrace.log { geometryLine(g, tapDispKw) }
        }
    }

    fun cancelPointer(pointerId: Int) {
        val stream = streamFor(pointerId) ?: return
        stream.lastSample()?.let { last ->
            observe(PointerAction.DISCARD, pointerId, last.x, last.y, last.timeMs)
        }
        endContact(pointerId, ContactEnd.DISCARDED)
    }

    /** Raw-only coordinates carried by another pointer's DOWN/UP or by CANCEL. */
    fun onPointerSample(pointerId: Int, xPx: Float, yPx: Float, t: Long) {
        val width = geometry?.keyWidthPx ?: return
        onPointerSampleKw(pointerId, xPx / width, yPx / width, t)
    }

    fun onPointerSampleKw(pointerId: Int, xKw: Float, yKw: Float, t: Long) {
        val stream = streamFor(pointerId) ?: return
        stream.recordSampleKw(xKw, yKw, t)
        observe(PointerAction.SAMPLE, pointerId, xKw, yKw, t)
    }

    fun contactSnapshot(pointerId: Int): ContactSegment? = streamFor(pointerId)?.contactSnapshot()

    fun onPointerCancel(pointerId: Int, xPx: Float, yPx: Float, t: Long) {
        val width = geometry?.keyWidthPx ?: return
        onPointerCancelKw(pointerId, xPx / width, yPx / width, t)
    }

    fun onPointerCancelKw(pointerId: Int, xKw: Float, yKw: Float, t: Long) {
        val stream = streamFor(pointerId) ?: return
        stream.recordSampleKw(xKw, yKw, t)
        observe(PointerAction.CANCEL, pointerId, xKw, yKw, t)
        endContact(pointerId, ContactEnd.CANCEL)
    }

    fun cancelAll() {
        for (slot in streams.indices) streams[slot]?.let { cancelPointer(it.pointerId) }
    }

    private fun endContact(pointerId: Int, end: ContactEnd) {
        val contact = streamFor(pointerId)?.contactSnapshot(end)
        release(pointerId)
        contact?.let(listener::onContactEnded)
    }

    fun isTracking(pointerId: Int): Boolean = streamFor(pointerId) != null

    /** Whether the pointer has committed to a swipe (for trail rendering). */
    fun isSwipeCommitted(pointerId: Int): Boolean =
        streamFor(pointerId)?.isSwipeCommitted == true

    fun streamIdOf(pointerId: Int): StreamId? = streamFor(pointerId)?.streamId

    /**
     * Keys this pointer has contacted, or 1 when it is not the engine's to track.
     *
     * A pointer with no stream is on backspace, enter, the spacebar or a symbol layer, where no
     * word is being swiped and a directional flick means what it says.
     */
    fun contactCount(pointerId: Int): Int = streamFor(pointerId)?.contactCount ?: 1

    fun hasActivePointers(): Boolean = activeCount() > 0

    private fun observe(action: PointerAction, pointerId: Int, xKw: Float, yKw: Float, t: Long) {
        inputObserver?.onInput(PointerEvent(action, pointerId, xKw, yKw, t))
    }

    /** Whether both thumbs are taken, so another touch cannot start a stream. */
    fun atCapacity(): Boolean = activeCount() >= maxPointers

    /** Whether a pointer other than [pointerId] is drawing a swipe right now. */
    fun otherSwipeCommitted(pointerId: Int): Boolean =
        streams.any { it != null && it.pointerId != pointerId && it.isSwipeCommitted }

    /**
     * Whether a thumb still down landed before [t] and is drawing a swipe: a tap lifting now is
     * then the second token of a word that swipe began.
     */
    fun swipeHeldSince(t: Long): Boolean =
        streams.any { it != null && it.isSwipeCommitted && it.downTime < t }

    /** Whether a thumb that landed before [t] is still down, drawing or not yet past the tap radius. */
    fun trackedSince(t: Long): Boolean =
        streams.any { it != null && it.downTime < t }

    /** Whether a pointer other than [pointerId] holds a stream. */
    fun otherTracking(pointerId: Int): Boolean =
        streams.any { it != null && it.pointerId != pointerId }

    private fun streamFor(pointerId: Int): GestureStream? {
        if (pointerId !in 0 until MAX_POINTER_ID) return null
        val slot = slotByPointer[pointerId]
        if (slot == -1) return null
        val s = streams[slot]
        return if (s != null && s.pointerId == pointerId) s else null
    }

    private fun release(pointerId: Int) {
        val slot = slotByPointer[pointerId]
        if (slot != -1) {
            streams[slot] = null
            slotByPointer[pointerId] = -1
        }
    }

    internal companion object {
        private const val MAX_POINTER_ID = 64

        /**
         * One swipe's raw points: kw to two decimals (a hundredth of a key, about a pixel), each
         * time as the step from the previous point. Matched to its `decode in` swipe by stream
         * and start time.
         */
        fun pathLine(token: SwipeToken): String {
            val sb = StringBuilder(48 + token.rawPath.size * 12)
            sb.append("path stream=").append(token.streamId).append(" t=").append(token.tStart)
                .append("..").append(token.tEnd).append(" pts=")
            var prev = token.tStart
            for ((i, p) in token.rawPath.withIndex()) {
                if (i > 0) sb.append(';')
                sb.append(kw(p.x)).append(',').append(kw(p.y)).append(',').append(p.t - prev)
                prev = p.t
            }
            return sb.toString()
        }

        /**
         * One letter tap: where it landed from its key's centre, kw (x right, y down), how far it
         * drifted before the lift, kw, and its samples. Matched to its `decode in` tap by stream and
         * start time, as a path line is. Null for a tap with no key of its own on the board.
         */
        fun tapLine(token: TapToken, g: KeyboardGeometry, driftKw: Float, samples: Int): String? {
            if (!g.hasKey(token.code) || token.x <= TapToken.NO_KEY_KW) return null
            return "tap stream=" + token.streamId + " t=" + token.tStart +
                " off=" + kw(token.x - g.centerX(token.code)) + "," + kw(token.y - g.centerY(token.code)) +
                " drift=" + kw(driftKw) + " n=" + samples
        }

        /**
         * A tap the calibration read on another letter than the key it landed on: both letters and
         * the read key's offset, kw. Its tap line's `off` is from the read key, so centre plus `off`
         * is still where it landed. Null when the letters agree.
         */
        fun calibratedTapLine(token: TapToken, rawCode: Int, g: KeyboardGeometry, fit: TapCalibration.Fit): String? {
            if (token.code == rawCode || !g.hasKey(token.code) || !g.hasKey(rawCode)) return null
            return "calibrated tap stream=" + token.streamId + " t=" + token.tStart +
                " raw=" + g.alphabet.charOf(rawCode) + " read=" + g.alphabet.charOf(token.code) +
                " by=" + kw(fit.dx(token.streamId, token.code)) + "," + kw(fit.dy(token.streamId, token.code))
        }

        /** A spacebar tap's down point and the key's rect, kw, on the board's frame. */
        fun spaceTapLine(
            keyWidthPx: Float,
            xPx: Float,
            yPx: Float,
            leftPx: Float,
            topPx: Float,
            rightPx: Float,
            bottomPx: Float,
        ): String = "space tap at=" + kw(xPx / keyWidthPx) + "," + kw(yPx / keyWidthPx) +
            " key=" + kw(leftPx / keyWidthPx) + "," + kw(topPx / keyWidthPx) + "," +
            kw(rightPx / keyWidthPx) + "," + kw(bottomPx / keyWidthPx)

        /**
         * The letter keys a capture was typed on, in kw, with the unit, midline and tap radius; the
         * apostrophe key last when the board has one, so a stroke through it replays on it.
         */
        fun geometryLine(g: KeyboardGeometry, tapDispKw: Float): String {
            val sb = StringBuilder(48 + g.letterCount * 28)
            sb.append("geometry kwpx=").append(kw(g.keyWidthPx))
                .append(" mid=").append(kw(g.midlinePx / g.keyWidthPx))
                .append(" tap=").append("%.3f".format(Locale.ROOT, tapDispKw))
                .append(" keys=")
            var first = true
            val codes = (0 until g.letterCount).filter { g.hasKey(it) } +
                listOfNotNull(g.alphabet.apostrophe.takeIf { g.hasApostropheKey })
            for (code in codes) {
                if (!first) sb.append(';')
                first = false
                val r = g.rectKw(code)
                sb.append(g.alphabet.charOf(code)).append(':')
                    .append(kw(r[0])).append(',').append(kw(r[1])).append(',')
                    .append(kw(r[2])).append(',').append(kw(r[3]))
            }
            return sb.toString()
        }

        private fun kw(v: Float): String = "%.2f".format(Locale.ROOT, v)
    }
}
