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

import com.kinetica.keyboard.ime.DictationHandoff
import com.kinetica.keyboard.layout.Posture

/**
 * The words people use for a setting that the setting is not called.
 *
 * Curated, because the useful entries are the ones no rule would produce: "dark" for the theme
 * mode, "size" for the height, "tall" and "short" for the same row, "swipe" for gesture typing.
 * A row whose title already holds the obvious word gets nothing here.
 *
 * Every term is a word a user might type, not a description of the feature, and [SettingsIndex]
 * ranks synonym hits below title and summary hits so a generous entry cannot push a better row
 * down.
 */
object SettingsSynonyms {

    /**
     * Settings with no row in `keyboard_prefs.xml` at all, so no walk of the preference
     * tree can find them.
     *
     * Both lead-ins live in [ChordSettingsActivity], which holds every chord setting on one
     * screen, and the trigger case in [ExpansionSettingsActivity], beside the triggers. They are
     * still preferences someone would search for, so the index adds them by hand. An entry here
     * with no terms is unreachable, which `SettingsSynonymsTest` pins.
     */
    val EXTRA_KEYS: List<String> = listOf(
        Prefs.CHORD_ARM_MS,
        Prefs.SPACE_CHORD_ARM_MS,
        Prefs.TRIGGER_CASE,
        Prefs.EXPANSION_QUICK_ADD,
    )

    /** Extra words that should find the row [key], or an empty list. */
    fun termsFor(key: String): List<String> = TERMS[key] ?: postureTerms(key) ?: emptyList()

    /**
     * A posture's copy of a size or layout row: its outer upright row's words plus the words for
     * where it applies, so every copy is found without a table entry each.
     */
    private fun postureTerms(key: String): List<String>? {
        for (posture in Posture.values()) {
            if (posture == Posture.OUTER_UPRIGHT) continue
            for (base in Prefs.POSTURE_KEYS + Prefs.ARRANGEMENT_KEYS) {
                if (Prefs.postureKey(base, posture) != key || key == base) continue
                return (
                    TERMS[base].orEmpty() +
                        (if (posture.inner) LARGE_SCREEN_TERMS else emptyList()) +
                        (if (posture.sideways) SIDEWAYS_TERMS else emptyList())
                    ).distinct()
            }
        }
        return null
    }

    private val LARGE_SCREEN_TERMS = listOf("foldable", "fold", "unfolded", "tablet", "large screen", "inner")
    private val SIDEWAYS_TERMS = listOf("landscape", "rotate", "rotated", "sideways", "horizontal")

    /** The row key of the expansions screen; it is an intent row, not a preference. */
    const val EXPANSIONS_ROW = "pref_expansions_screen"

    /** The row that opens the user's own kaomoji and symbols. */
    const val OWN_SYMBOLS_ROW = "pref_own_symbols_screen"

    /** The long-press screen; its per-letter rows are built in code and are not searchable. */
    const val LONGPRESS_GROUP = "pref_group_longpress"

    /** The symbol pages' screen; its long-press rows, one per symbol, are built in code too. */
    const val SYMBOL_PAGES_GROUP = "pref_group_symbol_pages"

    private val TERMS: Map<String, List<String>> = mapOf(
        EXPANSIONS_ROW to listOf(
            "expand", "expandify", "shortcut", "macro", "snippet", "abbreviation",
            "replace", "template", "autotext",
        ),
        Prefs.EDIT_PAGE to listOf(
            "arrow", "arrows", "cursor", "d-pad", "dpad", "navigation", "select", "selection", "home", "end",
            "frecce", "cursore", "selezione",
        ),
        // Look
        Prefs.THEME_MODE to listOf("dark", "light", "night", "colour", "color", "material"),
        Prefs.THEME_PRESET to listOf(
            "preset", "scheme", "palette", "catppuccin", "rose pine", "rosé pine", "kanagawa", "nord", "dracula",
            "alucard", "gruvbox", "tokyo night", "tema", "tavolozza", "schema",
        ),
        Prefs.THEME_PALETTE to listOf(
            "scheme", "catppuccin", "rose pine", "rosé pine", "kanagawa", "nord", "dracula", "alucard", "gruvbox",
            "tokyo night", "tavolozza", "schema",
        ),
        Prefs.THEME_BRIGHTNESS to listOf("dark", "light", "contrast", "dim"),
        Prefs.THEME_COLOR_HEX to listOf("colour", "color", "accent", "tint", "hue", "hex", "rgb"),
        Prefs.TRAIL_COLOR_HEX to listOf("swipe", "colour", "color", "hue", "hex", "rgb"),
        Prefs.TRAIL_COLOR to listOf("swipe", "gesture", "line", "path", "rainbow", "shared", "both thumbs"),
        Prefs.TRAIL_GRADIENT to listOf("gradient", "fade", "blend", "speed", "thumb", "sfumatura", "velocità"),
        Prefs.TRAIL_STYLE to listOf("style", "phosphor", "glow", "beam", "wave", "oscilloscope", "synth", "stile", "fosfori", "onda"),
        Prefs.TRAIL_SPLIT to listOf("rgb", "split", "chromatic", "aberration", "glitch", "channel", "separazione", "canali"),
        Prefs.TRAIL_GRADIENT_HEX to listOf("gradient", "second", "colour", "color", "hex", "sfumatura"),
        Prefs.TRAIL_WIDTH to listOf("swipe", "line", "thick", "thin", "size", "stroke"),
        Prefs.TRAIL_ALPHA to listOf("swipe", "line", "transparency", "transparent", "alpha", "see through"),
        Prefs.SWIPE_LOOK to listOf("trail", "light", "lit", "highlight", "swipe", "effect", "animation"),
        Prefs.KEY_BORDERS to listOf("outline", "edge", "line", "frame", "stroke"),
        Prefs.KEY_BORDER_WIDTH to listOf("outline", "thick", "thin", "line"),
        Prefs.THEME_EXACT to listOf("white", "black", "pure", "plain", "flat", "background", "colour", "color"),
        Prefs.KEY_SPECIAL_SHADE to listOf("shift", "space", "enter", "backspace", "special", "grey", "gray", "shade", "flat"),
        Prefs.KEY_TEXT_OWN to listOf("font", "label", "letter", "text", "colour", "color", "white", "black"),
        Prefs.KEY_TEXT_COLOR_HEX to listOf("font", "label", "letter", "text", "colour", "color", "hex"),
        Prefs.KEY_BORDER_STYLE to listOf("outline", "edge", "rainbow", "gradient", "colour", "color", "multicolour"),
        Prefs.KEY_BORDER_COLOR2_HEX to listOf("outline", "edge", "gradient", "colour", "color", "hex"),
        Prefs.KEY_BORDER_OWN to listOf("outline", "edge", "line", "colour", "color", "accent"),
        Prefs.KEY_BORDER_COLOR_HEX to listOf("outline", "edge", "line", "colour", "color", "accent", "hex"),
        "pref_backdrop_image" to listOf("wallpaper", "photo", "picture", "background", "image"),
        Prefs.BACKDROP_ALPHA to listOf("wallpaper", "photo", "picture", "transparency", "alpha", "fade"),
        Prefs.KEY_ALPHA to listOf("wallpaper", "transparency", "transparent", "alpha", "see through", "keys"),
        Prefs.LOOK_SETS to listOf(
            "night", "day", "dark mode", "dark theme", "evening", "automatic", "schedule", "two themes",
            "notte", "giorno", "tema scuro",
        ),
        LookGroups.NIGHT_HEADER to listOf("night", "dark mode", "dark theme", "evening", "notte", "tema scuro"),
        Prefs.ZEN_MODE to listOf("minimal", "clean", "hide", "distraction", "plain"),
        "pref_group_motion" to listOf("animation", "animations", "effect", "effects", "motion", "animazioni", "effetti"),
        Prefs.MOTION_RINGS to listOf("ripple", "circle", "ring", "tap", "cerchio", "onda"),
        Prefs.MOTION_RINGS_AT to listOf("ripple", "circle", "ring", "centre", "center", "thumb", "cerchio", "centro", "pollice"),
        Prefs.MOTION_SPRING to listOf("bounce", "pop", "press", "spring", "rimbalzo", "molla"),
        Prefs.FEEL to listOf("feel", "preset", "profile", "haptic", "motion", "timing", "sensazione", "profilo", "predefinito"),
        Prefs.SWIPE_TICKS to listOf("haptic", "tick", "vibration", "vibrate", "buzz", "swipe", "aptico", "vibrazione"),
        Prefs.SWIPE_TICK_STRENGTH to listOf("haptic", "tick", "vibration", "strength", "aptico", "vibrazione"),
        Prefs.SWIPE_TICK_GAP_MS to listOf("haptic", "tick", "gap", "interval", "aptico", "intervallo"),
        Prefs.MOTION_METER to listOf("rhythm", "meter", "vu", "cadence", "level", "pulse", "ritmo", "livello"),
        Prefs.MOTION_FLIGHT to listOf("fly", "flight", "word", "bar", "suggestion", "volo", "parola"),
        Prefs.MOTION_RIPPLE_STRENGTH to listOf("ripple", "wave", "strength", "intensity", "wide", "onda", "forza", "intensità"),
        Prefs.MOTION_SURFACE_SPEED to listOf("surface", "speed", "fast", "slow", "rise", "superficie", "velocità", "veloce", "lento"),
        Prefs.MOTION_WIND_STRENGTH to listOf("wind", "drift", "blow", "strength", "intensity", "vento", "forza", "intensità"),
        Prefs.MOTION_WIND to listOf("wind", "drift", "blow", "trail", "vento", "scia"),
        Prefs.MOTION_DRIFT to listOf("border", "outline", "rainbow", "gradient", "move", "flow", "bordi", "scorrere"),
        Prefs.MOTION_PILL to listOf("preview", "magnify", "bubble", "popup", "letter", "anteprima", "lente"),
        Prefs.VIBRATION to listOf("haptic", "buzz", "feedback"),
        Prefs.VIBRATION_INTENSITY to listOf("haptic", "buzz", "strength"),

        // Size, keys and the bar
        SYMBOL_PAGES_GROUP to listOf(
            "symbols", "numbers", "punctuation", "custom", "layout", "123", "long press", "hold", "currency",
        ),
        Prefs.KEYBOARD_HEIGHT_PCT to listOf("size", "tall", "short", "big", "small", "bigger"),
        Prefs.KEYBOARD_HEIGHT_PCT_LANDSCAPE to
            listOf("landscape", "rotate", "rotated", "sideways", "horizontal", "size", "tall"),
        Prefs.LANDSCAPE_SPLIT_GAP_PCT to
            listOf("gap", "apart", "space", "split", "landscape", "rotate", "sideways", "wider", "bigger"),
        Prefs.LANDSCAPE_ARRANGEMENT to
            listOf("landscape", "rotate", "rotated", "sideways", "horizontal", "split", "centre", "center"),
        Prefs.BAR_ACTIONS to listOf(
            "toolbar", "shortcut", "button", "undo", "clipboard", "one handed",
            "menu", "action", "language", "look up", "word",
        ),
        Prefs.NEXT_WORD to listOf("predict", "prediction", "next word", "suggest", "autocomplete", "context"),
        Prefs.NEXT_WORD_BESIDE to listOf("predict", "next word", "correction", "strip", "alternative", "bar"),
        Prefs.NEXT_WORD_BESIDE_COUNT to listOf("correction", "alternative", "how many", "number", "bar", "next word"),
        Prefs.EDIT_FROM_MENU to listOf("long press", "long-press", "menu", "edit", "alternates", "accents"),
        Prefs.LANGUAGE_MODE to listOf(
            "language", "languages", "mix", "follow", "multilingual", "bilingual", "primary", "equal", "detect", "switch",
        ),
        Prefs.TYPING_SPEED to listOf("wpm", "speed", "words per minute", "typing speed", "fast"),
        Prefs.ENTER_ACTION to listOf("enter", "return", "search", "send", "go", "newline", "action"),
        Prefs.ENTER_HOLD_SENDS to listOf("enter", "return", "send", "hold", "newline", "chat", "action"),
        Prefs.ENTER_CORRECTS to listOf("enter", "return", "autocorrect", "correction", "search", "send", "typed"),
        Prefs.FIELD_KEYS to listOf("email", "url", "address", "at", "@", "comma", "field", "web"),
        Prefs.CLEAN_LINKS_ON_PASTE to listOf("url", "link", "tracking", "privacy", "paste", "utm"),
        Prefs.CLIP_HISTORY to listOf("copy", "copied", "paste", "clips", "privacy"),
        Prefs.CLIP_SHORT to listOf("clipboard", "expiry", "expire", "privacy", "clips"),
        Prefs.CLIP_CLEAR to listOf("clipboard", "delete", "clips", "privacy"),
        Prefs.DATE_STYLE to listOf("date", "iso", "format", "today", "calendar", "yyyy-mm-dd", "shortcut"),
        Prefs.TIME_STYLE to listOf("time", "clock", "hour", "format", "24", "seconds", "shortcut"),
        Prefs.STAMP_STYLE to listOf("timestamp", "stamp", "date", "time", "iso", "log", "file name", "shortcut"),
        Prefs.NUMPAD_FOR_NUMBERS to listOf("numpad", "number pad", "numbers", "phone", "digits", "field"),
        Prefs.LETTERS_ON_NEW_FIELD to listOf("symbols", "numbers", "numpad", "page", "field", "reset", "abc", "caps", "shift"),
        Prefs.LETTERS_AFTER_SPACE to listOf("symbols", "space", "page", "abc", "letters", "back", "return"),
        Prefs.NO_SPACE_BEFORE to listOf("punctuation", "space", "autospace", "colon", "semicolon", "exclamation", "question"),
        Prefs.BAR_TEXT_PCT to listOf("font", "text size", "size", "bigger", "larger", "suggestions", "words"),
        Prefs.RECENT_TEXT_PCT to listOf("font", "text size", "size", "bigger", "larger", "recent", "history"),
        Prefs.WIDE_ARRANGEMENT to listOf("foldable", "fold", "unfolded", "tablet", "wide", "split", "landscape"),
        Prefs.SQUARE_AS_LANDSCAPE to listOf("foldable", "fold", "unfolded", "square", "landscape", "size", "height"),
        Prefs.DELETE_ON_BLOCK to listOf("block", "ban", "delete", "remove", "typo", "misspelled", "erase"),
        Prefs.TRIGGER_CASE to listOf("expansion", "expandify", "trigger", "case", "capital", "capitals", "uppercase"),
        Prefs.EXPANSION_QUICK_ADD to listOf("expansion", "expandify", "trigger", "add", "new", "missing", "quick"),
        Prefs.CHORD_LABELS to listOf("chord", "chords", "labels", "glyphs", "show", "hold", "shortcut"),
        Prefs.SPACE_CHORD_WIGGLE to listOf("chord", "spacebar", "wiggle", "drift", "slop", "hold", "cursor"),
        Prefs.RECENT_SWIPE_REVERSED to listOf("scroll", "direction", "reverse", "invert", "natural", "recent", "wheel"),
        Prefs.RECENT_COMPACT to listOf("recent", "columns", "narrow", "width", "compact", "dense", "thumb"),
        Prefs.BAR_COMPACT to listOf("spacing", "gap", "dense", "compact", "suggestions", "words", "closer"),
        Prefs.ONE_HANDED_ACTION to listOf("one hand", "one-handed", "left", "right", "cycle", "side", "una mano"),
        Prefs.CALC_FORMAT to listOf("decimal", "thousands", "separator", "comma", "point", "number format", "calculator"),
        Prefs.BAR_PROVISIONAL to listOf("early", "before lift", "while swiping", "faster", "preview", "provisional", "in anticipo"),
        Prefs.BAR_CALCULATOR to listOf("calculator", "math", "maths", "sum", "result", "arithmetic", "percent", "calcolatrice"),
        Prefs.BAR_MIDDLE_CUT to listOf("ellipsis", "truncate", "long words", "middle", "cut", "ending", "elide"),
        Prefs.BAR_WORD_MARKS to listOf("mark", "icon", "plus", "unknown", "custom", "learned", "new word", "dictionary"),
        Prefs.BAR_RARE_FIRST_PAGE to listOf("rare", "compound", "long words", "suggestions", "order", "ranking", "dictionary"),
        Prefs.AUTOFILL_PILLS to listOf(
            "autofill", "password manager", "passwords", "bitwarden", "keepass", "login", "credentials", "pills",
        ),
        Prefs.BAR_EMOJI to listOf("emoji", "emoticon", "smiley", "icon", "picture", "replace", "after", "last word", "keep"),
        Prefs.BAR_SPACE_BOLD to listOf("bold", "highlight", "space", "typed", "literal", "first page", "commit"),
        Prefs.AUTOSPACE_TIMER to listOf("autospace", "timer", "countdown", "progress", "delay", "wait"),
        Prefs.TIDY_SPACES to listOf("space", "spaces", "double space", "compress", "quote", "autospace"),
        Prefs.NUMBER_ROW to listOf("digits", "numbers", "number row", "numeric", "1234"),
        Prefs.WORD_DROPDOWNS to listOf("dropdown", "drop-down", "menu", "previous word", "replace", "swap", "fix", "chips"),
        Prefs.RECENT_WORDS to listOf("thicc", "thick", "multi-row", "rows", "history", "previous word", "topbar", "swap"),
        Prefs.MENU_ACTIONS to listOf(
            "?123", "123", "hold", "long press", "shortcut", "gear", "undo", "menu",
            "action", "popup",
        ),
        Prefs.BADGES_WHILE_ADJUSTING to listOf("badge", "rank", "dots", "tier", "weight", "clean"),
        Prefs.SUGGESTION_BAR_DP to listOf("size", "topbar", "toolbar", "candidates", "strip"),
        Prefs.HOME_ROW_SPREAD_PCT to listOf("home row", "asdf", "spread", "wider", "edge", "indent"),
        Prefs.SIDE_PAD_DP to listOf("margin", "gap", "inset", "narrow", "edge", "width"),
        Prefs.BOTTOM_PAD_DP to listOf("margin", "gap", "inset", "navigation", "thumb"),
        Prefs.DRAG_HANDLE_DP to listOf("handle", "grip", "resize"),
        Prefs.KEY_ARRANGEMENT to listOf("qwerty", "qwertz", "qzerty", "azerty", "french", "german"),
        Prefs.KEEP_ARRANGEMENT to listOf("qwerty", "azerty", "french", "layout", "every language"),
        Prefs.LAYOUT_MODE to listOf("split", "one handed", "onehanded", "thumb", "compact"),
        Prefs.PLAIN_LETTER_ALTERNATES to listOf("accent", "long press", "popup", "alternates"),
        Prefs.POPUP_SHAPE to
            listOf("grid", "square", "3x3", "4x3", "5x3", "shape", "row", "long press", "popup", "menu", "accent"),
        LONGPRESS_GROUP to listOf(
            "accent", "accents", "diacritics", "long press", "hold", "secondary", "corner", "hint",
            "popup", "symbols",
        ),
        Prefs.NUMBER_PRIORITY to listOf("digits", "number row", "top row", "swipe", "1234", "accent"),
        Prefs.EMOJI_KEY to listOf("smiley", "emoticon"),
        Prefs.EMOJI_TONE to listOf("skin", "colour", "color", "hand", "people", "smiley", "fitzpatrick"),
        Prefs.KAOMOJI to listOf("emoticon", "emoticons", "arrows", "symbols", "currency", "fractions", "math", "shrug"),
        OWN_SYMBOLS_ROW to listOf("custom", "add", "emoticon", "emoticons", "unicode", "my symbols", "favorites", "favourites"),
        Prefs.APOSTROPHE_KEY to listOf("quote", "contraction"),
        Prefs.APOSTROPHE_STROKES to listOf("apostrophe", "swipe", "elision", "possessive", "quote", "experimental"),
        Prefs.COMMA_MODE to listOf("punctuation", "remove", "rebind", "replace"),
        Prefs.COMMA_ALTERNATES to listOf("punctuation", "long press", "popup"),
        Prefs.PERIOD_MODE to listOf("full stop", "dot", "punctuation", "remove", "rebind", "replace"),
        Prefs.PERIOD_ALTERNATES to listOf("full stop", "dot", "punctuation", "long press"),
        Prefs.ENTER_ALTERNATES to listOf("return", "newline", "long press"),
        Prefs.LONG_PRESS_MS to listOf("hold", "popup", "delay", "accent"),

        // Spacing
        Prefs.AUTOSPACE to listOf("space", "automatic", "gap between words"),
        Prefs.AUTOSPACE_DELAY_MS to listOf("space", "timing", "wait", "pause"),
        Prefs.AUTOSPACE_TAP_DELAY_MS to listOf("space", "timing", "wait", "pause", "typing"),
        Prefs.AUTOSPACE_RETRACT_MS to listOf("space", "undo", "take back", "timing"),
        Prefs.AUTOSPACE_TAPPED_WORDS to listOf("space", "typing", "pecking"),
        Prefs.WORD_ENDS_ON_SPACE to listOf("space", "commit", "finish"),
        Prefs.SPACELESS_SPACE to listOf("space", "no space", "compound", "join"),
        Prefs.SPACELESS_WIDTH_PCT to listOf("space", "no space", "spaceless", "zone", "width", "left thumb", "split"),
        Prefs.DOUBLE_SPACE_PERIOD to listOf("space", "full stop", "period", "dot", "double", "sentence"),

        // Typing
        Prefs.AUTOCORRECT_LEVEL to listOf("correction", "spelling", "fix", "aggressive"),
        Prefs.TAP_TOLERANCE to listOf("typo", "sloppy", "accuracy", "miss", "radius", "fat finger", "precisione"),
        Prefs.TAP_CALIBRATION_SCREEN to listOf("calibrate", "accuracy", "offset", "thumb", "miss", "fat finger", "precisione"),
        Prefs.TAP_CALIBRATION to listOf("calibrate", "accuracy", "offset", "thumb", "precisione"),
        Prefs.AUTO_CAPITALIZE to listOf("capital", "uppercase", "shift", "sentence"),
        Prefs.CAPITALIZE_I to listOf("capital", "uppercase", "pronoun", "lowercase", "english"),
        Prefs.LANGUAGE to listOf("dictionary", "locale", "keyboard language"),
        Prefs.SYNC_SYSTEM_LANGUAGE to listOf("android", "subtype", "locale", "globe", "picker"),
        Prefs.BRITISH_SPELLING to listOf("uk", "gb", "english", "colour", "spelling"),
        Prefs.ENABLED_LANGUAGES to listOf("multilingual", "bilingual", "dictionary", "locale"),
        Prefs.REINFORCE_INCREMENT to listOf("learn", "weight", "boost", "personal"),
        Prefs.LEARN_PHRASES to listOf("bigram", "context", "pairs", "personal"),
        Prefs.RETYPE_AVOIDS_REJECTED to listOf("retype", "again", "reject"),
        Prefs.RETYPE_CHAIN to listOf("retype", "again", "previous", "delete", "word"),
        Prefs.PRIVATE_WEIGHT_SLIDE to listOf("incognito", "private", "weight", "learn"),
        Prefs.RETYPE_BUTTON to listOf("redo", "again", "undo", "try again"),
        Prefs.RETYPE_BUTTON_DP to listOf("redo", "again", "size", "width"),
        Prefs.SHORTCUTS_BUTTON to listOf("actions", "shortcut", "button", "paste", "copy"),
        Prefs.PECK_MODE to listOf("literal", "no prediction", "raw", "typing"),

        // Gestures
        Prefs.ALTERNATE_SWIPES to listOf("flick", "up", "accent", "gesture"),
        Prefs.BACKSPACE_CHAR_SLIDE to listOf("delete", "slide", "erase"),
        Prefs.WORD_SLIDE_STOPS to listOf("delete", "slide", "erase", "link", "url", "word", "quote", "bracket", "punctuation"),
        Prefs.BACKSPACE_STEP_DP to listOf("delete", "slide", "erase", "speed", "sensitivity"),
        Prefs.BACKSPACE_UNDO to listOf("delete", "undo", "erase", "gesture", "swipe", "tap"),
        Prefs.SPACEBAR_WORD_SLIDE to listOf("cursor", "slide", "move", "arrow"),
        Prefs.SPACEBAR_STEP_DP to listOf("cursor", "slide", "speed", "sensitivity"),
        Prefs.SHIFT_SLIDE to listOf("shift", "cursor", "delete", "word", "letter", "slide", "select", "selection", "highlight"),


        // Rows that open another screen
        "pref_chords" to listOf("shortcut", "expansion", "macro", "abbreviation", "language switch", "peck", "spacebar"),
        "pref_edge_swipes_screen" to listOf("shortcut", "edge", "border", "gesture"),
        DictationHandoff.SCREEN to listOf("microphone", "mic", "dictation", "dictate", "speech", "speak", "talk", "whisper"),
        "pref_dictionary_screen" to listOf("words", "learned", "personal", "export", "import", "blocked"),
        "pref_backup_screen" to listOf(
            "backup", "export", "import", "restore", "undo", "snapshot", "phone", "move",
            "daily", "automatic", "every day", "folder",
        ),
        "pref_licenses_screen" to listOf("legal", "attribution", "open source", "credits"),
        "pref_contribute_screen" to listOf("donate", "donation", "coffee", "ko-fi", "kofi", "tip", "support"),
        "pref_group_learn" to listOf("help", "tutorial", "how to", "practice", "practise", "about", "info", "licence"),
        "pref_group_tips" to listOf("tips", "tricks", "learn", "help", "how to"),
        "pref_group_changed" to listOf("reset", "default", "restore", "undo", "factory", "modified"),
        "pref_group_look" to listOf("theme", "appearance", "colour", "color", "dark", "light", "style"),
        "pref_group_bar" to listOf("topbar", "toolbar", "candidates", "strip", "bar"),

        // The two that have no row of their own
        Prefs.CHORD_ARM_MS to listOf("chord", "lead in", "timing", "delay", "shortcut"),
        Prefs.SPACE_CHORD_ARM_MS to listOf("chord", "spacebar", "space", "lead in", "timing", "delay", "shortcut"),
    )
}
