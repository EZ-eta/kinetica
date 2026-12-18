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
 * The shared rainbow's wiring in the renderer, which has no JVM reach (Canvas, Paint): the source
 * is read. The rule itself is [SharedHue]'s, pinned in [TrailHueTest].
 */
class SharedRainbowSourceTest {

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

    private val renderer by lazy { source("ui/TrailRenderer.kt") }

    @Test
    fun aDriftingSharedHueLaysNoExtraPoints() {
        // The frame cost stays rainbow's: the hue moves every sample, the point count does not.
        val add = body(renderer, "fun addPoint(")
        assertTrue(add.contains("sampling.lays(i, t, forceNextPoint[i], shared || last?.hue == hue"))
        assertTrue(add.contains("sharedHue.move(i, x, y, forceNextPoint[i], pxPerKw)"))
        assertTrue("the moved end takes the hue", add.contains("if (shared) last.hue = hue"))
    }

    @Test
    fun aTapStepsTheSharedHue() {
        assertTrue(body(renderer, "fun addDot(").contains("if (shared) sharedHue.tap(i)"))
    }

    @Test
    fun keysDoNotStepTheSharedHue() {
        assertTrue(body(renderer, "fun bumpHue(").contains("if (shared) return"))
    }

    @Test
    fun theSettingReachesTheView() {
        assertTrue(source("ime/KeyboardViews.kt").contains("kv.trailShared = ime.config.trailColorMode == \"shared\""))
    }
}
