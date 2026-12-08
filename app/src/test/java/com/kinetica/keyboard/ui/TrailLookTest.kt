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

import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.PrefsXml
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The trail's width and opacity (a user asked for a thinner, fainter line to read long words by)
 * and the layer that keeps joins from stacking their alpha.
 */
class TrailLookTest {

    /** At the defaults the trail is drawn as it was: 3 + 7f dp wide, the head at alpha 200. */
    @Test
    fun theDefaultsDrawAsBefore() {
        for (f in listOf(0f, 0.25f, 0.5f, 1f)) {
            assertEquals(3f + 7f * f, TrailLook.widthPx(f, TrailLook.WIDTH_DEFAULT.toFloat()), 1e-5f)
        }
        val head = TrailLook.layerAlpha(TrailLook.ALPHA_DEFAULT) * TrailLook.pieceAlpha(1f) / 255
        assertTrue("head alpha ", head in 199..201)
        assertEquals(0, TrailLook.pieceAlpha(0f))
        assertEquals(255, TrailLook.layerAlpha(100))
        assertEquals(TrailLook.layerAlpha(TrailLook.ALPHA_MIN), TrailLook.layerAlpha(0))
    }

    @Test
    fun theSlidersAreTheSettableRange() {
        val xml = PrefsXml.read()
        for ((key, range, default) in listOf(
            Triple(Prefs.TRAIL_WIDTH, TrailLook.WIDTH_MIN to TrailLook.WIDTH_MAX, TrailLook.WIDTH_DEFAULT),
            Triple(Prefs.TRAIL_ALPHA, TrailLook.ALPHA_MIN to TrailLook.ALPHA_MAX, TrailLook.ALPHA_DEFAULT),
        )) {
            for (k in listOf(key, Prefs.nightTwin(key))) {
                val row = Regex("""android:key="$k"[^>]*>""").find(xml)?.value
                requireNotNull(row) { "$k not in keyboard_prefs.xml" }
                assertTrue(row, row.contains("app:min=\"${range.first}\""))
                assertTrue(row, row.contains("android:max=\"${range.second}\""))
                assertTrue(row, row.contains("android:defaultValue=\"$default\""))
            }
        }
    }

    @Test
    fun aStoredValueOutsideTheRangeIsHeldInside() {
        val low = KeyboardConfig.from(MapPrefs(mapOf(Prefs.TRAIL_WIDTH to 0, Prefs.TRAIL_ALPHA to 0)))
        assertEquals(TrailLook.WIDTH_MIN, low.trailWidthDp)
        assertEquals(TrailLook.ALPHA_MIN, low.trailAlphaPct)
        val high = KeyboardConfig.from(MapPrefs(mapOf(Prefs.TRAIL_WIDTH to 99, Prefs.TRAIL_ALPHA to 250)))
        assertEquals(TrailLook.WIDTH_MAX, high.trailWidthDp)
        assertEquals(TrailLook.ALPHA_MAX, high.trailAlphaPct)
        val unset = KeyboardConfig.from(MapPrefs(emptyMap()))
        assertEquals(TrailLook.WIDTH_DEFAULT, unset.trailWidthDp)
        assertEquals(TrailLook.ALPHA_DEFAULT, unset.trailAlphaPct)
    }

    @Test
    fun theBoundsHoldEveryPointPadded() {
        val b = TrailBounds()
        assertFalse(b.any)
        b.include(10f, 20f)
        b.include(4f, 30f)
        b.include(8f, 25f)
        b.pad(2f)
        assertEquals(2f, b.left, 0f)
        assertEquals(18f, b.top, 0f)
        assertEquals(12f, b.right, 0f)
        assertEquals(32f, b.bottom, 0f)
        b.reset()
        assertFalse(b.any)
    }

    /**
     * The view has no JVM reach, so its lines are read: the pieces go into one layer laid at the
     * opacity, each replacing what lies under it, and the setting reaches the view.
     */
    @Test
    fun thePiecesAreDrawnOnceThroughALayer() {
        val renderer = source("ui/TrailRenderer.kt")
        val draw = renderer.substring(renderer.indexOf("    fun draw("))
        val body = draw.substring(0, draw.indexOf("\n    }\n"))
        assertTrue(body.contains("canvas.saveLayerAlpha(layerRect, layerAlpha)"))
        assertTrue(body.indexOf("drawPieces(canvas, now)") > body.indexOf("saveLayerAlpha"))
        assertTrue(body.contains("canvas.restoreToCount(saved)"))
        assertEquals("both paints replace", 2, Regex("xfermode = PorterDuffXfermode\\(PorterDuff.Mode.SRC\\)").findAll(renderer).count())
        assertTrue(renderer.contains("Color.HSVToColor(TrailLook.pieceAlpha(f), hsv)"))
        val views = source("ime/KeyboardViews.kt")
        assertTrue(views.contains("kv.trailWidthDp = ime.config.trailWidthDp"))
        assertTrue(views.contains("kv.trailAlphaPct = ime.config.trailAlphaPct"))
    }

    private fun source(file: String): String {
        val rel = "src/main/java/com/kinetica/keyboard/$file"
        val direct = Paths.get(rel)
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/$rel")
        assumeTrue("$file not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }
}
