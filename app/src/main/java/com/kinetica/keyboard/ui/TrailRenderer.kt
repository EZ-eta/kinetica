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
        var speed: Float = 0f,
        // The wave's phase where the point lies along its run, and its swing ([Waveform]).
        var phase: Float = 0f,
        var amp: Float = 0f,
    )

    private val trails = arrayOf(ArrayDeque<TrailPoint>(), ArrayDeque<TrailPoint>())
    private val pointPool = ArrayDeque<TrailPoint>()
    private val hues = floatArrayOf(0f, 0f)
    // The drawn speed per stream, kw/s, smoothed ([TrailGradient.smooth]).
    private val speeds = floatArrayOf(0f, 0f)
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
    // A wave piece's drawn points ([Waveform.pieceInto]), and what [shade] worked out for a piece.
    private val wavePts = FloatArray(2 * (Waveform.MAX_STEPS + 1))
    private var shadeColor = 0
    private var shadeWidth = 0f

    private val gusts = WindGusts()
    // Each gust's points where they have drifted to this frame, worked out once for the bounds and the draw.
    private val gustX = Array(WindGusts.SLOTS) { FloatArray(Wind.MAX_POINTS) }
    private val gustY = Array(WindGusts.SLOTS) { FloatArray(Wind.MAX_POINTS) }
    private val gustShown = IntArray(WindGusts.SLOTS)
    private val gustP = FloatArray(WindGusts.SLOTS)
    private val offset = FloatArray(2)

    // A thumb whose hue starts over at its next touch-down ([TrailHue.down]): first use, or a colour change.
    private val fresh = booleanArrayOf(true, true)

    /** Base hue in degrees. */
    var baseHue = 0f
        set(value) {
            if (field != value) {
                fresh.fill(true)
                sharedHue.reset()
            }
            field = value
        }

    /** Saturation and value every point is drawn at: a typed colour keeps its own. */
    var saturation = 0.85f
    var value = 1f

    /** Rainbow: the hue steps per key and per touch, and the right stream starts offset. */
    var cycles = true
        set(value) {
            if (field != value) fresh.fill(true)
            field = value
        }

    /** Shared rainbow: one hue runs by distance across both thumbs ([SharedHue]); [cycles] is off. */
    var shared = false
        set(value) {
            if (field != value) {
                fresh.fill(true)
                sharedHue.reset()
            }
            field = value
        }

    private val sharedHue = SharedHue()

    /** Points laid from now on stay whole until [release]: the trail kept until the word ends. */
    var keeps = false

    /** How the trail is drawn ([TrailStyle]); a look, not motion. */
    var style = TrailStyle.CLASSIC

    /** A red and a blue copy part from the trail with speed ([ChannelSplit]), in any style. */
    var split = false

    /** Real ms per wave ms: 0 holds the wave still, as the phone's animator scale 0 does. */
    var waveTimeScale = 1f

    // When the last point was laid: the wave travels in step until then, and slows after.
    private var lastLaidT = 0L

    /** Width of a fresh trail, px ([TrailLook.widthPx] tapers it with age). */
    var fullWidthPx = TrailLook.WIDTH_DEFAULT * density

    /** The layer's alpha, 0-255 ([TrailLook.layerAlpha]). */
    var layerAlpha = TrailLook.layerAlpha(TrailLook.ALPHA_DEFAULT)

    /** How the trail's colour turns into [gradientColor] along it ([TrailGradient]). */
    var gradient = TrailGradient.OFF

    /** The gradient's second colour, opaque ARGB. */
    var gradientColor = 0xFFFF4FA3.toInt()

    /** Px per key width, for the speed in kw/s; set with each layout. */
    var pxPerKw = 1f

    /** Look > Motion > Wind strength as a gain ([Wind.gain]); 1 draws the vc153 gust. */
    var windGain = 1f

    /** Real ms per gust ms: the phone's animator scale. */
    var windTimeScale: Float
        get() = gusts.timeScale
        set(value) {
            gusts.timeScale = value
        }

    /**
     * [stream]'s stroke lifted: its last run blows away as a gust ([Wind]), as strong as the
     * stroke was fast. A slow stroke, or one of a single point, leaves none. True when one blew.
     */
    fun gust(stream: StreamId, now: Long): Boolean {
        val trail = trails[stream.ordinal]
        if (trail.isEmpty() || trail.last().dot) return false
        var start = trail.size - 1
        while (start > 0 && !trail[start].breakBefore) start--
        val n = trail.size - start
        if (n < 2) return false
        var length = 0f
        for (k in start + 1 until trail.size) {
            val dx = trail[k].x - trail[k - 1].x
            val dy = trail[k].y - trail[k - 1].y
            length += kotlin.math.sqrt(dx * dx + dy * dy)
        }
        val strength = Wind.strength(Wind.meanKwS(length, trail.last().t - trail[start].t, pxPerKw), windGain)
        if (strength <= 0f) return false
        val g = gusts.start(strength, now, windGain)
        val stride = WindGusts.stride(n)
        val right = stream == StreamId.RIGHT
        var k = start
        while (k < trail.size - 1) {
            gusts.put(g, trail[k].x, trail[k].y, opaqueColorAt(trail, k, right))
            k += stride
        }
        gusts.put(g, trail.last().x, trail.last().y, opaqueColorAt(trail, trail.size - 1, right))
        gusts.finish(g)
        return gusts.progress(g, now) >= 0f
    }

    /** Point [k]'s colour as [drawPass] gives it, opaque: its hue, the wave's turn, the gradient. */
    private fun opaqueColorAt(trail: ArrayDeque<TrailPoint>, k: Int, right: Boolean): Int {
        val p = trail[k]
        val hue = if (style == TrailStyle.WAVE && right) p.hue + Waveform.RIGHT_HUE_SHIFT else p.hue
        return colorOf(hue, 1f, gradient.share(k, trail.size, p.speed, right)) or ALPHA_MASK
    }

    /** True while a gust is still blowing. */
    fun windAlive(now: Long): Boolean = gusts.anyAlive(now)

    fun startStream(stream: StreamId) {
        val i = stream.ordinal
        hues[i] = if (shared) sharedHue.hue(baseHue) else TrailHue.down(hues[i], fresh[i], baseHue, stream, cycles)
        fresh[i] = false
        speeds[i] = 0f
        forceNextPoint[i] = true
    }

    /**
     * A tap on [stream], drawn as a dot where the thumb went down. A run of its own: no line
     * joins it to a swipe before or after, and it fades or is kept as the trail is.
     */
    fun addDot(stream: StreamId, x: Float, y: Float, t: Long) {
        val i = stream.ordinal
        forceNextPoint[i] = true
        if (shared) sharedHue.tap(i)
        addPoint(stream, x, y, t)
        trails[i].last().dot = true
        forceNextPoint[i] = true
    }

    fun addPoint(stream: StreamId, x: Float, y: Float, t: Long) {
        val i = stream.ordinal
        val trail = trails[i]
        if (shared) {
            sharedHue.move(i, x, y, forceNextPoint[i], pxPerKw)
            hues[i] = sharedHue.hue(baseHue)
        }
        val hue = hues[i]
        val last = trail.lastOrNull()
        // MotionEvent history can deliver several samples per frame. The decoder keeps them
        // all; the trail needs one point per ~8 ms, so the endpoint moves instead, bounding
        // draw work and allocation on high-refresh screens. TrailSampling holds the rule.
        // A shared hue moves with every sample: it lays no extra point, the moved end takes it.
        val lays = sampling.lays(i, t, forceNextPoint[i], shared || last?.hue == hue, hasLast = last != null)
        if (!lays && last != null) {
            last.x = x
            last.y = y
            last.t = t
            if (shared) last.hue = hue
            return
        }
        val breakBefore = forceNextPoint[i]
        forceNextPoint[i] = false
        if (last != null && !breakBefore && t > last.t && pxPerKw > 0f) {
            val dx = x - last.x
            val dy = y - last.y
            val kwS = kotlin.math.sqrt(dx * dx + dy * dy) / pxPerKw * 1000f / (t - last.t)
            speeds[i] = TrailGradient.smooth(speeds[i], kwS)
        }
        // The wave's phase runs on from the last point, faster where the path bent there.
        val phase = if (last == null || breakBefore || last.dot) {
            Waveform.startPhase(stream)
        } else {
            val before = trail.getOrNull(trail.size - 2)?.takeIf { !last.breakBefore }
            val bend = if (before == null) 0f else TrailPath.turn(before.x, before.y, last.x, last.y, x, y)
            val dx = x - last.x
            val dy = y - last.y
            last.phase + Waveform.phaseStep(kotlin.math.sqrt(dx * dx + dy * dy), bend, pxPerKw, stream)
        }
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
        point.speed = speeds[i]
        lastLaidT = t
        point.phase = phase
        point.amp = Waveform.amplitudePx(speeds[i], fullWidthPx)
        trail.addLast(point)
    }

    /** The hue [stream] is drawing in now. */
    fun hueOf(stream: StreamId): Float = hues[stream.ordinal]

    /**
     * The colour [stream]'s effects take now ([EffectColor]): its hue as the trail draws it (the
     * wave turns the right thumb's), toward the gradient's second colour as the trail's head is.
     */
    fun effectColor(stream: StreamId): Int {
        val right = stream == StreamId.RIGHT
        val hue = hues[stream.ordinal] + if (style == TrailStyle.WAVE && right) Waveform.RIGHT_HUE_SHIFT else 0f
        return EffectColor.of(hue % 360f, saturation, value, gradient, gradientColor, speeds[stream.ordinal], right)
    }

    fun bumpHue(stream: StreamId) {
        // The shared hue runs by distance, not by key.
        if (shared) return
        hues[stream.ordinal] = TrailHue.next(hues[stream.ordinal], cycles)
    }

    /**
     * Drops expired points; returns true while anything is still fading. Kept points are laid after
     * any fading ones, so a trail whose first point is kept is still: no frame needs drawing.
     */
    fun prune(now: Long): Boolean {
        var alive = false
        for (trail in trails) {
            while (trail.isNotEmpty() && TrailLife.expired(trail.first().kept, trail.first().t, now, style.lifeMs)) {
                recycle(trail.removeFirst())
            }
            if (trail.isNotEmpty() && !trail.first().kept) alive = true
        }
        return alive || keptWaveTravels(now)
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
        gusts.clear()
    }

    private fun recycle(point: TrailPoint) {
        if (pointPool.size < MAX_POOLED_POINTS) pointPool.addLast(point)
    }

    fun draw(canvas: Canvas, now: Long) {
        bounds.reset()
        for (trail in trails) for (p in trail) bounds.include(p.x, p.y)
        placeGusts(now)
        if (!bounds.any) return
        // Half the widest line, or a fresh dot's radius, whichever is larger, plus a pixel of
        // antialiasing; a beam's glow or a wave's swing reaches further.
        val parted = if (split) ChannelSplit.widestPx(fullWidthPx) else 0f
        bounds.pad(fullWidthPx * maxOf(0.5f, DOT_RADIUS_PER_WIDTH) + reachPx() + parted + 1f)
        layerRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val saved = canvas.saveLayerAlpha(layerRect, layerAlpha)
        // Gusts first: where one still lies over the live trail, the trail's pieces replace it.
        drawGusts(canvas)
        drawPieces(canvas, now)
        canvas.restoreToCount(saved)
    }

    /** Each live gust's shown points, drifted to [now], into the scratch arrays and the bounds. */
    private fun placeGusts(now: Long) {
        for (g in 0 until WindGusts.SLOTS) {
            val p = gusts.progress(g, now)
            gustP[g] = p
            gustShown[g] = 0
            if (p < 0f) continue
            val n = gusts.count(g)
            val shown = Wind.shown(n, p)
            for (k in 0 until shown) {
                Wind.offsetInto(offset, k, n, p, gusts.strength(g), gusts.dirX(g), gusts.dirY(g), pxPerKw, gusts.gain(g))
                gustX[g][k] = gusts.x(g, k) + offset[0]
                gustY[g][k] = gusts.y(g, k) + offset[1]
                bounds.include(gustX[g][k], gustY[g][k])
            }
            gustShown[g] = shown
        }
    }

    /**
     * Each gust as the trail is drawn: one smoothed piece per point, in the colour the point was drawn
     * in, tapering toward the stroke's start.
     */
    private fun drawGusts(canvas: Canvas) {
        for (g in 0 until WindGusts.SLOTS) {
            val shown = gustShown[g]
            if (shown < 2) continue
            val p = gustP[g]
            val n = gusts.count(g)
            val alpha = TrailLook.pieceAlpha(Wind.alpha(p, gusts.gain(g)))
            if (alpha <= 0) continue
            val width = fullWidthPx * Wind.width(p)
            val xs = gustX[g]
            val ys = gustY[g]
            for (k in 1 until shown) {
                val last = k == shown - 1
                TrailPath.quadInto(
                    quad,
                    xs[k - 1], ys[k - 1], xs[k], ys[k],
                    if (last) xs[k] else xs[k + 1], if (last) ys[k] else ys[k + 1],
                    isFirst = k == 1,
                    isLast = last,
                )
                paint.color = (gusts.color(g, k) and 0xFFFFFF) or (alpha shl 24)
                paint.strokeWidth = width * Wind.along(k, n)
                path.rewind()
                path.moveTo(quad[0], quad[1])
                path.quadTo(quad[2], quad[3], quad[4], quad[5])
                canvas.drawPath(path, paint)
            }
        }
    }

    /** How far past a plain line this style draws: the glow's half width, the wave's swing. */
    private fun reachPx(): Float = when (style) {
        TrailStyle.CLASSIC -> 0f
        TrailStyle.PHOSPHOR -> Phosphor.widestPx(fullWidthPx) / 2f
        TrailStyle.WAVE -> Waveform.widestPx(fullWidthPx)
    }

    /**
     * Each pass runs over every piece before the next starts: a piece replaces what lies under it,
     * so a beam's core laid piece by piece with its glow would cut the neighbouring glow away.
     */
    private fun drawPieces(canvas: Canvas, now: Long) {
        if (style == TrailStyle.PHOSPHOR) drawPass(canvas, now, PASS_GLOW)
        // The copies over the glow and under the trail, so they show only where they part from it.
        if (split) {
            drawPass(canvas, now, PASS_RED)
            drawPass(canvas, now, PASS_BLUE)
        }
        drawPass(canvas, now, PASS_MAIN)
    }

    private fun drawPass(canvas: Canvas, now: Long, pass: Int) {
        val waveT = if (style == TrailStyle.WAVE) waveClock(now) else 0L
        val copy = pass == PASS_RED || pass == PASS_BLUE
        for (s in trails.indices) {
            val trail = trails[s]
            val stream = if (s == StreamId.RIGHT.ordinal) StreamId.RIGHT else StreamId.LEFT
            val right = stream == StreamId.RIGHT
            for (i in trail.indices) {
                val p = trail[i]
                val hue = if (style == TrailStyle.WAVE && right) p.hue + Waveform.RIGHT_HUE_SHIFT else p.hue
                if (p.dot) {
                    // A tap has no direction to part along.
                    if (copy) continue
                    if (!shade(pass, p, i, trail.size, hue, right, rawGain(trail, i), now)) continue
                    dotPaint.color = shadeColor
                    canvas.drawCircle(p.x, p.y, shadeWidth * DOT_RADIUS_PER_WIDTH, dotPaint)
                    continue
                }
                if (i == 0 || p.breakBefore) continue
                val a = trail[i - 1]
                // A run ends at a break as well as at the finger, so a lift stays a gap, not a
                // curve across the keyboard.
                val next = trail.getOrNull(i + 1)?.takeIf { !it.breakBefore }
                val gain = if (style == TrailStyle.PHOSPHOR) gainAt(trail, i) else 1f
                if (!shade(pass, p, i, trail.size, hue, right, gain, now)) continue
                var d = 0f
                if (copy) {
                    d = ChannelSplit.offsetPx(p.speed, fullWidthPx)
                    if (d < ChannelSplit.MIN_PX) continue
                    if (pass == PASS_RED) d = -d
                    paint.color = ChannelSplit.channel(shadeColor, if (pass == PASS_RED) ChannelSplit.RED else ChannelSplit.BLUE)
                } else {
                    paint.color = shadeColor
                }
                paint.strokeWidth = shadeWidth
                val isFirst = i == 1 || a.breakBefore
                val nx = next?.x ?: p.x
                val ny = next?.y ?: p.y
                TrailPath.quadInto(quad, a.x, a.y, p.x, p.y, nx, ny, isFirst = isFirst, isLast = next == null)
                path.rewind()
                if (style == TrailStyle.WAVE) {
                    wavePiece(a, p, next, isFirst, stream, waveT, d)
                } else {
                    // The copies move along each end's own normal, so neighbouring pieces keep meeting.
                    if (copy) ChannelSplit.shiftQuad(quad, a.x, a.y, p.x, p.y, nx, ny, d)
                    path.moveTo(quad[0], quad[1])
                    path.quadTo(quad[2], quad[3], quad[4], quad[5])
                }
                canvas.drawPath(path, paint)
            }
        }
    }

    /**
     * The wave over the piece in [quad] into [path], drawn at [Waveform.STEP_DP] whatever the sample
     * spacing, so a fast stroke swings as a curve; the phase and swing laid as the piece's ends are.
     */
    private fun wavePiece(a: TrailPoint, p: TrailPoint, next: TrailPoint?, isFirst: Boolean, stream: StreamId, waveT: Long, shift: Float) {
        val phS = if (isFirst) a.phase else (a.phase + p.phase) / 2f
        val ampS = if (isFirst) a.amp else (a.amp + p.amp) / 2f
        val phE = if (next == null) p.phase else (p.phase + next.phase) / 2f
        val ampE = if (next == null) p.amp else (p.amp + next.amp) / 2f
        val lx = quad[2] - quad[0]
        val ly = quad[3] - quad[1]
        val rx = quad[4] - quad[2]
        val ry = quad[5] - quad[3]
        val len = kotlin.math.sqrt(lx * lx + ly * ly) + kotlin.math.sqrt(rx * rx + ry * ry)
        val steps = Waveform.steps(len, Waveform.STEP_DP * density)
        Waveform.pieceInto(
            wavePts, quad[0], quad[1], quad[2], quad[3], quad[4], quad[5],
            phS, p.phase, phE, ampS, p.amp, ampE, waveT, stream, shift, steps,
        )
        path.moveTo(wavePts[0], wavePts[1])
        for (j in 1..steps) path.lineTo(wavePts[2 * j], wavePts[2 * j + 1])
    }

    /** The wave's clock: in step with time while points are laid, slowing to still after ([Waveform.travelMs]). */
    private fun waveClock(now: Long): Long =
        ((lastLaidT + Waveform.travelMs(now - lastLaidT).toLong()) * waveTimeScale).toLong()

    /** True while a kept wave is still travelling: it needs frames though nothing fades. */
    private fun keptWaveTravels(now: Long): Boolean {
        if (style != TrailStyle.WAVE || waveTimeScale <= 0f || now - lastLaidT >= Waveform.STILL_MS) return false
        for (trail in trails) if (trail.isNotEmpty() && trail.last().kept) return true
        return false
    }

    /** Point [k]'s own dwell gain: its speed and the path's turn there, within its run. */
    private fun rawGain(trail: ArrayDeque<TrailPoint>, k: Int): Float {
        val p = trail[k]
        if (p.dot) return Phosphor.dwell(p.speed, 0f)
        val prev = if (k > 0 && !p.breakBefore) trail[k - 1] else null
        val next = trail.getOrNull(k + 1)?.takeIf { !it.breakBefore }
        val bend = if (prev == null || next == null) 0f else TrailPath.turn(prev.x, prev.y, p.x, p.y, next.x, next.y)
        return Phosphor.dwell(p.speed, bend)
    }

    /** Point [i]'s dwell gain blended with its run neighbours' ([Phosphor.blend]). */
    private fun gainAt(trail: ArrayDeque<TrailPoint>, i: Int): Float {
        val cur = rawGain(trail, i)
        val p = trail[i]
        val prev = if (i > 0 && !p.breakBefore) rawGain(trail, i - 1) else cur
        val next = if (trail.getOrNull(i + 1)?.breakBefore == false) rawGain(trail, i + 1) else cur
        return Phosphor.blend(prev, cur, next)
    }

    /**
     * The colour and width point [p] is drawn at in [pass], into [shadeColor] and [shadeWidth];
     * false when it draws nothing there. [gain] is the beam's dwell there ([gainAt]).
     */
    private fun shade(pass: Int, p: TrailPoint, i: Int, count: Int, hue: Float, right: Boolean, gain: Float, now: Long): Boolean {
        val share = gradient.share(i, count, p.speed, right)
        if (style != TrailStyle.PHOSPHOR) {
            val f = TrailLife.strength(p.kept, p.t, now)
            if (f <= 0f) return false
            shadeColor = colorOf(hue, f, share)
            shadeWidth = widthOf(f)
            return true
        }
        val age = if (p.kept) 0L else now - p.t
        if (pass == PASS_GLOW) {
            val g = Phosphor.glowAlpha(age, gain)
            if (TrailLook.pieceAlpha(g) <= 0) return false
            shadeColor = colorOf(hue, g, share)
            shadeWidth = Phosphor.glowWidthPx(fullWidthPx, gain)
            return true
        }
        // The core, and the split's copies of it: they part from the trail as drawn.
        val c = Phosphor.coreAlpha(age, gain)
        if (TrailLook.pieceAlpha(c) <= 0) return false
        val own = colorOf(hue, c, share)
        val white = TrailGradient.mix(own or ALPHA_MASK, WHITE, Phosphor.coreWhite(age))
        shadeColor = (white and 0xFFFFFF) or (own and ALPHA_MASK)
        shadeWidth = Phosphor.coreWidthPx(fullWidthPx, gain)
        return true
    }

    /** The piece's colour at age strength [f], [share] of the way to [gradientColor]. */
    private fun colorOf(hue: Float, f: Float, share: Float): Int {
        hsv[0] = hue
        hsv[1] = saturation
        hsv[2] = value
        // Off, the colour as it always was; the mix only replaces the channels, the age fade stays.
        if (share <= 0f) return Color.HSVToColor(TrailLook.pieceAlpha(f), hsv)
        val mixed = TrailGradient.mix(Color.HSVToColor(hsv), gradientColor, share)
        return (mixed and 0xFFFFFF) or (TrailLook.pieceAlpha(f) shl 24)
    }

    private fun widthOf(f: Float): Float = TrailLook.widthPx(f, fullWidthPx)

    private companion object {
        const val MIN_SAMPLE_INTERVAL_MS = 8L

        // A dot a little wider than the line at the same age, so a tap reads as a mark of its own.
        const val DOT_RADIUS_PER_WIDTH = 0.6f
        const val MAX_POOLED_POINTS = 128

        const val PASS_GLOW = 0
        const val PASS_MAIN = 1
        const val PASS_RED = 2
        const val PASS_BLUE = 3
        const val ALPHA_MASK = -0x1000000
        const val WHITE = -0x1
    }
}
