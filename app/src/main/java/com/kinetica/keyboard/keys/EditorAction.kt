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

// File-level, because an enum entry cannot read its own companion object: the
// entries are constructed before the companion is initialized.
private const val ACTION_PREFIX = "action:"

/**
 * A command a key, a chord, a swipe or the suggestion bar can perform instead of
 * inserting text.
 *
 * Most are editor commands the app carries out. Others change the keyboard's own state (the
 * language, the autospace, where the keys sit) and live here too, because every trigger surface
 * reads this enum: one entry appears in the chord picker, the edge-swipe picker, the ?123 menu
 * and the suggestion bar's action row at once.
 *
 * A key whose `output` starts with [PREFIX] is intercepted before the commit path and dispatched
 * as a command; the prefix cannot collide with typeable text. The mapping lives in one place, so
 * the comma key and the chord shortcuts agree on what `action:paste` means.
 *
 * Pure: the platform ids these become (`android.R.id.paste` and friends) are resolved by the
 * caller, so parsing is testable without a device.
 */
enum class EditorAction(val output: String) {
    PASTE("${ACTION_PREFIX}paste"),
    COPY("${ACTION_PREFIX}copy"),
    CUT("${ACTION_PREFIX}cut"),
    SELECT_ALL("${ACTION_PREFIX}select_all"),

    /**
     * Delete the word in progress, or the one just committed, and start it again in place, as
     * Nintype's "re-type" does. It acts on the pending word, not after it, so the caller must not
     * settle the word first. Living here makes the suggestion bar's button and a `?123` chord two
     * triggers for one implementation.
     */
    RETYPE("${ACTION_PREFIX}retype"),

    /**
     * Replace the trigger already written at the cursor with its stored expansion.
     *
     * Like [RETYPE] it acts on text, not after it, but on text the editor already holds, so it
     * settles the pending word first. Edge swipes and `?123` chords both dispatch through
     * `performIfAction`, so it needs no routing of its own.
     */
    EXPANDIFY("${ACTION_PREFIX}expandify"),

    /**
     * Ask the app to undo, and to redo.
     *
     * Platform context-menu commands like [PASTE], so the app does the work and the keyboard
     * keeps no history of its own. `performContextMenuAction` reports delivery, not effect, so in
     * an editor without them they are a silent no-op, as paste is. A stock text field has an undo
     * stack; a web view may not.
     */
    UNDO("${ACTION_PREFIX}undo"),
    REDO("${ACTION_PREFIX}redo"),

    /** Open Kinetica's settings. */
    SETTINGS("${ACTION_PREFIX}settings"),

    /** Next enabled language, in the canonical cycle order. */
    NEXT_LANGUAGE("${ACTION_PREFIX}next_language"),

    /** Turn the automatic space on or off for good, not for one word. */
    TOGGLE_AUTOSPACE("${ACTION_PREFIX}toggle_autospace"),

    /** Shrink the keys to one side of the screen, or put them back. */
    ONE_HANDED("${ACTION_PREFIX}one_handed"),

    /**
     * Write today's date, or the time, at the cursor, in the phone's own format (#19) or the
     * one chosen in the settings. The stamp is both, one pattern, ISO by default.
     */
    DATE("${ACTION_PREFIX}date"),
    TIME("${ACTION_PREFIX}time"),
    STAMP("${ACTION_PREFIX}stamp"),

    /** What the enter key does: a newline, or the field's own send or search. */
    ENTER("${ACTION_PREFIX}enter"),

    /**
     * Put the line the cursor is on onto the clipboard. Read out of the editor and written
     * to the clipboard directly, so nothing is selected and no remembered offset is used.
     */
    COPY_LINE("${ACTION_PREFIX}copy_line"),

    /**
     * Cut the line the cursor is on onto the clipboard, with the newline after it or the one
     * before it, so the lines either side close up. Deleted around the editor's own selection.
     */
    CUT_LINE_AFTER("${ACTION_PREFIX}cut_line_after"),
    CUT_LINE_BEFORE("${ACTION_PREFIX}cut_line_before"),

    /**
     * Take the tracking parameters out of the links in the selection, or out of the link just
     * before the cursor (#26). Done by the keyboard, since the app has no such command.
     */
    CLEAN_LINKS("${ACTION_PREFIX}clean_links"),

    /**
     * Settings flipped from the keyboard itself: the idle bar's predictions, the recent words, the
     * numbers row, tidy spaces and the typing speed.
     */
    TOGGLE_NEXT_WORD("${ACTION_PREFIX}toggle_next_word"),
    TOGGLE_RECENT_WORDS("${ACTION_PREFIX}toggle_recent_words"),
    TOGGLE_NUMBER_ROW("${ACTION_PREFIX}toggle_number_row"),
    TOGGLE_TIDY_SPACES("${ACTION_PREFIX}toggle_tidy_spaces"),
    TOGGLE_TYPING_SPEED("${ACTION_PREFIX}toggle_typing_speed"),

    /** Peck-type on or off, an action like any other so any shortcut can carry it. */
    TOGGLE_PECK_MODE("${ACTION_PREFIX}toggle_peck_mode"),

    /**
     * Keys the keyboard has no key for, sent as key events (SpecialKeys), as a hardware keyboard
     * would: Tab indents where the editor takes tabs and moves focus where it does not.
     */
    TAB("${ACTION_PREFIX}tab"),
    ESCAPE("${ACTION_PREFIX}escape"),
    FORWARD_DELETE("${ACTION_PREFIX}forward_delete"),
    HOME("${ACTION_PREFIX}home"),
    END("${ACTION_PREFIX}end"),
    ARROW_UP("${ACTION_PREFIX}arrow_up"),
    ARROW_DOWN("${ACTION_PREFIX}arrow_down"),
    ARROW_LEFT("${ACTION_PREFIX}arrow_left"),
    ARROW_RIGHT("${ACTION_PREFIX}arrow_right"),
    PAGE_UP("${ACTION_PREFIX}page_up"),
    PAGE_DOWN("${ACTION_PREFIX}page_down"),

    /** The keyboard's own backspace as a shortcut. */
    BACKSPACE("${ACTION_PREFIX}backspace"),

    /** Holds Ctrl for the next key tapped: then `a` sends Ctrl+A. */
    CTRL_NEXT("${ACTION_PREFIX}ctrl_next"),

    /**
     * Re-case the word in hand, as Shift's hold menu does: `abc`, `Abc`, `ABC`. Shift's swipes
     * carry them by default, so the case is one flick without the hold.
     */
    CASE_LOWER("${ACTION_PREFIX}case_lower"),
    CASE_TITLE("${ACTION_PREFIX}case_title"),
    CASE_UPPER("${ACTION_PREFIX}case_upper"),

    /**
     * Hand the field to a voice keyboard the user installed, or open the screen that names one.
     * Nothing is recorded here, so the keyboard needs no microphone or network permission.
     */
    DICTATE("${ACTION_PREFIX}dictate"),

    /** The emoji search panel in the bar's place, or closed again if it is up. */
    EMOJI_SEARCH("${ACTION_PREFIX}emoji_search"),

    /** The editing page (EditPage), or back to the letters from it. */
    EDIT_PAGE("${ACTION_PREFIX}edit_page"),

    /** Moves extend the selection until turned off, or until a copy, cut or paste (SelectMode). */
    SELECT_MODE("${ACTION_PREFIX}select_mode"),

    /** The clipboard history in the bar's place, a tap pasting a clip; closed again if it is up. */
    CLIPS("${ACTION_PREFIX}clips"),

    /** The word sheet on the word in hand, or the word just written: its list row, count, capital, block. */
    WORD_SHEET("${ACTION_PREFIX}word_sheet"),

    /**
     * The kaomoji and text symbols where Keys > Kaomoji and symbols puts them: the emoji pane's
     * Kaomoji tab or their own pane. Hidden, and a stored binding inert, under off.
     */
    KAOMOJI("${ACTION_PREFIX}kaomoji"),
    ;

    companion object {
        const val PREFIX = ACTION_PREFIX

        /**
         * Actions an expansion may not fire. EXPANDIFY would find its own trigger again and
         * never stop. RETYPE runs after expandify has cleared the word state, so it would
         * delete the word before the trigger. UNDO and REDO would take back the trigger's
         * own removal, which is the latest edit the app knows about. A re-case would act on the
         * word before the trigger, never on the expansion.
         */
        val NOT_EXPANSION_TARGETS: Set<EditorAction> =
            setOf(EXPANDIFY, RETYPE, UNDO, REDO, CASE_LOWER, CASE_TITLE, CASE_UPPER)

        /** The action [output] names, or null when it is ordinary text. */
        fun of(output: String): EditorAction? {
            if (!output.startsWith(PREFIX)) return null
            return entries.firstOrNull { it.output == output }
        }

        /**
         * True for a string that looks like a command but names none of them: most likely a
         * typo in a chord expansion, and inserting `action:pate` into a document is worse than
         * doing nothing.
         */
        fun isUnknownAction(output: String): Boolean =
            output.startsWith(PREFIX) && of(output) == null
    }
}
