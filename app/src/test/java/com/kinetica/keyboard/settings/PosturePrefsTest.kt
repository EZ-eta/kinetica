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

import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A large screen's first visit copies its nearest posture's layout and sizes, once; the outer
 * screen's keys are never written.
 */
class PosturePrefsTest {

    /** A phone upgraded with its own portrait and landscape values. */
    private fun upgraded(): EditablePrefs = EditablePrefs(
        mapOf(
            Prefs.KEYBOARD_HEIGHT_PCT to 31, Prefs.KEYBOARD_HEIGHT_PCT_LANDSCAPE to 42,
            Prefs.LAYOUT_MODE to "one_handed", Prefs.landscapeTwin(Prefs.LAYOUT_MODE) to "full",
            Prefs.LANDSCAPE_ARRANGEMENT to "centered", Prefs.LANDSCAPE_SPLIT_GAP_PCT to 22,
            Prefs.SIDE_PAD_DP to 6, Prefs.landscapeTwin(Prefs.SIDE_PAD_DP) to 14,
            Prefs.SUGGESTION_BAR_DP to 40, Prefs.landscapeTwin(Prefs.SUGGESTION_BAR_DP) to 30,
        ),
    )

    private fun EditablePrefs.at(key: String, posture: Posture): Any? = values[Prefs.postureKey(key, posture)]

    @Test
    fun aSquareScreenUprightStartsFromLandscape() {
        val p = upgraded()
        assertEquals(Posture.OUTER_SIDEWAYS, PosturePrefs.visit(p, Posture.INNER_UPRIGHT, landscapeTreated = true))
        assertEquals(42, p.at(Prefs.KEYBOARD_HEIGHT_PCT, Posture.INNER_UPRIGHT))
        assertEquals("full", p.at(Prefs.LAYOUT_MODE, Posture.INNER_UPRIGHT))
        assertEquals(14, p.at(Prefs.SIDE_PAD_DP, Posture.INNER_UPRIGHT))
        assertEquals(30, p.at(Prefs.SUGGESTION_BAR_DP, Posture.INNER_UPRIGHT))
        assertEquals("centered", p.at(Prefs.LANDSCAPE_ARRANGEMENT, Posture.INNER_UPRIGHT))
        assertEquals(true, p.values[Prefs.postureSeenKey(Posture.INNER_UPRIGHT)])
    }

    @Test
    fun aTallTabletUprightStartsFromPortraitWithLandscapesArrangement() {
        val p = upgraded()
        assertEquals(Posture.OUTER_UPRIGHT, PosturePrefs.visit(p, Posture.INNER_UPRIGHT, landscapeTreated = false))
        assertEquals(31, p.at(Prefs.KEYBOARD_HEIGHT_PCT, Posture.INNER_UPRIGHT))
        assertEquals("one_handed", p.at(Prefs.LAYOUT_MODE, Posture.INNER_UPRIGHT))
        assertEquals(6, p.at(Prefs.SIDE_PAD_DP, Posture.INNER_UPRIGHT))
        // Upright the outer screen never arranges: its arrangement is the sideways one.
        assertEquals("centered", p.at(Prefs.LANDSCAPE_ARRANGEMENT, Posture.INNER_UPRIGHT))
        assertEquals(22, p.at(Prefs.LANDSCAPE_SPLIT_GAP_PCT, Posture.INNER_UPRIGHT))
    }

    @Test
    fun theSecondWayUpCopiesTheFirst() {
        val p = upgraded()
        PosturePrefs.visit(p, Posture.INNER_UPRIGHT, landscapeTreated = true)
        p.edit().putInt(Prefs.postureKey(Prefs.SIDE_PAD_DP, Posture.INNER_UPRIGHT), 9).apply()
        assertEquals(Posture.INNER_UPRIGHT, PosturePrefs.visit(p, Posture.INNER_SIDEWAYS, landscapeTreated = true))
        assertEquals(9, p.at(Prefs.SIDE_PAD_DP, Posture.INNER_SIDEWAYS))
    }

    @Test
    fun aDefaultIsWrittenWhenItIsNotTheTargets() {
        // Nothing stored: a square screen upright still reads landscape's 45, not portrait's 35.
        val p = EditablePrefs()
        PosturePrefs.visit(p, Posture.INNER_UPRIGHT, landscapeTreated = true)
        assertEquals(Prefs.DEFAULT_HEIGHT_PCT_LANDSCAPE, p.at(Prefs.KEYBOARD_HEIGHT_PCT, Posture.INNER_UPRIGHT))
        for (k in Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS) {
            assertTrue("$k written", Prefs.postureKey(k, Posture.INNER_UPRIGHT) in p.values)
        }
    }

    @Test
    fun aSecondVisitWritesNothingAndTheOuterKeysAreNeverWritten() {
        val p = upgraded()
        val before = HashMap(p.values)
        PosturePrefs.visit(p, Posture.INNER_SIDEWAYS, landscapeTreated = true)
        for ((k, v) in before) assertEquals(k, v, p.values[k])
        p.edit().putInt(Prefs.postureKey(Prefs.SIDE_PAD_DP, Posture.INNER_SIDEWAYS), 3).apply()
        val after = HashMap(p.values)
        assertNull(PosturePrefs.visit(p, Posture.INNER_SIDEWAYS, landscapeTreated = true))
        assertNull(PosturePrefs.visit(p, Posture.OUTER_UPRIGHT, landscapeTreated = false))
        assertNull(PosturePrefs.visit(p, Posture.OUTER_SIDEWAYS, landscapeTreated = true))
        assertEquals(after, HashMap(p.values))
    }

    @Test
    fun inflatedDefaultsDoNotCountAsAVisit() {
        // Settings opened on the outer screen store the large screen's XML defaults; no marker.
        val p = upgraded()
        p.edit().putInt(Prefs.postureKey(Prefs.KEYBOARD_HEIGHT_PCT, Posture.INNER_SIDEWAYS), 45).apply()
        PosturePrefs.visit(p, Posture.INNER_SIDEWAYS, landscapeTreated = true)
        assertEquals(42, p.at(Prefs.KEYBOARD_HEIGHT_PCT, Posture.INNER_SIDEWAYS))
    }

    @Test
    fun eachPostureReadsItsOwnLayoutAndSizes() {
        val p = upgraded()
        PosturePrefs.visit(p, Posture.INNER_UPRIGHT, landscapeTreated = false)
        p.edit().putString(Prefs.postureKey(Prefs.LAYOUT_MODE, Posture.INNER_UPRIGHT), "split")
            .putInt(Prefs.postureKey(Prefs.KEYBOARD_HEIGHT_PCT, Posture.INNER_UPRIGHT), 27).apply()
        val inner = KeyboardConfig.from(p, Posture.INNER_UPRIGHT, landscape = false)
        val outer = KeyboardConfig.from(p, Posture.OUTER_UPRIGHT, landscape = false)
        val sideways = KeyboardConfig.from(p, Posture.OUTER_SIDEWAYS, landscape = true)
        assertEquals(LayoutMode.SPLIT, inner.layoutMode)
        assertEquals(27, inner.heightPct)
        assertEquals(LayoutMode.ONE_HANDED, outer.layoutMode)
        assertEquals(31, outer.heightPct)
        assertEquals(LayoutMode.FULL, sideways.layoutMode)
        assertEquals(42, sideways.heightPct)
    }

    @Test
    fun landscapeHeightNeverFallsBackToPortraits() {
        val p = EditablePrefs(mapOf(Prefs.KEYBOARD_HEIGHT_PCT to 20))
        assertEquals(Prefs.DEFAULT_HEIGHT_PCT_LANDSCAPE, KeyboardConfig.from(p, landscape = true).heightPct)
        assertEquals(20, KeyboardConfig.from(p, landscape = false).heightPct)
    }
}
