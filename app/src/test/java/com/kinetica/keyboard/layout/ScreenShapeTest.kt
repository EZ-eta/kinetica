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

package com.kinetica.keyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** An unfolded foldable held upright reports portrait; its square screen takes landscape sizes. */
class ScreenShapeTest {

    private fun shape(w: Int, h: Int, squareToo: Boolean = true, turned: Boolean = false) =
        ScreenShape.landscape(turned, w, h, minOf(w, h), squareToo)

    @Test
    fun anUnfoldedFoldableUprightIsLandscape() {
        // Fold inner panels in dp, system bars off: 1968 x 2184 and 1812 x 2176 px.
        assertTrue(shape(737, 790))
        assertTrue(shape(690, 760))
        assertTrue(shape(673, 841))
    }

    @Test
    fun phonesAndTallTabletsStayPortrait() {
        assertFalse("Pixel 7", shape(411, 843))
        assertFalse("a fold's cover screen", shape(344, 850))
        assertFalse("16:10 tablet upright, 1.54", shape(800, 1232))
    }

    @Test
    fun theBoundariesAreTheShortSideAndTheRatio() {
        assertFalse("599 dp short side", shape(599, 700))
        assertTrue(shape(600, 700))
        assertTrue("1.3 exactly", shape(700, 910))
        assertFalse("past 1.3", shape(700, 911))
        assertEquals(130, ScreenShape.SQUARE_SCREEN_MAX_PCT)
    }

    @Test
    fun theSwitchAndTheTurnedPhone() {
        assertFalse("switch off: the phone's word", shape(737, 790, squareToo = false))
        assertTrue("a turned phone is landscape whatever the switch", shape(843, 411, squareToo = false, turned = true))
        assertFalse("sizes Android has not filled in", ScreenShape.landscape(false, 0, 0, 0, true))
    }

    @Test
    fun everyLandscapeQuestionGoesThroughOneRule() {
        // The keyboard, a drag-resize, the settings groups, the image cut and the tutor read the
        // same sizes: a screen asking the phone alone would read the other set.
        val root = listOf(Paths.get("src/main/java"), Paths.get("app/src/main/java")).firstOrNull { Files.exists(it) }
            ?: return
        val offenders = Files.walk(root).use { s ->
            s.filter { it.toString().endsWith(".kt") }
                .filter { p: Path -> !p.toString().endsWith("ScreenOrientation.kt") }
                .filter { p: Path -> Files.readAllLines(p).any { "ORIENTATION_LANDSCAPE" in it } }
                .map { it.fileName.toString() }
                .toList()
        }
        assertEquals(emptyList<String>(), offenders)
    }
}
