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

import com.kinetica.keyboard.layout.Posture
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Each posture draws its own cut of the background image; a large screen falls back to what it drew before. */
class BackdropCutsTest {

    private val portrait = "0.1,0.0,0.9,1.0"
    private val landscape = "0.0,0.3,1.0,0.7"
    private val inner = "0.2,0.2,0.8,0.8"

    @Test
    fun eachPostureDrawsItsOwnCut() {
        assertEquals(Prefs.BACKDROP_CROPS, Posture.values().map(Prefs::backdropCropKey))
        val look = MapPrefs(mapOf(Prefs.BACKDROP_CROP to portrait, Prefs.BACKDROP_CROP_LANDSCAPE to landscape, Prefs.BACKDROP_CROP_INNER to inner))
        assertEquals(portrait, BackdropCuts.of(look, Posture.OUTER_UPRIGHT, landscape = false))
        assertEquals(landscape, BackdropCuts.of(look, Posture.OUTER_SIDEWAYS, landscape = true))
        // A large screen upright read as landscape by the square rule drew the landscape cut, from the
        // long edge; its own cut, once framed, is its keyboard's shape.
        assertEquals(inner, BackdropCuts.of(look, Posture.INNER_UPRIGHT, landscape = true))
        assertEquals(KeyboardConfig.from(look, Posture.INNER_UPRIGHT, landscape = true).backdropCrop, inner)
    }

    @Test
    fun aLargeScreenWithNoCutDrawsWhatItDrewBefore() {
        val look = MapPrefs(mapOf(Prefs.BACKDROP_CROP to portrait, Prefs.BACKDROP_CROP_LANDSCAPE to landscape))
        assertEquals(portrait, BackdropCuts.of(look, Posture.INNER_UPRIGHT, landscape = false))
        assertEquals(landscape, BackdropCuts.of(look, Posture.INNER_UPRIGHT, landscape = true))
        assertEquals(landscape, BackdropCuts.of(look, Posture.INNER_SIDEWAYS, landscape = true))
        // The outer screen never borrows the large screen's.
        val only = MapPrefs(mapOf(Prefs.BACKDROP_CROP_INNER_LANDSCAPE to inner))
        assertEquals("", BackdropCuts.of(only, Posture.OUTER_SIDEWAYS, landscape = true))
        assertEquals("", BackdropCuts.of(MapPrefs(emptyMap()), Posture.INNER_SIDEWAYS, landscape = true))
    }

    /** The crop screen has no JVM reach: it saves the screen in hand's two cuts and opens on the drawn one. */
    @Test
    fun theCropScreenFramesOnlyTheScreenInHand() {
        val rel = "src/main/java/com/kinetica/keyboard/settings/BackdropCropActivity.kt"
        val p: Path = Paths.get(rel).takeIf { Files.exists(it) } ?: Paths.get("app/$rel")
        assumeTrue(Files.exists(p))
        val src = Files.newBufferedReader(p).use { it.readText() }
        val save = src.substringAfter("private fun save(").substringBefore("private fun keyboardAspect(")
        assertTrue(save.contains("Prefs.backdropCropKey(Posture.of(inner, sideways = i == LANDSCAPE))"))
        assertTrue(src.contains("BackdropCuts.of("))
        assertFalse(Regex("""Prefs\.BACKDROP_CROP(_LANDSCAPE)?\b""").containsMatchIn(src))
        // The backup carries all four and a restore writes or drops all four.
        val run = Files.newBufferedReader(p.resolveSibling("BackupRun.kt")).use { it.readText() }
        assertTrue(run.contains("Backup.Backdrop(it, cuts[0], cuts[1], cuts[2], cuts[3])"))
        assertTrue(run.contains("for ((key, cut) in Prefs.BACKDROP_CROPS.zip(b.cuts))"))
    }
}
