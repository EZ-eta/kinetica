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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Each key's line colour is drawn by the view, which has no JVM reach: the source is read. The
 * colour rule is [KeyBorder.colorAt]'s, pinned in [KeyBorderTest].
 */
class BorderSourceTest {

    private fun source(rel: String): String {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/$rel")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/$rel")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun body(text: String, head: String): String {
        val from = text.indexOf(head)
        assertTrue("$head not found", from >= 0)
        return text.substring(from, text.indexOf("\n    }\n", from))
    }

    @Test
    fun everyKeyLineTakesItsOwnColourUnderTheStyle() {
        val view = source("ui/KeyboardView.kt")
        assertTrue(body(view, "private fun renderStaticLayer(").contains("borderColorOf(i, 0f)"))
        assertTrue(body(view, "private fun drawKey(").contains("drawBorder(c, inset, borderColor)"))
        assertTrue(body(view, "private fun drawPressed(").contains("drawBorder(canvas, inset, borderColorOf(idx))"))
        assertTrue(body(view, "private fun drawRisen(").contains("val line = borderColorOf(idx)"))
        assertTrue(body(view, "private fun drawBorder(").contains("borderPaint.color = color"))
        assertTrue(body(view, "private fun borderColorOf(").contains("KeyBorder.colorAt(keyBorderStyle"))
        // The span is every key's, so a split's halves share one run of colour.
        val place = body(view, "private fun placeBorderColors(")
        assertTrue(place.contains("left = minOf(left, keyInsets[i].left)"))
        assertTrue(place.contains("right = maxOf(right, keyInsets[i].right)"))
        assertTrue(body(view, "private fun rebuild(").contains("placeBorderColors(l)"))
        // The preview draws the same rule across its row.
        assertTrue(source("ui/ThemePreviewView.kt").contains("KeyBorder.colorAt(keyBorderStyle, across,"))
        val views = source("ime/KeyboardViews.kt")
        assertTrue(views.contains("kv.keyBorderStyle = ime.config.keyBorderStyle"))
        assertTrue(views.contains("kv.keyBorderColor2 = ime.config.keyBorderColor2"))
    }
}
