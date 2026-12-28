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

import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.settings.SizeRowRules.Reason
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A Size and layout row is disabled exactly when the code that reads its value skips it. */
class SizeRowRulesTest {

    private val live = SizeRowRules.Reading(
        layoutMode = LayoutMode.FULL, arrangement = LandscapeArrangement.SPLIT, arrangementApplies = true,
        spacelessSpace = true, recentWords = true, wordDropdowns = false,
    )

    private fun gap(r: SizeRowRules.Reading) = SizeRowRules.reason(Prefs.LANDSCAPE_SPLIT_GAP_PCT, r)
    private fun keys(r: SizeRowRules.Reading) = SizeRowRules.reason(Prefs.LANDSCAPE_ARRANGEMENT, r)

    @Test
    fun splitGapActsOnlyUnderFullWidthAndSplitToTheEdges() {
        assertNull(gap(live))
        // The tablet report: Layout mode Split has its own fixed gap.
        assertEquals(Reason.LAYOUT_NOT_FULL, gap(live.copy(layoutMode = LayoutMode.SPLIT)))
        for (mode in LayoutMode.values().filter { it != LayoutMode.FULL }) {
            assertEquals(mode.name, Reason.LAYOUT_NOT_FULL, gap(live.copy(layoutMode = mode)))
        }
        assertEquals(Reason.KEYS_NOT_SPLIT, gap(live.copy(arrangement = LandscapeArrangement.CENTERED)))
        assertEquals(Reason.KEYS_NOT_SPLIT, gap(live.copy(arrangement = LandscapeArrangement.STRETCH)))
    }

    @Test
    fun keysActOnlyUnderFullWidth() {
        assertNull(keys(live))
        assertNull(keys(live.copy(arrangement = LandscapeArrangement.CENTERED)))
        assertEquals(Reason.LAYOUT_NOT_FULL, keys(live.copy(layoutMode = LayoutMode.SPLIT)))
    }

    @Test
    fun anUprightLargeScreenWithoutTheWideSwitchArrangesNothing() {
        val off = live.copy(arrangementApplies = false)
        assertEquals(Reason.WIDE_ARRANGEMENT_OFF, keys(off))
        assertEquals(Reason.WIDE_ARRANGEMENT_OFF, gap(off))
    }

    @Test
    fun spacelessWidthNeedsSpacelessSpace() {
        assertNull(SizeRowRules.reason(Prefs.SPACELESS_WIDTH_PCT, live))
        assertEquals(Reason.SPACELESS_OFF, SizeRowRules.reason(Prefs.SPACELESS_WIDTH_PCT, live.copy(spacelessSpace = false)))
    }

    @Test
    fun recentSizeNeedsTheColumns() {
        assertNull(SizeRowRules.reason(Prefs.RECENT_TEXT_PCT, live))
        assertEquals(Reason.RECENT_WORDS_OFF, SizeRowRules.reason(Prefs.RECENT_TEXT_PCT, live.copy(recentWords = false)))
        assertEquals(Reason.DROPDOWNS_ON, SizeRowRules.reason(Prefs.RECENT_TEXT_PCT, live.copy(wordDropdowns = true)))
    }

    @Test
    fun otherRowsAreNeverDisabled() {
        val dead = SizeRowRules.Reading(LayoutMode.SPLIT, LandscapeArrangement.STRETCH, false, false, false, true)
        for (key in listOf(Prefs.SIDE_PAD_DP, Prefs.HOME_ROW_SPREAD_PCT, Prefs.KEYBOARD_HEIGHT_PCT, Prefs.LAYOUT_MODE)) {
            assertNull(key, SizeRowRules.reason(key, dead))
        }
    }

    @Test
    fun rowsCoverEveryPostureTwinOnce() {
        val rows = SizeRowRules.rows()
        assertEquals(Prefs.LANDSCAPE_ARRANGEMENT to Posture.OUTER_SIDEWAYS, rows["pref_landscape_arrangement"])
        assertEquals(Prefs.LANDSCAPE_SPLIT_GAP_PCT to Posture.INNER_SIDEWAYS, rows["pref_landscape_split_gap_pct_inner_landscape"])
        assertEquals(Prefs.RECENT_TEXT_PCT to Posture.OUTER_UPRIGHT, rows["pref_recent_text_pct"])
        assertEquals(Prefs.RECENT_TEXT_PCT to Posture.INNER_SIDEWAYS, rows["pref_recent_text_pct_inner_landscape"])
        assertEquals(Prefs.SPACELESS_WIDTH_PCT to Posture.INNER_UPRIGHT, rows["pref_spaceless_width_pct_inner"])
        // Four postures for two keys, three for the two arrangement keys.
        assertEquals(4 * 2 + 3 * 2, rows.size)
        for (posture in Posture.values()) {
            assertTrue(rows.values.any { it.second == posture })
        }
        assertFalse(rows.values.any { it.first == Prefs.LANDSCAPE_ARRANGEMENT && it.second == Posture.OUTER_UPRIGHT })
    }

    @Test
    fun everyRuledRowIsInTheSettings() {
        val direct = Paths.get("src/main/res/xml/keyboard_prefs.xml")
        val p = if (Files.exists(direct)) direct else Paths.get("app/src/main/res/xml/keyboard_prefs.xml")
        assumeTrue(Files.exists(p))
        val xml = Files.newBufferedReader(p).use { it.readText() }
        for (key in SizeRowRules.rows().keys) assertTrue(key, xml.contains("android:key=\"$key\""))
    }
}
