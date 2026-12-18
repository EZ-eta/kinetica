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

/** The touch pill: where it sits, the letter swap, the fade at the lift, one per thumb. */
class TouchPillsTest {

    private val box = FloatArray(4)

    @Test
    fun thePillSitsAboveTheKeyCentredOnTheFinger() {
        TouchPills.place(box, fingerX = 200f, keyTop = 300f, keyW = 100f, keyH = 150f, viewW = 1_000f, margin = 4f)
        assertEquals(200f, (box[0] + box[2]) / 2f, 1e-3f)
        assertEquals(140f, box[2] - box[0], 1e-3f)
        assertEquals(300f - 150f * TouchPills.GAP_SHARE, box[3], 1e-3f)
        assertEquals(210f, box[3] - box[1], 1e-3f)
    }

    @Test
    fun onTheTopRowItSitsBesideTheFingerTowardsTheMiddle() {
        // No room above the top row inside the view: beside, never under the thumb.
        TouchPills.place(box, fingerX = 100f, keyTop = 4f, keyW = 100f, keyH = 150f, viewW = 1_000f, margin = 4f)
        assertEquals(4f, box[1], 0f)
        assertTrue("right of a left-half finger", box[0] >= 100f + 50f)
        TouchPills.place(box, fingerX = 900f, keyTop = 4f, keyW = 100f, keyH = 150f, viewW = 1_000f, margin = 4f)
        assertTrue("left of a right-half finger", box[2] <= 900f - 50f)
    }

    @Test
    fun thePillStaysInsideTheView() {
        TouchPills.place(box, fingerX = 2f, keyTop = 400f, keyW = 100f, keyH = 150f, viewW = 1_000f, margin = 4f)
        assertEquals(4f, box[0], 0f)
        TouchPills.place(box, fingerX = 999f, keyTop = 400f, keyW = 100f, keyH = 150f, viewW = 1_000f, margin = 4f)
        assertEquals(996f, box[2], 1e-3f)
    }

    @Test
    fun aSwipeSwapsTheLetterWithAShortCrossFade() {
        val p = TouchPills()
        p.down(pid = 0, key = 5, x = 10f, y = 10f, now = 1_000)
        assertEquals(1f, p.swap(0, 1_000), 0f)
        p.move(0, 6, 20f, 10f, 1_020)
        assertEquals(6, p.key(0))
        assertEquals(5, p.priorKey(0))
        assertEquals(0.5f, p.swap(0, 1_020 + (TouchPills.SWAP_MS / 2).toLong()), 1e-3f)
        assertTrue(p.anyMoving(1_030))
        assertEquals(1f, p.swap(0, 1_020 + TouchPills.SWAP_MS.toLong()), 0f)
        assertEquals(20f, p.x(0), 0f)
    }

    @Test
    fun aKeyThatIsNoLetterLeavesTheLastLetter() {
        val p = TouchPills()
        p.down(0, 5, 0f, 0f, 1_000)
        p.move(0, TouchPills.NONE, 50f, 0f, 1_010)
        assertEquals(5, p.key(0))
        assertEquals(50f, p.x(0), 0f)
    }

    @Test
    fun theLiftFadesThePillOut() {
        val p = TouchPills()
        p.down(0, 5, 0f, 0f, 1_000)
        assertFalse("a still pill needs no frames", p.anyMoving(1_500))
        assertEquals(1f, p.alpha(0, 1_500), 0f)
        p.up(0, 2_000)
        assertEquals(0.5f, p.alpha(0, 2_000 + (TouchPills.FADE_OUT_MS / 2).toLong()), 1e-3f)
        assertTrue(p.anyMoving(2_010))
        assertFalse(p.shown(0, 2_000 + TouchPills.FADE_OUT_MS.toLong()))
        assertFalse(p.move(0, 6, 0f, 0f, 2_010))
    }

    @Test
    fun aLiftWithNoPillSaysSo() {
        // The view lifts the pill on every route; a pointer that never had one asks for no frame.
        val p = TouchPills()
        assertFalse(p.up(3, 1_000))
        p.down(0, 5, 0f, 0f, 1_000)
        assertTrue(p.up(0, 1_100))
        assertFalse("a second lift finds no pill", p.up(0, 1_200))
    }

    @Test
    fun oneSlotPerThumbAndANewTouchTakesAFadingSlot() {
        val p = TouchPills()
        assertTrue(p.down(0, 1, 0f, 0f, 1_000))
        assertTrue(p.down(1, 2, 0f, 0f, 1_000))
        assertFalse("a third finger", p.down(2, 3, 0f, 0f, 1_000))
        p.up(0, 1_010)
        assertTrue(p.down(2, 3, 0f, 0f, 1_020))
        assertEquals(3, p.key(0))
        // The new touch's pill grows in, not the old one's fade.
        assertEquals(1f, p.alpha(0, 1_020 + TouchPills.GROW_MS.toLong()), 0f)
    }

    @Test
    fun aPillGrowsInThenHolds() {
        // The pill popped in at full size.
        val p = TouchPills()
        p.down(0, 5, 0f, 0f, 1_000)
        assertEquals(TouchPills.GROW_FROM, p.scale(0, 1_000), 1e-6f)
        assertEquals(0f, p.alpha(0, 1_000), 1e-6f)
        assertTrue("moving while it grows", p.anyMoving(1_030))
        assertTrue(p.scale(0, 1_035) > TouchPills.GROW_FROM)
        assertEquals(1f, p.scale(0, 1_000 + TouchPills.GROW_MS.toLong()), 1e-6f)
        assertEquals(1f, p.alpha(0, 1_000 + TouchPills.GROW_MS.toLong()), 1e-6f)
        assertFalse(p.anyMoving(1_000 + TouchPills.GROW_MS.toLong()))
    }

    @Test
    fun aFadingPillShrinksABit() {
        val p = TouchPills()
        p.down(0, 5, 0f, 0f, 1_000)
        p.up(0, 2_000)
        assertEquals(1f, p.scale(0, 2_000), 1e-6f)
        val half = p.scale(0, 2_000 + (TouchPills.FADE_OUT_MS / 2).toLong())
        assertEquals(TouchPills.SHRINK_TO + (1f - TouchPills.SHRINK_TO) / 2f, half, 1e-3f)
    }

    @Test
    fun atAnimatorScaleZeroThePillIsWholeAtOnce() {
        val p = TouchPills()
        p.timeScale = 0f
        p.down(0, 5, 0f, 0f, 1_000)
        assertEquals(1f, p.scale(0, 1_000), 0f)
    }
}
