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

import com.kinetica.keyboard.engine.TapCalibration.LabelledTap
import com.kinetica.keyboard.engine.models.StreamId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot

class TapCalibrationTest {
    /** The phone's row pitch: keys 1.16 kw tall, so a tap 0.58 kw low is on the next row. */
    private val g = TestData.qwertyGeometry(1.16f)

    /** Three pangrams, every letter at least three times: the set a calibration asks for. */
    private val words = ("the quick brown fox jumps over the lazy dog pack my box with five dozen liquor jugs " +
        "sphinx of black quartz judge my vow").split(" ")

    private fun code(c: Char) = g.alphabet.codeOf(c)

    private fun thumb(code: Int) = if (g.centerX(code) < 5f) StreamId.LEFT else StreamId.RIGHT

    /** The set typed [times] times, each tap off its key's centre by [bias] plus noise of [sd] kw. */
    private fun typed(times: Int, seed: Long, sd: Float, bias: (StreamId, Int) -> FloatArray): List<LabelledTap> {
        val rnd = Random(seed)
        val out = ArrayList<LabelledTap>()
        var word = 0
        repeat(times) {
            for (w in words) {
                for (c in w) {
                    val k = code(c)
                    val s = thumb(k)
                    val b = bias(s, k)
                    val x = g.centerX(k) + b[0] + sd * rnd.nextGaussian().toFloat()
                    val y = g.centerY(k) + b[1] + sd * rnd.nextGaussian().toFloat()
                    out += LabelledTap(s, x, y, k, word)
                }
                word++
            }
        }
        return out
    }

    /** Low taps, the right thumb more so, and a sideways habit that differs key by key. */
    private fun habit(s: StreamId, k: Int): FloatArray {
        val side = ((k % 3) - 1) * 0.12f
        return if (s == StreamId.LEFT) floatArrayOf(0.08f + side, 0.36f) else floatArrayOf(-0.10f + side, 0.42f)
    }

    @Test
    fun aBiasedFieldIsRecoveredKeyByKeyAndBeatsRawOnTapsItNeverSaw() {
        val taps = typed(30, seed = 7, sd = 0.12f, bias = ::habit)
        val fit = TapCalibration.fit(taps, g)
        for (c in 'a'..'z') {
            val k = code(c)
            val s = thumb(k)
            val want = habit(s, k)
            assertEquals("$c dx", want[0], fit.dx(s, k), 0.05f)
            assertEquals("$c dy", want[1], fit.dy(s, k), 0.05f)
        }
        val check = TapCalibration.heldOut(taps.filter { it.word < 3 * words.size }, g)
        assertTrue("raw ${check.rawHits}, fit ${check.fitHits}, lost ${check.lost} of ${check.taps}", check.beatsRaw)
        assertTrue(check.fitMeanKw < check.rawMeanKw)
    }

    @Test
    fun unbiasedNoiseFitsNearZeroAndDoesNotBeatRaw() {
        val taps = typed(30, seed = 11, sd = 0.15f) { _, _ -> floatArrayOf(0f, 0f) }
        val fit = TapCalibration.fit(taps, g)
        for (c in 'a'..'z') {
            val k = code(c)
            val s = thumb(k)
            assertTrue("$c ${fit.dx(s, k)},${fit.dy(s, k)}", hypot(fit.dx(s, k), fit.dy(s, k)) < 0.06f)
        }
        val check = TapCalibration.heldOut(taps.filter { it.word < 3 * words.size }, g)
        assertFalse("raw ${check.rawHits}, fit ${check.fitHits}, lost ${check.lost}", check.beatsRaw)
    }

    @Test
    fun aKeyWithOneTapLeansOnItsThumb() {
        val taps = ArrayList<LabelledTap>()
        for ((i, c) in "asdf".repeat(10).withIndex()) {
            val k = code(c)
            taps += LabelledTap(StreamId.LEFT, g.centerX(k) + 0.2f, g.centerY(k) + 0.3f, k, i)
        }
        val q = code('q')
        taps += LabelledTap(StreamId.LEFT, g.centerX(q) + 0.4f, g.centerY(q) - 0.2f, q, 99)
        val fit = TapCalibration.fit(taps, g)
        val m = KineticaConstants.TAP_CALIBRATION_PRIOR_TAPS
        val meanX = (40 * 0.2f + 0.4f) / 41
        val meanY = (40 * 0.3f - 0.2f) / 41
        assertEquals((0.4f + m * meanX) / (1 + m), fit.dx(StreamId.LEFT, q), 1e-4f)
        assertEquals((-0.2f + m * meanY) / (1 + m), fit.dy(StreamId.LEFT, q), 1e-4f)
        val toThumb = hypot(fit.dx(StreamId.LEFT, q) - meanX, fit.dy(StreamId.LEFT, q) - meanY)
        val toOwn = hypot(fit.dx(StreamId.LEFT, q) - 0.4f, fit.dy(StreamId.LEFT, q) + 0.2f)
        assertTrue("$toThumb against $toOwn", toThumb < toOwn)
        // A key the thumb never typed takes the thumb's mean.
        assertEquals(meanX, fit.dx(StreamId.LEFT, code('p')), 1e-4f)
        assertEquals(meanY, fit.dy(StreamId.LEFT, code('p')), 1e-4f)
    }

    @Test
    fun anOffsetIsCappedAtHalfAKeyAndKeepsItsDirection() {
        val k = code('k')
        val taps = (0 until 20).map { LabelledTap(StreamId.RIGHT, g.centerX(k) + 0.72f, g.centerY(k) + 0.54f, k, it) }
        val fit = TapCalibration.fit(taps, g)
        val dx = fit.dx(StreamId.RIGHT, k)
        val dy = fit.dy(StreamId.RIGHT, k)
        assertEquals(KineticaConstants.TAP_CALIBRATION_CAP_KW, hypot(dx, dy), 1e-5f)
        assertEquals(0.72f / 0.54f, dx / dy, 1e-4f)
    }

    @Test
    fun noOffsetsReadEveryPointAsTheBoardDoes() {
        val none = TapCalibration.Fit.none(g)
        var x = -0.6f
        while (x < 10.6f) {
            var y = -0.6f
            while (y < 4.1f) {
                for (s in StreamId.entries) {
                    assertEquals("$x,$y", g.letterNear(x, y), TapCalibration.letterAt(none, s, x, y, g))
                }
                y += 0.05f
            }
            x += 0.05f
        }
    }

    @Test
    fun aLowTapReadsItsKeyOnceTheKeysOffsetIsKnown() {
        val j = code('j')
        val fit = TapCalibration.fit(
            (0 until 12).map { LabelledTap(StreamId.RIGHT, g.centerX(j), g.centerY(j) + 0.45f, j, it) }, g,
        )
        // 0.65 kw low: the raw board reads the row below.
        val y = g.centerY(j) + 0.65f
        assertTrue(g.letterNear(g.centerX(j), y) != j)
        assertEquals(j, TapCalibration.letterAt(fit, StreamId.RIGHT, g.centerX(j), y, g))
        assertTrue(abs(fit.dy(StreamId.RIGHT, j) - 0.45f) < 0.1f)
    }

    @Test
    fun aTapIsReadThroughTheFitOnlyOnItsOwnBoardAndOnlyAsALetter() {
        val j = code('j')
        val n = code('n')
        val fit = TapCalibration.fit(
            (0 until 12).map { LabelledTap(StreamId.RIGHT, g.centerX(j), g.centerY(j) + 0.45f, j, it) }, g,
        )
        val x = g.centerX(j)
        val y = g.centerY(j) + 0.65f
        assertEquals(n, g.keyAt(x, y))
        assertEquals(j, TapCalibration.tapCode(fit, StreamId.RIGHT, x, y, n, g))
        // No fit: the key it landed on.
        assertEquals(n, TapCalibration.tapCode(null, StreamId.RIGHT, x, y, n, g))
        // A fit for another alphabet is no fit for this board.
        val cb = cyrillicBoard()
        // The same low habit fitted on a Cyrillic board: offsets for its letters, not this board's.
        val other = TapCalibration.fit((0 until 12).map { LabelledTap(StreamId.RIGHT, cb.centerX(3), cb.centerY(3) + 0.45f, 3, it) }, cb)
        assertEquals(Alphabet.CYRILLIC.letterCount, other.letters)
        assertEquals(n, TapCalibration.tapCode(other, StreamId.RIGHT, x, y, n, g))
        // Off the letter block the fit reads no letter: the key it landed on stays.
        assertEquals(n, TapCalibration.tapCode(fit, StreamId.RIGHT, -3f, y, n, g))
    }

    private fun cyrillicBoard(): KeyboardGeometry {
        val a = Alphabet.CYRILLIC
        val rects = (0 until a.letterCount).map { i -> floatArrayOf(i * 100f, 0f, i * 100f + 100f, 116f) }
        return KeyboardGeometry.fromPx(100f, 1600f, rects, IntArray(a.letterCount) { it }, a)
    }

    @Test
    fun aBoardMatchesItselfAndRefusesALayoutAHeightOrAnotherScreen() {
        val tall = TestData.qwertyGeometry(1.5f)
        val board = TapCalibration.Board.of(g, 60f)
        assertTrue(board.matches(g, 60f))
        // A small height step keeps it: the bottom row moves 0.05 kw.
        assertTrue(board.matches(TestData.qwertyGeometry(1.18f), 60f))
        // The phone's two pitches, 1.16 and 1.22: the bottom row moves 0.15 kw.
        assertFalse(board.matches(TestData.qwertyGeometry(1.22f), 60f))
        assertTrue(TapCalibration.Board.of(tall, 60f).matches(tall, 60f))
        assertFalse(TapCalibration.Board.of(tall, 60f).matches(TestData.qwertzGeometry(), 60f))
        // The home row 0.15 kw to the left, as the apostrophe key draws it.
        assertFalse(TapCalibration.Board.of(tall, 60f).matches(TestData.qwertyHomeRowShifted(), 60f))
        assertTrue(board.matches(g, 63f))
        assertFalse(board.matches(g, 66.5f))
        assertFalse(board.matches(cyrillicBoard(), 60f))
    }

    /** [taps] grouped by pass: the card typed twice, each pass a half. */
    private fun byPass(taps: List<LabelledTap>) = taps.map { LabelledTap(it.stream, it.xKw, it.yKw, it.code, it.word / words.size) }

    @Test
    fun aCardTypedTwiceAppliesOnANetGainEachPassReadByTheOthersFit() {
        val biased = byPass(typed(2, seed = 5, sd = 0.12f, bias = ::habit))
        assertEquals(setOf(0, 1), biased.map { it.word }.toSet())
        val check = TapCalibration.heldOut(biased, g)
        assertEquals(2 * 96, check.taps)
        assertTrue("raw ${check.rawHits}, fit ${check.fitHits}", check.netGain)
        val noise = TapCalibration.heldOut(byPass(typed(2, seed = 11, sd = 0.15f) { _, _ -> floatArrayOf(0f, 0f) }), g)
        assertFalse("raw ${noise.rawHits}, fit ${noise.fitHits}", noise.netGain)
    }

    @Test
    fun aNetGainAllowsALossTheStrictBarDoesNot() {
        val check = TapCalibration.Check(100, rawHits = 90, fitHits = 93, rawMeanKw = 0.3f, fitMeanKw = 0.2f, lost = 1, gained = 4)
        assertTrue(check.netGain)
        assertFalse(check.beatsRaw)
        assertFalse(TapCalibration.Check(100, 90, 90, 0.3f, 0.3f, lost = 2, gained = 2).netGain)
    }

    @Test
    fun aWordsTapsAreLabelledInTimeOrderOnePerLetter() {
        val q = TestData.tap('q', g, 100, StreamId.LEFT)
        val u = TestData.tap('u', g, 160, StreamId.RIGHT)
        val i = TestData.tap('i', g, 220, StreamId.RIGHT)
        val ok = TapCalibration.label("Qui", listOf(u, q, i), g, group = 1)
        assertEquals(listOf(code('q'), code('u'), code('i')), ok.taps!!.map { it.code })
        assertEquals(listOf(StreamId.LEFT, StreamId.RIGHT, StreamId.RIGHT), ok.taps!!.map { it.stream })
        assertTrue(ok.taps!!.all { it.word == 1 })
        // An accent folds onto its key.
        assertEquals(code('e'), TapCalibration.label("è", listOf(TestData.tap('e', g, 0)), g, 0).taps!!.single().code)
        val short = TapCalibration.label("quick", listOf(q, u, i), g, 0)
        assertEquals(TapCalibration.Refusal.COUNT, short.refusal)
        assertEquals(3, short.tapCount)
        assertEquals(5, short.letters)
        val stroke = TestData.swipe("ck", g, 300, 200)
        assertEquals(TapCalibration.Refusal.NOT_TAPS, TapCalibration.label("quick", listOf(q, u, i, stroke), g, 0).refusal)
        val apostrophe = TestData.tap('\'', g, 300)
        assertEquals(TapCalibration.Refusal.NOT_TAPS, TapCalibration.label("qui", listOf(q, u, apostrophe), g, 0).refusal)
        assertEquals(TapCalibration.Refusal.OFF_BOARD, TapCalibration.label("дом", listOf(q, u, i), g, 0).refusal)
    }

    /** A gate's `black`, refused 12 times in the run: `b` and `a` each slid 0.3 kw as the thumb lifted. */
    @Test
    fun aShortSlideCountsAsATapWhereItLandedInTheRunOnly() {
        val b = TestData.slide('b', g, 100, StreamId.RIGHT, TestData.B_SLIDE)
        val l = TestData.tap('l', g, 300, StreamId.RIGHT)
        val a = TestData.slide('a', g, 400, StreamId.LEFT, TestData.A_SLIDE)
        val c = TestData.tap('c', g, 600, StreamId.LEFT)
        val k = TestData.tap('k', g, 700, StreamId.RIGHT)
        assertTrue("arc ${b.arcLen}", b.arcLen > 0.3f && b.arcLen <= KineticaConstants.TAP_CALIBRATION_SLIDE_KW)
        val tokens = listOf(b, l, a, c, k)
        val run = TapCalibration.label("black", tokens, g, 0, slides = true)
        assertEquals(listOf(code('b'), code('l'), code('a'), code('c'), code('k')), run.taps!!.map { it.code })
        // Each slide's tap is where it came down, not where it lifted.
        assertEquals(g.centerX(code('b')) + 0.13f, run.taps!![0].xKw, 1e-4f)
        assertEquals(g.centerY(code('b')) + 0.155f, run.taps!![0].yKw, 1e-4f)
        assertEquals(StreamId.RIGHT, run.taps!![0].stream)
        assertEquals(g.centerX(code('a')) + 0.19f, run.taps!![2].xKw, 1e-4f)
        // The live check reads taps only: a slide was never calibrated there.
        assertEquals(TapCalibration.Refusal.NOT_TAPS, TapCalibration.label("black", tokens, g, 0).refusal)
        // A swipe, and a slide past the bound, are no taps in the run either.
        val stroke = TestData.swipe("ck", g, 600, 200)
        assertEquals(
            TapCalibration.Refusal.NOT_TAPS,
            TapCalibration.label("black", listOf(b, l, a, stroke), g, 0, slides = true).refusal,
        )
        val far = TestData.slide('b', g, 100, StreamId.RIGHT, listOf(Triple(0f, 0f, 0L), Triple(0.3f, -0.3f, 40L), Triple(0.45f, -0.45f, 40L)))
        assertTrue(far.arcLen > KineticaConstants.TAP_CALIBRATION_SLIDE_KW)
        assertEquals(TapCalibration.Refusal.NOT_TAPS, TapCalibration.label("black", listOf(far, l, a, c, k), g, 0, slides = true).refusal)
    }

    @Test
    fun aThumbsMeanIsWhereItsTapsLand() {
        val k = code('k')
        val taps = listOf(
            LabelledTap(StreamId.RIGHT, g.centerX(k) + 0.1f, g.centerY(k) + 0.2f, k, 0),
            LabelledTap(StreamId.RIGHT, g.centerX(k) - 0.1f, g.centerY(k) + 0.3f, k, 0),
        )
        val mean = TapCalibration.thumbMean(taps, StreamId.RIGHT, g)!!
        assertEquals(0f, mean[0], 1e-5f)
        assertEquals(0.25f, mean[1], 1e-5f)
        assertEquals(null, TapCalibration.thumbMean(taps, StreamId.LEFT, g))
    }

    @Test
    fun theTallyGivesNoVerdictUnderItsWindowAndForgetsALossTwoBucketsOld() {
        val t = TapCalibration.Tally(window = 10)
        repeat(9) { t.add(raw = true, fit = false) }
        assertFalse(t.netLoss)
        t.add(raw = true, fit = false)
        assertTrue(t.netLoss)
        assertEquals(10, t.taps)
        // The next ten gain: the window is the losing bucket and the gaining one.
        repeat(10) { t.add(raw = false, fit = true) }
        assertFalse(t.netLoss)
        assertEquals(10, t.olderTaps)
        assertEquals(10, t.olderFit)
        assertEquals(0, t.newerTaps)
        // An even window is no loss.
        val even = TapCalibration.Tally(window = 4)
        repeat(2) { even.add(raw = true, fit = false) }
        repeat(2) { even.add(raw = false, fit = true) }
        assertFalse(even.netLoss)
    }

    @Test
    fun keptTapsAreScoredRawAndFitted() {
        val j = code('j')
        val fit = TapCalibration.fit(
            (0 until 12).map { LabelledTap(StreamId.RIGHT, g.centerX(j), g.centerY(j) + 0.45f, j, it) }, g,
        )
        val low = LabelledTap(StreamId.RIGHT, g.centerX(j), g.centerY(j) + 0.65f, j, 0)
        val t = TapCalibration.Tally()
        t.addAll(listOf(low), fit, g)
        assertEquals(1, t.taps)
        assertEquals(0, t.rawHits)
        assertEquals(1, t.fitHits)
    }
}
