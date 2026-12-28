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

import com.kinetica.keyboard.layout.LayoutTransforms
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.ui.BarMetrics
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Each posture keeps its own layout, margins, gaps, handle and bar; landscape's started from the
 * portrait values so an upgrade moves nothing. Each is found in Size and layout under its own
 * header, the screen in hand's two shown.
 */
class OrientationSizesTest {

    private fun migrated(vararg stored: Pair<String, Any>): EditablePrefs =
        EditablePrefs(mapOf(*stored)).also { OrientationPrefs.migrate(it) }

    @Test
    fun anUpgradeCopiesEveryStoredPortraitSizeToLandscape() {
        val stored = Prefs.LANDSCAPE_TWINS.mapIndexed { i, k -> k to 10 + i }.toTypedArray()
        val p = migrated(*stored)
        for ((k, v) in stored) assertEquals(k, v, p.values[Prefs.landscapeTwin(k)])
    }

    @Test
    fun aStoredLandscapeSizeIsNeverOverwritten() {
        val twin = Prefs.landscapeTwin(Prefs.SIDE_PAD_DP)
        val p = migrated(Prefs.SIDE_PAD_DP to 12, twin to 4)
        assertEquals(4, p.values[twin])
    }

    @Test
    fun anUpgradeCopiesTheLayoutModeToLandscape() {
        val twin = Prefs.landscapeTwin(Prefs.LAYOUT_MODE)
        assertEquals("one_handed_left", migrated(Prefs.LAYOUT_MODE to "one_handed_left").values[twin])
        assertEquals("split", migrated(Prefs.LAYOUT_MODE to "one_handed", twin to "split").values[twin])
        assertTrue(twin !in migrated().values)
    }

    @Test
    fun anUntouchedPortraitSizeWritesNothing() {
        val p = migrated()
        assertTrue(p.values.isEmpty())
    }

    @Test
    fun landscapeReadsItsOwnSizesAndPortraitKeepsTheOriginals() {
        val prefs = MapPrefs(
            mapOf(
                Prefs.SIDE_PAD_DP to 8, Prefs.landscapeTwin(Prefs.SIDE_PAD_DP) to 20,
                Prefs.SUGGESTION_BAR_DP to 44, Prefs.landscapeTwin(Prefs.SUGGESTION_BAR_DP) to 30,
                Prefs.DRAG_HANDLE_DP to 20, Prefs.landscapeTwin(Prefs.DRAG_HANDLE_DP) to 0,
                Prefs.HOME_ROW_SPREAD_PCT to 0, Prefs.landscapeTwin(Prefs.HOME_ROW_SPREAD_PCT) to 40,
                Prefs.BOTTOM_PAD_DP to 0, Prefs.landscapeTwin(Prefs.BOTTOM_PAD_DP) to 6,
                Prefs.BAR_TEXT_PCT to 150, Prefs.landscapeTwin(Prefs.BAR_TEXT_PCT) to 100,
                Prefs.RECENT_TEXT_PCT to 150, Prefs.landscapeTwin(Prefs.RECENT_TEXT_PCT) to 90,
            ),
        )
        val upright = KeyboardConfig.from(prefs, landscape = false)
        val sideways = KeyboardConfig.from(prefs, landscape = true)
        assertEquals(8, upright.sidePadDp)
        assertEquals(20, sideways.sidePadDp)
        assertEquals(44, upright.suggestionBarDp)
        assertEquals(30, sideways.suggestionBarDp)
        assertEquals(20, upright.dragHandleDp)
        assertEquals(0, sideways.dragHandleDp)
        assertEquals(40, sideways.homeRowSpreadPct)
        assertEquals(6, sideways.bottomPadDp)
        assertTrue(sideways.barTextScale < upright.barTextScale)
        assertTrue(sideways.recentTextScale < upright.recentTextScale)
    }

    @Test
    fun aLandscapeSizeNotStoredYetReadsThePortraitOne() {
        val prefs = MapPrefs(mapOf(Prefs.SIDE_PAD_DP to 16, Prefs.SUGGESTION_BAR_DP to 36))
        val sideways = KeyboardConfig.from(prefs, landscape = true)
        assertEquals(16, sideways.sidePadDp)
        assertEquals(36, sideways.suggestionBarDp)
    }

    @Test
    fun everyPlaceThatMigratesTheColoursCopiesTheSizes() {
        // Keyboard start, settings before inflating, and a restore: inflating first stores the
        // shipped default under the landscape key and the portrait value is lost to it.
        for (rel in listOf("ime/KineticaIME.kt", "settings/KeyboardPrefsFragment.kt", "settings/BackupRun.kt")) {
            val src = read("src/main/java/com/kinetica/keyboard/$rel")
            assertTrue("$rel copies the sizes", "OrientationPrefs.migrate" in src)
            assertTrue("$rel copies after the colours", src.indexOf("OrientationPrefs.migrate") > src.indexOf("ColorPrefs.migrate"))
        }
    }

    @Test
    fun everyPostureKeepsItsRowsInItsOwnGroupWithItsPreview() {
        val xml = read("src/main/res/xml/keyboard_prefs.xml")
        for ((rowsKey, posture) in SizeGroups.POSTURES) {
            val rows = PrefsXml.category(xml, rowsKey)
            val keys = Regex("""android:key="([^"]+)"""").findAll(rows).map { it.groupValues[1] }.toSet()
            val own = (Prefs.POSTURE_KEYS + if (posture == Posture.OUTER_UPRIGHT) emptyList() else Prefs.ARRANGEMENT_KEYS)
                .map { Prefs.postureKey(it, posture) }
                // The upright bar sizes live on the Suggestion bar screen, beside its preview.
                .filterNot { posture == Posture.OUTER_UPRIGHT && it in BAR_SIZES }
            for (k in own) assertTrue("$k is not in $rowsKey", k in keys)
            assertTrue(SizeGroups.previewKey(posture) in keys)
            // Nothing of another posture's: every key is its own, a preview, or a large-screen switch.
            val other = Posture.values().filter { it != posture }.flatMap { o ->
                (Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS).map { Prefs.postureKey(it, o) } + SizeGroups.previewKey(o)
            }.toSet() - own.toSet() - SizeGroups.previewKey(posture)
            assertEquals(rowsKey, emptySet<String>(), keys intersect other)
        }
        val upright = PrefsXml.category(xml, SizeGroups.INNER_ROWS)
        for (k in SizeGroups.INNER_UPRIGHT_ONLY) assertTrue("$k acts on a large screen upright", "android:key=\"$k\"" in upright)
    }

    @Test
    fun eachPostureSliderOffersWhatItsTwinOffers() {
        val xml = read("src/main/res/xml/keyboard_prefs.xml")
        for (k in Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS) {
            for (posture in Posture.values()) {
                if (posture == Posture.OUTER_UPRIGHT && k in Prefs.ARRANGEMENT_KEYS) continue
                // Each is read against the outer posture held the same way, the keys every phone had.
                val outer = Posture.of(inner = false, sideways = posture.sideways)
                val ref = Prefs.postureKey(k, if (k in Prefs.ARRANGEMENT_KEYS) Posture.OUTER_SIDEWAYS else outer)
                val key = Prefs.postureKey(k, posture)
                for (attr in listOf("android:defaultValue", "android:max", "app:min", "android:entryValues")) {
                    // The one difference: a large screen's bar goes higher (aLargeScreenBarGoesHigherThanAPhones).
                    if (k == Prefs.SUGGESTION_BAR_DP && attr == "android:max") continue
                    assertEquals("$key $attr", attr(xml, ref, attr), attr(xml, key, attr))
                }
            }
        }
    }

    @Test
    fun eachPostureReadsItsOwnSpacelessWidthInTheRangeTheRowOffers() {
        val xml = read("src/main/res/xml/keyboard_prefs.xml")
        assertEquals(Prefs.DEFAULT_SPACELESS_WIDTH_PCT.toString(), attr(xml, Prefs.SPACELESS_WIDTH_PCT, "android:defaultValue"))
        assertEquals(LayoutTransforms.SPACELESS_MIN_PCT.toString(), attr(xml, Prefs.SPACELESS_WIDTH_PCT, "app:min"))
        assertEquals(LayoutTransforms.SPACELESS_MAX_PCT.toString(), attr(xml, Prefs.SPACELESS_WIDTH_PCT, "android:max"))
        val stored = Posture.values().mapIndexed { i, p -> Prefs.postureKey(Prefs.SPACELESS_WIDTH_PCT, p) to 15 + 5 * i }
        val prefs = MapPrefs(stored.toMap())
        for ((i, posture) in Posture.values().withIndex()) {
            assertEquals("$posture", 15 + 5 * i, KeyboardConfig.from(prefs, posture, posture.sideways).spacelessWidthPct)
        }
        assertEquals(Prefs.DEFAULT_SPACELESS_WIDTH_PCT, KeyboardConfig.from(MapPrefs(emptyMap()), landscape = true).spacelessWidthPct)
        val wild = MapPrefs(mapOf(Prefs.SPACELESS_WIDTH_PCT to 95))
        assertEquals(LayoutTransforms.SPACELESS_MAX_PCT, KeyboardConfig.from(wild, landscape = false).spacelessWidthPct)
    }

    @Test
    fun theLandscapeBarGoesLowerThanPortrait() {
        val xml = read("src/main/res/xml/keyboard_prefs.xml")
        val twin = Prefs.landscapeTwin(Prefs.SUGGESTION_BAR_DP)
        assertEquals(BarMetrics.MIN_DP.toInt().toString(), attr(xml, Prefs.SUGGESTION_BAR_DP, "app:min"))
        assertEquals(BarMetrics.MIN_LANDSCAPE_DP.toInt().toString(), attr(xml, twin, "app:min"))
        val prefs = MapPrefs(mapOf(Prefs.SUGGESTION_BAR_DP to 16, twin to 16))
        assertEquals(16, KeyboardConfig.from(prefs, landscape = true).suggestionBarDp)
        assertEquals(24, KeyboardConfig.from(prefs, landscape = false).suggestionBarDp)
    }

    /** A tablet user asked for larger recent words: a large screen's bar may grow to 96 dp, a phone's to 72. */
    @Test
    fun aLargeScreenBarGoesHigherThanAPhones() {
        val xml = read("src/main/res/xml/keyboard_prefs.xml")
        for (posture in Posture.values()) {
            val key = Prefs.postureKey(Prefs.SUGGESTION_BAR_DP, posture)
            assertEquals(key, BarMetrics.maxDp(posture.inner).toInt().toString(), attr(xml, key, "android:max"))
        }
        assertEquals(96f, BarMetrics.maxDp(inner = true), 0f)
        assertEquals(BarMetrics.MAX_DP, BarMetrics.maxDp(inner = false), 0f)
        val tall = MapPrefs(Posture.values().associate { Prefs.postureKey(Prefs.SUGGESTION_BAR_DP, it) to 96 })
        for (posture in Posture.values()) {
            val dp = KeyboardConfig.from(tall, posture, landscape = posture.sideways).suggestionBarDp
            assertEquals(posture.name, if (posture.inner) 96 else 72, dp)
        }
    }

    @Test
    fun theGroupOfThePostureHeldStartsOpen() {
        for ((rows, posture) in SizeGroups.POSTURES) {
            for (inHand in Posture.values()) assertEquals("$rows in $inHand", posture == inHand, SizeGroups.startsOpen(rows, inHand))
        }
    }

    @Test
    fun onlyTheScreenInHandsGroupsAndRowsAreShown() {
        for (inHand in Posture.values()) {
            val hidden = SizeGroups.hiddenOn(inHand)
            for ((header, rows) in SizeGroups.GROUPS) {
                val shown = SizeGroups.POSTURES.getValue(rows).inner == inHand.inner
                assertEquals("$header in $inHand", !shown, header in hidden)
                assertEquals("$rows in $inHand", !shown, rows in hidden)
            }
            for (posture in Posture.values()) {
                val keys = (Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS).map { Prefs.postureKey(it, posture) } +
                    SizeGroups.previewKey(posture)
                val shown = posture.inner == inHand.inner
                // The outer screen's arrangement is outer sideways': shown with it, hidden with it.
                for (k in keys) assertEquals("$k in $inHand", !shown, k in hidden)
            }
            for (k in SizeGroups.INNER_UPRIGHT_ONLY) assertEquals(k, !inHand.inner, k in hidden)
        }
    }

    @Test
    fun aTipNamingTheOtherScreensRowOpensThisScreensOwn() {
        val inner = Posture.INNER_UPRIGHT
        assertEquals("pref_keyboard_height_pct_inner", SizeGroups.shownKey(Prefs.KEYBOARD_HEIGHT_PCT, inner))
        assertEquals("pref_layout_mode_inner", SizeGroups.shownKey(Prefs.LAYOUT_MODE, inner))
        assertEquals("pref_side_pad_dp_inner_landscape", SizeGroups.shownKey(Prefs.landscapeTwin(Prefs.SIDE_PAD_DP), inner))
        assertEquals(Prefs.LAYOUT_MODE, SizeGroups.shownKey(Prefs.LAYOUT_MODE, Posture.OUTER_SIDEWAYS))
        assertEquals(Prefs.LAYOUT_MODE, SizeGroups.shownKey("pref_layout_mode_inner", Posture.OUTER_UPRIGHT))
        assertEquals(Prefs.AUTOSPACE, SizeGroups.shownKey(Prefs.AUTOSPACE, inner))
        for (posture in Posture.values()) {
            for (k in LearnTips.TARGETS.values.map { it.key }) {
                assertTrue("$k on $posture", SizeGroups.shownKey(k, posture) !in SizeGroups.hiddenOn(posture))
            }
        }
    }

    @Test
    fun everyPostureCopyIsFoundByItsRowsWordsAndWhereItApplies() {
        val terms = SettingsSynonyms.termsFor(Prefs.postureKey(Prefs.SIDE_PAD_DP, Posture.INNER_SIDEWAYS))
        assertTrue(terms.containsAll(SettingsSynonyms.termsFor(Prefs.SIDE_PAD_DP)))
        assertTrue("foldable" in terms && "tablet" in terms && "landscape" in terms)
        assertTrue("split" in SettingsSynonyms.termsFor(Prefs.landscapeTwin(Prefs.LAYOUT_MODE)))
        assertTrue("tablet" !in SettingsSynonyms.termsFor(Prefs.landscapeTwin(Prefs.LAYOUT_MODE)))
    }

    @Test
    fun everyScreenThatReadsSizesEntersItsPostureFirst() {
        // A large screen's first visit fills it before its sizes are read or its rows inflate.
        val sites = mapOf(
            "ime/KineticaIME.kt" to "config = readConfig(prefs)",
            "settings/KeyboardPrefsFragment.kt" to "setPreferencesFromResource(",
            "onboarding/TutorActivity.kt" to "LookSets.systemNight(",
            "settings/BackdropCropActivity.kt" to "keyboardAspect(i == LANDSCAPE)",
        )
        for ((rel, read) in sites) {
            val src = read("src/main/java/com/kinetica/keyboard/$rel")
            val at = src.indexOf("ScreenOrientation.enter(")
            assertTrue("$rel enters its posture", at >= 0)
            assertTrue("$rel enters before it reads", at < src.indexOf(read))
        }
        val ime = read("src/main/java/com/kinetica/keyboard/ime/KineticaIME.kt")
        val change = ime.substring(ime.indexOf("override fun onConfigurationChanged("))
        assertTrue(change.indexOf("ScreenOrientation.enter(newConfig") in 0 until change.indexOf("readConfig(prefs, newConfig)"))
    }

    private val BAR_SIZES = listOf(Prefs.SUGGESTION_BAR_DP, Prefs.BAR_TEXT_PCT, Prefs.RECENT_TEXT_PCT)

    private fun attr(xml: String, key: String, name: String): String? {
        val element = Regex("""<[\w.]+\s+android:key="$key"[^>]*>""").find(xml)?.value ?: return null
        return Regex("""$name="([^"]*)"""").find(element)?.groupValues?.get(1)
    }

    private fun read(path: String): String {
        val p = listOf(Paths.get(path), Paths.get("app/$path")).first { Files.exists(it) }
        return Files.newBufferedReader(p).use { it.readText() }
    }
}
