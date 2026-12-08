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

import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.settings.CalibrationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Random

/** The calibration run's rules: the card twice, a word refused whole, each pass read by the other's fit. */
class CalibrationSessionTest {

    private val g = TestData.qwertyGeometry(1.16f)
    private val rnd = Random(3)
    private var t = 1000L

    @Before
    fun fresh() {
        CalibrationSession.begin()
    }

    private fun thumb(code: Int) = if (g.centerX(code) < 5f) StreamId.LEFT else StreamId.RIGHT

    /** [word] tapped with the right thumb [low] kw below each key, both thumbs [sd] kw of noise. */
    private fun taps(word: String, low: Float, sd: Float): List<InputToken> = word.map { c ->
        val code = g.alphabet.codeOf(c)
        val s = thumb(code)
        val dy = (if (s == StreamId.RIGHT) low else 0f) + sd * rnd.nextGaussian().toFloat()
        val dx = sd * rnd.nextGaussian().toFloat()
        t += 120
        TapToken(s, code, g.centerX(code) + dx, g.centerY(code) + dy, false, t, t + 50)
    }

    private fun typeCard(low: Float, sd: Float, board: KeyboardGeometry = g): CalibrationSession.Outcome {
        var last: CalibrationSession.Outcome = CalibrationSession.Outcome.Stale
        while (CalibrationSession.due != null) {
            val w = CalibrationSession.due!!
            last = CalibrationSession.wordTyped(w, taps(w, low, sd), board, 60f, 42L)
        }
        return last
    }

    @Test
    fun theCardTypedTwiceEndsInARecordThatAppliesOnANetGain() {
        assertEquals(48, CalibrationSession.total)
        assertEquals("the", CalibrationSession.due)
        val done = typeCard(low = 0.42f, sd = 0.12f) as CalibrationSession.Outcome.Done
        val r = done.record
        assertEquals(CalibrationRecord.State.APPLIED, r.state)
        assertEquals(42L, r.madeAt)
        assertEquals(192, r.run.taps)
        assertEquals(192, r.run.leftTaps + r.run.rightTaps)
        assertTrue("raw ${r.run.rawHits} fit ${r.run.fitHits}", r.run.fitHits > r.run.rawHits)
        assertEquals(0.42f, r.run.rightDy, 0.05f)
        assertEquals(0f, r.run.leftDy, 0.05f)
        assertTrue(r.board.matches(g, 60f))
        assertEquals(0, r.tally.taps)
        // Two groups, one per pass: the check fits one half and reads the other.
        assertEquals(listOf(96, 96), CalibrationSession.labelled.groupBy { it.word }.toSortedMap().values.map { it.size })
        assertNull(CalibrationSession.due)
    }

    @Test
    fun noiseAloneEndsInARecordThatDoesNotApply() {
        val done = typeCard(low = 0f, sd = 0.15f) as CalibrationSession.Outcome.Done
        assertEquals(CalibrationRecord.State.NO_GAIN, done.record.state)
    }

    @Test
    fun aWordIsRefusedWholeAndTypedAgain() {
        val short = CalibrationSession.wordTyped("the", taps("th", 0f, 0f), g, 60f, 0L) as CalibrationSession.Outcome.Refused
        assertEquals(TapCalibration.Refusal.COUNT, short.refusal)
        assertEquals(2, short.taps)
        assertEquals(3, short.letters)
        assertEquals(0, CalibrationSession.index)
        val stroke = TestData.swipe("he", g, 5000, 200)
        val swiped = CalibrationSession.wordTyped("the", taps("t", 0f, 0f) + stroke, g, 60f, 0L) as CalibrationSession.Outcome.Refused
        assertEquals(TapCalibration.Refusal.NOT_TAPS, swiped.refusal)
        val ok = CalibrationSession.wordTyped("the", taps("the", 0f, 0f), g, 60f, 0L) as CalibrationSession.Outcome.Accepted
        assertEquals(0, ok.index)
        assertEquals(1, CalibrationSession.index)
        assertEquals("quick", CalibrationSession.due)
    }

    /** At a gate, `black` was refused 12 times for a thumb that slid on `b` as it lifted. The run takes the slide's landing. */
    @Test
    fun aKeySlidAsItLiftedIsTakenAsItsTap() {
        while (CalibrationSession.due != "black") {
            val w = CalibrationSession.due!!
            CalibrationSession.wordTyped(w, taps(w, 0f, 0f), g, 60f, 0L)
        }
        val slid = TestData.slide('b', g, t, StreamId.RIGHT, TestData.B_SLIDE)
        val ok = CalibrationSession.wordTyped("black", listOf(slid) + taps("lack", 0f, 0f), g, 60f, 0L)
        assertTrue(ok is CalibrationSession.Outcome.Accepted)
        val b = CalibrationSession.labelled[CalibrationSession.labelled.size - 5]
        assertEquals(g.alphabet.codeOf('b'), b.code)
        assertEquals(StreamId.RIGHT, b.stream)
        assertEquals(g.centerY(g.alphabet.codeOf('b')) + 0.155f, b.yKw, 1e-4f)
    }

    @Test
    fun aWordNotDueIsStaleAndABoardChangeStartsTheRunAgain() {
        assertSame(CalibrationSession.Outcome.Stale, CalibrationSession.wordTyped("quick", taps("quick", 0f, 0f), g, 60f, 0L))
        CalibrationSession.wordTyped("the", taps("the", 0f, 0f), g, 60f, 0L)
        assertEquals(1, CalibrationSession.index)
        val restarted = CalibrationSession.wordTyped("quick", taps("quick", 0f, 0f), TestData.qwertyGeometry(1.22f), 60f, 0L)
        assertSame(CalibrationSession.Outcome.Restarted, restarted)
        assertEquals(0, CalibrationSession.index)
        assertEquals("the", CalibrationSession.due)
    }

    @Test
    fun theSecondPassIsTheOtherHalf() {
        repeat(CalibrationSession.CARD.size) {
            val w = CalibrationSession.due!!
            assertEquals(0, CalibrationSession.pass)
            CalibrationSession.wordTyped(w, taps(w, 0f, 0f), g, 60f, 0L)
        }
        assertEquals(1, CalibrationSession.pass)
        assertEquals("the", CalibrationSession.due)
    }
}
