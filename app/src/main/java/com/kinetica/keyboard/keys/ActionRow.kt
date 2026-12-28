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

/**
 * The shortcut actions offered in the suggestion bar and in the `?123` hold menu: which
 * exist, what each is drawn as, which order they come in, and which are worth offering
 * right now.
 *
 * Pure, because none of those four questions needs a view, and neither surface that renders
 * this has a JVM test harness of its own.
 *
 * Every cell is one symbol: the `?123` popup draws a cell with no measuring, ellipsis or
 * clipping, so a word-length label overlaps its neighbours; three characters is the widest that
 * fits. The suggestion bar would fit more, but both surfaces show the same row and a cell should
 * mean the same in each.
 */
object ActionRow {

    /** The kaomoji action's cell and the `kaomoji` key mode's label: a face drawn in text. */
    const val KAOMOJI_GLYPH = "◕‿◕"

    /**
     * Every action the row can offer, in the order it is drawn until the user orders it.
     *
     * The user's order is stored beside the selection ([ordered]); this is the order of
     * everything it does not name. The four defaults come first, so turning another on appends
     * instead of moving cells the user already knows.
     */
    val ALL: List<EditorAction> = listOf(
        EditorAction.SETTINGS,
        EditorAction.NEXT_LANGUAGE,
        EditorAction.ONE_HANDED,
        EditorAction.TOGGLE_AUTOSPACE,
        EditorAction.UNDO,
        EditorAction.REDO,
        EditorAction.PASTE,
        EditorAction.COPY,
        EditorAction.CUT,
        EditorAction.SELECT_ALL,
        EditorAction.RETYPE,
        EditorAction.EXPANDIFY,
        EditorAction.DATE,
        EditorAction.TIME,
        EditorAction.STAMP,
        EditorAction.ENTER,
        EditorAction.COPY_LINE,
        EditorAction.CUT_LINE_AFTER,
        EditorAction.CUT_LINE_BEFORE,
        EditorAction.CLEAN_LINKS,
        EditorAction.TOGGLE_NEXT_WORD,
        EditorAction.TOGGLE_RECENT_WORDS,
        EditorAction.TOGGLE_NUMBER_ROW,
        EditorAction.TOGGLE_TIDY_SPACES,
        EditorAction.TOGGLE_TYPING_SPEED,
        EditorAction.TOGGLE_PECK_MODE,
        EditorAction.TAB,
        EditorAction.ESCAPE,
        EditorAction.FORWARD_DELETE,
        EditorAction.HOME,
        EditorAction.END,
        EditorAction.ARROW_UP,
        EditorAction.ARROW_DOWN,
        EditorAction.ARROW_LEFT,
        EditorAction.ARROW_RIGHT,
        EditorAction.PAGE_UP,
        EditorAction.PAGE_DOWN,
        EditorAction.BACKSPACE,
        EditorAction.CTRL_NEXT,
        EditorAction.CASE_LOWER,
        EditorAction.CASE_TITLE,
        EditorAction.CASE_UPPER,
        EditorAction.DICTATE,
        EditorAction.EMOJI_SEARCH,
        EditorAction.EDIT_PAGE,
        EditorAction.SELECT_MODE,
        EditorAction.CLIPS,
        EditorAction.WORD_SHEET,
        EditorAction.KAOMOJI,
    )

    /**
     * What the row offers out of the box. The clipboard is there with its history off: the pane
     * it opens offers the switch, so a user who never opened the settings finds the history.
     */
    val DEFAULT: Set<String> = setOf(
        EditorAction.SETTINGS.name,
        EditorAction.NEXT_LANGUAGE.name,
        EditorAction.ONE_HANDED.name,
        EditorAction.TOGGLE_AUTOSPACE.name,
        EditorAction.CLIPS.name,
    )

    /**
     * The symbol an action is known by: lists, backups and chord labels hold it, and it is drawn
     * where the action has no icon (`ui/GlyphIcons`). `SELECT_ALL` has no standard symbol, so it
     * keeps the short text label the comma key gives it.
     */
    fun glyph(action: EditorAction): String = when (action) {
        EditorAction.SETTINGS -> "⚙"          // gear, as the ?123 hold already shows
        EditorAction.NEXT_LANGUAGE -> "⇄"     // paired arrows: swap to the next one
        EditorAction.ONE_HANDED -> "◧"        // square half filled: keys to one side
        EditorAction.TOGGLE_AUTOSPACE -> "␣"  // the open box, the space symbol
        EditorAction.UNDO -> "↶"
        EditorAction.REDO -> "↷"
        EditorAction.PASTE -> "⎘"             // ISO/IEC 9995-7, as the comma key uses
        EditorAction.COPY -> "⧉"              // two joined squares
        EditorAction.CUT -> "✂"
        EditorAction.SELECT_ALL -> "ALL"
        EditorAction.RETYPE -> "↻"            // the bar's own retype glyph
        EditorAction.EXPANDIFY -> "»"
        EditorAction.DATE -> "▦"              // a grid, as a calendar page
        EditorAction.TIME -> "◷"              // a clock face with one quarter marked
        EditorAction.STAMP -> "▦◷"            // the date's glyph and the time's
        EditorAction.ENTER -> "⏎"             // the return symbol
        EditorAction.COPY_LINE -> "≡"         // lines of text
        // Scissors and the side whose newline goes with the line.
        EditorAction.CUT_LINE_AFTER -> "✂↓"
        EditorAction.CUT_LINE_BEFORE -> "✂↑"
        EditorAction.CLEAN_LINKS -> "⚯"       // a link with its chain broken
        EditorAction.TOGGLE_NEXT_WORD -> "⇢"  // the word that comes next
        EditorAction.TOGGLE_RECENT_WORDS -> "☰" // rows of words
        EditorAction.TOGGLE_NUMBER_ROW -> "123" // not `#`, which a letter's list may hold as text
        EditorAction.TOGGLE_TIDY_SPACES -> "‿" // not `⎵`, which sat next to autospace's `␣`
        EditorAction.TOGGLE_TYPING_SPEED -> "wpm" // what the readout says, as `123` does
        EditorAction.TOGGLE_PECK_MODE -> "TAP"   // what the spacebar says in peck-type
        EditorAction.TAB -> "⇥"
        EditorAction.ESCAPE -> "⎋"            // ISO 9995-7, the escape symbol
        EditorAction.FORWARD_DELETE -> "⌦"
        EditorAction.HOME -> "⇱"
        EditorAction.END -> "⇲"
        EditorAction.ARROW_UP -> "↑"
        EditorAction.ARROW_DOWN -> "↓"
        EditorAction.ARROW_LEFT -> "←"
        EditorAction.ARROW_RIGHT -> "→"
        EditorAction.PAGE_UP -> "⇞"
        EditorAction.PAGE_DOWN -> "⇟"
        EditorAction.BACKSPACE -> "⌫"           // the key's own label
        EditorAction.CTRL_NEXT -> "⌃"           // the control symbol
        // Shift's own hold menu cells, so the two read the same.
        EditorAction.CASE_LOWER -> "abc"
        EditorAction.CASE_TITLE -> "Abc"
        EditorAction.CASE_UPPER -> "ABC"
        // A sound wave: the only microphones are colour emoji, which would not theme.
        EditorAction.DICTATE -> "∿"
        // A search sign: the magnifiers are colour emoji, which would not theme.
        EditorAction.EMOJI_SEARCH -> "\u2315"
        // Four ways out of the middle, as the page's arrows go; a dotted box, the selection's.
        EditorAction.EDIT_PAGE -> "\u2725"
        EditorAction.SELECT_MODE -> "\u2B1A"
        EditorAction.CLIPS -> "⎘≡"            // paste's symbol and a list
        EditorAction.WORD_SHEET -> "Aa?"      // a word's letters, asked about
        EditorAction.KAOMOJI -> KAOMOJI_GLYPH  // a face drawn in text, as the pane's
    }

    /**
     * The action whose [glyph] is [text], or null: a long-press list may hold one and run it. No
     * built-in list holds these symbols, so only a list the user wrote can. A symbol that is also
     * ordinary text runs only when it carries [ACTION_MARK], which only a name written in a list
     * gives it. The case symbols differ by case alone, so the exact symbol is tried first.
     */
    fun actionForGlyph(text: String): EditorAction? {
        if (text.length > 1 && text.last() == ACTION_MARK) {
            val symbol = text.dropLast(1)
            return EditorAction.entries.firstOrNull { glyph(it) == symbol }
                ?: EditorAction.entries.firstOrNull { glyph(it).equals(symbol, ignoreCase = true) }
        }
        return EditorAction.entries.firstOrNull { it !in NOT_IN_LISTS && glyph(it) == text }
    }

    /**
     * Invisible, appended to a symbol that is also ordinary text (`ALL`, `→`) when a list names
     * its action, so that cell runs the action and the same symbol typed as text stays text.
     */
    const val ACTION_MARK = '\u2060'

    /**
     * Actions whose symbol is ordinary text a list may hold (`ALL`, `123`, the French `»`), so a
     * letter's list types them instead of running anything.
     */
    private val NOT_IN_LISTS = setOf(
        EditorAction.SELECT_ALL, EditorAction.TOGGLE_NUMBER_ROW, EditorAction.EXPANDIFY,
        EditorAction.TOGGLE_TYPING_SPEED, EditorAction.TOGGLE_PECK_MODE,
        // Arrows are text a list may well hold (`→`), so in a list they type themselves.
        EditorAction.ARROW_UP, EditorAction.ARROW_DOWN, EditorAction.ARROW_LEFT, EditorAction.ARROW_RIGHT,
        EditorAction.CASE_LOWER, EditorAction.CASE_TITLE, EditorAction.CASE_UPPER,
        EditorAction.DICTATE,
    )

    /**
     * The cell for an action written in a long-press list by name (`:paste`, `:select_all`) or as
     * a stored target (`action:PASTE`), or null for anything else: typing a name is easier than
     * finding the symbol. A symbol that is also text carries [ACTION_MARK].
     */
    fun glyphForToken(text: String): String? {
        val action = tokenAction(text) ?: return null
        return if (action in NOT_IN_LISTS) glyph(action) + ACTION_MARK else glyph(action)
    }

    /** The action a list entry names, by `:name`, an alias, or `action:NAME`; null for text. */
    fun tokenAction(text: String): EditorAction? {
        if (text.length >= 2 && text[0] == ':') {
            val name = text.substring(1).uppercase()
            return NAME_ALIASES[name] ?: EditorAction.entries.firstOrNull { it.name == name }
        }
        return EditorAction.of(text)
    }

    /** The names users reach for that the enum spells differently. */
    private val NAME_ALIASES = mapOf(
        "SWITCH_LANGUAGE" to EditorAction.NEXT_LANGUAGE,
        "LANGUAGE" to EditorAction.NEXT_LANGUAGE,
    )

    /**
     * A list cell as a held shift shows it: upper case, except a target written out
     * (`combo:ctrl+a`, `action:paste`), whose prefix must stay as it is to run, and a marked
     * symbol, whose case may name the action (`abc`, `ABC`).
     */
    fun shifted(cell: String): String =
        if (KeyCombo.parse(cell) != null || cell.startsWith(EditorAction.PREFIX) ||
            (cell.length > 1 && cell.last() == ACTION_MARK)
        ) {
            cell
        } else {
            cell.uppercase()
        }

    /** Every name a list accepts, as written there: the settings help lists these. */
    fun listTokenNames(): String = EditorAction.entries.joinToString(" ") { ":" + it.name.lowercase() }

    /**
     * Whether [action] is worth offering at all right now.
     *
     * The language switch is no with fewer than two enabled languages: cycling does nothing. The
     * spacebar hides its language code on the same test. The kaomoji action is no unless Keys >
     * Kaomoji and symbols is on ([kaomoji]).
     */
    fun available(action: EditorAction, enabledLanguages: Int, kaomoji: Boolean = false): Boolean = when (action) {
        EditorAction.NEXT_LANGUAGE -> enabledLanguages > 1
        EditorAction.KAOMOJI -> kaomoji
        else -> true
    }

    /**
     * The row to draw: the chosen actions in [ordered] order, minus the unavailable, and no more
     * than [maxCells] of them.
     *
     * [maxCells] is the caller's geometry, not a preference: a cell narrower than a thumb is no
     * shortcut, so a bar that cannot hold the whole row holds the front of it.
     */
    fun resolve(
        chosen: Set<String>,
        enabledLanguages: Int,
        maxCells: Int,
        order: List<String> = emptyList(),
        kaomoji: Boolean = false,
    ): List<EditorAction> {
        if (maxCells <= 0) return emptyList()
        return ordered(chosen, order)
            .filter { available(it, enabledLanguages, kaomoji) }
            .take(maxCells)
    }

    /**
     * The chosen actions in the user's [order], then any chosen action the order does not
     * name in [ALL]'s order. An unknown name is dropped, so an order written by a newer or
     * older build never breaks the row.
     *
     * The order is stored apart from the selection, so a selection made before ordering
     * existed needs no migration and the backup format is unchanged.
     */
    fun ordered(chosen: Set<String>, order: List<String>): List<EditorAction> {
        val byName = ALL.associateBy { it.name }
        val first = order.distinct().mapNotNull { name -> byName[name]?.takeIf { name in chosen } }
        return first + ALL.filter { it.name in chosen && it !in first }
    }

    /** An order as stored: names joined by commas. */
    fun encodeOrder(actions: List<EditorAction>): String = actions.joinToString(",") { it.name }

    /** A stored order, blank entries dropped. Names are checked by [ordered], not here. */
    fun decodeOrder(stored: String?): List<String> =
        stored.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * How many cells of at least [minCellPx] fit in [availablePx].
     *
     * The floor is the retype button's own: below about 24dp a symbol stops being a reliable
     * target at any bar height.
     */
    fun cellsThatFit(availablePx: Float, minCellPx: Float): Int =
        if (minCellPx <= 0f) 0 else (availablePx / minCellPx).toInt().coerceAtLeast(0)

    /**
     * What the spacebar says after a shortcut ran, or null for nothing.
     *
     * A state toggle says the state it leaves behind, which is otherwise hard to see: the
     * autospace dot is 2.5dp. An editor command says its own name, never an outcome, because the
     * app reports delivery, not effect: "Undo" is true where "Undone" might not be. Settings says
     * nothing: the keyboard closes.
     *
     * Decided from the state before the action runs, with the functions the actions themselves
     * call, so the notice and the effect cannot disagree.
     */
    fun notice(action: EditorAction, before: KeyboardState): Notice? = when (action) {
        // Settings and voice close the keyboard; a re-case shows in the word itself, the search
        // panel in its own place.
        EditorAction.SETTINGS, EditorAction.DICTATE, EditorAction.CASE_LOWER, EditorAction.CASE_TITLE,
        EditorAction.CASE_UPPER, EditorAction.EMOJI_SEARCH, EditorAction.EDIT_PAGE, EditorAction.CLIPS,
        EditorAction.WORD_SHEET, EditorAction.KAOMOJI,
        -> null
        EditorAction.TOGGLE_AUTOSPACE -> Notice.Autospace(!before.autospace)
        EditorAction.TOGGLE_NEXT_WORD -> Notice.Toggle(action, !before.nextWord)
        EditorAction.TOGGLE_RECENT_WORDS -> Notice.Toggle(action, !before.recentWords)
        EditorAction.TOGGLE_NUMBER_ROW -> Notice.Toggle(action, !before.numberRow)
        EditorAction.TOGGLE_TIDY_SPACES -> Notice.Toggle(action, !before.tidySpaces)
        EditorAction.TOGGLE_TYPING_SPEED -> Notice.Toggle(action, !before.typingSpeed)
        EditorAction.TOGGLE_PECK_MODE -> Notice.Toggle(action, !before.peckMode)
        EditorAction.CTRL_NEXT -> Notice.Toggle(action, !before.ctrlPending)
        EditorAction.SELECT_MODE -> Notice.Toggle(action, !before.selecting)
        EditorAction.NEXT_LANGUAGE ->
            languageSwitch(before.languages, before.language, before.shown)?.let { Notice.Language(it) }
        EditorAction.ONE_HANDED ->
            Notice.Layout(oneHandedNext(before.oneHandedAction, before.layoutMode, before.rememberedOneHanded).mode)
        EditorAction.UNDO, EditorAction.REDO, EditorAction.PASTE, EditorAction.COPY,
        EditorAction.CUT, EditorAction.SELECT_ALL, EditorAction.RETYPE, EditorAction.EXPANDIFY,
        EditorAction.DATE, EditorAction.TIME, EditorAction.STAMP, EditorAction.ENTER, EditorAction.COPY_LINE,
        EditorAction.CUT_LINE_AFTER, EditorAction.CUT_LINE_BEFORE,
        EditorAction.CLEAN_LINKS, EditorAction.TAB, EditorAction.ESCAPE, EditorAction.FORWARD_DELETE, EditorAction.HOME,
        EditorAction.END, EditorAction.ARROW_UP, EditorAction.ARROW_DOWN, EditorAction.ARROW_LEFT,
        EditorAction.ARROW_RIGHT, EditorAction.PAGE_UP, EditorAction.PAGE_DOWN,
        EditorAction.BACKSPACE,
        -> Notice.Sent(action)
    }

    /** The keyboard state a [notice] is decided from. */
    data class KeyboardState(
        val autospace: Boolean,
        val languages: List<String>,
        val language: String,
        val layoutMode: String,
        val rememberedOneHanded: String?,
        /** What the one-handed button does: [ONE_HANDED_TOGGLE] or [ONE_HANDED_CYCLE]. */
        val oneHandedAction: String = ONE_HANDED_TOGGLE,
        val nextWord: Boolean = false,
        val recentWords: Boolean = false,
        val numberRow: Boolean = false,
        val tidySpaces: Boolean = false,
        val typingSpeed: Boolean = false,
        val peckMode: Boolean = false,
        val ctrlPending: Boolean = false,
        val selecting: Boolean = false,
        /** The language the spacebar names under Follow when the typing leans off [language]. */
        val shown: String? = null,
    )

    /** What a [notice] says; the service turns it into text. */
    sealed interface Notice {
        /** The command's own name. */
        data class Sent(val action: EditorAction) : Notice

        data class Autospace(val on: Boolean) : Notice

        /** A setting flipped from the keyboard, and the state it was left in. */
        data class Toggle(val action: EditorAction, val on: Boolean) : Notice

        /** The language switched to, by code. */
        data class Language(val code: String) : Notice

        /** The layout mode switched to, by preference value. */
        data class Layout(val mode: String) : Notice

        /** A key combination sent, by its name: `Ctrl+Left`. */
        data class Combo(val label: String) : Notice
    }

    /**
     * What a key of the editing page says on the spacebar, as a chord does: an action by its
     * notice, a key combination by its name. Text says nothing: it shows in the field.
     */
    fun pageKeyNotice(output: String, before: KeyboardState): Notice? {
        EditorAction.of(output)?.let { return notice(it, before) }
        return KeyCombo.parse(output)?.let { Notice.Combo(it.label()) }
    }

    /**
     * The language the cycle moves to, or null with nothing to cycle to. A current language
     * missing from the list moves to the first one.
     */
    fun nextLanguage(languages: List<String>, current: String): String? =
        if (languages.size < 2) null else languages[(languages.indexOf(current) + 1).mod(languages.size)]

    /**
     * The language a switch picks: the next after the one the spacebar names. Under Follow that is
     * the lean ([shown]), so with two languages one press reaches the language not shown, even
     * when it is already the active one (the caller then only drops the lean).
     */
    fun languageSwitch(languages: List<String>, active: String, shown: String?): String? =
        nextLanguage(languages, shown?.takeIf { it in languages } ?: active)

    /** [mode] after a one-handed toggle, and the mode to remember for next time. */
    data class OneHanded(val mode: String, val remember: String?)

    /**
     * The one-handed toggle.
     *
     * Leaving a one-handed mode remembers which it was, so the way back is the way the
     * user came. Entering one with nothing remembered uses [DEFAULT_ONE_HANDED]; a user
     * who prefers the left gets the left back from then on.
     */
    fun oneHandedToggle(current: String, remembered: String?): OneHanded =
        if (current == FULL) {
            OneHanded(remembered?.takeIf { it != FULL } ?: DEFAULT_ONE_HANDED, null)
        } else {
            OneHanded(FULL, current)
        }

    /**
     * The one-handed cycle: left, right, full width, then left again.
     *
     * Left comes first so the press after full width reaches the side the toggle never offers
     * by default. Any mode outside the three (split, an anchored board) starts the cycle at
     * left. The side shown is remembered, so switching back to the toggle keeps the last side.
     */
    fun oneHandedCycle(current: String): OneHanded = when (current) {
        ONE_HANDED_LEFT -> OneHanded(DEFAULT_ONE_HANDED, DEFAULT_ONE_HANDED)
        DEFAULT_ONE_HANDED -> OneHanded(FULL, DEFAULT_ONE_HANDED)
        else -> OneHanded(ONE_HANDED_LEFT, ONE_HANDED_LEFT)
    }

    /** The button's next mode under the chosen [action], toggle unless it names the cycle. */
    fun oneHandedNext(action: String, current: String, remembered: String?): OneHanded =
        if (action == ONE_HANDED_CYCLE) oneHandedCycle(current) else oneHandedToggle(current, remembered)

    const val FULL = "full"

    /** Left-anchored, "one-handed, left" in the settings list. */
    const val ONE_HANDED_LEFT = "one_handed_left"

    /** `pref_one_handed_action` values. */
    const val ONE_HANDED_TOGGLE = "toggle"
    const val ONE_HANDED_CYCLE = "cycle"

    /** Right-anchored, the mode named "one-handed, right" in the settings list. */
    const val DEFAULT_ONE_HANDED = "one_handed"
}
