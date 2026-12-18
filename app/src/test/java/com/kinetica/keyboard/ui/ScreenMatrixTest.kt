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

import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.keys.EditPage
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.layout.LayoutTransforms
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.layout.ScreenShape
import com.kinetica.keyboard.layout.SymbolRows
import com.kinetica.keyboard.settings.EditablePrefs
import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.KeyboardHeights
import com.kinetica.keyboard.settings.OrientationPrefs
import com.kinetica.keyboard.settings.PosturePrefs
import com.kinetica.keyboard.settings.Prefs
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Every page on every screen the keyboard is drawn on, through the view's own placement
 * ([LayoutTransforms.project]) and its own glyph sizes ([KeyGlyphs]).
 *
 * Screens: a phone upright and sideways, a square 600 dp screen, a book foldable's outer and inner
 * screens both ways, a tablet both ways; each at the shipped height, landscape sizes where the
 * keyboard takes them. Modes: full, split, one-handed both hands, aligned both sides, and each
 * landscape arrangement where one applies. Pages: the letters of every bundled layout, both symbol
 * pages, the numpad, the editing page; with and without the numbers row.
 *
 * Glyphs are compared on the pages a thumb switches between mid-word: the letters and both symbol
 * pages. The numpad and the editing page have five rows, so they match the letters' rows only with
 * the numbers row on.
 *
 * Postures: each screen reads its own (outer or large screen, upright or sideways), each posture
 * reads only its own layout and sizes, and a first visit to a large screen draws what that screen
 * drew before postures existed. The five layout invariants run on each posture's own sizes too.
 *
 * Each invariant is a checker that returns what it found; the matrix asks for nothing, and a broken
 * fixture per checker asks for something, so no checker passes by finding nothing ever.
 */
class ScreenMatrixTest {

    // ---------------------------------------------------------------- screens

    /** A screen in pixels at [density], the keyboard as wide as the screen. */
    data class Screen(val name: String, val wPx: Int, val hPx: Int, val density: Float) {
        val wDp: Int get() = (wPx / density).toInt()
        val hDp: Int get() = (hPx / density).toInt()

        /** Whether the keyboard takes its landscape sizes here, as the service reads it. */
        val landscape: Boolean get() = ScreenShape.landscape(
            wPx > hPx, wDp, hDp, min(wDp, hDp), Prefs.DEFAULT_SQUARE_AS_LANDSCAPE,
        )

        /** Whether the landscape arrangement applies, as the service reads it. */
        val arranged: Boolean get() =
            LandscapeArrangement.appliesTo(landscape, wDp, Prefs.DEFAULT_WIDE_ARRANGEMENT)

        /** The letter area's height at the shipped percentage. */
        val letterPx: Int get() = letterPxAt(if (landscape) Prefs.DEFAULT_HEIGHT_PCT_LANDSCAPE else Prefs.DEFAULT_HEIGHT_PCT)

        fun letterPxAt(pct: Int): Int = KeyboardHeights.targetPx(hPx, density, pct)

        /** The posture the service reads here: the phone's orientation and the short side. */
        val posture: Posture get() = Posture.of(wPx > hPx, min(wDp, hDp))
    }

    private val screens = listOf(
        Screen("phone upright", 1080, 2400, 2.625f),
        Screen("phone sideways", 2400, 1080, 2.625f),
        Screen("square 600 dp", 1650, 1800, 2.75f),
        Screen("foldable outer upright", 1080, 2092, 2.625f),
        Screen("foldable outer sideways", 2092, 1080, 2.625f),
        Screen("foldable inner upright", 1840, 2208, 2.625f),
        Screen("foldable inner sideways", 2208, 1840, 2.625f),
        Screen("tablet upright", 1600, 2560, 2f),
        Screen("tablet sideways", 2560, 1600, 2f),
    )

    /** One way the board is set up on a screen: mode, arrangement and the numbers row. */
    data class Setup(
        val screen: Screen,
        val mode: LayoutMode,
        val arrangement: LandscapeArrangement?,
        val numberRow: Boolean,
        /** A posture's own sizes, or the shipped ones. */
        val heightPct: Int? = null,
        val sidePadDp: Int = 0,
        val gapPct: Int = Prefs.DEFAULT_LANDSCAPE_SPLIT_GAP_PCT,
        val tag: String = "",
        val spacelessPct: Int = Prefs.DEFAULT_SPACELESS_WIDTH_PCT,
    ) {
        val viewW: Float get() = screen.wPx.toFloat()
        val viewH: Float get() =
            KeyboardHeights.boardPx(heightPct?.let(screen::letterPxAt) ?: screen.letterPx, numberRow).toFloat()
        val sidePadPx: Float get() = LayoutTransforms.sidePadPx(sidePadDp, screen.density, viewW)

        /** The same screen and mode, the numbers row aside: what glyph sizes are compared within. */
        val look: String get() = "${screen.name}$tag / $mode / ${arrangement ?: "-"}"

        override fun toString(): String = "$look / ${if (numberRow) "numbers row" else "no numbers row"}"
    }

    private fun setups(): List<Setup> = screens.flatMap { s ->
        val arrangements: List<LandscapeArrangement?> =
            if (s.arranged) LandscapeArrangement.values().toList() else listOf(null)
        LayoutMode.values().flatMap { mode ->
            // An arrangement is read on the full board only: one setup for every other mode.
            val own = if (mode == LayoutMode.FULL) arrangements else listOf(arrangements.first())
            own.flatMap { a -> listOf(false, true).map { Setup(s, mode, a, it) } }
        }
    } + postureSetups()

    /** Each screen as its posture's own layout and sizes draw it ([postureValues]). */
    private fun postureSetups(): List<Setup> {
        val prefs = posturePrefs()
        return screens.flatMap { s ->
            val c = KeyboardConfig.from(prefs, s.posture, s.landscape)
            val arrangement = c.landscapeArrangement.takeIf { LandscapeArrangement.appliesTo(s.landscape, s.wDp, c.wideArrangement) }
            listOf(false, true).map {
                Setup(s, c.layoutMode, arrangement, it, c.heightPct, c.sidePadDp, c.landscapeSplitGapPct, " (${s.posture.traceName} sizes)")
            }
        }
    }

    // ---------------------------------------------------------------- pages

    enum class Kind { LETTERS, SYMBOLS, NUMPAD, EDIT }

    /** A page placed on a setup: the keys as laid out and their pixel edges. */
    class Page(val name: String, val kind: Kind, val setup: Setup, p: LayoutTransforms.Projection) {
        val keys: List<Key> = p.layout.keys
        val unitPx: Float = p.unitPx
        val gapPx: Float get() = KeyGlyphs.gapPx(setup.screen.density, unitPx)
        private val e = p.edges
        val spaceless: FloatArray = p.spaceless
        fun left(i: Int) = e[4 * i]
        fun top(i: Int) = e[4 * i + 1]
        fun right(i: Int) = e[4 * i + 2]
        fun bottom(i: Int) = e[4 * i + 3]
        fun index(id: String): Int = keys.indexOfFirst { it.id == id }
        override fun toString(): String = "$name on $setup"
    }

    private fun assetPath(name: String): Path {
        val direct = Paths.get("src/main/assets/layouts/$name.json")
        return if (Files.exists(direct)) direct else Paths.get("app/src/main/assets/layouts/$name.json")
    }

    private fun unescape(s: String): String = s.replace("\\\"", "\"").replace("\\\\", "\\")

    /** A board from its JSON asset, one key per line; org.json is stubbed on the JVM. */
    private fun asset(name: String): KeyboardLayout {
        val p = assetPath(name)
        assumeTrue("$name not found", Files.exists(p))
        val lines = Files.readAllLines(p)
        fun field(line: String, f: String): String? =
            Regex(""""$f":\s*("((?:[^"\\]|\\.)*)"|[-0-9.]+)""").find(line)?.groupValues?.let {
                if (it[1].startsWith("\"")) unescape(it[2]) else it[1]
            }
        val script = lines.firstNotNullOfOrNull { l -> field(l, "script").takeIf { !l.contains("\"id\"") } }
        val alphabet = Alphabet.forScript(script ?: "latin")
        val keys = lines.filter { it.contains("\"id\"") }.map { line ->
            Key(
                field(line, "id")!!, KeyType.fromJson(field(line, "type")!!), field(line, "label").orEmpty(),
                field(line, "output").orEmpty(), field(line, "x")!!.toFloat(), field(line, "y")!!.toFloat(),
                field(line, "w")!!.toFloat(), field(line, "h")!!.toFloat(), hint = field(line, "hint"),
                alphabet = alphabet,
            )
        }
        return KeyboardLayout(name, "", keys, alphabet = alphabet)
    }

    private val alphaNames: List<String> by lazy {
        val dir = assetPath("qwerty").parent
        assumeTrue("layouts not found", Files.isDirectory(dir))
        Files.list(dir).use { s ->
            s.map { it.fileName.toString().removeSuffix(".json") }
                .filter { it.startsWith("qwerty") || it.startsWith("azerty") || it.startsWith("native_") }
                .sorted().toList()
        }
    }

    private val alphaBoards: Map<String, KeyboardLayout> by lazy { alphaNames.associateWith { asset(it) } }
    private val symbols by lazy { asset("symbols") }
    private val symbols2 by lazy { asset("symbols2") }
    private val numpad by lazy { asset("numpad") }
    private val edit by lazy { EditPage.parse(null).layout() }

    private fun place(layout: KeyboardLayout, kind: Kind, setup: Setup, name: String = layout.name): Page {
        // The numbers row as the service builds it: on the letters, and on both symbol pages.
        val board = when {
            !setup.numberRow -> layout
            kind == Kind.LETTERS -> LayoutMutations.withNumberRow(layout)
            kind == Kind.SYMBOLS -> SymbolRows.withNumberRow(layout, symbols2)
            else -> layout
        }
        val p = LayoutTransforms.project(
            board, setup.mode, setup.arrangement, setup.viewW, setup.viewH, setup.sidePadPx,
            setup.gapPct, setup.screen.density, setup.spacelessPct,
        )
        return Page(name, kind, setup, p)
    }

    /** The pages one setup shows, English letters first. */
    private fun pages(setup: Setup, allLetters: Boolean = false): List<Page> {
        val letters = if (allLetters) alphaBoards.values.toList() else listOf(alphaBoards.getValue("qwerty"))
        return letters.map { place(it, Kind.LETTERS, setup) } + listOf(
            place(symbols, Kind.SYMBOLS, setup),
            place(symbols2, Kind.SYMBOLS, setup),
            place(numpad, Kind.NUMPAD, setup),
            place(edit, Kind.EDIT, setup),
        )
    }

    // ---------------------------------------------------------------- postures

    /** The posture each screen must read: a tablet is a large screen, a cover screen the outer one. */
    private val expectedPosture = mapOf(
        "phone upright" to Posture.OUTER_UPRIGHT,
        "phone sideways" to Posture.OUTER_SIDEWAYS,
        "square 600 dp" to Posture.INNER_UPRIGHT,
        "foldable outer upright" to Posture.OUTER_UPRIGHT,
        "foldable outer sideways" to Posture.OUTER_SIDEWAYS,
        "foldable inner upright" to Posture.INNER_UPRIGHT,
        "foldable inner sideways" to Posture.INNER_SIDEWAYS,
        "tablet upright" to Posture.INNER_UPRIGHT,
        "tablet sideways" to Posture.INNER_SIDEWAYS,
    )

    /**
     * Screens read as the wrong posture by [resolve], and square screens read as landscape upright
     * on anything but a large screen: the square-screen rule and the large screen must agree.
     */
    private fun postureOff(resolve: (Screen) -> Posture): List<String> = screens.flatMap { s ->
        val got = resolve(s)
        listOfNotNull(
            "${s.name}: ${got.traceName}, not ${expectedPosture.getValue(s.name).traceName}"
                .takeIf { got != expectedPosture[s.name] },
            "${s.name}: square as landscape upright on the outer screen".takeIf { s.landscape && !got.sideways && !got.inner },
        )
    }

    /** One value of each posture's own per key, apart from every other posture's. */
    private val postureValues: Map<Posture, Map<String, Any>> = mapOf(
        Posture.OUTER_UPRIGHT to mapOf(
            Prefs.KEYBOARD_HEIGHT_PCT to 30, Prefs.LAYOUT_MODE to "one_handed_left", Prefs.SIDE_PAD_DP to 4,
            Prefs.SUGGESTION_BAR_DP to 40, Prefs.BOTTOM_PAD_DP to 2,
        ),
        Posture.OUTER_SIDEWAYS to mapOf(
            Prefs.KEYBOARD_HEIGHT_PCT to 40, Prefs.LAYOUT_MODE to "full", Prefs.SIDE_PAD_DP to 10,
            Prefs.SUGGESTION_BAR_DP to 30, Prefs.BOTTOM_PAD_DP to 6,
            Prefs.LANDSCAPE_ARRANGEMENT to "centered", Prefs.LANDSCAPE_SPLIT_GAP_PCT to 22,
        ),
        Posture.INNER_UPRIGHT to mapOf(
            Prefs.KEYBOARD_HEIGHT_PCT to 25, Prefs.LAYOUT_MODE to "full", Prefs.SIDE_PAD_DP to 16,
            Prefs.SUGGESTION_BAR_DP to 48, Prefs.BOTTOM_PAD_DP to 0,
            Prefs.LANDSCAPE_ARRANGEMENT to "split", Prefs.LANDSCAPE_SPLIT_GAP_PCT to 40,
        ),
        Posture.INNER_SIDEWAYS to mapOf(
            Prefs.KEYBOARD_HEIGHT_PCT to 35, Prefs.LAYOUT_MODE to "full", Prefs.SIDE_PAD_DP to 8,
            Prefs.SUGGESTION_BAR_DP to 36, Prefs.BOTTOM_PAD_DP to 4,
            Prefs.LANDSCAPE_ARRANGEMENT to "split", Prefs.LANDSCAPE_SPLIT_GAP_PCT to 55,
        ),
    )

    /** Every posture's values stored under its own keys, both large screens already visited. */
    private fun posturePrefs(): EditablePrefs {
        val stored = HashMap<String, Any>()
        for ((posture, values) in postureValues) {
            for ((k, v) in values) stored[Prefs.postureKey(k, posture)] = v
            if (posture.inner) stored[Prefs.postureSeenKey(posture)] = true
        }
        return EditablePrefs(stored)
    }

    /** What a config draws on a screen: board height, margins, layout, arrangement and its unit. */
    data class Drawn(
        val letterPx: Int,
        val sidePadPx: Float,
        val mode: LayoutMode,
        val arrangement: LandscapeArrangement?,
        val gapPct: Int,
        val barDp: Int,
        val bottomDp: Int,
        val unitPx: Float,
    )

    private fun drawn(s: Screen, c: KeyboardConfig): Drawn {
        val arrangement = c.landscapeArrangement.takeIf { LandscapeArrangement.appliesTo(s.landscape, s.wDp, c.wideArrangement) }
        val setup = Setup(s, c.layoutMode, arrangement, false, c.heightPct, c.sidePadDp, c.landscapeSplitGapPct)
        val unit = place(alphaBoards.getValue("qwerty"), Kind.LETTERS, setup).unitPx
        return Drawn(s.letterPxAt(c.heightPct), setup.sidePadPx, c.layoutMode, arrangement, c.landscapeSplitGapPct, c.suggestionBarDp, c.bottomPadDp, unit)
    }

    /**
     * Screens whose config, read by [configOf], is not their posture's own values, or draws the
     * same as another posture's would: a posture reading another's keys.
     */
    private fun crossReads(prefs: EditablePrefs, configOf: (Screen) -> KeyboardConfig): List<String> = screens.flatMap { s ->
        val own = postureValues.getValue(s.posture)
        val arrangedBy = postureValues.getValue(if (s.posture == Posture.OUTER_UPRIGHT) Posture.OUTER_SIDEWAYS else s.posture)
        val c = configOf(s)
        val out = ArrayList<String>()
        fun check(what: String, got: Any, want: Any) {
            if (got != want) out.add("${s.name}: $what $got, ${s.posture.traceName} has $want")
        }
        check("height", c.heightPct, own.getValue(Prefs.KEYBOARD_HEIGHT_PCT))
        check("layout", c.layoutMode, LayoutMode.fromPref(own.getValue(Prefs.LAYOUT_MODE) as String))
        check("side margin", c.sidePadDp, own.getValue(Prefs.SIDE_PAD_DP))
        check("bar", c.suggestionBarDp, own.getValue(Prefs.SUGGESTION_BAR_DP))
        check("bottom margin", c.bottomPadDp, own.getValue(Prefs.BOTTOM_PAD_DP))
        check("arrangement", c.landscapeArrangement, LandscapeArrangement.fromPref(arrangedBy.getValue(Prefs.LANDSCAPE_ARRANGEMENT) as String))
        check("split gap", c.landscapeSplitGapPct, arrangedBy.getValue(Prefs.LANDSCAPE_SPLIT_GAP_PCT))
        val mine = drawn(s, c)
        for (other in Posture.values().filter { it != s.posture }) {
            if (drawn(s, KeyboardConfig.from(prefs, other, s.landscape)) == mine) out.add("${s.name}: draws as ${other.traceName}")
        }
        out
    }

    /** A phone upgraded with its own portrait and landscape values, apart from each other. */
    private fun upgradedPrefs(): EditablePrefs = EditablePrefs(
        mapOf(
            Prefs.KEYBOARD_HEIGHT_PCT to 31, Prefs.KEYBOARD_HEIGHT_PCT_LANDSCAPE to 42,
            Prefs.LAYOUT_MODE to "full", Prefs.LANDSCAPE_ARRANGEMENT to "centered", Prefs.LANDSCAPE_SPLIT_GAP_PCT to 22,
            Prefs.SIDE_PAD_DP to 6, Prefs.landscapeTwin(Prefs.SIDE_PAD_DP) to 14,
            Prefs.SUGGESTION_BAR_DP to 40, Prefs.landscapeTwin(Prefs.SUGGESTION_BAR_DP) to 30,
            Prefs.BOTTOM_PAD_DP to 3, Prefs.landscapeTwin(Prefs.BOTTOM_PAD_DP) to 9,
        ),
    ).also { OrientationPrefs.migrate(it) }

    /**
     * Screens an upgrade moves: drawn after [visit] fills their posture, against what the same
     * prefs drew before postures existed (outer keys by the landscape rule alone).
     */
    private fun upgradeMoves(visit: (EditablePrefs, Posture, Boolean) -> Unit): List<String> = screens.mapNotNull { s ->
        val before = drawn(s, KeyboardConfig.from(upgradedPrefs(), landscape = s.landscape))
        val prefs = upgradedPrefs()
        visit(prefs, s.posture, s.landscape)
        val after = drawn(s, KeyboardConfig.from(prefs, s.posture, s.landscape))
        "${s.name}: $before became $after".takeIf { after != before }
    }

    // ---------------------------------------------------------------- checkers

    private val eps = 0.5f

    /** Keys that cover one another, leave the view or have no area. */
    private fun overlaps(page: Page): List<String> {
        val out = ArrayList<String>()
        val w = page.setup.viewW
        val h = page.setup.viewH
        for (i in page.keys.indices) {
            if (page.right(i) - page.left(i) <= eps || page.bottom(i) - page.top(i) <= eps) {
                out.add("$page: ${page.keys[i].id} has no area")
            }
            if (page.left(i) < -eps || page.top(i) < -eps || page.right(i) > w + eps || page.bottom(i) > h + eps) {
                out.add("$page: ${page.keys[i].id} leaves the view")
            }
            for (j in i + 1 until page.keys.size) {
                val dx = min(page.right(i), page.right(j)) - max(page.left(i), page.left(j))
                val dy = min(page.bottom(i), page.bottom(j)) - max(page.top(i), page.top(j))
                if (dx > eps && dy > eps) out.add("$page: ${page.keys[i].id} over ${page.keys[j].id} by $dx x $dy px")
            }
        }
        return out
    }

    /**
     * Where a letters page's spaceless zone leaves the left thumb's part of the spacebar: past where
     * the left half's own scale puts the layout's middle (read off the drawn letter left of it that
     * reaches furthest), or with no width. A split board's spacebar bridges the gap, so a share of
     * its drawn width ran into the gap.
     */
    private fun zoneOffLeftPart(page: Page): List<String> {
        val left = page.keys.indices.filter { page.keys[it].isLetter && page.keys[it].x + page.keys[it].w / 2f < 0.5f - 1e-3f }
        if (left.isEmpty()) return emptyList()
        val ref = left.maxBy { page.keys[it].x + page.keys[it].w }
        val k = page.keys[ref]
        val scale = (page.right(ref) - page.left(ref)) / k.w
        val middle = page.right(ref) + (0.5f - (k.x + k.w)) * scale
        val out = ArrayList<String>()
        for (i in page.keys.indices) {
            if (page.keys[i].type != KeyType.SPACE) continue
            val zone = page.spaceless[i]
            when {
                zone.isNaN() -> out.add("$page: ${page.keys[i].id} has no spaceless zone")
                zone <= page.left(i) + eps -> out.add("$page: ${page.keys[i].id}'s zone has no width")
                zone > middle + eps -> out.add(
                    "$page at ${page.setup.spacelessPct}%: zone ends at ${zone / page.setup.screen.density} dp, " +
                        "past the left thumb's part at ${middle / page.setup.screen.density} dp",
                )
            }
        }
        return out
    }

    /** Where [page]'s vertical extent leaves the letters'. */
    private fun heightMismatch(letters: Page, page: Page): List<String> {
        fun top(p: Page) = p.keys.indices.minOf { p.top(it) }
        fun bottom(p: Page) = p.keys.indices.maxOf { p.bottom(it) }
        val out = ArrayList<String>()
        if (abs(top(page) - top(letters)) > eps) out.add("$page: top ${top(page)} against the letters' ${top(letters)}")
        if (abs(bottom(page) - bottom(letters)) > eps) {
            out.add("$page: bottom ${bottom(page)} against the letters' ${bottom(letters)}")
        }
        return out
    }

    /**
     * The keys a thumb finds blind on every page that types: backspace, the corner key above the
     * mode key, and the bottom row. By id, the letters' first.
     */
    private val mainKeys = mapOf(
        "symbols" to listOf("shift" to "page2", "backspace" to "backspace", "mode" to "abc",
            "comma" to "comma", "space" to "space", "period" to "period", "enter" to "enter"),
        "symbols2" to listOf("shift" to "page1", "backspace" to "backspace", "mode" to "abc",
            "comma" to "comma", "space" to "space", "period" to "period", "enter" to "enter"),
    )

    /** Main keys of [page] that sit elsewhere than the letters' own. */
    private fun mainKeysMoved(letters: Page, page: Page): List<String> {
        val pairs = mainKeys[page.name] ?: return emptyList()
        val out = ArrayList<String>()
        for ((a, b) in pairs) {
            val i = letters.index(a)
            val j = page.index(b)
            if (i < 0 || j < 0) {
                out.add("$page: $a or $b missing")
                continue
            }
            val d = maxOf(
                abs(letters.left(i) - page.left(j)), abs(letters.top(i) - page.top(j)),
                abs(letters.right(i) - page.right(j)), abs(letters.bottom(i) - page.bottom(j)),
            )
            if (d > eps) out.add("$page: $b ${d}px from the letters' $a")
        }
        return out
    }

    /** Whether the board is held to one side, so rows centre on the board, not the view. */
    private fun anchored(mode: LayoutMode): Boolean = mode in setOf(
        LayoutMode.ONE_HANDED, LayoutMode.ONE_HANDED_LEFT, LayoutMode.LEFT_ALIGNED, LayoutMode.RIGHT_ALIGNED,
    )

    /** Rows whose centre is off the board's: the view's centre, or the held board's own. */
    private fun rowsOffCentre(page: Page): List<String> {
        // A row is every key across the band below one top edge: the numpad's enter spans two.
        val tops = page.keys.indices.map { page.top(it) }.distinctBy { Math.round(it * 10f) }
        val rows = tops.map { t -> page.keys.indices.filter { page.top(it) <= t + eps && page.bottom(it) > t + eps } }
        val boardCentre = if (anchored(page.setup.mode)) {
            (page.keys.indices.minOf { page.left(it) } + page.keys.indices.maxOf { page.right(it) }) / 2f
        } else {
            page.setup.viewW / 2f
        }
        val out = ArrayList<String>()
        for (row in rows) {
            val centre = (row.minOf { page.left(it) } + row.maxOf { page.right(it) }) / 2f
            if (abs(centre - boardCentre) > 1f) {
                out.add("$page: row of ${page.keys[row.first()].id} centred at $centre, the board at $boardCentre")
            }
        }
        return out
    }

    /** The letters' key width in pixels, the narrowest letter, as the decoder's kw. */
    private fun kwPx(letters: Page): Float =
        letters.keys.indices.filter { letters.keys[it].isLetter }.minOf { letters.right(it) - letters.left(it) }

    /** One setup's letter key and gap, in dp so screens of every density compare. */
    data class GapSample(val setup: Setup, val kwDp: Float, val gapDp: Float) {
        val share: Float get() = gapDp / kwDp
    }

    /**
     * Gaps that do not narrow with the keys, against the first sample (the phone upright): a larger
     * share of a key than the phone's anywhere; a smaller share on keys no wider than the phone's;
     * a narrower gap on wider keys.
     */
    private fun gapOffScale(samples: List<GapSample>, tolerance: Float): List<String> {
        val ref = samples.first()
        val out = ArrayList<String>()
        for (s in samples) {
            val share = "%.3f kw against the phone's %.3f".format(s.share, ref.share)
            if (s.share > ref.share * (1f + tolerance)) out.add("${s.setup}: gap $share")
            if (s.kwDp <= ref.kwDp + 1e-3f && s.share < ref.share * (1f - tolerance)) out.add("${s.setup}: gap $share")
        }
        val sorted = samples.sortedBy { it.kwDp }
        for (k in 1 until sorted.size) {
            val a = sorted[k - 1]
            val b = sorted[k]
            if (b.gapDp < a.gapDp - 0.01f) out.add("${b.setup}: gap ${b.gapDp} dp on ${b.kwDp} dp keys, ${a.gapDp} dp on ${a.kwDp} dp")
        }
        return out
    }

    /** The glyph class a key's label belongs to, or null for a key that draws none. */
    private fun glyphClass(k: Key): String? = when {
        k.type == KeyType.SPACE || k.label.isEmpty() -> null
        EditorAction.of(k.output) != null -> "icon"
        k.isLetter -> "letter"
        k.label.length > 1 -> "word"
        k.type == KeyType.CHAR -> "char"
        else -> "action"
    }

    /** The size the view draws [page]'s key [i]'s glyph at, gap off its rect as drawn. */
    private fun glyphPx(page: Page, i: Int, gapPx: Float = page.gapPx): Float {
        val h = page.bottom(i) - page.top(i) - 2f * gapPx
        val k = page.keys[i]
        return if (EditorAction.of(k.output) != null) KeyGlyphs.iconPx(h) else KeyGlyphs.labelPx(k.label, h)
    }

    /**
     * Glyph classes whose sizes spread past [tolerance] across [pages], all on one screen and mode:
     * max over min less one.
     */
    private fun glyphSpread(pages: List<Page>, gapOf: (Page) -> Float, tolerance: Float): List<String> {
        val byClass = HashMap<String, MutableList<Pair<String, Float>>>()
        for (p in pages) {
            val gap = gapOf(p)
            for (i in p.keys.indices) {
                val c = glyphClass(p.keys[i]) ?: continue
                byClass.getOrPut(c) { ArrayList() }.add("${p.keys[i].id} on ${p.name}${if (p.setup.numberRow) " + numbers row" else ""}" to glyphPx(p, i, gap))
            }
        }
        val out = ArrayList<String>()
        for ((c, sizes) in byClass) {
            val lo = sizes.minByOrNull { it.second }!!
            val hi = sizes.maxByOrNull { it.second }!!
            if (hi.second / lo.second - 1f > tolerance) {
                out.add("${pages.first().setup.look}: $c glyphs ${lo.second} (${lo.first}) to ${hi.second} (${hi.first})")
            }
        }
        return out
    }

    private fun report(found: List<String>): String =
        "${found.size} found:\n" + found.take(25).joinToString("\n")

    // ---------------------------------------------------------------- the matrix

    @Test
    fun theMatrixCoversEveryScreenModeAndPage() {
        val all = setups()
        assertTrue("screens", all.map { it.screen }.distinct().size == 9)
        assertTrue("an arranged screen", all.any { it.arrangement == LandscapeArrangement.SPLIT })
        assertTrue("a plain screen", all.any { it.arrangement == null })
        assertTrue("square sizes as landscape", screens.first { it.name == "square 600 dp" }.landscape)
        assertTrue("an inner screen upright as landscape", screens.first { it.name == "foldable inner upright" }.landscape)
        assertTrue("a tablet upright arranged, not landscape", screens.first { it.name == "tablet upright" }.let { it.arranged && !it.landscape })
        assertTrue("every alphabet's letters: $alphaNames", alphaNames.size >= 17 && alphaNames.any { it.startsWith("native_") })
        assertTrue("all four kinds", pages(all.first()).map { it.kind }.toSet() == Kind.values().toSet())
    }

    @Test
    fun noKeyIsOverAnother() {
        val found = setups().flatMap { s -> pages(s, allLetters = true).flatMap(::overlaps) }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun everyPageIsAsTallAsTheLettersWithTheMainKeysInPlace() {
        val found = setups().flatMap { s ->
            val all = pages(s)
            val letters = all.first()
            all.drop(1).flatMap { heightMismatch(letters, it) + mainKeysMoved(letters, it) }
        }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun rowsAreCentred() {
        val found = setups().flatMap { s -> pages(s, allLetters = true).flatMap(::rowsOffCentre) }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun gapsScaleWithKeyWidth() {
        val samples = setups().map { s ->
            val letters = place(alphaBoards.getValue("qwerty"), Kind.LETTERS, s)
            val d = s.screen.density
            assertTrue("$s: the gap's key is the letters'", abs(letters.unitPx - kwPx(letters)) < eps)
            GapSample(s, kwPx(letters) / d, letters.gapPx / d)
        }
        val found = gapOffScale(samples, GAP_TOLERANCE)
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun glyphSizesOfEachClassHoldOnEachScreen() {
        val found = setups().groupBy { it.look }.values.flatMap { group ->
            val typing = group.flatMap { s -> pages(s).filter { it.kind == Kind.LETTERS || it.kind == Kind.SYMBOLS } }
            glyphSpread(typing, { it.gapPx }, GLYPH_TOLERANCE)
        }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun theSpacelessZoneSitsInsideTheLeftThumbsPart() {
        val pcts = listOf(LayoutTransforms.SPACELESS_MIN_PCT, Prefs.DEFAULT_SPACELESS_WIDTH_PCT, LayoutTransforms.SPACELESS_MAX_PCT)
        val found = setups().flatMap { s ->
            pcts.flatMap { pct ->
                val at = s.copy(spacelessPct = pct)
                alphaBoards.values.flatMap { zoneOffLeftPart(place(it, Kind.LETTERS, at)) }
            }
        }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun everyScreenReadsItsPosture() {
        val found = postureOff { it.posture }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun eachPostureReadsOnlyItsOwnLayoutAndSizes() {
        val prefs = posturePrefs()
        val found = crossReads(prefs) { KeyboardConfig.from(prefs, it.posture, it.landscape) }
        assertTrue(report(found), found.isEmpty())
    }

    @Test
    fun aFirstVisitToALargeScreenMovesNothing() {
        val found = upgradeMoves { p, posture, landscape -> PosturePrefs.visit(p, posture, landscape) }
        assertTrue(report(found), found.isEmpty())
    }

    // ---------------------------------------------------------------- broken fixtures

    private val phone = Setup(screens.first(), LayoutMode.FULL, null, numberRow = false)

    private fun fixture(name: String, kind: Kind, keys: List<Key>, setup: Setup = phone): Page =
        place(KeyboardLayout(name, "", keys), kind, setup)

    @Test
    fun theOverlapCheckFindsTwoKeysOnOneSpot() {
        val q = alphaBoards.getValue("qwerty")
        val broken = q.keys.map { if (it.id == "w") it.copy(x = it.x - 0.05f) else it }
        assertTrue(overlaps(place(q, Kind.LETTERS, phone)).isEmpty())
        assertTrue(overlaps(fixture("broken", Kind.LETTERS, broken)).any { "q over w" in it })
        val outside = q.keys.map { if (it.id == "p") it.copy(w = 0.2f) else it }
        assertTrue(overlaps(fixture("broken", Kind.LETTERS, outside)).any { "leaves the view" in it })
    }

    @Test
    fun theHeightCheckFindsAShortPageAndAMovedKey() {
        val letters = place(alphaBoards.getValue("qwerty"), Kind.LETTERS, phone)
        val ok = place(symbols, Kind.SYMBOLS, phone)
        assertTrue(heightMismatch(letters, ok).isEmpty() && mainKeysMoved(letters, ok).isEmpty())
        val short = fixture("symbols", Kind.SYMBOLS, symbols.keys.map { it.copy(y = it.y * 0.9f, h = it.h * 0.9f) })
        assertTrue(heightMismatch(letters, short).any { "bottom" in it })
        val moved = fixture("symbols", Kind.SYMBOLS, symbols.keys.map { if (it.id == "backspace") it.copy(x = 0.8f) else it })
        assertTrue(mainKeysMoved(letters, moved).any { "backspace" in it })
    }

    @Test
    fun theCentreCheckFindsARowOffCentre() {
        val q = alphaBoards.getValue("qwerty")
        assertTrue(rowsOffCentre(place(q, Kind.LETTERS, phone)).isEmpty())
        val broken = q.keys.map { if (it.y == 0.25f && it.isLetter) it.copy(x = it.x + 0.04f) else it }
        assertTrue(rowsOffCentre(fixture("broken", Kind.LETTERS, broken)).any { "row of a" in it })
        val held = Setup(screens.first(), LayoutMode.ONE_HANDED, null, numberRow = false)
        assertTrue("a held board centres on itself", rowsOffCentre(place(q, Kind.LETTERS, held)).isEmpty())
        assertTrue(rowsOffCentre(fixture("broken", Kind.LETTERS, broken, held)).any { "row of a" in it })
    }

    @Test
    fun theGapCheckFindsAFixedGapAndAGapThatGrowsAsKeysShrink() {
        fun sample(kwDp: Float, gapDp: Float) = GapSample(phone, kwDp, gapDp)
        val narrowing = listOf(sample(41f, 2.5f), sample(31f, 1.9f), sample(80f, 2.5f))
        assertTrue(gapOffScale(narrowing, GAP_TOLERANCE).isEmpty())
        val fixed = listOf(sample(41f, 2.5f), sample(31f, 2.5f))
        assertTrue(gapOffScale(fixed, GAP_TOLERANCE).any { "0.081 kw" in it })
        val growing = listOf(sample(41f, 2.5f), sample(80f, 2f))
        assertTrue(gapOffScale(growing, GAP_TOLERANCE).any { "on 80.0 dp keys" in it })
    }

    @Test
    fun theGlyphCheckFindsAPageDrawnTaller() {
        val q = alphaBoards.getValue("qwerty")
        val ok = listOf(place(q, Kind.LETTERS, phone), place(symbols, Kind.SYMBOLS, phone))
        assertTrue(glyphSpread(ok, { it.gapPx }, GLYPH_TOLERANCE).isEmpty())
        // Three rows filling the board: each a third taller than the letters'.
        val tall = fixture("symbols", Kind.SYMBOLS, symbols.keys.filter { it.y > 0f }.map { it.copy(y = (it.y - 0.25f) / 0.75f, h = it.h / 0.75f) })
        assertTrue(glyphSpread(ok + tall, { it.gapPx }, GLYPH_TOLERANCE).any { "char glyphs" in it })
    }

    @Test
    fun theZoneCheckFindsAShareOfTheBridgedSpacebar() {
        // The old rule: 30% of the spacebar as drawn, which a split board widens by its gap.
        val sideways = Setup(screens.first { it.name == "phone sideways" }, LayoutMode.FULL, LandscapeArrangement.SPLIT, numberRow = false)
        val q = alphaBoards.getValue("qwerty")
        val ok = place(q, Kind.LETTERS, sideways)
        assertTrue(zoneOffLeftPart(ok).isEmpty())
        val p = LayoutTransforms.project(
            q, sideways.mode, sideways.arrangement, sideways.viewW, sideways.viewH, sideways.sidePadPx,
            sideways.gapPct, sideways.screen.density,
        )
        val old = FloatArray(q.keys.size) { i ->
            if (q.keys[i].type == KeyType.SPACE) p.edges[4 * i] + 0.30f * (p.edges[4 * i + 2] - p.edges[4 * i]) else Float.NaN
        }
        val broken = Page("qwerty", Kind.LETTERS, sideways, LayoutTransforms.Projection(p.layout, p.edges, p.unitPx, old))
        assertTrue(zoneOffLeftPart(broken).any { "past the left thumb's part" in it })
        val none = Page("qwerty", Kind.LETTERS, sideways, LayoutTransforms.Projection(p.layout, p.edges, p.unitPx))
        assertTrue(zoneOffLeftPart(none).any { "has no spaceless zone" in it })
    }

    @Test
    fun thePostureCheckFindsAScreenReadByOrientationAlone() {
        val found = postureOff { Posture.of(it.wPx > it.hPx, 0) }
        assertTrue(found.any { "tablet upright: outer_upright, not inner_upright" in it })
        assertTrue(found.any { "square as landscape upright on the outer screen" in it })
    }

    @Test
    fun theCrossReadCheckFindsTheOrientationReader() {
        // The reader before postures: a large screen took the outer screen's keys.
        val prefs = posturePrefs()
        val found = crossReads(prefs) { KeyboardConfig.from(prefs, landscape = it.landscape) }
        assertTrue(found.any { it.startsWith("tablet sideways: height 40") })
        assertTrue(found.any { it.startsWith("foldable inner upright:") })
        assertTrue(found.none { it.startsWith("phone upright:") || it.startsWith("phone sideways:") })
    }

    @Test
    fun theUpgradeCheckFindsAVisitFromTheOtherWayUp() {
        val found = upgradeMoves { p, posture, landscape -> PosturePrefs.visit(p, posture, !landscape) }
        assertTrue(found.any { it.startsWith("foldable inner upright:") })
        assertTrue(found.any { it.startsWith("tablet upright:") })
    }

    private companion object {
        /** How far a gap's share of its key may sit from the phone's: rounding to whole pixels only. */
        const val GAP_TOLERANCE = 0.02f

        /** How far apart one class's glyphs may be across the pages that type, on one screen and mode. */
        const val GLYPH_TOLERANCE = 0.02f
    }
}
