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

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.kinetica.keyboard.engine.models.StreamId

/**
 * Per-stream swipe trails, in the hue [TrailHue] gives; points fade and shrink over
 * [TrailLife.LIFE_MS], or with [keeps] stay whole until [release].
 *
 * One smoothed piece per sample, so a fast swipe does not read as facets; the joins are
 * [TrailPath]'s and are tested there. The pieces are drawn into one layer, each replacing what
 * lies under it, and the layer is laid over the keys once at the trail's opacity: where pieces
 * meet or a trail crosses itself the line is as solid as anywhere else, and the age fade stays.
 */
class TrailRenderer(private val density: Float) {

    private class TrailPoint(
        var x: Float,
        var y: Float,
        var t: Long,
        var hue: Float,
        var breakBefore: Boolean,
        var kept: Boolean,
        var dot: Boolean = false,
    )

    private val trails = arrayOf(ArrayDeque<TrailPoint>(), ArrayDeque<TrailPoint>())
    private val pointPool = ArrayDeque<TrailPoint>()
    private val hues = floatArrayOf(0f, 0f)
    private val forceNextPoint = BooleanArray(2)
    private val sampling = TrailSampling(MIN_SAMPLE_INTERVAL_MS)
    // SRC inside the layer: a piece replaces what lies under it, so the round caps where two
    // pieces meet do not stack their alpha.
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }
    private val bounds = TrailBounds()
    private val layerRect = RectF()
    private val hsv = FloatArray(3)

    // Both reused every frame: one piece is drawn at a time, so smoothing allocates nothing.
    private val path = Path()
    private val quad = FloatArray(TrailPath.SIZE)

    /** Base hue in degrees. */
    var baseHue = 0f

    /** Saturation and value every point is drawn at: a typed colour keeps its own. */
    var saturation = 0.85f
    var value = 1f

    /** Rainbow: the hue steps per key and the right stream starts offset. */
    var cycles = true

    /** Points laid from now on stay whole until [release]: the trail kept until the word ends. */
    var keeps = false

    /** Width of a fresh trail, px ([TrailLook.widthPx] tapers it with age). */
    var fullWidthPx = TrailLook.WIDTH_DEFAULT * density

    /** The layer's alpha, 0-255 ([TrailLook.layerAlpha]). */
    var layerAlpha = TrailLook.layerAlpha(TrailLook.ALPHA_DEFAULT)

    fun startStream(stream: StreamId) {
        val i = stream.ordinal
        hues[i] = TrailHue.start(baseHue, stream, cycles)
        forceNextPoint[i] = true
    }

    /**
     * A tap on [stream], drawn as a dot where the thumb went down. A run of its own: no line
     * joins it to a swipe before or after, and it fades or is kept as the trail is.
     */
    fun addDot(stream: StreamId, x: Float, y: Float, t: Long) {
        val i = stream.ordinal
        forceNextPoint[i] = true
        addPoint(stream, x, y, t)
        trails[i].last().dot = true
        forceNextPoint[i] = true
    }

    fun addPoint(stream: StreamId, x: Float, y: Float, t: Long) {
        val i = stream.ordinal
        val trail = trails[i]
        val hue = hues[i]
        val last = trail.lastOrNull()
        // MotionEvent history can deliver several samples per frame. The decoder keeps them
        // all; the trail needs one point per ~8 ms, so the endpoint moves instead, bounding
        // draw work and allocation on high-refresh screens. TrailSampling holds the rule.
        val lays = sampling.lays(i, t, forceNextPoint[i], last?.hue == hue, hasLast = last != null)
        if (!lays && last != null) {
            last.x = x
            last.y = y
            last.t = t
            return
        }
        val breakBefore = forceNextPoint[i]
        forceNextPoint[i] = false
        val point = if (pointPool.isEmpty()) {
            TrailPoint(x, y, t, hue, breakBefore, keeps)
        } else {
            pointPool.removeLast().also {
                it.x = x
                it.y = y
                it.t = t
                it.hue = hue
                it.breakBefore = breakBefore
                it.kept = keeps
                it.dot = false
            }
        }
        trail.addLast(point)
    }

    /** The hue [stream] is drawing in now. */
    fun hueOf(stream: StreamId): Float = hues[stream.ordinal]

    fun bumpHue(stream: StreamId) {
        hues[stream.ordinal] = TrailHue.next(hues[stream.ordinal], cycles)
    }

    /**
     * Drops expired points; returns true while anything is still fading. Kept points are laid after
     * any fading ones, so a trail whose first point is kept is still: no frame needs drawing.
     */
    fun prune(now: Long): Boolean {
        var alive = false
        for (trail in trails) {
            while (trail.isNotEmpty() && TrailLife.expired(trail.first().kept, trail.first().t, now)) {
                recycle(trail.removeFirst())
            }
            if (trail.isNotEmpty() && !trail.first().kept) alive = true
        }
        return alive
    }

    /** The kept points start fading [now]; true when there were any. */
    fun release(now: Long): Boolean {
        var any = false
        for (trail in trails) {
            for (p in trail) {
                if (!p.kept) continue
                p.kept = false
                p.t = now
                any = true
            }
        }
        return any
    }

    fun clear() {
        for (trail in trails) {
            while (trail.isNotEmpty()) recycle(trail.removeFirst())
        }
        forceNextPoint.fill(false)
    }

    private fun recycle(point: TrailPoint) {
        if (pointPool.size < MAX_POOLED_POINTS) pointPool.addLast(point)
    }

    fun draw(canvas: Canvas, now: Long) {
        bounds.reset()
        for (trail in trails) for (p in trail) bounds.include(p.x, p.y)
        if (!bounds.any) return
        // Half the widest line, or a fresh dot's radius, whichever is larger, plus a pixel of
        // antialiasing.
        bounds.pad(fullWidthPx * maxOf(0.5f, DOT_RADIUS_PER_WIDTH) + 1f)
        layerRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val saved = canvas.saveLayerAlpha(layerRect, layerAlpha)
        drawPieces(canvas, now)
        canvas.restoreToCount(saved)
    }

    private fun drawPieces(canvas: Canvas, now: Long) {
        for (trail in trails) {
            for (i in trail.indices) {
                val p = trail[i]
                if (p.dot) {
                    val f = TrailLife.strength(p.kept, p.t, now)
                    if (f <= 0f) continue
                    dotPaint.color = colorOf(p.hue, f)
                    canvas.drawCircle(p.x, p.y, widthOf(f) * DOT_RADIUS_PER_WIDTH, dotPaint)
                    continue
                }
                if (i == 0 || p.breakBefore) continue
                val a = trail[i - 1]
                val f = TrailLife.strength(p.kept, p.t, now)
                if (f <= 0f) continue
                paint.color = colorOf(p.hue, f)
                paint.strokeWidth = widthOf(f)
                // A run ends at a break as well as at the finger, so a lift stays a gap, not a
                // curve across the keyboard.
                val next = trail.getOrNull(i + 1)?.takeIf { !it.breakBefore }
                TrailPath.quadInto(
                    quad,
                    a.x, a.y, p.x, p.y,
                    next?.x ?: p.x, next?.y ?: p.y,
                    isFirst = i == 1 || a.breakBefore,
                    isLast = next == null,
                )
                path.rewind()
                path.moveTo(quad[0], quad[1])
                path.quadTo(quad[2], quad[3], quad[4], quad[5])
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun colorOf(hue: Float, f: Float): Int {
        hsv[0] = hue
        hsv[1] = saturation
        hsv[2] = value
        return Color.HSVToColor(TrailLook.pieceAlpha(f), hsv)
    }

    private fun widthOf(f: Float): Float = TrailLook.widthPx(f, fullWidthPx)

    private companion object {
        const val MIN_SAMPLE_INTERVAL_MS = 8L

        // A dot a little wider than the line at the same age, so a tap reads as a mark of its own.
        const val DOT_RADIUS_PER_WIDTH = 0.6f
        const val MAX_POOLED_POINTS = 128
    }
}
