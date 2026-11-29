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

package com.kinetica.keyboard.keys

import com.kinetica.keyboard.keys.EdgeSwipeBinding.Direction
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LayoutMutations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The implicit alternate-swipe layer synthesized from a layout. Hand-builds [KeyboardLayout]
 * and [Key], because the JVM test runtime stubs org.json and LayoutLoader cannot parse here.
 */
class EdgeSwipeBindingsTest {

    private fun charKey(
        id: String,
        y: Float,
        alternates: List<String>,
    ) = Key(
        id = id, type = KeyType.CHAR, label = id, output = id,
        x = 0f, y = y, w = 0.1f, h = 0.25f, alternates = alternates,
    )

    /** Mirrors qwerty.json geometry and alternates for the keys under test. */
    private fun layout(): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            // Top letter row (y = 0.00): digits, vowels list accents first.
            charKey("q", 0.00f, listOf("1")),
            charKey("e", 0.00f, listOf("è", "é", "ê", "ë", "ē", "3")),
            charKey("u", 0.00f, listOf("ù", "ú", "û", "ü", "ū", "7")),
            charKey("p", 0.00f, listOf("0")),
            // A key whose only alternate is a letter. It draws that letter, so it types it.
            charKey("w", 0.00f, listOf("ω")),
            // A key with no alternates at all draws nothing and stays unbound.
            charKey("k", 0.00f, emptyList()),
            // Home row (y = 0.25): never bound.
            charKey("a", 0.25f, listOf("à", "@")),
            // Bottom letter row (y = 0.50): symbols.
            charKey("z", 0.50f, listOf("ž", "ź", "ż", "'")),
            charKey("c", 0.50f, listOf("ç", "ć", ";")),
            charKey("v", 0.50f, listOf(":")),
            charKey("n", 0.50f, listOf("ñ", "ń", "!")),
            charKey("m", 0.50f, listOf("?")),
            // Non-letter keys sharing the bottom row are excluded by isLetter.
            Key("shift", KeyType.SHIFT, "⇧", "", 0f, 0.50f, 0.15f, 0.25f),
            Key("enter", KeyType.ENTER, "⏎", "", 0f, 0.75f, 0.15f, 0.25f),
        ),
    )

    private val empty = EdgeSwipeBindings(emptyList())

    private fun symbolKey(id: String, out: String, y: Float, alternates: List<String> = emptyList()) = Key(
        id = id, type = KeyType.CHAR, label = out, output = out,
        x = 0f, y = y, w = 0.1f, h = 0.25f, alternates = alternates,
    )

    /** Mirrors symbols.json rows and lists; `1` carries a list as a user's would. */
    private fun symbols(): KeyboardLayout = KeyboardLayout(
        name = "symbols", locale = "en_US",
        keys = listOf(
            symbolKey("d1", "1", 0.00f, listOf("¹", "½")),
            symbolKey("d2", "2", 0.00f),
            symbolKey("dollar", "$", 0.25f, listOf("€", "£")),
            Key("page2", KeyType.MODE_SYMBOLS2, "=\\<", "", 0f, 0.50f, 0.15f, 0.25f),
            symbolKey("quote", "\"", 0.50f, listOf("«", "»")),
            symbolKey("quest", "?", 0.50f, listOf("¿")),
            Key("backspace", KeyType.BACKSPACE, "⌫", "", 0.85f, 0.50f, 0.15f, 0.25f),
            symbolKey("comma", ",", 0.75f, listOf(";")),
        ),
    )

    private fun symbols2(): KeyboardLayout = KeyboardLayout(
        name = "symbols2", locale = "en_US",
        keys = listOf(
            symbolKey("euro", "€", 0.00f, listOf("₹")),
            symbolKey("lbracket", "[", 0.25f, listOf("⟨")),
            symbolKey("pi", "π", 0.50f, listOf("Π")),
        ),
    )

    @Test
    fun bothSymbolPagesFlickUpOnTheTopRowAndDownOnTheLowestSymbolRow() {
        // Reported in #57: the swipes worked on the letters only.
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), empty, listOf(symbols(), symbols2()))
        val page = symbols().keys.associateBy { it.id }
        assertEquals("¹", b.outputFor(page.getValue("d1"), Direction.UP))
        assertEquals("«", b.outputFor(page.getValue("quote"), Direction.DOWN))
        assertEquals("¿", b.outputFor(page.getValue("quest"), Direction.DOWN))
        assertEquals("₹", b.outputFor("euro", Direction.UP))
        assertEquals("Π", b.outputFor("pi", Direction.DOWN))
        // The other direction, the middle row, the bottom row and a key with no list: nothing.
        assertNull(b.outputFor(page.getValue("d1"), Direction.DOWN))
        assertNull(b.outputFor(page.getValue("quote"), Direction.UP))
        assertNull(b.outputFor(page.getValue("dollar"), Direction.UP))
        assertNull(b.outputFor(page.getValue("dollar"), Direction.DOWN))
        assertNull(b.outputFor("lbracket", Direction.UP))
        assertNull(b.outputFor(page.getValue("comma"), Direction.DOWN))
        assertNull(b.outputFor(page.getValue("d2"), Direction.UP))
        assertNull(b.outputFor("backspace", Direction.DOWN))
        // The letters keep theirs.
        assertEquals("1", b.outputFor("q", Direction.UP))
        assertEquals("?", b.outputFor("m", Direction.DOWN))
    }

    @Test
    fun aUserBindingOnASymbolsCharacterWinsOverItsCorner() {
        // Typed triggers are stored by character, and outputFor reads the key's id first: the
        // corner must not be there to win.
        val mine = EdgeSwipeBindings(
            listOf(
                EdgeSwipeBinding("1", Direction.UP, "one"),
                EdgeSwipeBinding("quote", Direction.DOWN, "q!"),
            ),
        )
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), mine, listOf(symbols()))
        val page = symbols().keys.associateBy { it.id }
        assertEquals("one", b.outputFor(page.getValue("d1"), Direction.UP))
        assertEquals("q!", b.outputFor(page.getValue("quote"), Direction.DOWN))
        org.junit.Assert.assertFalse(b.isImplicitUp(page.getValue("d1")))
        assertEquals("¿", b.outputFor(page.getValue("quest"), Direction.DOWN))
    }

    @Test
    fun theNumberPadGainsNothingFromTheSymbolPages() {
        // Its `1` types the same character as the page's, under an id of its own.
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), empty, listOf(symbols()))
        val pad = symbolKey("n1", "1", 0.00f, listOf("¹"))
        assertNull(b.outputFor(pad, Direction.UP))
        // Without the pages, as with the switch's old reach, the page is unbound.
        val lettersOnly = EdgeSwipeBindings.withImplicitAlternates(layout(), empty)
        assertNull(lettersOnly.outputFor(symbols().keys.first { it.id == "d1" }, Direction.UP))
    }

    @Test
    fun onlyTheTopRowsOwnCornerHintsAreImplicitUpFlicks() {
        val numbered = LayoutMutations.withNumberRow(LayoutMutations.withNumberRowSymbols(layout()))
        val b = EdgeSwipeBindings.withImplicitAlternates(numbered, empty)
        val byId = numbered.keys.associateBy { it.id }
        assertEquals(byId.getValue("q").hintChar, b.outputFor(byId.getValue("q"), Direction.UP))
        assertTrue(b.isImplicitUp(byId.getValue("q")))
        org.junit.Assert.assertFalse(b.isImplicitUp(byId.getValue("a")))
        org.junit.Assert.assertFalse(b.isImplicitUp(byId.getValue("z")))
        assertNull(b.outputFor("num_1", Direction.UP))
    }

    @Test
    fun anUpBindingTheUserSetIsNotImplicitEvenWithTheSameOutput() {
        val numbered = LayoutMutations.withNumberRow(layout())
        val q = numbered.keys.first { it.id == "q" }
        val explicit = EdgeSwipeBindings(listOf(EdgeSwipeBinding("q", Direction.UP, "1")))
        val b = EdgeSwipeBindings.withImplicitAlternates(numbered, explicit)
        assertEquals("1", b.outputFor(q, Direction.UP))
        org.junit.Assert.assertFalse(b.isImplicitUp(q))
    }

    @Test
    fun theNumbersRowLeavesTheFlicksOnTheirRows() {
        // The numbers row moves the letter rows to y 0.2 / 0.4 / 0.6. Fixed bands would lose the
        // top row's up-flicks and give the home row down-flicks.
        val b = EdgeSwipeBindings.withImplicitAlternates(LayoutMutations.withNumberRow(layout()), empty)
        assertEquals("1", b.outputFor("q", Direction.UP))
        assertEquals("?", b.outputFor("m", Direction.DOWN))
        assertNull(b.outputFor("a", Direction.DOWN))
        assertNull(b.outputFor("a", Direction.UP))
    }

    @Test
    fun topRowUpYieldsTheHintItShows() {
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), empty)
        assertEquals("1", b.outputFor("q", Direction.UP))
        assertEquals("0", b.outputFor("p", Direction.UP))
        // A vowel listing accents first draws the accent, so that is what it types. Turning
        // on "Prioritize numbers over accents" moves the hint and the swipe together.
        assertEquals("è", b.outputFor("e", Direction.UP))
        assertEquals("ù", b.outputFor("u", Direction.UP))
        // Top-row keys get no DOWN binding.
        assertNull(b.outputFor("q", Direction.DOWN))
    }

    @Test
    fun bottomRowDownYieldsTheHintItShows() {
        // The swipe once inserted the first non-letter alternate while the key drew its first
        // alternate, so "z" showed ž and typed \'.
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), empty)
        assertEquals("ž", b.outputFor("z", Direction.DOWN))
        assertEquals("ç", b.outputFor("c", Direction.DOWN))
        assertEquals("ñ", b.outputFor("n", Direction.DOWN))
        assertEquals("?", b.outputFor("m", Direction.DOWN))
        assertEquals(":", b.outputFor("v", Direction.DOWN))
        // Bottom-row keys get no UP binding.
        assertNull(b.outputFor("z", Direction.UP))
    }

    @Test
    fun homeRowAndNonLetterKeysAndAltlessKeysAreUnbound() {
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), empty)
        assertNull(b.outputFor("a", Direction.UP))
        assertNull(b.outputFor("a", Direction.DOWN))
        assertNull(b.outputFor("shift", Direction.DOWN))
        assertNull(b.outputFor("enter", Direction.UP))
        // No alternates at all means no hint and nothing to type.
        assertNull(b.outputFor("k", Direction.UP))
        // But a letter hint is still a hint: what it draws is what it types.
        assertEquals("ω", b.outputFor("w", Direction.UP))
    }

    @Test
    fun explicitBindingsShadowImplicitOnes() {
        // A binding the user set still wins over the hint; no shipped default does.
        val mine = EdgeSwipeBindings(
            listOf(EdgeSwipeBinding("z", Direction.DOWN, "@")),
        )
        val b = EdgeSwipeBindings.withImplicitAlternates(layout(), mine)
        assertEquals("@", b.outputFor("z", Direction.DOWN))
        // Keys the user has not bound keep the glyph they show.
        assertEquals("ç", b.outputFor("c", Direction.DOWN))
        assertEquals("1", b.outputFor("q", Direction.UP))
    }

    @Test
    fun theShippedDefaultsNoLongerContradictAKeysLabel() {
        // Old defaults made v draw ":" and type ",", b draw "/" and type ".", and x draw a quote
        // and open the emoji picker. Without them the rule has no exceptions; the picker keeps
        // its comma long-press route.
        val d = EdgeSwipeBindings.DEFAULTS
        assertNull(d.outputFor("v", Direction.DOWN))
        assertNull(d.outputFor("b", Direction.DOWN))
        assertNull(d.outputFor("x", Direction.DOWN))
        assertEquals("!", d.outputFor("backspace", Direction.UP))
        assertEquals("?", d.outputFor("enter", Direction.UP))
    }

    @Test
    fun shiftsSwipesReCaseTheWordByDefault() {
        val d = EdgeSwipeBindings.DEFAULTS
        assertEquals(EditorAction.CASE_UPPER.output, d.outputFor("shift", Direction.UP))
        assertEquals(EditorAction.CASE_TITLE.output, d.outputFor("shift", Direction.RIGHT))
        assertEquals(EditorAction.CASE_LOWER.output, d.outputFor("shift", Direction.DOWN))
        assertNull(d.outputFor("shift", Direction.LEFT))
    }

    @Test
    fun aSlideUpOnTheModeKeyOpensTheEditingPageAndAFreeSavedSetGetsIt() {
        assertEquals(EditorAction.EDIT_PAGE.output, EdgeSwipeBindings.DEFAULTS.outputFor("mode", Direction.UP))
        assertNull(EdgeSwipeBindings.DEFAULTS.outputFor("mode", Direction.DOWN))
        val other = EdgeSwipeBinding("enter", Direction.UP, "?")
        val filled = EdgeSwipeBindings(EdgeSwipeBindings.withEditPage(listOf(other)))
        assertEquals(EditorAction.EDIT_PAGE.output, filled.outputFor("mode", Direction.UP))
        // The user's own slide up on ?123 stays theirs.
        val mine = EdgeSwipeBinding("mode", Direction.UP, "x")
        assertEquals(listOf(mine), EdgeSwipeBindings.withEditPage(listOf(mine)))
        // Seeded twice, added once.
        val twice = EdgeSwipeBindings.withEditPage(EdgeSwipeBindings.withEditPage(emptyList()))
        assertEquals(1, twice.size)
    }

    @Test
    fun aSetSeededWithTheSlideDownMovesItUpOnceWhereUpIsFree() {
        // Down ran into the navigation bar: a set seeded with it gets the slide up instead.
        val down = EdgeSwipeBinding("mode", Direction.DOWN, EditorAction.EDIT_PAGE.output)
        val other = EdgeSwipeBinding("enter", Direction.UP, "?")
        val moved = EdgeSwipeBindings(EdgeSwipeBindings.withEditPageUp(listOf(other, down)))
        assertEquals(EditorAction.EDIT_PAGE.output, moved.outputFor("mode", Direction.UP))
        assertNull(moved.outputFor("mode", Direction.DOWN))
        assertEquals("?", moved.outputFor("enter", Direction.UP))
        // Up already the user's: nothing moves.
        val mine = EdgeSwipeBinding("mode", Direction.UP, "x")
        assertEquals(listOf(down, mine), EdgeSwipeBindings.withEditPageUp(listOf(down, mine)))
        // Down no longer opens the page: the user changed it, it stays.
        val changed = EdgeSwipeBinding("mode", Direction.DOWN, "y")
        assertEquals(listOf(changed), EdgeSwipeBindings.withEditPageUp(listOf(changed)))
        // A set never seeded with down is left as it is.
        assertEquals(listOf(other), EdgeSwipeBindings.withEditPageUp(listOf(other)))
    }

    @Test
    fun aSavedSetGetsShiftsSwipesOnlyWhereTheyAreFree() {
        // Saved before the defaults existed: shift up is the user's own, the rest is free.
        val mine = EdgeSwipeBinding("shift", Direction.UP, "!")
        val other = EdgeSwipeBinding("enter", Direction.UP, "?")
        val filled = EdgeSwipeBindings(EdgeSwipeBindings.withShiftCase(listOf(mine, other)))
        assertEquals("!", filled.outputFor("shift", Direction.UP))
        assertEquals("?", filled.outputFor("enter", Direction.UP))
        assertEquals(EditorAction.CASE_TITLE.output, filled.outputFor("shift", Direction.RIGHT))
        assertEquals(EditorAction.CASE_LOWER.output, filled.outputFor("shift", Direction.DOWN))
        assertEquals(4, filled.bindings.size)
        // A full set gains nothing.
        val full = EdgeSwipeBindings.DEFAULTS.bindings
        assertEquals(full, EdgeSwipeBindings.withShiftCase(full))
    }

    @Test
    fun theEmojiGestureIsNoLongerADefault() {
        assertTrue(
            "no shipped default may open the picker",
            EdgeSwipeBindings.DEFAULTS.bindings.none { it.output == EdgeSwipeBindings.ACTION_EMOJI },
        )
    }

    @Test
    fun spanishNKeyYieldsTheAccentItDraws() {
        // qwerty_es "n" = ["ñ","!","¡"] draws ñ, so it types ñ. A Spanish writer swiping
        // down on n wants the letter far more often than the bang, and turning on
        // "Prioritize numbers over accents" moves the hint and the swipe together.
        val es = KeyboardLayout(
            name = "qwerty_es", locale = "es_ES",
            // A top-row key too: the rows are read off the letters, so a lone key is no board.
            keys = listOf(charKey("q", 0.00f, listOf("1")), charKey("n", 0.50f, listOf("ñ", "!", "¡"))),
        )
        val b = EdgeSwipeBindings.withImplicitAlternates(es, empty)
        assertEquals("ñ", b.outputFor("n", Direction.DOWN))
    }
    // ---- collision warnings -------------------------------------------------

    private fun shadow(key: String, dir: EdgeSwipeBinding.Direction) =
        EdgeSwipeBindings.shadowedGesture(key, dir)

    @Test
    fun everyShippedDefaultIsSilent() {
        // The warning must never fire on a binding the app ships, or it is noise from the
        // first launch.
        for (b in EdgeSwipeBindings.DEFAULTS.bindings) {
            assertNull(
                "default ${b.keyId}/${b.direction} flagged as a conflict",
                shadow(b.keyId, b.direction),
            )
        }
    }

    @Test
    fun aHorizontalBindingOnALetterShadowsShortTypingSwipes() {
        // How the engine reads a two-letter word is a short sideways swipe, so a
        // left/right binding on a letter competes with typing itself.
        assertEquals(EdgeSwipeBindings.SHADOWS_TYPING_SWIPE,
            shadow("a", EdgeSwipeBinding.Direction.LEFT))
        assertEquals(EdgeSwipeBindings.SHADOWS_TYPING_SWIPE,
            shadow("z", EdgeSwipeBinding.Direction.RIGHT))
        // Vertical on a letter is the implicit digit/symbol layer and is fine.
        assertNull(shadow("a", EdgeSwipeBinding.Direction.UP))
        assertNull(shadow("v", EdgeSwipeBinding.Direction.DOWN))
    }

    @Test
    fun theSpecialKeysShadowTheirOwnSlides() {
        assertEquals(EdgeSwipeBindings.SHADOWS_CURSOR_SLIDE,
            shadow("space", EdgeSwipeBinding.Direction.LEFT))
        assertEquals(EdgeSwipeBindings.SHADOWS_STAGED_DELETE,
            shadow("backspace", EdgeSwipeBinding.Direction.LEFT))
        assertEquals(EdgeSwipeBindings.SHADOWS_LAYER_SLIDE,
            shadow("mode", EdgeSwipeBinding.Direction.RIGHT))
        assertEquals(EdgeSwipeBindings.SHADOWS_ENTER_POPUP,
            shadow("enter", EdgeSwipeBinding.Direction.LEFT))
    }

    @Test
    fun theSpacebarTakesUpAndDownOnly() {
        // Sideways is the cursor slide, armed long before a 30dp swipe could fire.
        assertTrue(EdgeSwipeBindings.refused("space", EdgeSwipeBinding.Direction.LEFT))
        assertTrue(EdgeSwipeBindings.refused("space", EdgeSwipeBinding.Direction.RIGHT))
        assertFalse(EdgeSwipeBindings.refused("space", EdgeSwipeBinding.Direction.UP))
        assertFalse(EdgeSwipeBindings.refused("space", EdgeSwipeBinding.Direction.DOWN))
        assertFalse(EdgeSwipeBindings.refused("backspace", EdgeSwipeBinding.Direction.LEFT))
        assertNull(shadow("space", EdgeSwipeBinding.Direction.UP))
    }

    @Test
    fun enterUpIsNotFlaggedBecauseItIsTheSameAnswerAsThePopup() {
        // The shipped default binds enter-up to "?", which is also the popup's primary, so
        // flagging it would call the app's own design a conflict.
        assertNull(shadow("enter", EdgeSwipeBinding.Direction.UP))
        assertNull(shadow("backspace", EdgeSwipeBinding.Direction.UP))
    }

    @Test
    fun anUnknownKeyIsNotGuessedAt() {
        // Multi-character ids that are not the special keys, and anything from a
        // layout this build does not know about.
        assertNull(shadow("apostrophe", EdgeSwipeBinding.Direction.LEFT))
        assertNull(shadow("comma", EdgeSwipeBinding.Direction.RIGHT))
        assertNull(shadow("", EdgeSwipeBinding.Direction.LEFT))
    }


    @Test
    fun aTypedKeyFiresWhereverThatCharacterIsAKey() {
        // Bound by `1`, it fires on the symbols page's `d1`, the numpad's `n1` and the
        // number row alike; bound by `,`, on the comma key. The id still wins where both exist.
        val bindings = EdgeSwipeBindings(
            listOf(
                EdgeSwipeBinding("1", Direction.UP, "one"),
                EdgeSwipeBinding(",", Direction.UP, "comma by char"),
                EdgeSwipeBinding("comma", Direction.DOWN, "comma by id"),
            ),
        )
        fun key(id: String, out: String) = Key(id, KeyType.CHAR, out, out, 0f, 0f, 0.1f, 0.25f)
        assertEquals("one", bindings.outputFor(key("d1", "1"), Direction.UP))
        assertEquals("one", bindings.outputFor(key("n1", "1"), Direction.UP))
        assertEquals("comma by char", bindings.outputFor(key("comma", ","), Direction.UP))
        assertEquals("comma by id", bindings.outputFor(key("comma", ","), Direction.DOWN))
        assertNull(bindings.outputFor(key("q", "q"), Direction.UP))
        assertNull(bindings.outputFor(Key("enter", KeyType.ENTER, "", "", 0f, 0f, 0.1f, 0.25f), Direction.UP))
    }

    @Test
    fun aHorizontalBindingOnAnyLetterShadowsTyping() {
        assertEquals(EdgeSwipeBindings.SHADOWS_TYPING_SWIPE, EdgeSwipeBindings.shadowedGesture("й", Direction.LEFT))
        assertEquals(EdgeSwipeBindings.SHADOWS_TYPING_SWIPE, EdgeSwipeBindings.shadowedGesture("ש", Direction.RIGHT))
        assertNull(EdgeSwipeBindings.shadowedGesture("1", Direction.LEFT))
        assertNull(EdgeSwipeBindings.shadowedGesture("й", Direction.UP))
    }

    @Test
    fun anEditedBindingKeepsItsKeyWhenTheKeyIsUnchanged() {
        assertEquals(",", EdgeSwipeBindings.typedKeyFor("comma"))
        assertEquals("v", EdgeSwipeBindings.typedKeyFor("v"))
        assertNull(EdgeSwipeBindings.typedKeyFor("enter"))
        assertEquals("comma", EdgeSwipeBindings.keyIdFor(',', existing = "comma"))
        assertEquals(";", EdgeSwipeBindings.keyIdFor(';', existing = "comma"))
        assertEquals("й", EdgeSwipeBindings.keyIdFor('й', existing = null))
    }
}
