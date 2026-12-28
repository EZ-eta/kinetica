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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The navigation bar's colour, set on the IME window, which has no JVM reach: the source is read.
 * The colour rule is [BarShade]'s, pinned in [BarShadeTest]. Every surface draws one palette,
 * [com.kinetica.keyboard.settings.KeyboardConfig.theme], so the exact board reaches them all.
 */
class NavBarSourceTest {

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
    fun theBarTakesTheImagesEdgeOverTheBackground() {
        val views = source("ime/KeyboardViews.kt")
        val paint = body(views, "private fun applyNavigationBarColor(")
        assertTrue(paint.contains("val edge = if (backdrop.bitmap != null && !paneShown()) ime.containerView?.backdropEdge else null"))
        assertTrue(paint.contains("BarShade.of(theme.background, edge, BackdropFit.alpha255(ime.config.backdropAlphaPct))"))
        assertTrue(paint.contains("w.navigationBarColor = color"))
        assertTrue("icon contrast reads the bar, not the theme", paint.contains("Hsv.luminance(color) > 0.5"))
        // The image arrives late and the crop follows the height: the container calls back.
        assertTrue(views.contains("ime.containerView?.onBackdropEdge = { applyNavigationBarColor() }"))
        val container = source("ui/InputContainerView.kt")
        assertTrue(body(container, "private fun fitBackdrop(").contains("return setBackdropEdge(sampleEdge(b, backdropSrc))"))
        assertTrue(body(container, "fun setBackdrop(").contains("if (!fitBackdrop()) onBackdropEdge?.invoke()"))
    }

    /** An emoji or kaomoji pane is opaque: the image it covers no longer meets the bar. */
    @Test
    fun aPaneOverTheImageTakesTheBarToItsOwnBackground() {
        val views = source("ime/KeyboardViews.kt")
        for (open in listOf("fun openEmojiPicker(", "fun openKaomojiPane(")) {
            val b = body(views, open)
            assertTrue(open, b.indexOf("applyNavigationBarColor()") > b.indexOf("container.showEmojiPicker("))
        }
        val close = body(views, "fun closeEmojiPicker(")
        val read = close.indexOf("val shown = paneShown()")
        assertTrue(close, read in 0 until close.indexOf("hideEmojiPicker("))
        assertTrue(close, close.indexOf("if (shown) applyNavigationBarColor()") > close.lastIndexOf("hideEmojiPicker("))
        assertTrue(source("ui/EmojiPickerView.kt").contains("setBackgroundColor(theme.background)"))
    }

    @Test
    fun everySurfaceResolvesThePaletteThroughTheConfig() {
        val callers = listOf(
            "ime/KeyboardViews.kt", "ime/ClipKeeper.kt", "ime/AutofillPills.kt", "ime/EmojiSearchMode.kt",
            "onboarding/TutorActivity.kt",
        )
        for (rel in callers) {
            assertTrue("$rel resolves a palette of its own", !source(rel).contains("KeyboardTheme.resolve("))
        }
        // The own text colour rides on the one palette, after the shade.
        assertTrue(source("settings/KeyboardConfig.kt").contains(".withSpecialShade(keySpecialShade)\n            .withText(keyTextColor)"))
        // The look preview alone resolves directly: it shows values not yet saved.
        val fragment = source("settings/KeyboardPrefsFragment.kt")
        assertEquals(1, Regex("""KeyboardTheme\.resolve\(""").findAll(fragment).count())
    }
}
