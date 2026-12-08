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
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A tap's letter read through the calibration where the engine chooses it; a swipe as drawn. */
class GestureEngineCalibrationTest {

    private val keyW = 100f

    /** QWERTY at the phone's row pitch, 1.16 kw, the stream midline at the board's centre. */
    private val g: KeyboardGeometry = run {
        val rows = listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f)
        val rects = ArrayList<FloatArray>()
        val codes = ArrayList<Int>()
        for ((r, row) in rows.withIndex()) {
            for ((i, ch) in row.first.withIndex()) {
                val left = (row.second + i) * keyW
                rects.add(floatArrayOf(left, r * 116f, left + keyW, r * 116f + 116f))
                codes.add(ch - 'a')
            }
        }
        KeyboardGeometry.fromPx(keyW, 500f, rects, codes.toIntArray())
    }

    private val tokens = ArrayList<InputToken>()
    private val engine = GestureEngine(object : GestureEngine.Listener {
        override fun onTokenFinalized(token: InputToken) { tokens.add(token) }
        override fun onKeyTransition(streamId: StreamId, code: Int) {}
        override fun onAllPointersUp() {}
    }).also {
        it.maxPointers = 2
        it.setGeometry(g, 12f)
    }

    private val lines = ArrayList<String>()

    @Before
    fun trace() {
        DecodeTrace.sink = { lines.add(it) }
    }

    @After
    fun untrace() {
        DecodeTrace.sink = null
    }

    private fun code(c: Char) = g.alphabet.codeOf(c)

    /** The right thumb lands 0.45 kw low on `j`: twelve labelled taps. */
    private val lowJ = TapCalibration.fit(
        (0 until 12).map { LabelledTap(StreamId.RIGHT, g.centerX(code('j')), g.centerY(code('j')) + 0.45f, code('j'), it) },
        g,
    )

    // 0.65 kw below `j`'s centre: on `n`, the row below.
    private val lowX = g.centerX(code('j'))
    private val lowY = g.centerY(code('j')) + 0.65f

    private fun tap(xKw: Float, yKw: Float, t: Long): InputToken {
        engine.onPointerDown(0, xKw * keyW, yKw * keyW, t)
        engine.onPointerUp(0, xKw * keyW, yKw * keyW, t + 60)
        return tokens.last()
    }

    @Test
    fun aTapLowOnJReadsJUnderTheFitAndKeepsWhereItLanded() {
        assertEquals(code('n'), g.keyAt(lowX, lowY))
        engine.calibration = lowJ
        val token = tap(lowX, lowY, 1000) as TapToken
        assertEquals(StreamId.RIGHT, token.streamId)
        assertEquals(code('j'), token.code)
        assertEquals(lowX, token.x, 1e-5f)
        assertEquals(lowY, token.y, 1e-5f)
    }

    @Test
    fun withNoFitTheSameTapIsTheKeyItLandedOn() {
        val token = tap(lowX, lowY, 1000) as TapToken
        assertEquals(code('n'), token.code)
        assertTrue(lines.none { it.startsWith("calibrated tap") })
    }

    @Test
    fun aSwipeFromTheSamePointStartsOnTheKeyItLandedOn() {
        engine.calibration = lowJ
        engine.onPointerDown(0, lowX * keyW, lowY * keyW, 1000)
        val endX = g.centerX(code('l')) * keyW
        val endY = g.centerY(code('l')) * keyW
        for (i in 1..10) {
            val f = i / 10f
            engine.onPointerMove(0, lowX * keyW + (endX - lowX * keyW) * f, lowY * keyW + (endY - lowY * keyW) * f, 1000L + 10 * i)
        }
        engine.onPointerUp(0, endX, endY, 1120)
        val swipe = tokens.last() as SwipeToken
        assertEquals(code('n'), swipe.keyContacts.first().code)
    }

    @Test
    fun aCorrectedTapIsTracedAndItsTapLineStillPlacesTheRawPoint() {
        engine.calibration = lowJ
        val token = tap(lowX, lowY, 1000) as TapToken
        val tapLine = lines.single { it.startsWith("tap stream=") }
        val cal = lines.single { it.startsWith("calibrated tap") }
        assertTrue(cal, cal.startsWith("calibrated tap stream=RIGHT t=1000 raw=n read=j by="))
        assertTrue(lines.indexOf(tapLine) < lines.indexOf(cal))
        // The parsers anchor on `^tap stream=`: the new line is none of theirs.
        assertFalse(Regex("^tap stream=(LEFT|RIGHT) t=(\\d+) off=").containsMatchIn(cal))
        val off = Regex("off=(-?[0-9.]+),(-?[0-9.]+)").find(tapLine)!!.groupValues
        assertEquals(lowX, g.centerX(token.code) + off[1].toFloat(), 0.006f)
        assertEquals(lowY, g.centerY(token.code) + off[2].toFloat(), 0.006f)
    }

    @Test
    fun aTapTheFitReadsAsLandedLogsNoCorrection() {
        engine.calibration = lowJ
        val token = tap(g.centerX(code('k')), g.centerY(code('k')), 1000) as TapToken
        assertEquals(code('k'), token.code)
        assertTrue(lines.none { it.startsWith("calibrated tap") })
        assertNull(GestureEngine.calibratedTapLine(token, code('k'), g, lowJ))
    }
}
