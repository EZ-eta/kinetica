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

import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.settings.Prefs
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The landscape block in the decoder's own terms.
 *
 * No golden can see this: `TestData` builds its geometry directly and never goes through
 * `LayoutTransforms`, the same gap `LayoutPaddingTest` closes for the side inset. The claims are
 * that the centred block holds row pitch at the goldens' 1.5 kw, that the split's key width comes
 * from its gap, that splitting moves no distance inside a half, and that each half's
 * keys sit on its own thumb's side of the midline.
 */
class LandscapeLayoutTest {

    // A Pixel 7 held sideways at 45%, in px at density 2.625: 914 x 175 dp.
    private val viewW = 2400f
    private val viewH = 460f
    private val density = 2.625f

    private fun qwerty(): List<Key> {
        val out = ArrayList<Key>(26)
        fun row(letters: String, y: Float, offset: Float) {
            letters.forEachIndexed { i, c ->
                out.add(Key("$c", KeyType.CHAR, "$c", "$c", (offset + i) * 0.1f, y, 0.1f, 0.25f))
            }
        }
        row("qwertyuiop", 0.0f, 0.0f)
        row("asdfghjkl", 0.25f, 0.5f)
        row("zxcvbnm", 0.5f, 1.5f)
        return out
    }

    private fun blockPx(h: Float = viewH, pad: Float = 0f, minKeyDp: Float = LayoutTransforms.LANDSCAPE_MIN_KEY_DP): Float =
        LayoutTransforms.landscapeBlockPx(viewW, h, pad, 0.1f, 0.25f, minKeyDp * density)

    private fun splitPx(gap: Float = 0.5f, pad: Float = 0f): Float =
        LayoutTransforms.splitBlockPx(viewW, pad, gap, 0.1f, LayoutTransforms.LANDSCAPE_MIN_KEY_DP * density)

    private fun geometry(
        arrangement: LandscapeArrangement,
        h: Float = viewH,
        pad: Float = 0f,
        b: Float = if (arrangement == LandscapeArrangement.SPLIT) splitPx(pad = pad) else blockPx(h, pad),
    ): KeyboardGeometry {
        val rects = ArrayList<FloatArray>()
        val codes = ArrayList<Int>()
        var minW = Float.MAX_VALUE
        var left = Float.MAX_VALUE
        var right = 0f
        for (k in qwerty()) {
            val half = LayoutTransforms.inLeftHalf(k)
            val l = LayoutTransforms.landscapeX(k.x, half, arrangement, viewW, b, pad)
            val r = LayoutTransforms.landscapeX(k.x + k.w, half, arrangement, viewW, b, pad)
            rects.add(floatArrayOf(l, k.y * h, r, (k.y + k.h) * h))
            codes.add(k.output[0] - 'a')
            if (r - l < minW) minW = r - l
            if (l < left) left = l
            if (r > right) right = r
        }
        return KeyboardGeometry.fromPx(minW, (left + right) / 2f, rects, codes.toIntArray())
    }

    private fun pitch(g: KeyboardGeometry): Float = g.centerY('a' - 'a') - g.centerY('q' - 'a')

    @Test
    fun theCentredBlockHoldsThePitchEveryGoldenDecodesAt() {
        val centred = geometry(LandscapeArrangement.CENTERED)
        assertEquals(KineticaConstants.LANDSCAPE_ROW_PITCH_KW, pitch(centred), 1e-3f)
    }

    @Test
    fun theSplitGapSetsTheKeyWidth() {
        // 50% of a Pixel 7 held sideways: 46 dp keys, where the measured decode plateaus.
        assertEquals(viewW / 2f / 10f / density, splitPx(0.5f) * 0.1f / density, 1e-2f)
        // No gap is the whole width; a gap too wide stops at the 24 dp key.
        assertEquals(viewW, splitPx(0f), 1e-3f)
        assertEquals(LayoutTransforms.LANDSCAPE_MIN_KEY_DP * density * 10f, splitPx(0.95f), 1e-2f)
        // A smaller gap is always wider keys.
        assertTrue(splitPx(0.3f) > splitPx(0.5f) && splitPx(0.5f) > splitPx(0.7f))
        assertTrue(geometry(LandscapeArrangement.SPLIT).keyWidthPx > geometry(LandscapeArrangement.CENTERED).keyWidthPx)
    }

    @Test
    fun splittingMovesNoDistanceInsideAHalf() {
        // Against a centred block of the same width: tearing it moves nothing inside a half.
        val centred = geometry(LandscapeArrangement.CENTERED, b = splitPx())
        val split = geometry(LandscapeArrangement.SPLIT)
        val keys = qwerty()
        for (a in keys) {
            for (b in keys) {
                val ca = a.output[0] - 'a'
                val cb = b.output[0] - 'a'
                val want = centred.keyDist(ca, cb)
                val got = split.keyDist(ca, cb)
                if (LayoutTransforms.inLeftHalf(a) == LayoutTransforms.inLeftHalf(b)) {
                    assertEquals("${a.id}->${b.id}", want, got, 1e-3f)
                } else {
                    assertTrue("${a.id}->${b.id} crosses the gap: $want vs $got", got > want)
                }
            }
        }
    }

    @Test
    fun eachHalfSitsOnItsOwnThumbsSideOfTheMidline() {
        val g = geometry(LandscapeArrangement.SPLIT)
        assertEquals(viewW / 2f, g.midlinePx, 1e-3f)
        for (k in qwerty()) {
            val x = g.centerX(k.output[0] - 'a') * g.keyWidthPx
            assertEquals("${k.id} at $x", LayoutTransforms.inLeftHalf(k), x < g.midlinePx)
        }
        // Touch typing's own split: g, v and b's neighbours land where a thumb reaches them.
        assertTrue(LayoutTransforms.inLeftHalf(qwerty().first { it.id == "g" }))
        assertTrue(LayoutTransforms.inLeftHalf(qwerty().first { it.id == "v" }))
    }

    @Test
    fun aShortBoardWidensToTheKeyFloorRatherThanShrinkingTheKeys() {
        val shortH = 200f
        val g = geometry(LandscapeArrangement.CENTERED, h = shortH)
        assertEquals(LayoutTransforms.LANDSCAPE_MIN_KEY_DP * density, g.keyWidthPx, 1e-2f)
        assertTrue("pitch ${pitch(g)}", pitch(g) < KineticaConstants.LANDSCAPE_ROW_PITCH_KW)
    }

    @Test
    fun theBlockNeverOutgrowsTheViewLessItsInsets() {
        val pad = 60f
        assertEquals(viewW - 2f * pad, blockPx(h = 5000f, pad = pad), 1e-3f)
        assertEquals(viewW - 2f * pad, splitPx(0f, pad), 1e-3f)
        val split = geometry(LandscapeArrangement.SPLIT, pad = pad)
        val left = LayoutTransforms.landscapeX(0f, true, LandscapeArrangement.SPLIT, viewW, splitPx(pad = pad), pad)
        val right = LayoutTransforms.landscapeX(1f, false, LandscapeArrangement.SPLIT, viewW, splitPx(pad = pad), pad)
        assertEquals(pad, left, 1e-3f)
        assertEquals(viewW - pad, right, 1e-3f)
        assertEquals(viewW / 2f, split.midlinePx, 1e-3f)
    }

    @Test
    fun stretchIsTheFullWidthBoard() {
        for (x in listOf(0f, 0.25f, 0.5f, 1f)) {
            for (left in listOf(true, false)) {
                assertEquals(x * viewW, LayoutTransforms.landscapeX(x, left, LandscapeArrangement.STRETCH, viewW, 123f, 40f), 0f)
            }
        }
    }

    /** A board from its JSON asset, one key per line: id, type, output, x, y, w, h. */
    private fun asset(name: String): KeyboardLayout {
        val direct = Paths.get("src/main/assets/layouts/$name.json")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/assets/layouts/$name.json")
        assumeTrue("$name not found", Files.exists(p))
        fun field(line: String, f: String): String? =
            Regex(""""$f": ("([^"]*)"|[-0-9.]+)""").find(line)?.groupValues?.let { it[2].ifEmpty { it[1] } }
        val keys = Files.readAllLines(p).filter { it.contains("\"id\"") }.map { line ->
            Key(
                field(line, "id")!!, KeyType.fromJson(field(line, "type")!!), field(line, "label").orEmpty(),
                field(line, "output").orEmpty(), field(line, "x")!!.toFloat(), field(line, "y")!!.toFloat(),
                field(line, "w")!!.toFloat(), field(line, "h")!!.toFloat(),
            )
        }
        return KeyboardLayout(name, "en_US", keys)
    }

    private fun span(k: Key, arrangement: LandscapeArrangement, b: Float, bridge: Boolean = true): FloatArray =
        LayoutTransforms.landscapeSpan(k, viewW, 0f, arrangement, b, bridge)

    @Test
    fun theSymbolPagesTakeTheLettersBlock() {
        for (name in listOf("symbols", "symbols2")) {
            val page = asset(name)
            val ref = LayoutTransforms.blockReference(page, twinned = false)
            assertEquals(name, 0.1f, ref!!.w, 1e-6f)
            // Its top row sits on the letters' top row, key for key, in both arrangements.
            val top = page.keys.filter { it.y == 0f && it.type == KeyType.CHAR }.sortedBy { it.x }
            val letters = qwerty().filter { it.y == 0f }.sortedBy { it.x }
            assertEquals(10, top.size)
            for (arrangement in listOf(LandscapeArrangement.SPLIT, LandscapeArrangement.CENTERED)) {
                val b = if (arrangement == LandscapeArrangement.SPLIT) splitPx() else blockPx()
                for (i in top.indices) {
                    val got = span(top[i], arrangement, b)
                    val want = span(letters[i], arrangement, b)
                    assertEquals("$name ${top[i].id} left", want[0], got[0], 1e-2f)
                    assertEquals("$name ${top[i].id} right", want[1], got[1], 1e-2f)
                }
            }
            // Under the split it tears between 5 and 6, at the gap.
            val five = span(top[4], LandscapeArrangement.SPLIT, splitPx())
            val six = span(top[5], LandscapeArrangement.SPLIT, splitPx())
            assertTrue("$name: ${five[1]} < ${six[0]}", six[0] - five[1] > viewW * 0.4f)
        }
    }

    @Test
    fun theEditingPageAndAWholeNumpadKeepTheFullWidth() {
        val edit = KeyboardLayout(LayoutTransforms.EDIT_PAGE, "en_US", listOf(Key("tab", KeyType.CHAR, "⇥", "\t", 0f, 0f, 0.1f, 0.25f)))
        assertEquals(null, LayoutTransforms.blockReference(edit, twinned = false))
        assertEquals(null, LayoutTransforms.blockReference(asset("numpad"), twinned = false))
        assertTrue(LayoutTransforms.blockReference(LayoutTransforms.twinPad(asset("numpad")), twinned = true) != null)
    }

    /** The spaceless zone's end on a qwerty board with its 0.25-0.75 spacebar, projected at [pct]. */
    private fun zoneEnd(arrangement: LandscapeArrangement?, mode: LayoutMode = LayoutMode.FULL, pct: Int = 30, page: KeyboardLayout? = null): Pair<LayoutTransforms.Projection, Int> {
        val space = Key("space", KeyType.SPACE, " ", " ", 0.25f, 0.75f, 0.5f, 0.25f)
        val l = page ?: KeyboardLayout("qwerty", "en_US", qwerty() + space)
        val p = LayoutTransforms.project(l, mode, arrangement, viewW, viewH, 0f, 30, density, pct)
        return p to p.layout.keys.indexOfFirst { it.type == KeyType.SPACE }
    }

    @Test
    fun theSpacelessZoneIsAShareOfTheSpacebarsLayoutWidth() {
        // Upright, nothing moves: 30% of the bar as drawn, the old rule.
        val (full, i) = zoneEnd(null)
        assertEquals(full.edges[4 * i] + 0.30f * (full.edges[4 * i + 2] - full.edges[4 * i]), full.spaceless[i], 1e-2f)
        // Split: layout 0.25 to 0.40 of the block, in the left half, where 30% of the bridged bar
        // reached 0.1 B + 0.3 W and covered the left thumb's whole part at this 30% gap.
        val (split, j) = zoneEnd(LandscapeArrangement.SPLIT)
        val b = LayoutTransforms.splitBlockPx(viewW, 0f, 0.30f, 0.1f, LayoutTransforms.LANDSCAPE_MIN_KEY_DP * density)
        assertEquals(0.25f * b, split.edges[4 * j], 1e-2f)
        assertEquals(0.40f * b, split.spaceless[j], 1e-2f)
        assertTrue(0.1f * b + 0.3f * viewW > 0.5f * b)
        // The width setting moves it; past the middle it stops at the left half's edge.
        assertEquals(0.30f * b, zoneEnd(LandscapeArrangement.SPLIT, pct = 10).first.spaceless[j], 1e-2f)
        assertEquals(0.50f * b, zoneEnd(LandscapeArrangement.SPLIT, pct = 50).first.spaceless[j], 1e-2f)
        assertEquals(0.50f * b, zoneEnd(LandscapeArrangement.SPLIT, pct = 90).first.spaceless[j], 1e-2f)
        // Portrait split narrows the halves but not the bar: the zone stops where the left letters end.
        val (narrow, k) = zoneEnd(null, LayoutMode.SPLIT, pct = 50)
        val t = narrow.layout.keys.indexOfFirst { it.id == "t" }
        assertEquals(narrow.edges[4 * t + 2], narrow.spaceless[k], 1e-2f)
    }

    @Test
    fun aTwinnedPadsRightSpacebarHasNoZone() {
        val pad = KeyboardLayout("numpad", "en_US", listOf(
            Key("1", KeyType.CHAR, "1", "1", 0f, 0f, 0.5f, 0.75f),
            Key("space", KeyType.SPACE, " ", " ", 0f, 0.75f, 1f, 0.25f),
        ))
        val p = LayoutTransforms.project(pad, LayoutMode.FULL, LandscapeArrangement.SPLIT, viewW, viewH, 0f, 30, density)
        val spaces = p.layout.keys.indices.filter { p.layout.keys[it].type == KeyType.SPACE }
        assertEquals(2, spaces.size)
        assertTrue(!p.spaceless[spaces[0]].isNaN() && p.spaceless[spaces[0]] < p.edges[4 * spaces[0] + 2])
        assertTrue(p.spaceless[spaces[1]].isNaN())
    }

    @Test
    fun onlyTheLandscapeSplitTwinsTheNumpad() {
        assertTrue(LayoutTransforms.twinsPad("numpad", LayoutMode.FULL, LandscapeArrangement.SPLIT))
        assertTrue(!LayoutTransforms.twinsPad("numpad", LayoutMode.FULL, LandscapeArrangement.CENTERED))
        assertTrue(!LayoutTransforms.twinsPad("numpad", LayoutMode.FULL, null))
        assertTrue(!LayoutTransforms.twinsPad("numpad", LayoutMode.ONE_HANDED, LandscapeArrangement.SPLIT))
        assertTrue(LayoutTransforms.twinsPad(LayoutTransforms.EDIT_PAGE, LayoutMode.FULL, LandscapeArrangement.SPLIT))
        assertTrue(!LayoutTransforms.twinsPad(LayoutTransforms.EDIT_PAGE, LayoutMode.FULL, LandscapeArrangement.CENTERED))
        assertTrue(!LayoutTransforms.twinsPad("symbols", LayoutMode.FULL, LandscapeArrangement.SPLIT))
        assertTrue(!LayoutTransforms.twinsPad("qwerty", LayoutMode.FULL, LandscapeArrangement.SPLIT))
        // Portrait split mode keeps its whole numpad and editing page.
        assertEquals(LayoutMode.FULL, LayoutTransforms.modeFor(LayoutMode.SPLIT, "numpad"))
        assertEquals(LayoutMode.FULL, LayoutTransforms.modeFor(LayoutMode.SPLIT, LayoutTransforms.EDIT_PAGE))
    }

    @Test
    fun aTwinnedNumpadPutsAWholePadInEachHalf() {
        val pad = asset("numpad")
        val twin = LayoutTransforms.twinPad(pad)
        assertEquals("keys", 2 * pad.keys.size, twin.keys.size)
        val b = LayoutTransforms.splitBlockPx(
            viewW, 0f, 0.5f, LayoutTransforms.blockReference(twin, true)!!.w, LayoutTransforms.LANDSCAPE_MIN_KEY_DP * density,
        )
        val leftEnd = b / 2f
        val rightStart = viewW - b / 2f
        val n = pad.keys.size
        for ((i, k) in twin.keys.withIndex()) {
            val s = span(k, LandscapeArrangement.SPLIT, b, bridge = false)
            if (i < n) {
                assertTrue("${k.id} left copy ${s.toList()}", LayoutTransforms.inLeftHalf(k) && s[0] >= -1e-3f && s[1] <= leftEnd + 1e-3f)
            } else {
                assertTrue("${k.id} right copy ${s.toList()}", !LayoutTransforms.inLeftHalf(k) && s[0] >= rightStart - 1e-3f && s[1] <= viewW + 1e-3f)
            }
            // Each copy is the pad as drawn whole, at the half's width.
            val whole = pad.keys[i % n]
            assertEquals(k.id, whole.w * b / 2f, s[1] - s[0], 1e-2f)
            assertEquals(whole.output, k.output)
        }
        // Every digit in both halves.
        for (d in "0123456789") {
            val at = twin.keys.filter { it.output == "$d" }
            assertEquals("$d", 2, at.size)
            assertTrue("$d", LayoutTransforms.inLeftHalf(at[0]) && !LayoutTransforms.inLeftHalf(at[1]))
        }
        // A bridging spacebar would cross the gap; the twin's stay home.
        val leftSpace = twin.keys.first { it.type == KeyType.SPACE }
        assertTrue("bridged", span(leftSpace, LandscapeArrangement.SPLIT, b, bridge = true)[1] >= rightStart - 1e-3f)
        assertTrue("home", span(leftSpace, LandscapeArrangement.SPLIT, b, bridge = false)[1] <= leftEnd + 1e-3f)
    }

    @Test
    fun aTwinnedEditingPagePutsAWholePageInEachHalf() {
        val page = com.kinetica.keyboard.keys.EditPage.parse(null).layout()
        assertEquals(LayoutTransforms.EDIT_PAGE, page.name)
        val twin = LayoutTransforms.twinPad(page)
        val ref = LayoutTransforms.blockReference(twin, twinned = true)
        assertTrue("a reference key", ref != null)
        val b = LayoutTransforms.splitBlockPx(viewW, 0f, 0.5f, ref!!.w, LayoutTransforms.LANDSCAPE_MIN_KEY_DP * density)
        val n = page.keys.size
        for ((i, k) in twin.keys.withIndex()) {
            val s = span(k, LandscapeArrangement.SPLIT, b, bridge = false)
            if (i < n) {
                assertTrue("${k.id} left ${s.toList()}", LayoutTransforms.inLeftHalf(k) && s[1] <= b / 2f + 1e-3f)
            } else {
                assertTrue("${k.id} right ${s.toList()}", !LayoutTransforms.inLeftHalf(k) && s[0] >= viewW - b / 2f - 1e-3f)
            }
            assertEquals(page.keys[i % n].output, k.output)
        }
        // Every action, the arrows and Select alike, in both halves.
        for (k in page.keys.filter { it.type == KeyType.CHAR }) {
            val copies = twin.keys.filter { it.id == k.id }
            assertEquals(k.id, 2, copies.size)
            assertTrue(k.id, LayoutTransforms.inLeftHalf(copies[0]) && !LayoutTransforms.inLeftHalf(copies[1]))
        }
    }

    private fun res(rel: String): String {
        val direct = Paths.get("src/main/res/$rel")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/res/$rel")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun items(xml: String, name: String): List<String> {
        val block = Regex("""<string-array name="$name"[^>]*>(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: return emptyList()
        return Regex("""<item>([^<]*)</item>""").findAll(block).map { it.groupValues[1] }.toList()
    }

    private fun default(xml: String, key: String): String? =
        Regex("""android:key="$key"[^>]*?android:defaultValue="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)

    @Test
    fun aWholePageBesideTheCentredBlockKeepsTheLettersHeightUnderASideMargin() {
        // Found by the screen matrix on each posture's own sizes: with a side margin the numpad and
        // the editing page were scaled to 97.8% of the board, the letters drawn full height.
        val pad = 24f * density
        val letters = LayoutTransforms.project(asset("qwerty"), LayoutMode.FULL, LandscapeArrangement.CENTERED, viewW, viewH, pad, 30, density)
        val bottom = (0 until letters.layout.keys.size).maxOf { letters.edges[4 * it + 3] }
        val pages = listOf(asset("numpad"), com.kinetica.keyboard.keys.EditPage.parse(null).layout())
        for (page in pages) {
            val p = LayoutTransforms.project(page, LayoutMode.FULL, LandscapeArrangement.CENTERED, viewW, viewH, pad, 30, density)
            val keys = p.layout.keys.indices
            assertEquals(page.name, bottom, keys.maxOf { p.edges[4 * it + 3] }, 0.5f)
            // Still inside the margin on both sides.
            assertTrue(page.name, keys.minOf { p.edges[4 * it] } >= pad - 0.5f)
            assertTrue(page.name, keys.maxOf { p.edges[4 * it + 2] } <= viewW - pad + 0.5f)
        }
    }

    @Test
    fun theSettingsOfferEveryArrangementAndShipTheCodeDefaults() {
        val arrays = res("values/arrays.xml")
        val values = items(arrays, "landscape_arrangement_values")
        assertEquals(LandscapeArrangement.entries.toSet(), values.map { LandscapeArrangement.fromPref(it) }.toSet())
        assertEquals(values.size, items(arrays, "landscape_arrangement_entries").size)
        val prefs = res("xml/keyboard_prefs.xml")
        assertEquals(Prefs.DEFAULT_LANDSCAPE_ARRANGEMENT, default(prefs, Prefs.LANDSCAPE_ARRANGEMENT))
        assertEquals("${Prefs.DEFAULT_HEIGHT_PCT_LANDSCAPE}", default(prefs, Prefs.KEYBOARD_HEIGHT_PCT_LANDSCAPE))
        assertEquals("${Prefs.DEFAULT_LANDSCAPE_SPLIT_GAP_PCT}", default(prefs, Prefs.LANDSCAPE_SPLIT_GAP_PCT))
    }
}
