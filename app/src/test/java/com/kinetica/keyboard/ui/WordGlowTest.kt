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

/** Word glow: the keys in letter order, the fade, a long word's span, repeats, a new word, the life. */
class WordGlowTest {

    private val life = WordGlow.LIFE_MS

    @Test
    fun theKeysLightInLetterOrder() {
        val g = WordGlow()
        g.start(intArrayOf(5, 9, 2), 3, 1_000)
        assertEquals(3, g.count)
        assertEquals(5, g.key(0))
        assertEquals(2, g.key(2))
        // At the start only the first key is lit; one step later the second follows.
        assertTrue(g.glowAt(0, 1_010) > 0f)
        assertEquals(0f, g.glowAt(1, 1_010), 0f)
        assertTrue(g.glowAt(1, 1_010 + WordGlow.STEP_MS) > 0f)
        // Halfway through the first glow all three are lit, the first fading, the last brightening.
        val mid = 1_000L + 2 * WordGlow.STEP_MS + 20
        assertTrue(g.glowAt(0, mid) > 0f && g.glowAt(1, mid) > 0f && g.glowAt(2, mid) > 0f)
    }

    @Test
    fun aGlowBrightensThenFadesToDark() {
        assertEquals(0f, WordGlow.shape(0f), 0f)
        assertEquals(1f, WordGlow.shape(WordGlow.RISE_SHARE), 1e-6f)
        assertEquals(0f, WordGlow.shape(1f), 0f)
        var last = 1f
        for (k in 0..100) {
            val p = WordGlow.RISE_SHARE + (1f - WordGlow.RISE_SHARE) * k / 100f
            val v = WordGlow.shape(p)
            assertTrue("fades without a bounce at $p", v <= last && v in 0f..1f)
            last = v
        }
    }

    @Test
    fun aLongWordsLastKeyStartsWithinTheSpan() {
        val g = WordGlow()
        val keys = IntArray(15) { it }
        g.start(keys, 15, 1_000)
        assertEquals(0f, g.glowAt(14, 1_000 + WordGlow.SPAN_MS - 1), 0f)
        assertTrue(g.glowAt(14, 1_000 + WordGlow.SPAN_MS + 5) > 0f)
        assertFalse(g.alive(1_000 + WordGlow.SPAN_MS + life))
    }

    @Test
    fun aDoubledLetterLightsItsKeyOnceAndALetterWithNoKeyNone() {
        val g = WordGlow()
        // `tool` on keys t=4, o=8, l=11, with a letter the board lacks (-1) inside.
        g.start(intArrayOf(4, 8, 8, -1, 11), 5, 1_000)
        assertEquals(3, g.count)
        assertEquals(listOf(4, 8, 11), (0 until g.count).map { g.key(it) })
        g.start(intArrayOf(-1, -1), 2, 2_000)
        assertEquals(0, g.count)
        assertFalse(g.alive(2_000))
    }

    @Test
    fun lettersPastTheSlotsDoNotGlow() {
        val g = WordGlow(capacity = 4)
        g.start(IntArray(10) { it }, 10, 1_000)
        assertEquals(4, g.count)
    }

    @Test
    fun aNewWordStartsFromItsFirstLetter() {
        val g = WordGlow()
        g.start(intArrayOf(1, 2, 3), 3, 1_000)
        g.start(intArrayOf(7, 6), 2, 1_100)
        assertEquals(2, g.count)
        assertEquals(7, g.key(0))
        assertEquals(0f, g.glowAt(0, 1_099), 0f)
        assertTrue(g.glowAt(0, 1_110) > 0f)
    }

    @Test
    fun theGlowEndsWithItsLastKeyAndAnimationsOffEndIt() {
        val g = WordGlow()
        assertFalse(g.alive(0))
        g.start(intArrayOf(1, 2), 2, 1_000)
        val lastEnds = 1_000 + WordGlow.STEP_MS + life
        assertTrue(g.alive(lastEnds - 1))
        assertFalse(g.alive(lastEnds))
        g.start(intArrayOf(1, 2), 2, 5_000)
        g.clear()
        assertFalse(g.alive(5_000))
        g.lifeMs = MotionGate.scaled(WordGlow.LIFE_MS, 0f)
        g.start(intArrayOf(1, 2), 2, 6_000)
        assertFalse("animations off", g.alive(6_000))
        assertEquals(0f, g.glowAt(0, 6_000), 0f)
    }
}
