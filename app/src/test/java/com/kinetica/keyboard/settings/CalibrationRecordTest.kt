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

package com.kinetica.keyboard.settings

import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.engine.TapCalibration.LabelledTap
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.layout.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationRecordTest {

    private val g = TestData.qwertyGeometry(1.16f)

    private fun record(): CalibrationRecord {
        val j = g.alphabet.codeOf('j')
        val a = g.alphabet.codeOf('a')
        val taps = (0 until 6).map { LabelledTap(StreamId.RIGHT, g.centerX(j) + 0.03f, g.centerY(j) + 0.41f, j, it) } +
            (0 until 6).map { LabelledTap(StreamId.LEFT, g.centerX(a) - 0.07f, g.centerY(a) + 0.12f, a, it) }
        val fit = TapCalibration.fit(taps, g)
        val tally = TapCalibration.Tally(200, 190, 194, 37, 35, 36)
        return CalibrationRecord(
            CalibrationRecord.State.APPLIED, 1_765_000_000_000L, TapCalibration.Board.of(g, 61.5f), fit,
            CalibrationRecord.Run(192, 180, 186, 1, 7, 84, 108, 0.05f, -0.03f, 0.02f, 0.24f), tally,
        )
    }

    @Test
    fun eachPostureKeepsItsOwnRecordAndALargeScreenTakesItsOldOneOnce() {
        // The outer screen keeps the keys every record had: nothing moves on a phone.
        assertEquals("portrait", TapCalibrationStore.key(Posture.OUTER_UPRIGHT))
        assertEquals("landscape", TapCalibrationStore.key(Posture.OUTER_SIDEWAYS))
        assertEquals(4, Posture.values().map(TapCalibrationStore::key).toSet().size)
        val old = record().encode()
        // A tablet's fit, made before postures, stored by the landscape rule: its large screen takes it.
        val tablet = EditablePrefs(mapOf("portrait" to old))
        assertEquals(1_765_000_000_000L, TapCalibrationStore.read(tablet, Posture.INNER_UPRIGHT, landscape = false)?.madeAt)
        assertEquals(old, tablet.values["inner_portrait"])
        // A square screen upright was read as landscape: its record was the landscape one.
        val square = EditablePrefs(mapOf("landscape" to old))
        assertTrue(TapCalibrationStore.read(square, Posture.INNER_UPRIGHT, landscape = true) != null)
        assertEquals(null, TapCalibrationStore.read(EditablePrefs(mapOf("landscape" to old)), Posture.INNER_UPRIGHT, landscape = false))
        // Once copied, each is its own: a new outer run leaves the large screen's alone.
        tablet.edit().putString("portrait", "new").apply()
        assertEquals(old, tablet.values["inner_portrait"])
        assertTrue(TapCalibrationStore.read(tablet, Posture.INNER_UPRIGHT, landscape = false) != null)
        // The outer screen never borrows the large screen's.
        assertEquals(null, TapCalibrationStore.read(EditablePrefs(mapOf("inner_landscape" to old)), Posture.OUTER_SIDEWAYS, landscape = true))
    }

    @Test
    fun aRecordReadsBackAsWritten() {
        val r = record()
        val back = CalibrationRecord.decode(r.encode())!!
        assertEquals(r.state, back.state)
        assertEquals(r.madeAt, back.madeAt)
        assertFalse(back.boardNoticeShown)
        assertTrue(back.board.matches(g, 61.5f))
        assertFalse(back.board.matches(TestData.qwertyGeometry(1.22f), 61.5f))
        for (s in StreamId.entries) {
            for (code in 0 until g.letterCount) {
                assertEquals(r.fit.dx(s, code), back.fit.dx(s, code), 0f)
                assertEquals(r.fit.dy(s, code), back.fit.dy(s, code), 0f)
            }
        }
        with(back.run) {
            assertEquals(listOf(192, 180, 186, 1, 7, 84, 108), listOf(taps, rawHits, fitHits, lost, gained, leftTaps, rightTaps))
            assertEquals(listOf(0.05f, -0.03f, 0.02f, 0.24f), listOf(leftDx, leftDy, rightDx, rightDy))
        }
        with(back.tally) {
            assertEquals(listOf(200, 190, 194, 37, 35, 36), listOf(olderTaps, olderRaw, olderFit, newerTaps, newerRaw, newerFit))
        }
        val stopped = CalibrationRecord.decode(r.with(CalibrationRecord.State.STOPPED, boardNoticeShown = true).encode())!!
        assertEquals(CalibrationRecord.State.STOPPED, stopped.state)
        assertTrue(stopped.boardNoticeShown)
    }

    @Test
    fun anAbsentOldOrBrokenStringReadsAsNone() {
        val good = record().encode()
        assertNull(CalibrationRecord.decode(null))
        assertNull(CalibrationRecord.decode(""))
        assertNull(CalibrationRecord.decode(good.replaceFirst("tapcal1", "tapcal0")))
        assertNull(CalibrationRecord.decode(good.substringBeforeLast("|")))
        assertNull(CalibrationRecord.decode(good.replaceFirst("APPLIED", "MAYBE")))
        assertNull(CalibrationRecord.decode(good.replaceFirst("|26,", "|25,")))
        assertNull(CalibrationRecord.decode(good + "|x"))
        assertNull(CalibrationRecord.decode("tapcal1|garbage"))
    }
}
