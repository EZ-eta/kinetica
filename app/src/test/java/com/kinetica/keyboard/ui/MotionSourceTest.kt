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

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The motion rules a JVM test cannot run: one clock, frames only while something moves, no blur on a
 * hardware canvas, pure maths. Source scans, read off disk, so a fail-first check needs `--rerun-tasks`.
 */
class MotionSourceTest {

    private fun file(rel: String): Path {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/$rel")
        return if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/$rel")
    }

    private fun source(rel: String): String {
        val p = file(rel)
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        require(start >= 0) { "$signature not found" }
        return src.substring(start, src.indexOf("\n    }\n", start))
    }

    @Test
    fun theClockPostsItsNextFrameOnlyWhileSomethingMoves() {
        val src = source("ui/KeyboardView.kt")
        assertEquals("one frame callback", 1, Regex("Choreographer\\.FrameCallback").findAll(src).count())
        val frame = body(src, "override fun doFrame(")
        assertTrue(frame, frame.contains("moving == 0 -> {\n                    animating = false\n                    endFrameBurst()"))
        assertTrue(frame, frame.contains("else -> Choreographer.getInstance().postFrameCallback(this)"))
    }

    @Test
    fun theDriftAloneRunsAtItsCapAndAnyOtherEffectBringsTheFrameForward() {
        val src = source("ui/KeyboardView.kt")
        val frame = body(src, "override fun doFrame(")
        assertTrue(frame, frame.contains("FrameBurst.ambientOnly(moving) -> {"))
        assertTrue(frame, frame.contains("if (traced) frameBurst.paced()"))
        assertTrue(frame, frame.contains("Choreographer.getInstance().postFrameCallbackDelayed(this, wait)"))
        assertTrue(frame, frame.contains("KeyBorder.driftDelayMs(SystemClock.uptimeMillis() - now)"))
        // An endless drift still writes a line every few seconds.
        assertTrue(frame, frame.contains("if (traced && frameBurst.full()) endFrameBurst()"))
        val start = body(src, "private fun ensureAnimating(")
        assertTrue(start, start.contains("if (zenMode || (animating && !paced)) return"))
        assertTrue(start, start.contains("if (paced) Choreographer.getInstance().removeFrameCallback(frameCallback)"))
        assertTrue(body(src, "private fun movingEffects(").contains("if (driftMoves()) m = m or FrameBurst.FX_DRIFT"))
        assertTrue(body(src, "private fun driftMoves(").contains("driftDrawn && shownToUser && screenOn"))
    }

    @Test
    fun theBordersMoveOverTheStaticLayerOnlyWhileTheDriftRuns() {
        val src = source("ui/KeyboardView.kt")
        val drifts = body(src, "private fun bordersDrift(")
        assertTrue(drifts, drifts.contains("keyBorderStyle != KeyBorder.Style.ONE"))
        assertTrue(drifts, drifts.contains("keyBorderDp > 0"))
        val render = body(src, "private fun renderStaticLayer(")
        assertTrue(render, render.contains("driftDrawn = drift"))
        assertTrue(render, render.contains("if (drift) null else borderColorOf(i, 0f)"))
        val layers = body(src, "private fun drawLayers(")
        assertTrue(layers, layers.contains("borderPhase = if (driftDrawn) KeyBorder.phaseAt(now, driftPeriodMs) else 0f"))
        assertTrue(layers.indexOf("drawDrift(canvas)") in layers.indexOf("drawStatic(canvas, now)") until layers.indexOf("drawRisen(canvas, now)"))
        // Hide, screen off, a field's gate and the switch each turn it on or off.
        assertTrue(body(src, "override fun onVisibilityAggregated(").contains("syncDrift()"))
        assertTrue(body(src, "override fun onScreenStateChanged(").contains("syncDrift()"))
        assertTrue(src.substringAfter("    var motion = Motion()").substringBefore("\n\n").contains("syncDrift()"))
        assertTrue(src.substringAfter("    var animatorScale = 1f").substringBefore("\n\n").contains("syncDrift()"))
        val sync = body(src, "private fun syncDrift(")
        assertTrue(sync, sync.contains("if (bordersDrift() != driftDrawn"))
    }

    @Test
    fun theFrameLineIsWrittenOnlyUnderTheTrace() {
        val src = source("ui/KeyboardView.kt")
        assertTrue(body(src, "private fun endFrameBurst(").contains("if (DecodeTrace.enabled)"))
        assertTrue(body(src, "override fun onDraw(canvas: Canvas) {\n        val drawFrom").contains("DecodeTrace.enabled"))
    }

    @Test
    fun aLiftsMotionFollowsTheEngineTakingIt() {
        // The text first: the token is handed to the engine, then the effects are spawned from it.
        val up = source("ui/KeyboardView.kt")
        val lift = up.substring(up.indexOf("val token = engine?.onPointerUp(pid, x, y, t)")).substringBefore("trailLeadIn.drop(pid)")
        assertTrue(lift, lift.contains("ringAtLift(token, pid, x, y, t)"))
        assertTrue(lift, lift.contains("windAtLift(token, t)"))
        assertTrue(lift, lift.contains("rippleAtLift(token, x, y, t)"))
    }

    @Test
    fun eachKeyASwipeCrossesSendsASmallerRipple() {
        // The ripple came from taps only, a swipe moved nothing until it lifted.
        val src = source("ui/KeyboardView.kt")
        assertTrue(body(src, "fun onEngineKeyTransition(").contains("rippleAtCross(code, now)"))
        val cross = body(src, "private fun rippleAtCross(")
        assertTrue(cross, cross.contains("if (!motionRuns(motion.ripple) || meshCols == Ripples.NO_MESH) return"))
        assertTrue(cross, cross.contains("Ripples.CROSS_STRENGTH)"))
    }

    @Test
    fun everyPressAndReleaseGoesThroughTheSpring() {
        // A key pressed or let go by another path would pop and never sink, or sink from rest.
        val src = source("ui/KeyboardView.kt")
        assertEquals(1, Regex("pressedKeys\\.add\\(").findAll(src).count())
        assertEquals(1, Regex("pressedKeys\\.remove\\(").findAll(src).count())
        assertTrue(body(src, "private fun pressKey(").contains("keySprings.press(idx"))
        assertTrue(body(src, "private fun releaseKey(").contains("keySprings.release(idx"))
    }

    @Test
    fun everyEffectAsksTheGate() {
        // The gate keeps a ring or a pill out of a password field and off at animator scale 0.
        val src = source("ui/KeyboardView.kt")
        for ((fn, switch) in GATED) {
            assertTrue("$fn asks for $switch", body(src, "fun $fn(").contains("motionRuns(motion.$switch)"))
        }
    }

    @Test
    fun everyPieceAndDotTakesTheGradient() {
        val renderer = source("ui/TrailRenderer.kt")
        val pass = body(renderer, "private fun drawPass(")
        assertEquals("a dot and a piece", 2, Regex("shade\\(pass, p, i, trail\\.size, hue, right, ").findAll(pass).count())
        val shade = body(renderer, "private fun shade(")
        assertEquals(1, Regex("gradient\\.share\\(i, count, p\\.speed, right\\)").findAll(shade).count())
        val views = source("ime/KeyboardViews.kt")
        assertTrue(views.contains("kv.trailGradient = ime.config.trailGradient"))
        assertTrue(views.contains("kv.trailGradientColor = ime.config.trailGradientColor"))
    }

    @Test
    fun aTouchDownStepsTheRainbowFromWhereTheThumbWas() {
        // Taps reset to the thumb's first colour at every touch-down.
        val start = body(source("ui/TrailRenderer.kt"), "fun startStream(")
        assertTrue(start.contains("TrailHue.down(hues[i], fresh[i], baseHue, stream, cycles)"))
        assertFalse(start.contains("TrailHue.start("))
    }

    @Test
    fun everyEffectTakesTheThumbsColourNow() {
        // Rings, lit keys and the meter follow the rainbow and the gradient, not a fixed hue.
        val view = source("ui/KeyboardView.kt")
        assertTrue(body(view, "private fun ringAtLift(").contains("trailRenderer.effectColor(token.streamId)"))
        assertEquals(2, Regex("keyWake\\.mark\\(keyOfCode\\[code\\], trailRenderer\\.effectColor\\(").findAll(view).count())
        assertTrue(body(view, "fun meterBeat(").contains("meterColor = trailRenderer.effectColor(lastLiftStream)"))
        assertFalse(view.contains("trailRenderer.hueOf("))
    }

    @Test
    fun theStylesDrawSmoothly() {
        // A wave of zigzags, a split with gaps on bends, a beam stepping in width.
        val renderer = source("ui/TrailRenderer.kt")
        val pass = body(renderer, "private fun drawPass(")
        assertTrue(pass.contains("wavePiece(a, p, next, isFirst, stream, waveT, d)"))
        assertTrue(pass.contains("ChannelSplit.shiftQuad(quad, a.x, a.y, p.x, p.y, nx, ny, d)"))
        assertTrue(pass.contains("if (style == TrailStyle.PHOSPHOR) gainAt(trail, i) else 1f"))
        assertTrue(body(renderer, "private fun wavePiece(").contains("Waveform.STEP_DP * density"))
        assertTrue(body(renderer, "fun prune(").contains("return alive || keptWaveTravels(now)"))
    }

    @Test
    fun theWordFliesToTheBarEvenOffThePage() {
        assertTrue(body(source("ui/InputContainerView.kt"), "fun flyWord(").contains("bar.flightTargetOf(written)"))
        assertTrue(body(source("ui/KeyboardView.kt"), "fun drawFlight(").contains("flightGlowPaint"))
    }

    @Test
    fun theAnimatorScaleIsWatched() {
        // Read only per field, a change in Developer options waited for the next field.
        val ime = source("ime/KineticaIME.kt")
        assertTrue(body(ime, "override fun onCreate(").contains("Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, animatorScaleObserver"))
        assertTrue(body(ime, "override fun onDestroy(").contains("unregisterContentObserver(animatorScaleObserver)"))
        assertTrue(ime.substringAfter("animatorScaleObserver = object").substringBefore("\n    }\n").contains("views.applyAnimatorScale()"))
        assertTrue(body(source("ime/KeyboardViews.kt"), "fun applyViewConfig(").contains("applyAnimatorScale()"))
    }

    @Test
    fun theTrailLivesAsLongAsItsStyle() {
        // A beam pruned at the line's life would cut its afterglow off; the wave's travel is motion.
        val renderer = source("ui/TrailRenderer.kt")
        assertTrue(body(renderer, "fun prune(").contains("TrailLife.expired(trail.first().kept, trail.first().t, now, style.lifeMs)"))
        val view = source("ui/KeyboardView.kt")
        assertTrue(body(view, "var animatorScale = 1f").contains("trailRenderer.waveTimeScale = value"))
        assertTrue(source("ime/KeyboardViews.kt").contains("kv.trailStyle = ime.config.trailStyle"))
    }

    @Test
    fun theSplitsCopiesLieOverTheGlowAndUnderTheTrail() {
        val renderer = source("ui/TrailRenderer.kt")
        val pieces = body(renderer, "private fun drawPieces(")
        val glow = pieces.indexOf("drawPass(canvas, now, PASS_GLOW)")
        val red = pieces.indexOf("drawPass(canvas, now, PASS_RED)")
        val blue = pieces.indexOf("drawPass(canvas, now, PASS_BLUE)")
        val main = pieces.indexOf("drawPass(canvas, now, PASS_MAIN)")
        assertTrue(pieces, glow in 0 until red && red < blue && blue < main)
        assertTrue(pieces.contains("if (split) {"))
        assertTrue(body(renderer, "    fun draw(").contains("ChannelSplit.widestPx(fullWidthPx)"))
        assertTrue(source("ime/KeyboardViews.kt").contains("kv.trailSplit = ime.config.trailSplit"))
    }

    @Test
    fun windBlowsInsideTheTrailsOneLayer() {
        // SRC pieces inside one layer laid once at the trail's opacity: a gust drawn outside it would
        // stack its alpha over the trail's.
        val renderer = source("ui/TrailRenderer.kt")
        assertEquals(1, Regex("saveLayerAlpha\\(").findAll(renderer).count())
        val draw = body(renderer, "    fun draw(")
        val layer = draw.indexOf("saveLayerAlpha(")
        assertTrue(draw, draw.indexOf("drawGusts(canvas)") in layer..draw.indexOf("restoreToCount(saved)"))
        assertTrue("the gusts widen the layer", draw.indexOf("placeGusts(now)") in 0..draw.indexOf("if (!bounds.any) return"))
    }

    @Test
    fun theMeterBeatsAtEachWordsEnd() {
        val ended = source("ime/KineticaIME.kt").substringAfter("internal fun wordEnded(").substringBefore("\n    }\n")
        assertTrue(ended, ended.contains("if (beat) keyboardView?.meterBeat()"))
        // A word dropped unwritten (a field start, a delete) beat the meter: frames for nothing.
        assertTrue(body(source("ime/CommitPath.kt"), "fun abandonWord(").contains("ime.wordEnded(beat = false)"))
        val meter = body(source("ui/KeyboardView.kt"), "private fun drawMeter(")
        assertTrue(meter.contains("rhythm.shown(now)"))
        assertFalse(meter.contains("indexOfFirst"))
        assertTrue(body(source("ui/KeyboardView.kt"), "private fun movingEffects(").contains("if (rhythm.alive(now)) m = m or FrameBurst.FX_METER"))
    }

    @Test
    fun theWordFliesOnlyAfterItIsWritten() {
        val ime = source("ime/KineticaIME.kt")
        val write = ime.indexOf("replaceTentative(displayWord(tentative.word))")
        val fly = ime.indexOf("containerView?.flyWord(displayWord(tentative.word))")
        assertTrue("written, then flown", write in 0 until fly)
        assertTrue(ime.substring(write, fly).contains("autospace.armForSwipedWord()"))
        assertTrue(ime.substring(ime.indexOf("internal fun wordEnded(")).substringBefore("\n    }\n").contains("keyboardView?.flightWordEnded()"))
        val host = source("ui/InputContainerView.kt")
        val draw = body(host, "override fun dispatchDraw(")
        assertTrue("over the children", draw.indexOf("keyboardView.drawFlight(canvas)") > draw.indexOf("super.dispatchDraw(canvas)"))
    }

    @Test
    fun theMotionDrawsBuildNothing() {
        // Every frame runs these; an object built in one is garbage sixty times a second.
        val built = Regex("\\b(RectF|Paint|Path|FloatArray|IntArray|ArrayList)\\(|\\b(listOf|arrayOf|mutableListOf)\\b")
        val view = source("ui/KeyboardView.kt")
        val trail = source("ui/TrailRenderer.kt")
        for (fn in listOf("drawRings", "drawPills", "drawPillLetter", "drawPressed", "drawFlight", "drawMeter", "movingEffects", "drawStatic", "drawGlow", "drawRisen")) {
            val b = body(view, "fun $fn(")
            assertFalse("$fn builds: ${built.find(b)?.value}", built.containsMatchIn(b))
        }
        for (fn in listOf("drawGusts", "placeGusts", "drawPieces", "drawPass", "wavePiece", "shade", "rawGain", "gainAt", "keptWaveTravels")) {
            val b = body(trail, "fun $fn(")
            assertFalse("$fn builds: ${built.find(b)?.value}", built.containsMatchIn(b))
        }
    }

    @Test
    fun noBlurOnTheKeyboardsCanvas() {
        // A hardware canvas ignores a blur mask: a glow is a wide faint stroke under a narrow one.
        val ui = file("ui").toFile()
        assumeTrue(ui.isDirectory)
        val blurred = ui.listFiles { f: File -> f.name.endsWith(".kt") }!!.filter { it.readText().contains("BlurMaskFilter") }
        assertTrue("blur in ${blurred.map { it.name }}", blurred.isEmpty())
    }

    @Test
    fun aTapsCircleGrowsWhereTheThumbLiftedUnlessTiedToTheKey() {
        val ring = body(source("ui/KeyboardView.kt"), "private fun ringAtLift(")
        val tap = ring.substring(ring.indexOf("is TapToken ->")).substringBefore("is SwipeToken ->")
        assertTrue(tap, tap.contains("if (motion.ringsOnKey) {"))
        assertTrue(tap, tap.contains("tapRings.spawn(keyIdx, inset.centerX(), inset.centerY(), keyWidth, color, t)"))
        assertTrue(tap, tap.contains("} else {\n                tapRings.spawn(keyIdx, x, y, keyWidth, color, t)"))
    }

    @Test
    fun theRippleRunsAtTheSlidersGain() {
        val view = source("ui/KeyboardView.kt")
        val setter = view.substring(view.indexOf("    var motion = Motion()")).substringBefore("\n\n")
        assertTrue(setter, setter.contains("ripples.gain = Ripples.gain(value.rippleStrength)"))
        assertTrue(setter, setter.contains("surfaceRises.tempo = SurfaceRises.tempo(value.surfaceSpeed)"))
    }

    @Test
    fun theWindBlowsAtTheSlidersGain() {
        val view = source("ui/KeyboardView.kt")
        val setter = view.substring(view.indexOf("    var motion = Motion()")).substringBefore("\n\n")
        assertTrue(setter, setter.contains("trailRenderer.windGain = Wind.gain(value.windStrength)"))
        val renderer = source("ui/TrailRenderer.kt")
        val gust = body(renderer, "fun gust(")
        assertTrue(gust, gust.contains("pxPerKw), windGain)"))
        assertTrue(gust, gust.contains("gusts.start(strength, now, windGain)"))
        assertTrue(gust, gust.contains("opaqueColorAt(trail, k, right)"))
        assertTrue(body(renderer, "private fun drawGusts(").contains("TrailPath.quadInto("))
        assertTrue(body(renderer, "private fun placeGusts(").contains("pxPerKw, gusts.gain(g))"))
        assertTrue(body(renderer, "private fun drawGusts(").contains("Wind.alpha(p, gusts.gain(g))"))
    }

    @Test
    fun aPillFadesAtEveryLiftWhateverTheRoute() {
        // The gate's long press: the hold's menu took the pointer off the engine, its lift skipped the
        // engine branch, and the pill stayed until the next touch cleared it.
        val src = source("ui/KeyboardView.kt")
        val up = body(src, "private fun handleUp(")
        val cleanUp = up.substring(up.indexOf("ROUTE_CHORD -> {"))
        assertTrue(cleanUp, cleanUp.contains("liftPill(pid)"))
        assertEquals("one lift for the pill", 1, Regex("touchPills\\.up\\(").findAll(src).count())
        val menu = body(src, "private fun openHoldMenu(")
        val toPopup = menu.substring(menu.indexOf("routeByPointer[pid] = ROUTE_ALT_POPUP\n                holdMenuFromLetter"))
        assertTrue(toPopup, toPopup.substringBefore("val base =").contains("liftPill(pid)"))
    }

    @Test
    fun aBoardWithNoRippleDrawsItsLayerPlain() {
        // The mesh only while a ripple lives: a board at rest costs one bitmap, as before.
        val draw = body(source("ui/KeyboardView.kt"), "private fun drawStatic(")
        val mesh = draw.indexOf("canvas.drawBitmapMesh(")
        val alive = draw.indexOf("motionRuns(motion.ripple) && ripples.anyAlive(now)")
        assertTrue(draw, alive in 0 until mesh)
        assertTrue(draw, draw.indexOf("canvas.drawBitmap(bmp, 0f, 0f, null)") > mesh)
        assertTrue(body(source("ui/KeyboardView.kt"), "private fun drawLayers(").contains("drawStatic(canvas, now)"))
        assertFalse(body(source("ui/KeyboardView.kt"), "private fun drawLayers(").contains("drawBitmap("))
        assertTrue(body(source("ui/KeyboardView.kt"), "private fun movingEffects(").contains("if (ripples.anyAlive(now)) m = m or FrameBurst.FX_RIPPLE"))
    }

    @Test
    fun theGlowLightsTheWrittenWordsKeysOnly() {
        // A word dropped unwritten (a field start, a delete) lights nothing; the committed word's keys glow.
        val ended = source("ime/KineticaIME.kt").substringAfter("internal fun wordEnded(").substringBefore("\n    }\n")
        assertTrue(ended, ended.contains("if (beat) keyboardView?.glowWord(written)"))
        assertEquals(1, Regex("glowWord\\(").findAll(source("ime/KineticaIME.kt")).count())
        val commit = source("ime/CommitPath.kt")
        assertEquals("the commit alone names its word", 1, Regex("wordEnded\\(written = word\\)").findAll(commit).count())
        val view = source("ui/KeyboardView.kt")
        val glow = body(view, "fun glowWord(")
        assertTrue(glow, glow.contains("AccentFolder.fold(word.lowercase())"))
        assertTrue(glow, glow.contains("keyOfCode.getOrElse(l.alphabet.codeOf(c)) { -1 }"))
        assertTrue(glow, glow.contains("trailRenderer.effectColor(lastLiftStream)"))
        assertTrue(body(view, "private fun movingEffects(").contains("if (wordGlow.alive(now)) m = m or FrameBurst.FX_GLOW"))
        val layers = body(view, "private fun drawLayers(")
        assertTrue("under the trail", layers.indexOf("drawGlow(canvas, now)") in 0 until layers.indexOf("trailRenderer.draw(canvas, now)"))
    }

    @Test
    fun theSurfaceTicksByADelayedPostNotTheClock() {
        // At rest no frame runs: the post wakes about once a second, frames only while a key rises.
        val src = source("ui/KeyboardView.kt")
        val tick = src.substring(src.indexOf("private val surfaceTick = object : Runnable")).substringBefore("\n    }\n")
        assertTrue(tick, tick.contains("if (!surfaceArmed()) return"))
        assertTrue(tick, tick.contains("holdHandler.postDelayed(this, surfaceRises.nextDelayMs())"))
        assertTrue(tick, tick.contains("if (rose > 0) ensureAnimating()"))
        assertFalse(tick, tick.contains("postFrameCallback"))
        assertTrue(body(src, "private fun movingEffects(").contains("if (surfaceRises.anyAlive(now)) m = m or FrameBurst.FX_SURFACE"))
        val armed = body(src, "private fun surfaceArmed(")
        assertTrue(armed, armed.contains("!shownToUser || !screenOn"))
        assertTrue(armed, armed.contains("if (r != ROUTE_NONE) return false"))
    }

    @Test
    fun theSurfaceStopsOnTouchOnHideAndAtScreenOff() {
        val src = source("ui/KeyboardView.kt")
        assertTrue(body(src, "private fun handleDown(").contains("stopSurface()"))
        assertTrue(body(src, "private fun cancelActivePointers(").contains("stopSurface()"))
        val shown = body(src, "override fun onVisibilityAggregated(")
        assertTrue(shown, shown.contains("if (isVisible) restartSurface(SURFACE_REST_MS) else stopSurface()"))
        val screen = body(src, "override fun onScreenStateChanged(")
        assertTrue(screen, screen.contains("if (screenOn) restartSurface(SURFACE_REST_MS) else stopSurface()"))
        assertTrue(body(src, "override fun onDetachedFromWindow(").contains("shownToUser = false"))
        assertTrue(body(src, "private fun stopSurface(").contains("holdHandler.removeCallbacks(surfaceTick)"))
        // The board rests after the last thumb before a key rises again.
        assertTrue(body(src, "override fun onTouchEvent(").contains("restartSurface(SURFACE_REST_MS)"))
        // A tap taken from the bar's edge stops it with no touch of the view's own to follow.
        val bar = body(src, "fun tapFromBar(")
        assertTrue(bar, bar.indexOf("restartSurface(SURFACE_REST_MS)") > bar.indexOf("handleUp("))
        assertTrue(src.substringAfter("    var motion = Motion()").substringBefore("\n\n").contains("restartSurface(SURFACE_REST_MS)"))
    }

    @Test
    fun aRisenKeyIsItsStaticLookScaledUp() {
        val draw = body(source("ui/KeyboardView.kt"), "private fun drawRisen(")
        assertTrue(draw, draw.contains("surfaceMatrix.setScale(s, s, cx, cy)"))
        // A pressed key is never risen, drawn or cut out of the layers under it.
        assertTrue(body(source("ui/KeyboardView.kt"), "private fun risenKey(").contains("idx in pressedKeys"))
        assertTrue(draw, draw.contains("val idx = risenKey(i, now)"))
        assertTrue(body(source("ui/KeyboardView.kt"), "private fun clipOutRisen(").contains("val idx = risenKey(i, now)"))
        // Moved up over a soft shadow (without it the rise read too small).
        assertTrue(draw, draw.contains("surfaceMatrix.postTranslate(0f, top - cy)"))
        assertTrue(draw, draw.contains("for (j in 0 until layers)"))
        val layers = body(source("ui/KeyboardView.kt"), "private fun drawLayers(")
        assertTrue(layers.indexOf("drawRisen(canvas, now)") in layers.indexOf("drawStatic(canvas, now)") until layers.indexOf("drawPressed("))
    }

    @Test
    fun theMotionMathsImportsNoAndroid() {
        for (name in PURE) {
            val src = source("ui/$name.kt")
            assertFalse("$name imports Android", src.contains("import android."))
        }
    }

    private companion object {
        val GATED = listOf(
            "ringAtLift" to "rings", "pressKey" to "spring", "pillMove" to "pill", "drawPills" to "pill", "windAtLift" to "wind",
            "flyWord" to "flight", "meterBeat" to "meter", "drawMeter" to "meter",
            "rippleAtLift" to "ripple", "rippleAtCross" to "ripple", "drawStatic" to "ripple", "glowWord" to "flash", "drawGlow" to "flash",
            "surfaceArmed" to "surface", "drawRisen" to "surface", "bordersDrift" to "drift",
        )

        val PURE = listOf("FrameBurst", "MotionGate", "Motion", "TapRings", "KeySprings", "TouchPills", "TrailGradient", "Wind", "WordFlight",
            "TrailStyle", "Phosphor", "Waveform", "ChannelSplit", "RhythmMeter", "Ripples", "WordGlow", "SurfaceRises", "KeyBorder",
        )
    }

    /** Keys over an image are see-through: the resting key showed under the raised one, letter and line twice. */
    @Test
    fun overAnImageARisenKeyIsDrawnOnce() {
        val src = source("ui/KeyboardView.kt")
        val layers = body(src, "private fun drawLayers(")
        val cut = layers.indexOf("clipOutRisen(canvas, now)")
        val back = layers.indexOf("canvas.restoreToCount(saved)")
        assertTrue(layers.contains("val saved = if (overBackdrop) canvas.save() else -1"))
        assertTrue(cut in 0 until layers.indexOf("drawStatic(canvas, now)"))
        assertTrue(back in layers.indexOf("drawDrift(canvas)") until layers.indexOf("drawRisen(canvas, now)"))
        assertTrue(body(src, "private fun clipOutRisen(").contains("canvas.clipOutRect("))
        val risen = body(src, "private fun drawRisen(")
        // The shadow round the key only, the key's own pixels after the clip is gone.
        val clip = risen.indexOf("canvas.clipOutPath(surfacePath)")
        val shadow = risen.indexOf("surfaceShadowPaint)")
        val restored = risen.indexOf("canvas.restoreToCount(saved)")
        assertTrue(clip in 0 until shadow)
        assertTrue(shadow < restored && restored < risen.indexOf("surfaceKeyPaint)"))
        assertTrue("a drifting line is whole", risen.contains("if (overBackdrop && driftDrawn) 1f else SurfaceRises.borderAlpha(lift)"))
    }
}
