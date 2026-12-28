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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The suggestion bar's ornament scaling: the 44dp reference renders as it did before sizes
 * became relative, and the furniture still fits at the floor.
 */
class BarMetricsTest {

    private val densities = listOf(1f, 1.5f, 2f, 2.625f, 3f, 3.5f, 4f)

    @Test
    fun theShippedHeightIsUnchangedToThePixel() {
        // scale == 1 at the reference height, at every density, so every
        // `dp * density * scale` equals the `dp * density` it replaced.
        for (d in densities) {
            val h = BarMetrics.REFERENCE_DP * d
            assertEquals("density $d", 1f, BarMetrics.scale(h, d), 1e-6f)
            for (dp in listOf(1.2f, 1.5f, 3.2f, 3.5f, 4f, 6f, 8f)) {
                assertEquals(
                    "dp $dp at density $d",
                    dp * d, BarMetrics.ornament(dp, h, d), 1e-4f,
                )
            }
        }
    }

    @Test
    fun ornamentsShrinkWithTheBarAndGrowWithIt() {
        val d = 2.625f
        val ref = BarMetrics.REFERENCE_DP * d
        val badgeRef = BarMetrics.ornament(3.2f, ref, d)
        assertTrue(BarMetrics.ornament(3.2f, BarMetrics.MIN_DP * d, d) < badgeRef)
        assertTrue(BarMetrics.ornament(3.2f, BarMetrics.MAX_DP * d, d) > badgeRef)
        // Proportional, not merely monotone: half the bar is half the ornament.
        assertEquals(badgeRef / 2f, BarMetrics.ornament(3.2f, ref / 2f, d), 1e-4f)
    }

    @Test
    fun everyOrnamentKeepsAConstantRatioToTheWordText() {
        // The property a fixed dp size lacks: the badge is the word's own annotation, so it
        // must read at the same weight whatever the bar height.
        val d = 2.625f
        val ratios = HashMap<Float, MutableList<Float>>()
        for (dp in listOf(BarMetrics.MIN_LANDSCAPE_DP, BarMetrics.MIN_DP, 32f, BarMetrics.REFERENCE_DP, 60f, BarMetrics.MAX_DP, BarMetrics.MAX_LARGE_DP)) {
            val h = dp * d
            for (orn in listOf(1.2f, 3.2f, 4f, 6f, 8f)) {
                val r = BarMetrics.ornament(orn, h, d) / BarMetrics.textSize(h)
                ratios.getOrPut(orn) { ArrayList() }.add(r)
            }
        }
        for ((orn, rs) in ratios) {
            for (r in rs) {
                assertEquals("ornament $orn drifts against the text", rs[0], r, 1e-4f)
            }
        }
    }

    @Test
    fun theTextSliderIsTheSettableRange() {
        val xml = com.kinetica.keyboard.settings.PrefsXml.read()
        val row = Regex("""android:key="pref_bar_text_pct"[^>]*>""").find(xml)?.value
        requireNotNull(row) { "pref_bar_text_pct not in keyboard_prefs.xml" }
        assertTrue(row, row.contains("android:max=\"${BarMetrics.TEXT_PCT_MAX}\""))
        assertTrue(row, row.contains("app:min=\"${BarMetrics.TEXT_PCT_MIN}\""))
        assertTrue(row, row.contains("android:defaultValue=\"${BarMetrics.TEXT_PCT_DEFAULT}\""))
    }

    @Test
    fun theLargestTextStillClearsThePageDots() {
        val scale = BarMetrics.textScale(BarMetrics.TEXT_PCT_MAX)
        for (d in densities) {
            for (dp in listOf(BarMetrics.MIN_LANDSCAPE_DP, BarMetrics.MIN_DP, BarMetrics.REFERENCE_DP, BarMetrics.MAX_DP, BarMetrics.MAX_LARGE_DP)) {
                val h = dp * d
                val dotTop = h - BarMetrics.ornament(3.5f, h, d) - BarMetrics.ornament(1.5f, h, d)
                val textBottom = h / 2f + BarMetrics.textSize(h, scale) / 2f
                assertTrue("text reaches the dots at ${dp}dp/$d", dotTop >= textBottom - 1f)
            }
        }
        // 150 by default: large enough to read at arm's length.
        assertEquals(1.5f, BarMetrics.textScale(BarMetrics.TEXT_PCT_DEFAULT), 0f)
        assertEquals(BarMetrics.TEXT_PCT_MAX / 100f, BarMetrics.textScale(400), 0f)
        assertEquals(BarMetrics.TEXT_PCT_MIN / 100f, BarMetrics.textScale(0), 0f)
    }

    @Test
    fun theFurnitureFitsInsideTheBarAtEveryHeight() {
        // An invariant, not a regression: a fixed ornament never clipped either, so this
        // guards against a future change to the fractions.
        for (d in densities) {
            for (dp in listOf(BarMetrics.MIN_LANDSCAPE_DP, BarMetrics.MIN_DP, BarMetrics.REFERENCE_DP, BarMetrics.MAX_DP, BarMetrics.MAX_LARGE_DP)) {
                val h = dp * d
                val cy = h - BarMetrics.ornament(3.5f, h, d)
                val r = BarMetrics.ornament(1.5f, h, d)
                assertTrue("page dots clip the bottom at ${dp}dp/$d", cy + r <= h)
                val textBottom = h / 2f + BarMetrics.textSize(h) / 2f
                assertTrue("page dots reach the word at ${dp}dp/$d", cy - r >= textBottom - 1f)
                val badge = BarMetrics.ornament(3.2f, h, d) + BarMetrics.ornament(1.2f, h, d)
                assertTrue("badge taller than half the bar at ${dp}dp/$d", badge < h / 2f)
            }
        }
    }

    @Test
    fun textIsAConstantFractionOfTheBar() {
        for (dp in listOf(BarMetrics.MIN_LANDSCAPE_DP, BarMetrics.MIN_DP, BarMetrics.REFERENCE_DP, BarMetrics.MAX_DP, BarMetrics.MAX_LARGE_DP)) {
            val h = dp * 2.625f
            assertEquals(h * BarMetrics.TEXT_FRACTION, BarMetrics.textSize(h), 1e-4f)
        }
    }

    @Test
    fun degenerateHeightsDoNotProduceNonsense() {
        // A view measured at zero before first layout must not yield NaN or a
        // negative ornament that Canvas would draw as a filled quadrant.
        assertEquals(0f, BarMetrics.scale(0f, 2.625f), 1e-6f)
        assertEquals(1f, BarMetrics.scale(100f, 0f), 1e-6f)
        assertTrue(BarMetrics.ornament(3.2f, 0f, 2.625f) >= 0f)
        assertTrue(BarMetrics.textSize(0f) >= 0f)
    }

    @Test
    fun theFloorAndCeilingBracketTheDefault() {
        assertTrue(BarMetrics.MIN_DP < BarMetrics.REFERENCE_DP)
        assertTrue(BarMetrics.REFERENCE_DP < BarMetrics.MAX_DP)
        // The settings slider is authored against these; keep them in step.
        assertEquals(44f, BarMetrics.REFERENCE_DP, 1e-6f)
        assertEquals(24f, BarMetrics.MIN_DP, 1e-6f)
        assertEquals(72f, BarMetrics.MAX_DP, 1e-6f)
    }

    @Test
    fun retypeDpClampsToTheSettableRange() {
        assertEquals(BarMetrics.RETYPE_MIN_DP, BarMetrics.retypeDp(0))
        assertEquals(BarMetrics.RETYPE_MIN_DP, BarMetrics.retypeDp(BarMetrics.RETYPE_MIN_DP - 1))
        assertEquals(BarMetrics.RETYPE_MAX_DP, BarMetrics.retypeDp(9999))
        assertEquals(BarMetrics.RETYPE_MAX_DP, BarMetrics.retypeDp(BarMetrics.RETYPE_MAX_DP + 1))
        assertEquals(34, BarMetrics.retypeDp(34))
    }

    @Test
    fun theRetypeDefaultIsTheWidthTheButtonShippedAt() {
        // The slider must not change anyone's bar until they move it: the user
        // who asked for the button asked for it small.
        assertEquals(34, BarMetrics.RETYPE_DEFAULT_DP)
        assertEquals(BarMetrics.RETYPE_DEFAULT_DP, BarMetrics.retypeDp(BarMetrics.RETYPE_DEFAULT_DP))
    }

    @Test
    fun theRetypeRangeStaysInsideTheViewsOwnQuarterWidthCap() {
        // The view caps the button at a quarter of the bar regardless, so the
        // ceiling only has to be sane on a narrow phone: 72dp is under a
        // quarter of any keyboard wider than 288dp.
        assertTrue(BarMetrics.RETYPE_MAX_DP * 4 <= 288)
        assertTrue(BarMetrics.RETYPE_MIN_DP < BarMetrics.RETYPE_DEFAULT_DP)
        assertTrue(BarMetrics.RETYPE_DEFAULT_DP < BarMetrics.RETYPE_MAX_DP)
    }

    @Test
    fun theRecentColumnsHaveTheirOwnTextSize() {
        // Apart from the live words: the largest suggestion text no longer moves them.
        assertEquals(1.5f, BarMetrics.recentTextScale(BarMetrics.RECENT_PCT_DEFAULT), 0f)
        assertEquals(BarMetrics.RECENT_PCT_MAX / 100f, BarMetrics.recentTextScale(400), 0f)
        assertEquals(BarMetrics.RECENT_PCT_MIN / 100f, BarMetrics.recentTextScale(0), 0f)
        val xml = com.kinetica.keyboard.settings.PrefsXml.read()
        val row = Regex("""android:key="pref_recent_text_pct"[^>]*>""").find(xml)?.value
        requireNotNull(row) { "pref_recent_text_pct not in keyboard_prefs.xml" }
        assertTrue(row, row.contains("android:max=\"${BarMetrics.RECENT_PCT_MAX}\""))
        assertTrue(row, row.contains("app:min=\"${BarMetrics.RECENT_PCT_MIN}\""))
        assertTrue(row, row.contains("android:defaultValue=\"${BarMetrics.RECENT_PCT_DEFAULT}\""))
    }

    /**
     * Ink of the bar's default sans (Roboto): centred on its font box (ascent 0.928, descent 0.244
     * of the size), a lowercase ascender 0.75 above the baseline, a descender 0.208 below.
     * Returns the ink's top and bottom in a row of height 1.
     */
    private fun recentInk(pct: Int): Pair<Float, Float> {
        val s = BarMetrics.textSize(1f, BarMetrics.recentTextScale(pct)) * BarMetrics.RECENT_TEXT_SCALE
        val baseline = 0.5f + (0.928f - 0.244f) / 2f * s
        return (baseline - 0.75f * s) to (baseline + 0.208f * s)
    }

    @Test
    fun theLargestRecentTextKeepsItsInkInsideTheBar() {
        // A row is a third of the bar; the text is TEXT_FRACTION of it times the view's 1.25.
        val (top, bottom) = recentInk(BarMetrics.RECENT_PCT_MAX)
        assertTrue("bottom row's descenders at $bottom of a row", bottom <= 1f)
        assertTrue("top row's ascenders at $top", top >= 0f)
        // Rows one apart: a descender above clears the ascender below.
        assertTrue("rows touch: $bottom against ${1f + top}", bottom <= 1f + top)
        // The ceiling is near the edge: two steps past it the descenders leave the bar.
        val past = (BarMetrics.textSize(1f, (BarMetrics.RECENT_PCT_MAX + 2) / 100f) * BarMetrics.RECENT_TEXT_SCALE).let {
            0.5f + (0.928f - 0.244f) / 2f * it + 0.208f * it
        }
        assertTrue("$past", past > 1f)
    }

    @Test
    fun everyRecentSliderHasTheSameRange() {
        val xml = com.kinetica.keyboard.settings.PrefsXml.read()
        for (suffix in listOf("", "_landscape", "_inner", "_inner_landscape")) {
            val row = Regex("""android:key="pref_recent_text_pct$suffix"[^>]*>""").find(xml)?.value
            requireNotNull(row) { "pref_recent_text_pct$suffix not in keyboard_prefs.xml" }
            assertTrue(row, row.contains("android:max=\"${BarMetrics.RECENT_PCT_MAX}\""))
        }
        assertEquals(180, BarMetrics.RECENT_PCT_MAX)
    }

    private fun recentTextPx(barDp: Float, pct: Int, d: Float): Float =
        BarMetrics.textSize(barDp * 1.5f / 3f * d, BarMetrics.recentTextScale(pct)) * BarMetrics.RECENT_TEXT_SCALE

    @Test
    fun aPhoneUprightKeepsItsRecentColumnsAFifthOfTheBar() {
        for (d in densities) {
            val barW = 411f * d
            val col = BarMetrics.recentColumnPx(barW, recentTextPx(BarMetrics.REFERENCE_DP, BarMetrics.RECENT_PCT_DEFAULT, d))
            assertEquals(barW * BarMetrics.RECENT_COLUMN_FRACTION, col, 1e-3f)
        }
    }

    /** The tablet report: a fifth of a 1 280 dp bar held one word in about 250 dp. */
    @Test
    fun aWideBarsRecentColumnIsAsWideAsItsText() {
        val d = 2f
        val barW = 1280f * d
        val text = recentTextPx(BarMetrics.REFERENCE_DP, 170, d)
        val col = BarMetrics.recentColumnPx(barW, text)
        assertEquals(text * BarMetrics.RECENT_COLUMN_EMS, col, 1e-3f)
        assertTrue("$col of $barW", col < barW * BarMetrics.RECENT_COLUMN_FRACTION * 0.65f)
        // Larger text widens it again, never past a fifth.
        val tall = BarMetrics.recentColumnPx(barW, recentTextPx(BarMetrics.MAX_LARGE_DP, BarMetrics.RECENT_PCT_MAX, d))
        assertEquals(barW * BarMetrics.RECENT_COLUMN_FRACTION, tall, 1e-3f)
    }

    /** In landscape `we` took the width of `morning`: one width for every column. */
    @Test
    fun aRecentColumnIsAsWideAsItsOwnWord() {
        val d = 2.625f
        val barW = 860f * d
        val text = recentTextPx(BarMetrics.REFERENCE_DP, BarMetrics.RECENT_PCT_DEFAULT, d)
        val least = BarMetrics.RECENT_COLUMN_MIN_DP * d
        val most = BarMetrics.recentColumnPx(barW, text)
        val short = BarMetrics.recentColumnPx(barW, text, least * 0.6f, least)
        val word = BarMetrics.recentColumnPx(barW, text, (least + most) / 2f, least)
        assertEquals("a short word keeps a target", least, short, 1e-3f)
        assertEquals("between the two, the word's own", (least + most) / 2f, word, 1e-3f)
        assertEquals("a long one stops at the most", most, BarMetrics.recentColumnPx(barW, text, most * 2f, least), 1e-3f)
        // A bar too narrow for the least gives the most, not a crash.
        assertEquals(20f, BarMetrics.recentColumnPx(100f, text, 5f, least), 1e-3f)
    }

    /** The report on the narrow columns: `very` and `salire` were 43 and 45 dp, tight under a thumb. */
    @Test
    fun aRecentColumnIsAThumbWideUnlessCompact() {
        val d = 2.625f
        val text = recentTextPx(BarMetrics.REFERENCE_DP, BarMetrics.RECENT_PCT_DEFAULT, d)
        val least = BarMetrics.RECENT_COLUMN_ROOMY_MIN_DP * d
        assertTrue("past a 48 dp target", BarMetrics.RECENT_COLUMN_ROOMY_MIN_DP >= 48f)
        val very = BarMetrics.recentColumnPx(411f * d, text, (43f + BarMetrics.RECENT_COLUMN_ROOMY_PAD_DP) * d, least)
        assertEquals(least, very, 1e-3f)
        // Two still leave the words more than when each took a fifth of the bar.
        assertTrue(very < 411f * d * BarMetrics.RECENT_COLUMN_FRACTION * 0.75f)
        assertFalse(com.kinetica.keyboard.settings.Prefs.DEFAULT_RECENT_COMPACT)
        val row = Regex("""android:key="pref_recent_compact"[^>]*>""")
            .find(com.kinetica.keyboard.settings.PrefsXml.read())?.value
        requireNotNull(row) { "pref_recent_compact not in keyboard_prefs.xml" }
        assertTrue(row, row.contains("android:defaultValue=\"false\""))
        val body = barSource().substringAfter("private fun recentWidths(").substringBefore("\n    }\n")
        assertTrue(body.contains("if (compactRecent) 0f else BarMetrics.RECENT_COLUMN_ROOMY_PAD_DP * density"))
        assertTrue(body.contains("if (compactRecent) BarMetrics.RECENT_COLUMN_MIN_DP else BarMetrics.RECENT_COLUMN_ROOMY_MIN_DP"))
    }

    /** A badge drawn only during a slide held 21 dp empty beside every learned word. */
    @Test
    fun aHiddenBadgeTakesNoRoomFromTheWords() {
        val src = barSource()
        val widths = src.substringAfter("private fun zoneWidths(").substringBefore("\n    }\n")
        assertTrue(widths.contains("it.tier > 0 && !badgesWhileAdjusting"))
        val key = src.substringAfter("private fun pageSizes(").substringBefore("\n    }\n")
        assertTrue("the switch re-measures", key.contains("if (badgesWhileAdjusting)"))
    }

    /** A recent column takes its word's width, so the words' room moves with no setting changed. */
    @Test
    fun thePagesFollowTheRoomTheColumnsLeave() {
        val key = barSource().substringAfter("private fun pageSizes(").substringBefore("if (key != zoneKey)")
        assertTrue(key.contains("wordsWidth().toBits()"))
    }

    private fun barSource(): String {
        val rel = "src/main/java/com/kinetica/keyboard/ui/SuggestionBarView.kt"
        val p = java.nio.file.Paths.get(rel).let { if (java.nio.file.Files.exists(it)) it else java.nio.file.Paths.get("app/$rel") }
        return String(java.nio.file.Files.readAllBytes(p))
    }

    @Test
    fun aTouchFindsTheColumnItIsDrawnIn() {
        val widths = floatArrayOf(180f, 105f)
        assertEquals(0, BarMetrics.recentColumnAt(0f, widths))
        assertEquals(0, BarMetrics.recentColumnAt(179f, widths))
        assertEquals(1, BarMetrics.recentColumnAt(180f, widths))
        assertEquals(1, BarMetrics.recentColumnAt(400f, widths))
        assertEquals(0, BarMetrics.recentColumnAt(10f, FloatArray(0)))
    }

    /** Drawn, touched and left of the live words by one set of widths. */
    @Test
    fun theColumnsAreDrawnAndTouchedByTheSameWidths() {
        val src = barSource()
        fun body(sig: String) = src.substringAfter(sig).substringBefore("\n    }\n")
        assertTrue(body("private fun drawRecent(").contains("val colW = widths[c]"))
        assertTrue(body("private fun drawRecent(").contains("left += colW"))
        assertTrue(src.contains("private fun wordsLeft(): Float = shortcutsWidth() + recentWidths().sum()"))
        assertTrue(body("private fun recentCellAt(").contains("BarMetrics.recentColumnAt(x - shortcutsWidth(), recentWidths())"))
    }

    @Test
    fun compactSuggestionsAreOnByDefault() {
        assertTrue(com.kinetica.keyboard.settings.Prefs.DEFAULT_BAR_COMPACT)
        val xml = com.kinetica.keyboard.settings.PrefsXml.read()
        val row = Regex("""android:key="pref_bar_compact"[^>]*>""").find(xml)?.value
        requireNotNull(row) { "pref_bar_compact not in keyboard_prefs.xml" }
        assertTrue(row, row.contains("android:defaultValue=\"true\""))
    }

    @Test
    fun emojiCellsTakeTheirWidthUpToAQuarterOfTheBar() {
        assertEquals(0f, BarMetrics.emojiStripPx(0, 120f, 1080f), 0f)
        assertEquals(240f, BarMetrics.emojiStripPx(2, 120f, 1080f), 0f)
        // A narrow bar keeps three quarters for its words, as the retype button does.
        assertEquals(100f, BarMetrics.emojiStripPx(2, 120f, 400f), 0f)
    }

    @Test
    fun anEmojiCellIsFoundByItsShareOfTheStrip() {
        assertEquals(-1, BarMetrics.emojiCellAt(799f, 800f, 240f, 2))
        assertEquals(0, BarMetrics.emojiCellAt(800f, 800f, 240f, 2))
        assertEquals(0, BarMetrics.emojiCellAt(919f, 800f, 240f, 2))
        assertEquals(1, BarMetrics.emojiCellAt(920f, 800f, 240f, 2))
        assertEquals(-1, BarMetrics.emojiCellAt(1040f, 800f, 240f, 2))
        assertEquals(-1, BarMetrics.emojiCellAt(900f, 800f, 240f, 0))
    }
}
