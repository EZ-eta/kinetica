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

package com.kinetica.keyboard.ime

import com.kinetica.keyboard.engine.DecodeTiming
import com.kinetica.keyboard.engine.PassClock
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import java.util.Locale

/**
 * Timing of one word buffer, from lift to commit. The optional test sink formats a line showing where the time went from the last lift to the word on
 * the bar, into the editor and committed. Main thread only. Every mark is `System.nanoTime`, but the lift,
 * the token's own `tEnd` (uptime ms), placed on that clock when the main thread takes the token.
 * The spans from `disp` to `draw` add up to `to_bar`, less the gaps between stamps.
 */
internal class BufferLatency(private val write: ((String) -> Unit)? = null) {
    var onDurations: ((generation: Int, lastSegment: Long, spansNs: Map<String, Long>) -> Unit)? = null
    private var lastSegment: Long? = null

    /** Buffers since the process started: the first are typed by cold code. */
    private var buffers = 0
    private var open = false
    private var n = 0
    private var tokens = 0
    private var swipes = 0
    private var taps = 0
    private var streams = 0

    // The last lift, and what came of its decode.
    private var liftMs = 0L
    private var liftNs = 0L
    private var handleNs = 0L
    private var liftGen = -1
    private var timing: DecodeTiming? = null
    private var writeStartNs = 0L
    private var writeEndNs = 0L
    private var drawSetNs = 0L
    private var drawStartNs = 0L
    private var drawEndNs = 0L
    private var autoDelayMs = -1L
    private var autoWaitMs = -1L
    private var autoArmNs = 0L
    private var autoFireNs = 0L
    private var staleArmNs = 0L
    private var staleFireNs = 0L

    /** How the next commit came about, set by the path that ends the word; read once at [ended]. */
    var nextVia: String? = null

    /**
     * [token] joined the buffer as the [tokenCount]th; its decode was requested as [generation]. A token that
     * opens a new buffer over one still open ends that one as `lost`.
     */
    fun lift(token: InputToken, handleNs: Long, handleUptimeMs: Long, generation: Int, tokenCount: Int) {
        if (open && tokenCount == 1) ended(VIA_LOST, handleNs)
        if (!open) {
            open = true
            n = buffers++
            swipes = 0
            taps = 0
            streams = 0
        }
        tokens = tokenCount
        if (token is SwipeToken) swipes++ else taps++
        streams = streams or (if (token.streamId == StreamId.LEFT) 1 else 2)
        liftMs = token.tEnd
        val dispMs = (handleUptimeMs - token.tEnd).coerceAtLeast(0L)
        this.handleNs = handleNs
        liftNs = handleNs - dispMs * 1_000_000L
        liftGen = generation
        lastSegment = token.contactSegment?.id?.value
        timing = null
        writeStartNs = 0L
        writeEndNs = 0L
        drawSetNs = 0L
        drawStartNs = 0L
        drawEndNs = 0L
        autoDelayMs = -1L
        autoWaitMs = -1L
        autoArmNs = 0L
        autoFireNs = 0L
        staleArmNs = 0L
        staleFireNs = 0L
    }

    /** The decode of the last lift reached the main thread; any other generation is not this lift's. */
    fun delivered(t: DecodeTiming) {
        if (!open || t.generation != liftGen) return
        timing = t
    }

    /** The word in hand was written into the editor, inside the delivery. */
    fun written(startNs: Long, endNs: Long) {
        if (!open) return
        writeStartNs = startNs
        writeEndNs = endNs
    }

    /**
     * The bar drew, its words last set at [setNs]. Only its first draw after the delivery counts, and only when the
     * words were set since the delivery began: a draw of words set before it shows an earlier lift's.
     */
    fun barDrawn(setNs: Long, startNs: Long, endNs: Long) {
        val t = timing ?: return
        if (!open || drawEndNs != 0L || setNs < t.mainStartNs) return
        drawSetNs = setNs
        drawStartNs = startNs
        drawEndNs = endNs
        publishDurations()
    }

    fun autospaceArmed(delayMs: Long, waitMs: Long, nowNs: Long) {
        if (!open) return
        autoDelayMs = delayMs
        autoWaitMs = waitMs
        autoArmNs = nowNs
        autoFireNs = 0L
    }

    fun autospaceFired(nowNs: Long) {
        if (open && autoArmNs != 0L) autoFireNs = nowNs
    }

    fun staleArmed(nowNs: Long) {
        if (open) staleArmNs = nowNs
    }

    fun staleFired(nowNs: Long) {
        if (open && staleArmNs != 0L) staleFireNs = nowNs
    }

    /** The buffer ended at [nowNs]: committed ([picked] a bar pick), dropped or closed. Writes its line. */
    fun ended(via: String, nowNs: Long) {
        nextVia = null
        if (!open) return
        open = false
        write?.invoke(line(via, nowNs))
        publishDurations(nowNs)
    }

    private fun publishDurations(endedNs: Long? = null) {
        val sink = onDurations ?: return
        val segment = lastSegment ?: return
        val t = timing ?: return
        val spans = buildMap {
            put("dispatch", handleNs - liftNs)
            put("preDecode", t.requestNs - handleNs)
            put("ui", t.mainEndNs - t.mainStartNs)
            if (writeEndNs != 0L) {
                put("write", writeEndNs - writeStartNs)
                put("liftToWrite", writeEndNs - liftNs)
            }
            if (drawEndNs != 0L) {
                put("frame", drawStartNs - t.mainEndNs)
                put("draw", drawEndNs - drawStartNs)
                put("liftToBar", drawEndNs - liftNs)
            }
            if (endedNs != null) put("liftToEnd", endedNs - liftNs)
        }
        sink(liftGen, segment, spans.filterValues { it >= 0 })
    }

    /** A commit: a pick, else the path [nextVia] names, else a key the user pressed. */
    fun committed(picked: Boolean, nowNs: Long) =
        ended(if (picked) VIA_PICK else nextVia ?: VIA_KEY, nowNs)

    /** The word dropped uncommitted, by the stale pause when [nextVia] says so. */
    fun dropped(nowNs: Long) = ended(nextVia ?: VIA_DROP, nowNs)

    internal fun kind(): String = when {
        swipes == 0 -> "P"
        swipes == 1 && taps == 0 -> "S"
        streams == 3 -> "T"
        else -> "M"
    }

    private fun line(via: String, endNs: Long): String {
        val t = timing
        val sb = StringBuilder(LINE_CAPACITY)
        sb.append("  latency n=").append(n).append(" kind=").append(kind()).append(" tokens=").append(tokens)
        sb.append(" lift=").append(liftMs).append(" gen=").append(liftGen)
        part(sb, "disp", handleNs - liftNs)
        if (t != null) {
            part(sb, "pre", t.requestNs - handleNs)
            part(sb, "queue", t.startNs - t.requestNs)
            part(sb, "dec", t.decNs)
            part(sb, "await", t.awaitNs)
            part(sb, "merge", t.mergeNs)
            part(sb, "post", t.mainStartNs - t.postNs)
            part(sb, "ui", t.mainEndNs - t.mainStartNs)
        } else {
            for (name in SPAN_NAMES) none(sb, name)
        }
        if (t != null && drawEndNs != 0L) {
            part(sb, "frame", drawStartNs - t.mainEndNs)
            part(sb, "draw", drawEndNs - drawStartNs)
        } else {
            none(sb, "frame")
            none(sb, "draw")
        }
        // 1 when the bar came before the active tail: `dec` ends at the list, `twait` came after the bar.
        if (t != null) sb.append(" early=").append(if (t.early) 1 else 0) else none(sb, "early")
        if (t != null) {
            sb.append(" orders=").append(t.orders)
            for (slot in 0 until PassClock.SLOTS) {
                if (t.ranAt(slot)) part(sb, PassClock.NAMES[slot], t.passNs[slot]) else none(sb, PassClock.NAMES[slot])
            }
            part(sb, "list", t.listNs)
            part(sb, "tail", t.tailNs)
            part(sb, "twait", t.tailWaitNs)
            part(sb, "alt", t.altNs)
            part(sb, "extra", t.extraNs)
            part(sb, "dtrace", t.traceNs)
        } else {
            none(sb, "orders")
            for (name in PassClock.NAMES) none(sb, name)
            for (name in INNER_NAMES) none(sb, name)
        }
        val wrote = t != null && writeEndNs != 0L && writeStartNs >= t.mainStartNs && writeEndNs <= t.mainEndNs
        if (wrote) part(sb, "write", writeEndNs - writeStartNs) else none(sb, "write")
        if (t != null) part(sb, "mtrace", t.mainTraceNs) else none(sb, "mtrace")
        if (autoArmNs != 0L) sb.append(" auto=").append(autoDelayMs).append('/').append(autoWaitMs) else none(sb, "auto")
        if (autoFireNs != 0L) part(sb, "late", autoFireNs - autoArmNs - autoWaitMs * 1_000_000L) else none(sb, "late")
        if (staleFireNs != 0L) part(sb, "stale", staleFireNs - staleArmNs) else none(sb, "stale")
        if (wrote) part(sb, "to_text", writeEndNs - liftNs) else none(sb, "to_text")
        if (t != null && drawEndNs != 0L) part(sb, "to_bar", drawEndNs - liftNs) else none(sb, "to_bar")
        part(sb, "to_commit", endNs - liftNs)
        sb.append(" via=").append(via)
        return sb.toString()
    }

    private fun part(sb: StringBuilder, name: String, ns: Long) {
        if (ns < 0L) {
            none(sb, name)
            return
        }
        sb.append(' ').append(name).append('=').append(String.format(Locale.ROOT, "%.2f", ns / 1e6))
    }

    private fun none(sb: StringBuilder, name: String) {
        sb.append(' ').append(name).append("=-")
    }

    companion object {
        const val VIA_AUTO = "auto"
        const val VIA_KEY = "key"
        const val VIA_PICK = "pick"
        const val VIA_DROP = "drop"
        const val VIA_STALE = "stale"
        const val VIA_LOST = "lost"

        private const val LINE_CAPACITY = 512
        private val SPAN_NAMES = listOf("pre", "queue", "dec", "await", "merge", "post", "ui")
        private val INNER_NAMES = listOf("list", "tail", "twait", "alt", "extra", "dtrace")
    }
}
