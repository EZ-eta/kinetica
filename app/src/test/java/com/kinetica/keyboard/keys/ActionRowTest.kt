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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shortcut row's four decisions: which actions exist, what each draws, what order they
 * come in, and which are worth offering. Neither surface that renders them has a JVM test
 * harness, so this is where they are pinned.
 */
class ActionRowTest {

    @Test
    fun everyActionIsOfferable() {
        // An action the row could not offer would be a silent gap between the pickers and
        // this list, the bug the edge-swipe editor once had.
        assertEquals(EditorAction.entries.toSet(), ActionRow.ALL.toSet())
        assertEquals(ActionRow.ALL.size, ActionRow.ALL.distinct().size)
    }

    @Test
    fun everyGlyphIsShortAndDistinct() {
        // The ?123 popup draws a cell with no measuring and no clipping, so a long label
        // overlaps its neighbours instead of shrinking. Three characters is the widest
        // thing proven to work there.
        val glyphs = ActionRow.ALL.map { ActionRow.glyph(it) }
        for (g in glyphs) {
            assertTrue(g, g.isNotEmpty() && g.length <= 3)
        }
        assertEquals(glyphs.size, glyphs.distinct().size)
    }

    @Test
    fun theVoiceCellIsASoundWaveNotLetters() {
        // The gate read `MIC` as text on the bar. A colour emoji would not theme, so a symbol
        // from the fonts that already draw `⧉`.
        val g = ActionRow.glyph(EditorAction.DICTATE)
        assertEquals("∿", g)
        assertTrue(g.none { it.isLetter() })
        assertEquals("∿${ActionRow.ACTION_MARK}", ActionRow.glyphForToken(":dictate"))
        assertEquals(EditorAction.DICTATE, ActionRow.actionForGlyph(ActionRow.glyphForToken(":dictate")!!))
    }

    @Test
    fun theEmojiSearchCellIsASearchSignNotAnEmoji() {
        // The magnifiers are colour emoji, which would not theme; `\u2315` is in Noto Sans Symbols.
        val g = ActionRow.glyph(EditorAction.EMOJI_SEARCH)
        assertEquals("\u2315", g)
        assertEquals(EditorAction.EMOJI_SEARCH, ActionRow.actionForGlyph(g))
        assertEquals(null, ActionRow.notice(EditorAction.EMOJI_SEARCH, state()))
        assertFalse("off by default: the user puts it on the bar", EditorAction.EMOJI_SEARCH.name in ActionRow.DEFAULT)
    }

    @Test
    fun theDefaultsAreTheFourAtTheFrontAndTheClipboard() {
        // New actions append, so turning one on does not move cells a user already knows.
        assertEquals(ActionRow.DEFAULT - EditorAction.CLIPS.name, ActionRow.ALL.take(4).map { it.name }.toSet())
        // With the history off by default too: its pane offers the switch.
        assertTrue(EditorAction.CLIPS.name in ActionRow.DEFAULT)
        assertEquals(EditorAction.CLIPS, ActionRow.resolve(ActionRow.DEFAULT, 2, 10).last())
        for (name in ActionRow.DEFAULT) {
            assertTrue(name, ActionRow.ALL.any { it.name == name })
        }
    }

    /** An editing page key says what it sent, as a chord does; text says nothing. */
    @Test
    fun anEditingPageKeySaysWhatItSent() {
        assertEquals(ActionRow.Notice.Sent(EditorAction.HOME), ActionRow.pageKeyNotice(EditorAction.HOME.output, state()))
        assertEquals(ActionRow.Notice.Combo("Ctrl+Left"), ActionRow.pageKeyNotice("combo:ctrl+left", state()))
        assertEquals(ActionRow.Notice.Combo("Shift+Tab"), ActionRow.pageKeyNotice("combo:shift+tab", state()))
        // A toggle names the state it leaves.
        assertEquals(
            ActionRow.Notice.Toggle(EditorAction.SELECT_MODE, true),
            ActionRow.pageKeyNotice(EditorAction.SELECT_MODE.output, state()),
        )
        assertEquals(null, ActionRow.pageKeyNotice("™", state()))
        // Every key of the default page says something.
        for (out in EditPage.DEFAULT.rows.flatten()) {
            assertTrue(out, ActionRow.pageKeyNotice(out, state()) != null)
        }
    }

    @Test
    fun theUsersOrderIsTheRowsOrder() {
        val chosen = setOf("EXPANDIFY", "SETTINGS", "UNDO")
        assertEquals(
            listOf(EditorAction.UNDO, EditorAction.EXPANDIFY, EditorAction.SETTINGS),
            ActionRow.resolve(chosen, 2, 10, order = listOf("UNDO", "EXPANDIFY", "SETTINGS")),
        )
    }

    @Test
    fun aChosenActionTheOrderMissesComesAfterInCanonicalOrder() {
        // A selection made before ordering existed, or an action turned on elsewhere.
        assertEquals(
            listOf(EditorAction.UNDO, EditorAction.SETTINGS, EditorAction.EXPANDIFY),
            ActionRow.ordered(setOf("EXPANDIFY", "SETTINGS", "UNDO"), listOf("UNDO")),
        )
    }

    @Test
    fun unknownAndUnchosenNamesInTheOrderAreDropped() {
        // An order written by another build, or naming an action turned off since.
        assertEquals(
            listOf(EditorAction.PASTE, EditorAction.SETTINGS),
            ActionRow.ordered(setOf("SETTINGS", "PASTE"), listOf("GONE", "PASTE", "UNDO", "PASTE", "SETTINGS")),
        )
    }

    @Test
    fun theOrderIsCutAfterOrderingNotBefore() {
        // The first ones the user put in front are the ones a narrow bar keeps.
        assertEquals(
            listOf(EditorAction.PASTE),
            ActionRow.resolve(setOf("SETTINGS", "PASTE"), 2, maxCells = 1, order = listOf("PASTE")),
        )
    }

    @Test
    fun anOrderRoundTripsThroughItsStoredForm() {
        val order = listOf(EditorAction.TIME, EditorAction.PASTE)
        assertEquals(listOf("TIME", "PASTE"), ActionRow.decodeOrder(ActionRow.encodeOrder(order)))
        assertEquals(emptyList<String>(), ActionRow.decodeOrder(null))
        assertEquals(emptyList<String>(), ActionRow.decodeOrder(" , "))
    }

    @Test
    fun theRowIsCanonicallyOrderedWhateverOrderItIsChosenIn() {
        // With no stored order, the set carries membership and the order is ALL's.
        // A Set has no iteration order to trust.
        val chosen = setOf("EXPANDIFY", "SETTINGS", "UNDO")
        assertEquals(
            listOf(EditorAction.SETTINGS, EditorAction.UNDO, EditorAction.EXPANDIFY),
            ActionRow.resolve(chosen, enabledLanguages = 2, maxCells = 10),
        )
    }

    @Test
    fun theLanguageCellDropsOutBelowTwoLanguages() {
        // cycleLanguage returns silently with one language, so the cell would be a button
        // that does nothing. The spacebar hides its language code on the same test.
        assertFalse(ActionRow.available(EditorAction.NEXT_LANGUAGE, enabledLanguages = 1))
        assertTrue(ActionRow.available(EditorAction.NEXT_LANGUAGE, enabledLanguages = 2))
        assertEquals(
            listOf(EditorAction.SETTINGS),
            ActionRow.resolve(setOf("SETTINGS", "NEXT_LANGUAGE"), 1, 10),
        )
    }

    @Test
    fun everyOtherActionIsAlwaysAvailable() {
        for (a in ActionRow.ALL) {
            // The language switch needs two languages; the kaomoji action, Kaomoji and symbols on.
            if (a == EditorAction.NEXT_LANGUAGE || a == EditorAction.KAOMOJI) continue
            assertTrue(a.name, ActionRow.available(a, enabledLanguages = 1))
        }
    }

    @Test
    fun theRowIsCutToWhatFits() {
        // A cell narrower than a thumb is not a shortcut. The bar keeps the front of the row
        // instead of shrinking all of it.
        assertEquals(2, ActionRow.resolve(ActionRow.DEFAULT, 2, maxCells = 2).size)
        assertEquals(emptyList<EditorAction>(), ActionRow.resolve(ActionRow.DEFAULT, 2, 0))
    }

    @Test
    fun cellsThatFitIsTheBarsOwnArithmetic() {
        assertEquals(5, ActionRow.cellsThatFit(availablePx = 360f, minCellPx = 72f))
        assertEquals(4, ActionRow.cellsThatFit(availablePx = 359f, minCellPx = 72f))
        assertEquals(0, ActionRow.cellsThatFit(availablePx = 10f, minCellPx = 72f))
        // Before layout the width is zero, and zero cells is the right answer then.
        assertEquals(0, ActionRow.cellsThatFit(availablePx = 0f, minCellPx = 72f))
        assertEquals(0, ActionRow.cellsThatFit(availablePx = 360f, minCellPx = 0f))
    }

    // ---- the one-handed toggle -------------------------------------------------------

    @Test
    fun leavingOneHandedRemembersWhichItWas() {
        // A left-hander who toggles off and on must not be handed the right-hand default.
        val off = ActionRow.oneHandedToggle(current = "left", remembered = null)
        assertEquals(ActionRow.FULL, off.mode)
        assertEquals("left", off.remember)
        val on = ActionRow.oneHandedToggle(current = ActionRow.FULL, remembered = "left")
        assertEquals("left", on.mode)
    }

    @Test
    fun theFirstToggleWithNothingRememberedUsesTheNamedMode() {
        val on = ActionRow.oneHandedToggle(current = ActionRow.FULL, remembered = null)
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, on.mode)
    }

    @Test
    fun aRememberedFullIsIgnoredSoTheToggleCannotStick() {
        // Writing "full" into the memory would make the toggle a no-op forever.
        val on = ActionRow.oneHandedToggle(ActionRow.FULL, remembered = ActionRow.FULL)
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, on.mode)
    }

    @Test
    fun turningItOffNeverOverwritesTheMemoryWithFull() {
        assertEquals(null, ActionRow.oneHandedToggle(ActionRow.FULL, "split").remember)
        assertEquals("split", ActionRow.oneHandedToggle("split", null).remember)
    }

    // ---- the one-handed cycle -------------------------------------------------------

    @Test
    fun theCycleGoesLeftThenRightThenFullWidth() {
        // Three presses from full width visit both sides and come back.
        val first = ActionRow.oneHandedCycle(ActionRow.FULL)
        assertEquals(ActionRow.ONE_HANDED_LEFT, first.mode)
        val second = ActionRow.oneHandedCycle(first.mode)
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, second.mode)
        val third = ActionRow.oneHandedCycle(second.mode)
        assertEquals(ActionRow.FULL, third.mode)
    }

    @Test
    fun theCycleStartsAtLeftFromEveryOtherMode() {
        for (mode in listOf("split", "left", "right", "something_new")) {
            assertEquals(mode, ActionRow.ONE_HANDED_LEFT, ActionRow.oneHandedCycle(mode).mode)
        }
    }

    @Test
    fun theCycleRemembersTheSideSoTheToggleKeepsIt() {
        assertEquals(ActionRow.ONE_HANDED_LEFT, ActionRow.oneHandedCycle(ActionRow.FULL).remember)
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, ActionRow.oneHandedCycle(ActionRow.ONE_HANDED_LEFT).remember)
        // Leaving the right side for full width remembers the right, never full.
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, ActionRow.oneHandedCycle(ActionRow.DEFAULT_ONE_HANDED).remember)
        // The toggle then hands back the side the cycle left.
        val back = ActionRow.oneHandedToggle(ActionRow.FULL, ActionRow.oneHandedCycle(ActionRow.DEFAULT_ONE_HANDED).remember)
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, back.mode)
    }

    @Test
    fun theButtonTogglesUnlessTheCycleIsChosen() {
        // The default and any unknown stored value keep the old toggle, so an upgrade changes nothing.
        for (action in listOf(ActionRow.ONE_HANDED_TOGGLE, "", "garbage")) {
            assertEquals(action, "one_handed_left", ActionRow.oneHandedNext(action, ActionRow.FULL, "one_handed_left").mode)
            assertEquals(action, ActionRow.FULL, ActionRow.oneHandedNext(action, "one_handed_left", null).mode)
        }
        assertEquals(ActionRow.ONE_HANDED_LEFT, ActionRow.oneHandedNext(ActionRow.ONE_HANDED_CYCLE, ActionRow.FULL, ActionRow.DEFAULT_ONE_HANDED).mode)
        assertEquals(ActionRow.DEFAULT_ONE_HANDED, ActionRow.oneHandedNext(ActionRow.ONE_HANDED_CYCLE, ActionRow.ONE_HANDED_LEFT, null).mode)
    }

    @Test
    fun theNoticeNamesTheModeTheCycleReaches() {
        val before = ActionRow.KeyboardState(
            autospace = true, languages = listOf("en"), language = "en",
            layoutMode = ActionRow.ONE_HANDED_LEFT, rememberedOneHanded = null,
            oneHandedAction = ActionRow.ONE_HANDED_CYCLE,
        )
        assertEquals(ActionRow.Notice.Layout(ActionRow.DEFAULT_ONE_HANDED), ActionRow.notice(EditorAction.ONE_HANDED, before))
        // Under the toggle the same state goes to full width.
        assertEquals(
            ActionRow.Notice.Layout(ActionRow.FULL),
            ActionRow.notice(EditorAction.ONE_HANDED, before.copy(oneHandedAction = ActionRow.ONE_HANDED_TOGGLE)),
        )
    }

    // ---- the spacebar notice

    private fun state(
        autospace: Boolean = true,
        languages: List<String> = listOf("en", "it"),
        language: String = "en",
        layoutMode: String = ActionRow.FULL,
        remembered: String? = null,
    ) = ActionRow.KeyboardState(autospace, languages, language, layoutMode, remembered)

    @Test
    fun aStateToggleSaysTheStateItLeavesBehind() {
        assertEquals(
            ActionRow.Notice.Autospace(on = false),
            ActionRow.notice(EditorAction.TOGGLE_AUTOSPACE, state(autospace = true)),
        )
        assertEquals(
            ActionRow.Notice.Autospace(on = true),
            ActionRow.notice(EditorAction.TOGGLE_AUTOSPACE, state(autospace = false)),
        )
        assertEquals(
            ActionRow.Notice.Language("it"),
            ActionRow.notice(EditorAction.NEXT_LANGUAGE, state(language = "en")),
        )
        assertEquals(
            ActionRow.Notice.Layout("left"),
            ActionRow.notice(EditorAction.ONE_HANDED, state(remembered = "left")),
        )
        assertEquals(
            ActionRow.Notice.Layout(ActionRow.FULL),
            ActionRow.notice(EditorAction.ONE_HANDED, state(layoutMode = "left")),
        )
    }

    @Test
    fun anEditorCommandSaysItsNameAndSettingsSaysNothing() {
        // The app reports delivery, not effect, so a command can only name itself.
        for (a in listOf(
            EditorAction.UNDO, EditorAction.REDO, EditorAction.PASTE, EditorAction.COPY,
            EditorAction.CUT, EditorAction.SELECT_ALL, EditorAction.RETYPE,
            EditorAction.EXPANDIFY,
        )) {
            assertEquals(a.name, ActionRow.Notice.Sent(a), ActionRow.notice(a, state()))
        }
        assertEquals(null, ActionRow.notice(EditorAction.SETTINGS, state()))
        // The voice keyboard takes the field, so there is no spacebar to say it on.
        assertEquals(null, ActionRow.notice(EditorAction.DICTATE, state()))
    }

    @Test
    fun theNoticeNamesTheLanguageTheCycleActuallyPicks() {
        // One function behind both, so they cannot drift.
        assertEquals("en", ActionRow.nextLanguage(listOf("en", "it", "pl"), "pl"))
        assertEquals("pl", ActionRow.nextLanguage(listOf("en", "it", "pl"), "it"))
        assertEquals("en", ActionRow.nextLanguage(listOf("en", "it"), "cs"))
        assertEquals(null, ActionRow.nextLanguage(listOf("en"), "en"))
        assertEquals(null, ActionRow.notice(EditorAction.NEXT_LANGUAGE, state(languages = listOf("en"))))
    }

    /** Under Follow the spacebar names the lean; three times at the alpha2 gate a switch fired twice. */
    @Test
    fun theSwitchStepsFromTheLanguageTheSpacebarNames() {
        val two = listOf("en", "it")
        // Italian active, the spacebar on EN: one press is Italian, the active one.
        assertEquals("it", ActionRow.languageSwitch(two, active = "it", shown = "en"))
        assertEquals("en", ActionRow.languageSwitch(two, active = "it", shown = null))
        assertEquals("en", ActionRow.languageSwitch(two, active = "it", shown = "it"))
        val three = listOf("en", "it", "de")
        assertEquals("en", ActionRow.languageSwitch(three, active = "it", shown = "de"))
        assertEquals("de", ActionRow.languageSwitch(three, active = "it", shown = null))
        // A lean that left the list is not stepped from.
        assertEquals("en", ActionRow.languageSwitch(two, active = "it", shown = "pl"))
        assertEquals(null, ActionRow.languageSwitch(listOf("en"), active = "en", shown = "it"))
        // The notice names what the switch picks.
        assertEquals(
            ActionRow.Notice.Language("it"),
            ActionRow.notice(EditorAction.NEXT_LANGUAGE, state(languages = two, language = "it").copy(shown = "en")),
        )
    }

    @Test
    fun aShortcutSymbolInALetterListNamesItsAction() {
        // Every glyph is its own action's and no other's, and letters are no action.
        val plainText = setOf(
            EditorAction.SELECT_ALL, EditorAction.TOGGLE_NUMBER_ROW, EditorAction.EXPANDIFY,
            EditorAction.TOGGLE_TYPING_SPEED, EditorAction.TOGGLE_PECK_MODE,
            EditorAction.ARROW_UP, EditorAction.ARROW_DOWN, EditorAction.ARROW_LEFT, EditorAction.ARROW_RIGHT,
            EditorAction.CASE_LOWER, EditorAction.CASE_TITLE, EditorAction.CASE_UPPER,
            EditorAction.DICTATE,
        )
        for (a in EditorAction.entries) {
            assertEquals(if (a in plainText) null else a, ActionRow.actionForGlyph(ActionRow.glyph(a)))
        }
        // `123`, `ALL` and the French quote `»` are text a list may hold, never an action.
        for (t in listOf("123", "ALL", "»", "wpm", "→", "←", "TAP", "∿")) assertEquals(null, ActionRow.actionForGlyph(t))
        assertEquals(EditorAction.entries.size, EditorAction.entries.map { ActionRow.glyph(it) }.toSet().size)
        for (t in listOf("a", "é", "1", "?", "", "all")) assertEquals(null, ActionRow.actionForGlyph(t))
    }

    @Test
    fun aSettingToggledFromTheKeyboardSaysTheStateItLeaves() {
        val off = ActionRow.KeyboardState(true, listOf("en"), "en", "full", null)
        assertEquals(ActionRow.Notice.Toggle(EditorAction.TOGGLE_NUMBER_ROW, true), ActionRow.notice(EditorAction.TOGGLE_NUMBER_ROW, off))
        val on = off.copy(nextWord = true, recentWords = true, tidySpaces = true)
        assertEquals(ActionRow.Notice.Toggle(EditorAction.TOGGLE_NEXT_WORD, false), ActionRow.notice(EditorAction.TOGGLE_NEXT_WORD, on))
        assertEquals(ActionRow.Notice.Toggle(EditorAction.TOGGLE_RECENT_WORDS, false), ActionRow.notice(EditorAction.TOGGLE_RECENT_WORDS, on))
        assertEquals(ActionRow.Notice.Toggle(EditorAction.TOGGLE_TIDY_SPACES, false), ActionRow.notice(EditorAction.TOGGLE_TIDY_SPACES, on))
        // Select says where it leaves the moves; the editing page shows itself.
        assertEquals(ActionRow.Notice.Toggle(EditorAction.SELECT_MODE, true), ActionRow.notice(EditorAction.SELECT_MODE, off))
        assertEquals(ActionRow.Notice.Toggle(EditorAction.SELECT_MODE, false), ActionRow.notice(EditorAction.SELECT_MODE, off.copy(selecting = true)))
        assertEquals(null, ActionRow.notice(EditorAction.EDIT_PAGE, off))
    }

    @Test
    fun anActionWrittenByNameBecomesItsSymbol() {
        assertEquals("⎘", ActionRow.glyphForToken(":paste"))
        assertEquals("↶", ActionRow.glyphForToken(":UNDO"))
        for (t in listOf("paste", ":", ":nothing", "a", "")) assertEquals(null, ActionRow.glyphForToken(t))
    }

    @Test
    fun everyActionCanBeNamedInAList() {
        // A name the help lists must run. `ALL` is also text, so `:select_all` carries the mark
        // that tells the two apart.
        for (a in EditorAction.entries) {
            val cell = ActionRow.glyphForToken(":" + a.name.lowercase())
            assertEquals(a.name, a, cell?.let { ActionRow.actionForGlyph(it) })
            assertEquals(a.name, a, ActionRow.actionForGlyph(ActionRow.glyphForToken(a.output)!!))
        }
        assertEquals("ALL${ActionRow.ACTION_MARK}", ActionRow.glyphForToken(":select_all"))
        // Shifted, a list's cells are upper case.
        assertEquals(EditorAction.TOGGLE_TYPING_SPEED, ActionRow.actionForGlyph("WPM${ActionRow.ACTION_MARK}"))
        assertTrue(ActionRow.listTokenNames().split(" ").containsAll(listOf(":next_language", ":select_all", ":paste")))
    }

    @Test
    fun aHeldShiftLeavesAWrittenTargetRunnable() {
        // Upper-cased, `combo:ctrl+a` would not parse and would be typed at every sentence start.
        assertEquals("combo:ctrl+a", ActionRow.shifted("combo:ctrl+a"))
        assertEquals("action:paste", ActionRow.shifted("action:paste"))
        assertEquals("È", ActionRow.shifted("è"))
        assertEquals("ALL${ActionRow.ACTION_MARK}", ActionRow.shifted("ALL${ActionRow.ACTION_MARK}"))
    }

    @Test
    fun theCaseSymbolsDifferByCaseAndKeepIt() {
        // `abc`, `Abc` and `ABC` are three actions, so neither the lookup nor a held shift may
        // fold their case.
        val m = ActionRow.ACTION_MARK
        assertEquals("abc$m", ActionRow.glyphForToken(":case_lower"))
        assertEquals(EditorAction.CASE_LOWER, ActionRow.actionForGlyph("abc$m"))
        assertEquals(EditorAction.CASE_TITLE, ActionRow.actionForGlyph("Abc$m"))
        assertEquals(EditorAction.CASE_UPPER, ActionRow.actionForGlyph("ABC$m"))
        assertEquals("Abc$m", ActionRow.shifted("Abc$m"))
        // Unmarked, they are text a list may hold.
        for (t in listOf("abc", "Abc", "ABC")) assertEquals(null, ActionRow.actionForGlyph(t))
        assertEquals(null, ActionRow.notice(EditorAction.CASE_UPPER, state()))
    }

    @Test
    fun theLanguageSwitchAnswersToTheNameUsersTry() {
        assertEquals(EditorAction.NEXT_LANGUAGE, ActionRow.tokenAction(":switch_language"))
        assertEquals(EditorAction.NEXT_LANGUAGE, ActionRow.tokenAction(":next_language"))
        assertEquals(ActionRow.glyph(EditorAction.NEXT_LANGUAGE), ActionRow.glyphForToken(":Switch_Language"))
    }
}
