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

import com.kinetica.keyboard.engine.KineticaConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The keyboard height bounds. [minNeverExceedsMax] matters most: an inverted range fed to
 * `coerceIn` throws and kills the app process the moment the keyboard opens.
 */
class KeyboardHeightsTest {

    // Pixel 7: 1080x2400 at density 2.625.
    private val phoneH = 2400
    private val phoneD = 2.625f

    // An unfolded foldable, held wide: short in pixels, so the dp floor is what
    // binds there. This is the reporter's shape.
    private val foldH = 1840
    private val foldD = 2.625f

    @Test
    fun minNeverExceedsMax() {
        // Swept over every screen height and density a real device or a
        // split-screen window can present, including absurdly short ones.
        for (h in listOf(0, 100, 320, 480, 640, 800, 1080, 1600, 1840, 2400, 3200)) {
            for (d in listOf(1f, 1.5f, 2f, 2.625f, 3.5f, 4f)) {
                val min = KeyboardHeights.minPx(h, d)
                val max = KeyboardHeights.maxPx(h)
                assertTrue("min $min > max $max at h=$h d=$d", min <= max)
                // The range coerceIn receives must contain its result.
                for (pct in Prefs.MIN_HEIGHT_PCT..Prefs.MAX_HEIGHT_PCT) {
                    val px = KeyboardHeights.targetPx(h, d, pct)
                    assertTrue("target $px outside [$min,$max] at h=$h d=$d pct=$pct",
                        px in min..max)
                }
            }
        }
    }

    @Test
    fun theFloorIsTheLARGERofTwoAndEitherCanBind() {
        // On a tall phone the dp floor decides: 96dp * 2.625 = 252px against
        // 10% of 2400 = 240px.
        assertEquals(252, KeyboardHeights.minPx(phoneH, phoneD))
        // On the shorter foldable display it decides by more: 252 against 184.
        assertEquals(252, KeyboardHeights.minPx(foldH, foldD))
        // At density 1 the percentage takes over: 96px against 240px.
        assertEquals(240, KeyboardHeights.minPx(phoneH, 1f))
    }

    @Test
    fun theFloorFellWhereTheReportSaidItWasStuck() {
        // The report: 25% was still too tall on a device where a 180dp floor bound. On that
        // geometry the reachable minimum must now be far lower.
        val nowPct = 100f * KeyboardHeights.minPx(foldH, foldD) / foldH
        assertTrue("floor is $nowPct% of screen", nowPct < 15f)
        val oldFloorPx = minOf(
            maxOf((180f * foldD).toInt(), foldH * 25 / 100),
            KeyboardHeights.maxPx(foldH),
        )
        assertTrue(
            "floor must have dropped from $oldFloorPx to ${KeyboardHeights.minPx(foldH, foldD)}",
            KeyboardHeights.minPx(foldH, foldD) < oldFloorPx,
        )
    }

    @Test
    fun theDpFloorKeepsARowAboveTheTapDisplacementTolerance() {
        // Why 96dp and not a rounder number: four rows of 24dp, and 24dp is twice
        // TAP_MAX_DISP_DP, so a tap starting on a key centre reaches its row edge
        // and no further. Below that a legal tap can leave the row it began in.
        val rowDp = KeyboardHeights.MIN_KEYBOARD_DP / 4f
        assertEquals(2f * KineticaConstants.TAP_MAX_DISP_DP, rowDp, 1e-4f)
    }

    @Test
    fun targetHonoursThePercentageBetweenTheBounds() {
        // 35% of 2400 = 840, comfortably inside [252, 1200].
        assertEquals(840, KeyboardHeights.targetPx(phoneH, phoneD, 35))
        // Below the floor it clamps up, above the ceiling it clamps down.
        assertEquals(252, KeyboardHeights.targetPx(phoneH, phoneD, 10))
        assertEquals(1200, KeyboardHeights.targetPx(phoneH, phoneD, 50))
    }

    @Test
    fun pctForIsTheInverseAndStaysInsideTheSliderRange() {
        assertEquals(35, KeyboardHeights.pctFor(840, phoneH))
        assertEquals(Prefs.MIN_HEIGHT_PCT, KeyboardHeights.pctFor(1, phoneH))
        assertEquals(Prefs.MAX_HEIGHT_PCT, KeyboardHeights.pctFor(phoneH, phoneH))
        // A zero-height screen is a rotation race, not a reason to divide by it.
        assertEquals(Prefs.DEFAULT_HEIGHT_PCT, KeyboardHeights.pctFor(500, 0))
    }

    // ---------------------------------------------------------- handle height

    @Test
    fun anUpgradeKeepsTheHandleTheUserAlreadyHad() {
        // Nothing written yet: the pre-1.0.4 switch decides, both ways.
        assertEquals(KeyboardHeights.MAX_HANDLE_DP, KeyboardHeights.handleDp(null, legacyHandleOn = true))
        assertEquals(0, KeyboardHeights.handleDp(null, legacyHandleOn = false))
    }

    @Test
    fun aWrittenHeightOverridesTheOldSwitch() {
        assertEquals(8, KeyboardHeights.handleDp(8, legacyHandleOn = false))
        assertEquals(8, KeyboardHeights.handleDp(8, legacyHandleOn = true))
    }

    @Test
    fun zeroIsTheOffStateAndIsReachable() {
        assertEquals(0, KeyboardHeights.handleDp(0, legacyHandleOn = true))
    }

    @Test
    fun theHeightIsHeldInsideItsBounds() {
        assertEquals(0, KeyboardHeights.handleDp(-5, legacyHandleOn = true))
        assertEquals(KeyboardHeights.MAX_HANDLE_DP, KeyboardHeights.handleDp(999, legacyHandleOn = false))
    }

    @Test
    fun theNumbersRowGrowsTheBoardAndTheSettingKeepsMeaningTheLetters() {
        // The service and the size preview share this arithmetic.
        assertEquals(1000, KeyboardHeights.boardPx(800, numberRow = true))
        assertEquals(800, KeyboardHeights.boardPx(800, numberRow = false))
        assertEquals(800, KeyboardHeights.letterPx(1000, numberRow = true))
        assertEquals(1000, KeyboardHeights.letterPx(1000, numberRow = false))
    }

    @Test
    fun theBarIsTallerOnlyWithRecentWords() {
        assertEquals(44f, KeyboardHeights.barDp(44, recentWords = false), 0f)
        assertEquals(66f, KeyboardHeights.barDp(44, recentWords = true), 0f)
    }

    @Test
    fun theEmojiSearchPanelIsABarRowAndAnEmojiRow() {
        // Taller than the bar, as asked, and from the one-row setting: recent words do not grow it.
        assertEquals(44f + KeyboardHeights.EMOJI_SEARCH_ROW_DP, KeyboardHeights.emojiSearchDp(44), 0f)
        assertTrue(KeyboardHeights.emojiSearchDp(44) > KeyboardHeights.barDp(44, recentWords = true))
    }

    /** Every bar the slider reaches gives a pill inside the bar, 24 to 48 dp, never an inverted range. */
    @Test
    fun anAutofillPillFitsEveryBarTheSliderReaches() {
        for (bar in 24..72) {
            val dp = KeyboardHeights.autofillPillDp(bar)
            assertTrue("bar $bar pill $dp", dp <= bar)
            assertTrue("bar $bar pill $dp", dp >= KeyboardHeights.AUTOFILL_PILL_MIN_DP)
            assertTrue("bar $bar pill $dp", dp <= KeyboardHeights.AUTOFILL_PILL_MAX_DP)
        }
        // The default bar leaves a gap above and below; the tallest is held at the touch target.
        assertEquals(36f, KeyboardHeights.autofillPillDp(44), 0f)
        assertEquals(24f, KeyboardHeights.autofillPillDp(24), 0f)
        assertEquals(48f, KeyboardHeights.autofillPillDp(72), 0f)
    }

    @Test
    fun aPillsWidthRangeNeverInverts() {
        val phone = KeyboardHeights.autofillPillPx(44, 1080, phoneD)
        assertEquals((48 * phoneD).toInt(), phone.minWidth)
        assertEquals(1080 - 2 * (4 * phoneD).toInt(), phone.maxWidth)
        assertEquals((36 * phoneD).toInt(), phone.height)
        // A split-screen sliver narrower than one pill: the range holds at the minimum.
        val sliver = KeyboardHeights.autofillPillPx(44, 100, phoneD)
        assertTrue(sliver.maxWidth >= sliver.minWidth)
    }
}
