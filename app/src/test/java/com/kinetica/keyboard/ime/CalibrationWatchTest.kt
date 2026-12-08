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
import com.kinetica.keyboard.engine.TapCalibration.LabelledTap
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.TapToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The live check's rules: which words count, when, against which letters, and the loss that stops a fit. */
class CalibrationWatchTest {

    /** The phone's row pitch: a tap 0.65 kw low on `j` is on `n`. */
    private val g: KeyboardGeometry = TestData.qwertyGeometry(1.16f)

    private fun code(c: Char) = g.alphabet.codeOf(c)

    /** A right thumb that lands 0.45 kw low on the home row. */
    private val fit = TapCalibration.fit(
        "hjk".flatMap { c -> (0 until 12).map { i -> LabelledTap(StreamId.RIGHT, g.centerX(code(c)), g.centerY(code(c)) + 0.45f, code(c), i) } },
        g,
    )

    /** [keys] tapped: `h j k` [homeKw] below their centres, the rest on them; each thumb by its side. */
    private fun typed(keys: String, homeKw: Float = 0.65f): List<TapToken> = keys.mapIndexed { i, c ->
        val k = code(c)
        val stream = if (g.centerX(k) < 5f) StreamId.LEFT else StreamId.RIGHT
        val dy = if (c in "hjk") homeKw else 0f
        TapToken(stream, k, g.centerX(k), g.centerY(k) + dy, false, i * 150L, i * 150L + 60)
    }

    private fun CalibrationWatch.tapped(word: String, keys: String = word, learned: Boolean = true): CalibrationWatch.Pending? {
        val tokens = typed(keys)
        tokens.forEach { note(it) }
        return committed(word, tokens, learned, g)
    }

    @Test
    fun aWordCountsOnceTheNextCommitsReadRawAndThroughTheFit() {
        val w = CalibrationWatch()
        assertNull(w.tapped("joke"))
        val kept = w.tapped("the")!!
        assertEquals("joke", kept.word)
        val tally = TapCalibration.Tally()
        val s = CalibrationWatch.score(kept, fit, tally)!!
        // `j` and `k` raw on the row below, through the fit on their keys; `o`, `e` on their centres.
        assertEquals(listOf(4, 2, 4), listOf(s.taps, s.raw, s.fit))
        assertEquals(listOf(4, 2, 4), listOf(tally.taps, tally.rawHits, tally.fitHits))
        // The field's end keeps its last word.
        assertEquals("the", w.end()?.word)
        assertNull(w.end())
    }

    @Test
    fun aTakeBackOrAnUnlearnDropsTheWord() {
        val w = CalibrationWatch()
        w.tapped("joke")
        w.cancel("Joke")
        assertNull(w.tapped("the"))
        w.cancel("other")
        assertEquals("the", w.end()?.word)
    }

    @Test
    fun aCorrectionPickOfTheSameLengthIsReadAgainstTheWordPicked() {
        val w = CalibrationWatch()
        w.tapped("jose", keys = "joke")
        w.retarget("jose", "jokes")
        assertEquals("jose", w.pending?.word)
        w.retarget("jose", "joke")
        val kept = w.end()!!
        assertEquals("joke", kept.word)
        assertEquals(4, CalibrationWatch.score(kept, fit, TapCalibration.Tally())!!.fit)
    }

    @Test
    fun onlyTapsTheFitPlacedInAWordThatLearnedAreHeld() {
        val w = CalibrationWatch()
        // A popup accent or a reload's anchor is a tap no fit placed.
        val tokens = typed("joke")
        tokens.drop(1).forEach { w.note(it) }
        assertNull(w.committed("joke", tokens, learned = true, g = g))
        assertNull(w.pending)
        w.tapped("joke", learned = false)
        assertNull(w.pending)
        tokens.forEach { w.note(it) }
        w.committed("joke", tokens, learned = true, g = null)
        assertNull(w.pending)
        // A commit clears the noted taps: the next word's must be noted again.
        w.committed("joke", tokens, learned = true, g = g)
        assertNull(w.pending)
    }

    @Test
    fun aFitThatReadsFewerTapsRightOverTheWindowIsALoss() {
        // Taps 0.3 kw above `j` and `k`: raw on their keys, through a 0.45 low fit on `u` and `i`.
        val high = CalibrationWatch.Pending("jkjk", typed("jkjk", homeKw = -0.3f), g)
        val tally = TapCalibration.Tally(window = 8)
        assertEquals(0, CalibrationWatch.score(high, fit, tally)!!.fit)
        assertFalse(tally.netLoss)
        CalibrationWatch.score(high, fit, tally)
        assertTrue(tally.netLoss)
        // A word whose taps do not pair one per letter adds nothing.
        assertNull(CalibrationWatch.score(CalibrationWatch.Pending("jkj", typed("jkjk"), g), fit, tally))
        assertEquals(8, tally.taps)
    }
}
