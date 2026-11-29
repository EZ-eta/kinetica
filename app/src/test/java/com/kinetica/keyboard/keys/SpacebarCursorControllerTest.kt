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

package com.kinetica.keyboard.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The spacebar slide's travel-to-steps arithmetic, and the two settings over it.
 *
 * Pure because the controller is: it takes x positions and emits steps, and knows nothing
 * about the editor. Density is 1 throughout so dp and px coincide and the numbers in each
 * test are the dp the finger travelled.
 */
class SpacebarCursorControllerTest {

    private class Recorder {
        val steps = ArrayList<Pair<Int, Boolean>>()
        val controller = SpacebarCursorController(1f) { dir, byWord -> steps.add(dir to byWord) }
        val directions: List<Int> get() = steps.map { it.first }
    }

    @Test
    fun aShortTouchIsStillASpace() {
        val r = Recorder()
        r.controller.onDown(100f)
        r.controller.onMove(104f)
        assertEquals(
            "under the enter threshold it stays a tap",
            SpacebarCursorController.Lift.SPACE,
            r.controller.onUp(),
        )
        assertEquals(emptyList<Int>(), r.directions)
    }

    @Test
    fun theDefaultStepIsUnchanged() {
        // 20dp per step from a moving anchor set where cursor mode armed, i.e. at +8.
        val r = Recorder()
        r.controller.onDown(0f)
        r.controller.onMove(8f)
        r.controller.onMove(48f)
        assertEquals(
            "cursor mode is not a tap",
            SpacebarCursorController.Lift.SLIDE,
            r.controller.onUp(),
        )
        assertEquals(listOf(1, 1), r.directions)
    }

    @Test
    fun aShorterStepMovesFurtherForTheSameTravel() {
        // The request: "make the scroll sensitivity adjustable so it moves faster".
        val r = Recorder()
        r.controller.stepDp = 10f
        r.controller.onDown(0f)
        r.controller.onMove(8f)
        r.controller.onMove(48f)
        assertEquals(listOf(1, 1, 1, 1), r.directions)
    }

    @Test
    fun aLongerStepMovesLess() {
        val r = Recorder()
        r.controller.stepDp = 40f
        r.controller.onDown(0f)
        r.controller.onMove(8f)
        r.controller.onMove(48f)
        assertEquals(listOf(1), r.directions)
    }

    @Test
    fun theStepCannotUndercutTheThresholdThatArmsCursorMode() {
        // A step shorter than the 8dp that enters cursor mode would fire on the sample that
        // armed it, so the first movement would jump two.
        val r = Recorder()
        r.controller.stepDp = 1f
        assertEquals(SpacebarCursorController.ENTER_SLIDE_DP, r.controller.effectiveStepDp())
        r.controller.stepDp = 500f
        assertEquals(SpacebarCursorController.MAX_STEP_DP, r.controller.effectiveStepDp())
    }

    @Test
    fun slidingBackTheOtherWayReverses() {
        val r = Recorder()
        r.controller.onDown(100f)
        r.controller.onMove(92f)
        r.controller.onMove(52f)
        assertEquals(listOf(-1, -1), r.directions)
        r.controller.onMove(92f)
        assertEquals(listOf(-1, -1, 1, 1), r.directions)
    }

    @Test
    fun theGranularityIsCarriedOutToTheListener() {
        // The controller does not know what a word is; the service does, so the flag is passed
        // out and the arithmetic stays indifferent to it.
        val r = Recorder()
        r.controller.wordMode = true
        r.controller.onDown(0f)
        r.controller.onMove(8f)
        r.controller.onMove(28f)
        assertEquals(listOf(1 to true), r.steps)
    }

    @Test
    fun charactersRemainTheDefault() {
        val r = Recorder()
        r.controller.onDown(0f)
        r.controller.onMove(8f)
        r.controller.onMove(28f)
        assertEquals(listOf(1 to false), r.steps)
    }

    // The spaceless space: the left 30% of the key ends the word and writes no
    // space. The key here is 100 wide from x=0, so the zone is x < 30.

    @Test
    fun theZoneIsInertUntilItIsTurnedOn() {
        val r = Recorder()
        r.controller.onDown(10f, 0f, 100f)
        assertEquals(SpacebarCursorController.Lift.SPACE, r.controller.onUp())
    }

    @Test
    fun aTapInTheLeftThirdIsASpacelessSpace() {
        val r = Recorder()
        r.controller.spacelessZone = true
        r.controller.onDown(10f, 0f, 100f)
        assertEquals(SpacebarCursorController.Lift.SPACELESS, r.controller.onUp())
    }

    @Test
    fun aTapPastTheZoneIsAnOrdinarySpace() {
        val r = Recorder()
        r.controller.spacelessZone = true
        r.controller.onDown(50f, 0f, 100f)
        assertEquals(SpacebarCursorController.Lift.SPACE, r.controller.onUp())
    }

    @Test
    fun theSlideWinsOverTheZoneItStartedIn() {
        // A slide moves the cursor, so it may not also end a word.
        val r = Recorder()
        r.controller.spacelessZone = true
        r.controller.onDown(10f, 0f, 100f)
        r.controller.onMove(18f)
        r.controller.onMove(58f)
        assertEquals(SpacebarCursorController.Lift.SLIDE, r.controller.onUp())
        assertEquals(listOf(1, 1), r.directions)
    }

    @Test
    fun aCallerThatDoesNotKnowTheKeyRectNeverArmsTheZone() {
        // The default arguments, as passed by a caller that knows no key rect.
        val r = Recorder()
        r.controller.spacelessZone = true
        r.controller.onDown(10f)
        assertEquals(SpacebarCursorController.Lift.SPACE, r.controller.onUp())
    }

    // ---- The double-space window ------------------------------------------------

    private fun tapper(): SpacebarCursorController =
        SpacebarCursorController(density = 1f) { _, _ -> }.apply { doubleSpacePeriod = true }

    @Test
    fun twoTapsInsideTheWindowAreASentenceEnd() {
        val c = tapper()
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.SPACE, c.onUp(1_000L))
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.DOUBLE, c.onUp(1_200L))
    }

    @Test
    fun aSlowSecondTapIsJustASpace() {
        val c = tapper()
        c.onDown(0f)
        c.onUp(1_000L)
        c.onDown(0f)
        assertEquals(
            SpacebarCursorController.Lift.SPACE,
            c.onUp(1_000L + SpacebarCursorController.DOUBLE_TAP_MS + 1),
        )
    }

    @Test
    fun theSettingOffMeansTheWindowNeverOpens() {
        // Default off: the feature is invisible until turned on.
        val c = SpacebarCursorController(density = 1f) { _, _ -> }
        c.onDown(0f)
        c.onUp(1_000L)
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.SPACE, c.onUp(1_050L))
    }

    @Test
    fun aDoubleConsumesTheWindowSoThreeTapsAreNotTwoFullStops() {
        val c = tapper()
        c.onDown(0f)
        c.onUp(1_000L)
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.DOUBLE, c.onUp(1_100L))
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.SPACE, c.onUp(1_200L))
    }

    @Test
    fun aSlideDoesNotArmTheWindow() {
        // A cursor slide wrote no space, so there is nothing for a period to replace.
        val c = tapper()
        c.onDown(0f)
        c.onMove(100f)
        assertEquals(SpacebarCursorController.Lift.SLIDE, c.onUp(1_000L))
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.SPACE, c.onUp(1_050L))
    }

    // ---- the spacebar as a chord trigger ---------------------------------------------

    @Test
    fun aTouchSpentOnAChordWritesNothingAndOpensNoWindow() {
        // Without the reset, the tap after it would read as a double space and write `. `.
        val c = tapper()
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.SPACE, c.onUp(1_000L))
        c.onDown(0f)
        c.consume()
        c.onDown(0f)
        assertEquals(SpacebarCursorController.Lift.SPACE, c.onUp(1_150L))
    }

    @Test
    fun aSlideIsWhatEndsTheTouchAsATrigger() {
        val c = tapper()
        c.onDown(0f)
        c.onMove(5f)
        assertFalse(c.sliding)
        c.onMove(40f)
        assertTrue(c.sliding)
    }

    // ---- a held shift swaps the step -------------------------------------------------

    @Test
    fun aHeldShiftSwapsTheStepAtEveryStep() {
        // Steps at +28, +48, +68, +88 (anchor armed at +8, 20 per step).
        for (words in listOf(false, true)) {
            val r = Recorder()
            r.controller.wordMode = words
            r.controller.onDown(0f)
            r.controller.onMove(8f)
            r.controller.onMove(28f)
            r.controller.flipped = true
            r.controller.onMove(48f)
            r.controller.onMove(68f)
            r.controller.flipped = false
            r.controller.onMove(88f)
            assertEquals(listOf(words, !words, !words, words), r.steps.map { it.second })
        }
    }

    @Test
    fun aBoundVerticalSwipeNeverArmsTheSlide() {
        // Up 40dp with 12dp sideways drift. With a vertical binding the drift moves no
        // cursor, so the lift can fire the shortcut; the same touch without one is a slide.
        val bound = Recorder()
        bound.controller.verticalSwipeBound = true
        bound.controller.onDown(100f, y = 200f)
        bound.controller.onMove(112f, 160f)
        assertFalse("a mostly vertical touch is no slide", bound.controller.sliding)
        assertEquals(emptyList<Int>(), bound.directions)

        val unbound = Recorder()
        unbound.controller.onDown(100f, y = 200f)
        unbound.controller.onMove(112f, 160f)
        assertTrue("without a binding the old 8dp rule holds", unbound.controller.sliding)
    }

    @Test
    fun aBoundVerticalSwipeKeepsTheSidewaysSlide() {
        val r = Recorder()
        r.controller.verticalSwipeBound = true
        r.controller.onDown(0f, y = 200f)
        r.controller.onMove(8f, 203f)
        r.controller.onMove(48f, 204f)
        assertEquals(SpacebarCursorController.Lift.SLIDE, r.controller.onUp())
        assertEquals(listOf(1, 1), r.directions)
    }
}
