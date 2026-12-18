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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The word flight: from the lift to the bar cell on an arc, shrinking and fading, once per word. */
class WordFlightTest {

    private val at = FloatArray(2)

    private fun flight() = WordFlight().apply { start("ciao", 100f, 500f, 300f, 40f, 1_000) }

    @Test
    fun itLeavesTheLiftAndLandsOnTheCell() {
        val f = flight()
        f.positionInto(at, 0f)
        assertEquals(100f, at[0], 1e-3f)
        assertEquals(500f, at[1], 1e-3f)
        f.positionInto(at, 1f)
        assertEquals(300f, at[0], 1e-3f)
        assertEquals(40f, at[1], 1e-3f)
    }

    @Test
    fun theArcRisesAboveTheStraightLine() {
        // At the chord's middle a straight flight would be at y 270; the arc is higher on screen.
        val f = WordFlight().apply { start("w", 0f, 300f, 400f, 300f, 0) }
        f.positionInto(at, 0.293f)
        assertTrue("above the chord: ${at[1]}", at[1] < 300f)
    }

    @Test
    fun itShrinksToTheBarsSizeAndFadesAsItLands() {
        assertEquals(WordFlight.START_SCALE, WordFlight.scale(0f), 0f)
        assertEquals(1f, WordFlight.scale(1f), 1e-6f)
        assertEquals(1f, WordFlight.alpha(WordFlight.FADE_FROM), 0f)
        assertEquals(0f, WordFlight.alpha(1f), 0f)
        assertTrue(WordFlight.alpha(0.8f) in 0f..1f)
    }

    @Test
    fun itLivesItsScaledLife() {
        val f = flight()
        assertTrue(f.alive(1_000 + WordFlight.LIFE_MS - 1))
        assertFalse(f.alive(1_000 + WordFlight.LIFE_MS))
        f.lifeMs = MotionGate.scaled(WordFlight.LIFE_MS, 0.5f)
        assertFalse(f.alive(1_000 + WordFlight.LIFE_MS / 2))
        f.clear()
        assertEquals(-1f, f.progress(1_001), 0f)
    }

    @Test
    fun aWordFliesOnceAndOnlyWithNoThumbDown() {
        val f = WordFlight()
        assertFalse("mid-word, a thumb down", f.shouldFly("ciao", thumbsDown = true))
        assertTrue(f.shouldFly("ciao", thumbsDown = false))
        f.start("ciao", 0f, 0f, 0f, 0f, 0)
        assertFalse("the same word again", f.shouldFly("Ciao", thumbsDown = false))
        assertTrue("a re-read word flies", f.shouldFly("cielo", thumbsDown = false))
        f.wordEnded()
        assertTrue("the next word spelled the same", f.shouldFly("ciao", thumbsDown = false))
        assertFalse(f.shouldFly("", thumbsDown = false))
    }

    @Test
    fun aWordOffThePageFliesToTheMiddleOfTheWords() {
        // A word not on the page shown never flew.
        assertEquals(120f, WordFlight.target(120f, wordsShown = true, wordsLeft = 40f, wordsWidth = 600f), 0f)
        assertEquals(340f, WordFlight.target(Float.NaN, wordsShown = true, wordsLeft = 40f, wordsWidth = 600f), 0f)
        assertTrue(WordFlight.target(Float.NaN, wordsShown = false, wordsLeft = 40f, wordsWidth = 600f).isNaN())
        assertTrue(WordFlight.target(Float.NaN, wordsShown = true, wordsLeft = 40f, wordsWidth = 0f).isNaN())
    }
}
