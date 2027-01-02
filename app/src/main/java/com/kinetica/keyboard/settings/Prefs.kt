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

import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.layout.LayoutTransforms
import com.kinetica.keyboard.layout.Posture

/** Single source of truth for SharedPreferences keys and defaults. */
object Prefs {
    const val KEYBOARD_HEIGHT_PCT = "pref_keyboard_height_pct"

    /** Height in landscape, stored apart so turning the phone does not reuse the portrait one. */
    const val KEYBOARD_HEIGHT_PCT_LANDSCAPE = "pref_keyboard_height_pct_landscape"

    /** Where the letter block sits in landscape: split | centered | stretch. */
    const val LANDSCAPE_ARRANGEMENT = "pref_landscape_arrangement"

    /** A wide screen held upright (an unfolded phone) uses the landscape arrangement too. */
    const val WIDE_ARRANGEMENT = "pref_wide_arrangement"

    /**
     * A big near-square screen held upright (an unfolded foldable) is treated as landscape: the
     * image cut, the bar's floor, and the sizes its first visit starts from (Posture.nearest).
     */
    const val SQUARE_AS_LANDSCAPE = "pref_square_as_landscape"

    /** How far apart the split halves sit, percent of the width. */
    const val LANDSCAPE_SPLIT_GAP_PCT = "pref_landscape_split_gap_pct"

    /**
     * Suggestion-strip height in dp. Its text and every ornament scale off it (BarMetrics), so
     * this one value governs how thin the strip reads, and there is no separate font size.
     */
    const val SUGGESTION_BAR_DP = "pref_suggestion_bar_dp"

    /**
     * The old on/off switch for the resize handle, superseded by [DRAG_HANDLE_DP] and read only
     * to derive it on upgrade, so a user who turned the strip off keeps it off.
     */
    const val DRAG_HANDLE = "pref_drag_handle"
    const val DRAG_HANDLE_DP = "pref_drag_handle_dp"
    const val LAYOUT_MODE = "pref_layout_mode"

    /**
     * The non-full layout mode the one-handed toggle returns to.
     *
     * [LAYOUT_MODE] carries the hand inside its own value ("left" against "right"), so remembering
     * which one a user prefers needs a second key; otherwise the toggle would take a left-hander
     * back to the right-hand default every time.
     */
    const val LAYOUT_MODE_ONE_HANDED = "pref_layout_mode_one_handed"

    /** What the one-handed button does: `toggle` (full and the last side) or `cycle` (left, right, full). */
    const val ONE_HANDED_ACTION = "pref_one_handed_action"

    /**
     * Shortcut actions offered in the suggestion bar, as a set of [EditorAction] names.
     * Their order is [BAR_ACTIONS_ORDER]; see [ActionRow.ordered].
     */
    const val BAR_ACTIONS = "pref_bar_actions"

    /** The bar's shortcuts in the user's order, comma-joined names. Unset: canonical order. */
    const val BAR_ACTIONS_ORDER = "pref_bar_actions_order"

    /**
     * Offer the words that usually follow the last one while nothing is being typed. They
     * take the shortcut row's place; after a commit they share the bar with the strip's best
     * alternative ([NEXT_WORD_BESIDE]) or wait for the strip to go.
     */
    const val NEXT_WORD = "pref_next_word"

    /**
     * After a commit, the correction strip's best alternative keeps one zone and the next words
     * fill the rest. With recent words off the strip held the bar after every commit, so the
     * next words never showed; with recent words on they already follow every word.
     */
    const val NEXT_WORD_BESIDE = "pref_next_word_beside"

    /**
     * How many of the commit's corrections lead the bar beside the next words, one to three. The
     * bar fits words by width and pages the rest, so a short alternative leaves room for more.
     */
    const val NEXT_WORD_BESIDE_COUNT = "pref_next_word_beside_count"

    /**
     * The last two words stay on the bar, each with the two candidates it beat, so a wrong
     * word a few words back is one tap from fixed. Off by default: it makes the
     * bar taller and takes two fifths of its width.
     */
    const val RECENT_WORDS = "pref_recent_words"

    /**
     * The last few words as chips on the bar, each opening a list of what could replace it, so a
     * word two back is fixed as easily as the one in progress. Off by default; while on it takes
     * the bar instead of the recent-word columns.
     */
    const val WORD_DROPDOWNS = "pref_word_dropdowns"

    /** A row of digits above the letters, taps only; the board grows a row for it. */
    const val NUMBER_ROW = "pref_number_row"

    /**
     * The same, for the ?123 hold menu. A set of its own, so taking the gear off the bar does not
     * also take the hold menu's route to settings.
     */
    const val MENU_ACTIONS = "pref_menu_actions"

    /** The ?123 menu's shortcuts in the user's order, as [BAR_ACTIONS_ORDER]. */
    const val MENU_ACTIONS_ORDER = "pref_menu_actions_order"

    /**
     * Letter arrangement: qwerty | qwertz | qzerty | azerty. Distinct from [LAYOUT_MODE], which is
     * where the keys sit on screen (full, split, one-handed); this is which letter is on which key.
     */
    const val KEY_ARRANGEMENT = "pref_key_arrangement"

    /**
     * True while the value in [KEY_ARRANGEMENT] is one this keyboard wrote for the active language,
     * not one the user chose. Internal, with no settings row: leaving French hands the
     * arrangement back, and an arrangement the user picked is never overwritten.
     */
    const val ARRANGEMENT_AUTO_APPLIED = "pref_arrangement_auto_applied"

    /** The arrangement chosen stays for every language: French no longer brings AZERTY. */
    const val KEEP_ARRANGEMENT = "pref_keep_arrangement"
    const val AUTOSPACE = "pref_autospace"

    /**
     * Capitalize the first word of a sentence. On by default; the editor still has to ask for it
     * (TYPE_TEXT_FLAG_CAP_SENTENCES), this only lets the user say no. Unrelated to the lone
     * English "i", which has its own switch, [CAPITALIZE_I].
     */
    const val AUTO_CAPITALIZE = "pref_auto_capitalize"

    /**
     * The English pronoun as `I`, `I'm`, `I'd`, a spelling rule in AutoCapitalization. Its own
     * switch: some write all lowercase, others want no sentence capitals but still `I`.
     */
    const val CAPITALIZE_I = "pref_capitalize_i"
    /**
     * How long a swiped word waits before its automatic space arrives.
     *
     * Keeps the key of the old single delay: a user who moved that slider was most likely tuning
     * the swipe autospace, the older path and the one on by default. The tap delay reads this as
     * its own default, so an untouched keyboard keeps its old timing.
     */
    const val AUTOSPACE_DELAY_MS = "pref_autospace_delay_ms"

    /**
     * How long a tapped word waits before its automatic space arrives.
     *
     * Separate from the swipe delay because swiping an awkward word leaves bigger gaps
     * mid-gesture. Measured intra-word gaps between tokens: tapping median 186 ms, p95 471, p99
     * 569; swiping median 56 ms, p95 410, p99 878. The swipe tail is longer only in the last 5%,
     * so both default to 300 ms and the two sliders let a user find the difference.
     */
    const val AUTOSPACE_TAP_DELAY_MS = "pref_autospace_tap_delay_ms"

    /**
     * How long after an automatic space a letter still takes it back.
     *
     * The space lands at lastTap + delay and a letter retracts it within this window, so a new
     * word starting inside it fuses with the previous one; at a fixed 2x delay that band was
     * 300-900 ms and caught about one word transition in eight. The dictionary gate in
     * retractsAutospace removes 70% of those, all of the ones that produced garbage; this is the
     * control for the short-first-word residue. Defaults to twice the tap delay.
     */
    const val AUTOSPACE_RETRACT_MS = "pref_autospace_retract_ms"

    /**
     * The floor on how long a one-letter word waits for its automatic space. Not a preference:
     * there is no key for it; it sits here beside the delays it relates to.
     *
     * One-letter words like `a` and `I` were 12% of the words in a prose capture, but one letter
     * is weaker evidence than a word, so it waits longer. Premature fires are flat across
     * 275-350 ms while the one-letter words spaced fall as the delay rises; 300 is the middle of
     * that plateau, and 275 sits one millisecond above a measured premature fire.
     *
     * A floor over AUTOSPACE_TAP_DELAY_MS, so lowering the word delay for speed does not make
     * single letters fire sooner.
     */
    const val SINGLE_LETTER_MIN_DELAY_MS = 300

    /**
     * The floor on how long after a tapped word's automatic space a shift press can still take it
     * back. Not a preference: there is no key for it.
     *
     * After a shift a learned camel-case word decides, not the dictionary, so this bound only ends
     * a pause. Camel-case presses came at 992 ms, and one more under 1 482 by its taps; 1 500 covers
     * both. Six presses meant apart, 423 to 6 243 ms, had no learned word to rejoin at any bound.
     */
    const val SHIFT_RETRACT_MIN_MS = 1500

    /**
     * The word in progress ends only at a delimiter, never on a timer.
     *
     * An all-tap word already behaves this way, since the autospace is gated on a swipe in the
     * buffer; this extends it to gestures. A long word can then be assembled in pieces with no
     * clock running, and the buffer keeps its real gesture geometry instead of being rebuilt
     * from letters.
     *
     * Off by default: the user must end every word, and a word left open keeps offering
     * candidates until a delimiter arrives.
     */
    const val WORD_ENDS_ON_SPACE = "pref_word_ends_on_space"

    /**
     * Autospace a word that was typed entirely by tapping, when its letters spell a
     * word the dictionary holds.
     *
     * A swipe autospaces because the lift ends the gesture; a tap ends nothing, so this is off by
     * default.
     *
     * Of the tap states whose letters spell a real word, 57% were mid-word. The delay filters
     * most of them, but about one fire in five is still premature at 300 ms, barely fewer at
     * 800 ms. A frequency floor and a top-candidate check did not pay for themselves: the
     * OpenSubtitles-derived wordlist holds "ke", "wh" and "whe". The space takes itself back when
     * the next thing typed is a letter (see retractsAutospace).
     */
    const val AUTOSPACE_TAPPED_WORDS = "pref_autospace_tapped_words"
    const val ZEN_MODE = "pref_zen_mode"
    /** The swipe trail stays until its word ends instead of fading behind the thumb. */
    const val KEEP_TRAIL = "pref_keep_trail"

    /** Look > Motion: tap circles ([com.kinetica.keyboard.ui.TapRings]). */
    const val MOTION_RINGS = "pref_motion_rings"

    /** Where a tap's circle grows from: `touch`, where the thumb lifted; `key`, the key's centre. */
    const val MOTION_RINGS_AT = "pref_motion_rings_at"

    /** Look > Motion: a wave through the keys at each lift ([com.kinetica.keyboard.ui.Ripples]). */
    const val MOTION_RIPPLE = "pref_motion_ripple"

    /** The ripple's strength, percent: how far each wave pushes and how far it travels. */
    const val MOTION_RIPPLE_STRENGTH = "pref_motion_ripple_strength"

    /** Look > Motion: the key press spring ([com.kinetica.keyboard.ui.KeySprings]). */
    const val MOTION_SPRING = "pref_motion_spring"

    /** Look > Motion: the touch pill ([com.kinetica.keyboard.ui.TouchPills]). */
    const val MOTION_PILL = "pref_motion_pill"

    /** Look > Motion: wind after a swipe ([com.kinetica.keyboard.ui.Wind]). */
    const val MOTION_WIND = "pref_motion_wind"

    /** The wind's strength, percent; [com.kinetica.keyboard.ui.Wind.STRENGTH_AT_GAIN_ONE] draws the vc153 gust. */
    const val MOTION_WIND_STRENGTH = "pref_motion_wind_strength"

    /** Look > Motion: the written word flying into the bar ([com.kinetica.keyboard.ui.WordFlight]). */
    const val MOTION_FLIGHT = "pref_motion_flight"

    /** Look > Motion: the keys of each written word glow in turn ([com.kinetica.keyboard.ui.WordGlow]); the key kept from the word flash. */
    const val MOTION_FLASH = "pref_motion_flash"

    /** Look > Motion: the rhythm meter on the spacebar ([com.kinetica.keyboard.ui.RhythmMeter]). */
    const val MOTION_METER = "pref_motion_meter"

    /** Look > Motion: keys rising at rest ([com.kinetica.keyboard.ui.SurfaceRises]); in no feel, since it costs frames at rest. */
    const val MOTION_SURFACE = "pref_motion_surface"

    /** The surface's speed, percent: how fast its patches move and its keys rise and settle. */
    const val MOTION_SURFACE_SPEED = "pref_motion_surface_speed"

    /** Look > Motion: the border colours travelling across the board ([com.kinetica.keyboard.ui.KeyBorder.shifted]); in no feel, as the surface. */
    const val MOTION_DRIFT = "pref_motion_drift"

    /** Every Look > Motion switch, in the screen's order. */
    val MOTION_KEYS: List<String> = listOf(MOTION_RINGS, MOTION_RIPPLE, MOTION_SPRING, MOTION_PILL, MOTION_WIND, MOTION_FLIGHT, MOTION_FLASH, MOTION_METER, MOTION_SURFACE, MOTION_DRIFT)

    /** The switches a feel writes: every one but the surface and the drift, which cost frames at rest. */
    val FEEL_MOTION_KEYS: List<String> = MOTION_KEYS - MOTION_SURFACE - MOTION_DRIFT

    /** The Motion screen's rows in order: each switch, then its own settings. */
    val MOTION_ROWS: List<String> = listOf(
        MOTION_RINGS, MOTION_RINGS_AT, MOTION_RIPPLE, MOTION_RIPPLE_STRENGTH, MOTION_SPRING, MOTION_PILL, MOTION_WIND, MOTION_WIND_STRENGTH, MOTION_FLIGHT, MOTION_FLASH, MOTION_METER, MOTION_SURFACE, MOTION_SURFACE_SPEED, MOTION_DRIFT,
    )
    const val VIBRATION = "pref_vibration"
    const val VIBRATION_INTENSITY = "pref_vibration_intensity"
    /** A tick for each key a swipe crosses ([com.kinetica.keyboard.ime.SwipeTicks]); not under Vibration. */
    const val SWIPE_TICKS = "pref_swipe_ticks"
    /** The tick's strength, percent of the motor's amplitude. */
    const val SWIPE_TICK_STRENGTH = "pref_swipe_tick_strength"
    /** The least time between two ticks, ms. */
    const val SWIPE_TICK_GAP_MS = "pref_swipe_tick_gap_ms"
    /** The feel last picked on the home screen ([FeelPreset]); absent when none is in force. */
    const val FEEL = "pref_feel"
    const val TRAIL_COLOR = "pref_trail_color"
    /** The retired custom-trail hue slider, read only to migrate ([ColorPrefs.migrate]). */
    const val TRAIL_COLOR_CUSTOM_HUE = "pref_trail_color_custom_hue"
    /** The custom trail colour, `#RRGGBB`. */
    const val TRAIL_COLOR_HEX = "pref_trail_color_hex"
    /** off | length | speed | thumbs ([com.kinetica.keyboard.ui.TrailGradient]). */
    const val TRAIL_GRADIENT = "pref_trail_gradient"
    /** The gradient's second colour, `#RRGGBB`. */
    const val TRAIL_GRADIENT_HEX = "pref_trail_gradient_hex"
    /** classic | phosphor | wave ([com.kinetica.keyboard.ui.TrailStyle]). */
    const val TRAIL_STYLE = "pref_trail_style"
    /** The trail split into red and blue copies by speed ([com.kinetica.keyboard.ui.ChannelSplit]). */
    const val TRAIL_SPLIT = "pref_trail_split"
    /** A fresh trail's width, dp ([com.kinetica.keyboard.ui.TrailLook]). */
    const val TRAIL_WIDTH = "pref_trail_width"
    /** The trail's opacity, percent ([com.kinetica.keyboard.ui.TrailLook]). */
    const val TRAIL_ALPHA = "pref_trail_alpha"
    const val KEY_BORDERS = "pref_key_borders"
    /** trail | keys | both ([com.kinetica.keyboard.ui.SwipeLook]). */
    const val SWIPE_LOOK = "pref_swipe_look"
    const val KEY_BORDER_WIDTH = "pref_key_border_width"
    /** The key borders in their own colour, not the theme's ([KEY_BORDER_COLOR_HEX]). */
    const val KEY_BORDER_OWN = "pref_key_border_own"
    /** The key borders' own colour, `#RRGGBB`. */
    const val KEY_BORDER_COLOR_HEX = "pref_key_border_color_hex"
    /** one | rainbow | gradient ([com.kinetica.keyboard.ui.KeyBorder.Style]). */
    const val KEY_BORDER_STYLE = "pref_key_border_style"
    /** The border gradient's second colour, on the right, `#RRGGBB`. */
    const val KEY_BORDER_COLOR2_HEX = "pref_key_border_color2_hex"

    /**
     * When the background image was picked, as millis; empty for none. The image is a file in
     * app storage ([BackdropStore]); a new value tells the keyboard to read it again. Not backed
     * up as a pref: the image travels as its own record ([Backup.Backdrop]), when ticked.
     */
    const val BACKDROP = "pref_backdrop"
    /** The background image's opacity over the theme background, 0-100. */
    const val BACKDROP_ALPHA = "pref_backdrop_alpha"
    /** The keys' opacity over the background image, 10-100. */
    const val KEY_ALPHA = "pref_key_alpha"
    /** The image's cut for portrait, fractions `l,t,r,b` ([com.kinetica.keyboard.ui.BackdropCrop]). */
    const val BACKDROP_CROP = "pref_backdrop_crop"
    /** The image's cut for landscape. */
    const val BACKDROP_CROP_LANDSCAPE = "pref_backdrop_crop_landscape"
    /** The large screen's cuts: its keyboard has its own shape each way up. */
    const val BACKDROP_CROP_INNER = "pref_backdrop_crop_inner"
    const val BACKDROP_CROP_INNER_LANDSCAPE = "pref_backdrop_crop_inner_landscape"

    /** One cut per posture, each under [BACKDROP_CROP] plus the posture's suffix. */
    val BACKDROP_CROPS: List<String> =
        listOf(BACKDROP_CROP, BACKDROP_CROP_LANDSCAPE, BACKDROP_CROP_INNER, BACKDROP_CROP_INNER_LANDSCAPE)

    fun backdropCropKey(posture: Posture): String = BACKDROP_CROP + posture.suffix

    /** Two looks, day and night; the night one is drawn while the phone is in its dark theme. */
    const val LOOK_SETS = "pref_look_sets"

    /** Set once the night look has been started as a copy of the day look ([LookSets.seed]). */
    const val LOOK_NIGHT_SEEDED = "pref_look_night_seeded"


    /**
     * The guided setup's open step, by name, and whether it was finished or skipped. Not backed
     * up: setup belongs to the install, and a restored finish would skip it on a new phone.
     */
    const val SETUP_STEP = "pref_setup_step"
    const val SETUP_DONE = "pref_setup_done"
    const val LANGUAGE = "pref_language"
    /** Last language agreed with Android; detects Settings edits while the IME is inactive. */
    const val SYNCED_LANGUAGE = "pref_synced_language"

    /**
     * Let Android's selected subtype decide the language at every input start.
     *
     * On by default, so Android's picker and Kinetica agree. Off, [LANGUAGE] is the only source of
     * truth: Android can no longer pull a user whose phone is English back to English on every
     * cold start, while Kinetica still asks Android to follow when the language changes here.
     */
    const val SYNC_SYSTEM_LANGUAGE = "pref_sync_system_language"
    const val LONG_PRESS_MS = "pref_long_press_ms"

    /** A hold past the long-press time arms the menu and the lift opens it; dwelling opens nothing. */
    const val HOLD_MENU_ON_LIFT = "pref_hold_menu_on_lift"
    const val CHORD_ARM_MS = "pref_chord_arm_ms"

    /** How long the spacebar is held still before a tap counts as a spacebar chord. */
    const val SPACE_CHORD_ARM_MS = "pref_space_chord_arm_ms"

    /** Set once [ChordDefaults] has turned the old reserved keys into chords. */
    const val CHORD_DEFAULTS_SEEDED = "pref_chord_defaults_seeded"
    const val RETYPE_AVOIDS_REJECTED = "pref_retype_avoids_rejected"

    /** Retype again right after a retype deletes the word before, word after word. */
    const val RETYPE_CHAIN = "pref_retype_chain"

    /** A held suggestion's weight slide learns in a field that asks for no learning (never a password field). */
    const val PRIVATE_WEIGHT_SLIDE = "pref_private_weight_slide"
    const val AUTOCORRECT_LEVEL = "pref_autocorrect_level"
    const val REINFORCE_INCREMENT = "pref_reinforce_increment"
    const val EMOJI_KEY = "pref_emoji_key"
    /** The skin tone of emoji that take one, by name (`EmojiTone.NAMES`); none is the yellow default. */
    const val EMOJI_TONE = "pref_emoji_tone"
    /** Kaomoji and text symbols: off, tabs in the emoji pane, or a pane of their own (`ExtraCatalog`). */
    const val KAOMOJI = "pref_kaomoji"
    /** The user's own kaomoji and symbols (`OwnSymbols`). No row carries this key: a reset must not clear them. */
    const val OWN_SYMBOLS = "pref_own_symbols"
    /**
     * Put the digit or symbol ahead of the accents in a letter key's alternates.
     *
     * It decides the corner hint as well as the popup order, and an up-swipe on the top row types
     * the corner hint, so this is how digits are reached without a long press. On by default.
     *
     * Cost: an accented top-row key draws its digit instead of its accent in every language, and
     * the long-press popup reorders with it; the accents stay in the popup. Alternates and hints
     * never reach the decoder.
     */
    const val NUMBER_PRIORITY = "pref_number_priority"

    /**
     * Drop accented letters from the letter keys' long-press popups, keeping digits and symbols.
     * Off by default: the accents let a second language be written without switching layout. No
     * effect on a layout whose accents are its own language's (KeyboardLayout.nativeAccents), so
     * an Italian, Spanish, Polish or Czech writer keeps their letters.
     */
    const val PLAIN_LETTER_ALTERNATES = "pref_plain_letter_alternates"

    /**
     * The old on/off switch for the long-press grid, read only to migrate: an install that turned
     * it on opens [POPUP_SHAPE] at 3 x 3.
     */
    const val POPUP_GRID = "pref_popup_grid"

    /**
     * Long-press menu shape (#8): row | 3 | 4 | 5, the grid's width in cells. Row is the strip
     * above the key, the shipped gesture; a plain lift commits the default in every shape.
     */
    const val POPUP_SHAPE = "pref_popup_shape"

    /**
     * One string per letter of any board, `pref_alt_a` or `pref_alt_й`: that letter's long-press
     * list, space-separated, blank for the built-in one (#8). A key each, not one table, so a value
     * never holds the tab or newline the backup format cannot carry.
     */
    fun letterAlternatesKey(letter: Char): String = "pref_alt_$letter"

    /**
     * Row [row] (1 to 3) of symbol page [page] (1 or 2), keys apart by spaces, absent for the
     * built-in row (SymbolRows). A key a row, so a value never holds a newline.
     */
    fun symbolRowKey(page: Int, row: Int): String = "pref_symbols_${page}_row_$row"

    /**
     * One string per symbol-page key: its long-press list, space-separated, absent for the
     * built-in one. Keyed by the symbol's code points in hex (`$` is `pref_alt_sym_24`), since a
     * symbol may be any character, a quote or a slash among them.
     */
    fun symbolAlternatesKey(symbol: String): String =
        SYMBOL_ALTERNATES_PREFIX + symbol.codePoints().toArray().joinToString("_") { Integer.toHexString(it) }

    /** The symbol a [symbolAlternatesKey] names, or null for any other key. */
    fun symbolOfAlternatesKey(key: String): String? {
        if (!key.startsWith(SYMBOL_ALTERNATES_PREFIX)) return null
        val points = key.removePrefix(SYMBOL_ALTERNATES_PREFIX).split('_').map { hex ->
            hex.toIntOrNull(16)?.takeIf { Character.isValidCodePoint(it) } ?: return null
        }
        return String(points.toIntArray(), 0, points.size)
    }

    private const val SYMBOL_ALTERNATES_PREFIX = "pref_alt_sym_"

    /** Comma-key role: keep | remove | char | text | paste | select_all | emoji. */
    const val COMMA_MODE = "pref_comma_mode"

    /** Custom character/text backing the comma-key char and text modes. */
    const val COMMA_CUSTOM = "pref_comma_custom"

    /** Period-key role, the same six values [COMMA_MODE] takes. */
    const val PERIOD_MODE = "pref_period_mode"

    /** Custom character/text backing the period-key char and text modes. */
    const val PERIOD_CUSTOM = "pref_period_custom"
    /** JSON array of edge-swipe bindings; absent = built-in defaults. */
    const val EDGE_SWIPES = "pref_edge_swipes"

    /** Set once a saved [EDGE_SWIPES] has been given shift's re-case swipes where free. */
    const val SHIFT_CASE_SEEDED = "pref_shift_case_seeded"

    /** Set once a saved [EDGE_SWIPES] has been given the editing page's slide where free. */
    const val EDIT_PAGE_SEEDED = "pref_edit_page_seeded"

    /** Set once a saved [EDGE_SWIPES] has had the editing page's slide moved from down to up. */
    const val EDIT_PAGE_UP_SEEDED = "pref_edit_page_up_seeded"

    /** The editing page's keys (EditPage); absent is the D-pad. Written only when it differs. */
    const val EDIT_PAGE = "pref_edit_page"

    /**
     * Implicit directional alternate swipes: a top-row letter's up-swipe inserts its digit, a
     * bottom-row letter's down-swipe its symbol. Off by default because letter-key swipes share
     * the typing surface.
     */
    const val ALTERNATE_SWIPES = "pref_alternate_swipes"

    /**
     * Backspace slide stages single characters instead of whole words. Off by default: whole-word
     * deletion is the faster edit in the common case. Both share one gesture, so this changes
     * only the slide's granularity.
     */
    const val BACKSPACE_CHAR_SLIDE = "pref_backspace_char_slide"

    /**
     * Travel, in dp, that stages one more word on the backspace slide. Lower is faster. A
     * character's step follows it at a little under half, floored above the touch slop.
     */
    const val BACKSPACE_STEP_DP = "pref_backspace_step_dp"

    /** The old "Word slides stop at punctuation" switch, read only to migrate ([WordSlideStops.migrate]). */
    const val BACKSPACE_PUNCTUATION_STOPS = "pref_backspace_punctuation_stops"

    /**
     * Where the backspace and spacebar word slides stop: `words`, `pieces` or `marks`
     * ([WordSlideStops]). Whole words by default: in prose a word with its comma is the expected unit.
     */
    const val WORD_SLIDE_STOPS = "pref_word_slide_stops"

    /**
     * A tap on backspace while a word is in progress takes back its last tap or swipe, and the bar
     * goes back to what it showed before it. Off by default: a swiped word then loses the whole
     * swipe to one tap, where every other keyboard deletes a letter.
     */
    const val BACKSPACE_UNDO = "pref_backspace_undo"

    /**
     * Reserve the suggestion bar's right edge for a retype button: one tap throws the
     * current word away so it can be gestured again in place.
     *
     * On the bar because a new key would cost a column from every row. Off by default because it
     * takes width from the words; the same action is also reachable as a `?123` chord.
     */
    const val RETYPE_BUTTON = "pref_retype_button"

    /**
     * A button at the bar's left edge that brings the shortcut row back over the words, until the
     * next key. Without it the row shows only on an empty bar, which is mostly a new field.
     */
    const val SHORTCUTS_BUTTON = "pref_shortcuts_button"

    /**
     * Travel, in dp, that moves the spacebar's cursor slide by one step. Lower is faster.
     *
     * Floored at the 8dp that arms cursor mode, since a shorter step would fire on the sample that
     * armed it.
     */
    const val SPACEBAR_STEP_DP = "pref_spacebar_step_dp"

    /**
     * Travel, in dp, for one step of the suggestion bar's weight slide. Each step is one badge
     * tier.
     */
    const val REINFORCE_STEP_DP = "pref_reinforce_step_dp"
    const val BADGES_WHILE_ADJUSTING = "pref_badges_while_adjusting"

    /**
     * The spacebar's cursor slide moves whole words instead of single characters.
     *
     * Reuses the backspace slide's word walk, so "one word" means the same on both gestures. Off
     * by default, since characters are the finer edit. Composes with [SPACEBAR_STEP_DP].
     */
    const val SPACEBAR_WORD_SLIDE = "pref_spacebar_word_slide"

    /** The old "Hold shift to swap the slide step" switch, read only to migrate ([ShiftSlide.migrate]). */
    const val SHIFT_SWAPS_SLIDES = "pref_shift_swaps_slides"

    /**
     * What a held shift does to the space and backspace slides: `off`, `step` (letters for words,
     * words for letters, coarse and fine in one slide) or `select` ([ShiftSlide]). Off by default:
     * a held shift opens the case menu.
     */
    const val SHIFT_SLIDE = "pref_shift_slide"

    /** A shift tap inside a word or on a selection cycles it lower, Title, UPPER. */
    const val SHIFT_TAP_RECASES = "pref_shift_tap_recases"

    /**
     * Left 30% of the spacebar ends the word and writes no space.
     *
     * Lets a compound the dictionary does not hold be swiped in two halves instead of pecked.
     * Off by default because it spends a third of the spacebar's tap area.
     */
    const val SPACELESS_SPACE = "pref_spaceless_space"

    /** A second spacebar tap inside the double-tap window ends the sentence. */
    const val DOUBLE_SPACE_PERIOD = "pref_double_space_period"

    /**
     * Never two spaces in a row, and no automatic space before a closing quote or bracket or
     * where a space already follows. Off by default: it changes what the spacebar does.
     */
    const val TIDY_SPACES = "pref_tidy_spaces"

    /** The characters an automatic space never goes before, user-editable. */
    const val NO_SPACE_BEFORE = "pref_no_space_before"

    /** A mark that takes back the keyboard's space writes it after itself: `hello. `. */
    const val SPACE_AFTER_MARK = "pref_space_after_mark"

    /** The suggestion bar's word size, a percentage of the size its height gives (BarMetrics). */
    const val BAR_TEXT_PCT = "pref_bar_text_pct"

    /** The recent-word columns' text size, on its own scale (BarMetrics.recentTextScale). */
    const val RECENT_TEXT_PCT = "pref_recent_text_pct"

    /** Keys show their chords while ?123 or the spacebar is held still. */
    const val CHORD_LABELS = "pref_chord_labels"

    /** The spacebar keeps its chord labels through a small drift; its cursor slide waits past it. */
    const val SPACE_CHORD_WIGGLE = "pref_space_chord_wiggle"

    /** Blocking the word at the cursor from the bar also takes it out of the text. */
    const val DELETE_ON_BLOCK = "pref_delete_on_block"

    /** How an expansion trigger's case is read: exact | ignore | carry (TriggerCase). */
    const val TRIGGER_CASE = "pref_trigger_case"

    /** A missed expand offers an Add cell on the bar, which opens the editor on that trigger. */
    const val EXPANSION_QUICK_ADD = "pref_expansion_quick_add"

    /** A recent-word column swaps the other way: an up swipe brings the word above. */
    const val RECENT_SWIPE_REVERSED = "pref_recent_swipe_reversed"

    /** Recent-word columns as narrow as their words. */
    const val RECENT_COMPACT = "pref_recent_compact"

    /** The bar's words sit at their own width with a small gap, instead of in equal zones. */
    const val BAR_COMPACT = "pref_bar_compact"

    /** A bar word too wide for its place keeps its start and its end, cut in the middle. */
    const val BAR_MIDDLE_CUT = "pref_bar_middle_cut"

    /** A sum typed before the cursor offers its result on the bar ([com.kinetica.keyboard.ime.Calculator]). */
    const val BAR_CALCULATOR = "pref_bar_calculator"

    /** The calculator's decimal and thousands marks as one choice ([CalcFormat]); `region` follows the phone. */
    const val CALC_FORMAT = "pref_calc_format"

    /** The bar reads the stroke still down and shows its words before the lift ([com.kinetica.keyboard.ime.ProvisionalLead]). */
    const val BAR_PROVISIONAL = "pref_bar_provisional"

    /** Bold marks the word space will write, and the typed letters sit second on the bar. */
    const val BAR_SPACE_BOLD = "pref_bar_space_bold"

    /** One or two emoji after the bar's words, for a word that is one of their whole keywords. */
    const val BAR_EMOJI = "pref_bar_emoji"

    /** A password manager's inline pills take the bar's place, Android 11 and later. */
    const val AUTOFILL_PILLS = "pref_autofill_pills"

    /** Each bar word carries a mark: `+` learned at commit, `?` unknown, `C` personal. */
    const val BAR_WORD_MARKS = "pref_bar_word_marks"

    /** Rare words, past a language's main list, take bar places by score, the first page included. */
    const val BAR_RARE_FIRST_PAGE = "pref_bar_rare_first_page"

    /** A word typed with taps only reads each tap on the next row's nearest keys too. */
    const val TAP_TOLERANCE = "pref_tap_tolerance"

    /** A tap's letter is read where this user's thumb lands on each key, once a calibration run gained. */
    const val TAP_CALIBRATION = "pref_tap_calibration"

    /** The row that opens the calibration screen; its summary is each orientation's state. */
    const val TAP_CALIBRATION_SCREEN = "pref_tap_calibration_screen"

    /** The suggestion bar shows the autospace wait as a shrinking band. */
    const val AUTOSPACE_TIMER = "pref_autospace_timer"
    const val ENTER_ACTION = "pref_enter_action"

    /** A tap on enter writes a newline and a hold runs the field's action. */
    const val ENTER_HOLD_SENDS = "pref_enter_hold_sends"

    /**
     * When Enter lets a tapped word's correction in: `always`, `newline` or `never` ([EnterCorrects]).
     * Always by default, as before the choice.
     */
    const val ENTER_CORRECTS = "pref_enter_corrects"

    /**
     * The comma key types `@` in an email field and `/` in a web address; in both, the period's
     * menu opens on domain endings.
     */
    const val FIELD_KEYS = "pref_field_keys"

    /**
     * The keyboard's own paste takes tracking parameters out of the links it pastes. Off by
     * default: it changes what was copied, and the app's own paste menu is never touched.
     */
    const val CLEAN_LINKS_ON_PASTE = "pref_clean_links_on_paste"

    /**
     * Clipboard history: the keyboard keeps the last 20 copies, sealed on the phone, for its Clipboard
     * history action. Off by default; off clears the store. Never carried by a backup: an import does
     * not start recording on another phone.
     */
    const val CLIP_HISTORY = "pref_clip_history"

    /** Each clip kept 5 minutes, not a day. Applies to the clips already kept. */
    const val CLIP_SHORT = "pref_clip_short"

    /** Not a setting: the row that clears the clipboard history. */
    const val CLIP_CLEAR = "pref_clip_clear"

    /**
     * Daily backup: a weekly full and daily diffs written into a folder the user picked, when a field
     * opens a day after the last run. Off by default. Never carried, nor the five below: an import
     * would start writing on a phone with no folder picked.
     */
    const val DAILY_BACKUP = "pref_daily_backup"

    /** The daily files carry learned word pairs too, the export's own question asked once. */
    const val DAILY_BACKUP_PHRASES = "pref_daily_backup_phrases"

    /** The picked folder, a document tree URI with a persisted read and write grant. */
    const val DAILY_BACKUP_TREE = "pref_daily_backup_tree"

    /** Not a setting: when the last daily run finished, in ms. */
    const val DAILY_BACKUP_LAST = "pref_daily_backup_last"

    /** Not a setting: when the last daily run began, in ms; after the last finish it marks a failure. */
    const val DAILY_BACKUP_TRIED = "pref_daily_backup_tried"

    /** Not a setting: why the last daily run failed ([DailyBackupRunner] codes), empty when it did not. */
    const val DAILY_BACKUP_FAILURE = "pref_daily_backup_failure"

    /** A field that takes only numbers opens on the number pad. */
    const val NUMPAD_FOR_NUMBERS = "pref_numpad_for_numbers"

    /**
     * How the date, time and stamp actions write the moment: a choice of `NowPreset.Kind`, and the
     * pattern typed for its Custom choice (`NowPattern`). The date's key is the old one, unchanged, so
     * its ISO value and old backups read as before.
     */
    const val DATE_STYLE = "pref_date_style"
    const val DATE_PATTERN = "pref_date_pattern"
    const val TIME_STYLE = "pref_time_style"
    const val TIME_PATTERN = "pref_time_pattern"
    const val STAMP_STYLE = "pref_stamp_style"
    const val STAMP_PATTERN = "pref_stamp_pattern"

    /** A new field opens on the letters, whatever page the last one was left on. */
    const val LETTERS_ON_NEW_FIELD = "pref_letters_on_new_field"

    /** A space typed on a symbol page goes back to the letters. */
    const val LETTERS_AFTER_SPACE = "pref_letters_after_space"
    const val TYPING_SPEED = "pref_typing_speed"

    /**
     * Which languages suggest: one, mix (the active language leads) or follow (no primary).
     * Replaced the two switches below, which allowed a state where mix did nothing.
     */
    const val LANGUAGE_MODE = "pref_language_mode"

    /** The old "Follow the language I type" switch, read only to migrate ([LanguageMode.migrate]). */
    const val NO_PRIMARY = "pref_no_primary"

    /** Holding a letter's long-press menu still opens that letter's list in settings (#8). */
    const val EDIT_FROM_MENU = "pref_edit_from_menu"

    /**
     * Learn which word tends to follow which, from this user's own typing.
     *
     * Opt-in, unlike the single-word learning beside it: a pair is a fragment of a sentence and
     * reveals more than a word count. On-device only (a Room table, no network, no permission),
     * and not part of the personal-dictionary export.
     */
    const val LEARN_PHRASES = "pref_learn_phrases"

    /**
     * Enter's slide-up/hold popup symbols, space-separated; the first is the primary committed by
     * a straight up-slide, the rest are reached by sliding left. Blank falls back to "? ! ,".
     */
    const val ENTER_ALTERNATES = "pref_enter_alternates"

    /**
     * Space-separated long-press alternates for the period and comma keys. Blank leaves the
     * layout's own list, so the layout JSON stays the source of truth and a language with
     * different punctuation is not overridden by a global default.
     */
    const val PERIOD_ALTERNATES = "pref_period_alternates"
    const val COMMA_ALTERNATES = "pref_comma_alternates"

    /**
     * Optional apostrophe key: a narrow "'" in the free home-row padding right of "L", for elided
     * and contracted words (nell'immagine, don't) without the symbols layer. Off by default.
     */
    const val APOSTROPHE_KEY = "pref_apostrophe_key"

    /**
     * The apostrophe in strokes, experimental: a stroke through the apostrophe key spells `'`, and a `'`
     * tapped while the other thumb draws or after a swiped word joins that word. Off by default: the key
     * and every tapped `'` work as before.
     */
    const val APOSTROPHE_STROKES = "pref_apostrophe_strokes"

    /**
     * The keyboard the voice key switches to, by input method id: any keyboard turned on, for
     * one whose own voice button the user wants. Unset: the first voice keyboard, as before.
     */
    const val DICTATION_KEYBOARD = "pref_dictation_keyboard"

    /**
     * Speech input on this phone, with tinyasr: the voice key listens and types what it hears
     * instead of handing the field to another keyboard. Off by default; turning it on asks for
     * the microphone. The models are files the user downloads and picks (SpeechFiles).
     */
    const val SPEECH_ON_DEVICE = "pref_speech_on_device"

    /** The languages the user added for speech input, as tinyasr's codes (SpeechPacks.LANGUAGES). */
    const val SPEECH_LANGUAGES = "pref_speech_languages"

    /** The language a recording listens in: auto (tinylid picks among those added) or one code. */
    const val SPEECH_LANGUAGE = "pref_speech_language"

    /** The language the last recording settled on, where Detect automatically starts next time. */
    const val SPEECH_LAST_LANGUAGE = "pref_speech_last_language"

    /** A recording leans towards the user's learned words (tinyasr's context biasing). On by default. */
    const val SPEECH_LEARNED_WORDS = "pref_speech_learned_words"


    /**
     * Bumped whenever dictionary state changes outside the IME (base wordlist imported or
     * removed, personal dictionary reset or imported): the IME reloads when this value moves.
     */
    const val DICT_GENERATION = "pref_dict_generation"

    /**
     * Bumped when the expansion table changes, so the keyboard reloads it and only then.
     *
     * Chords are re-read on every input start instead, which is cheap for a few dozen rows; an
     * expansion table can hold hundreds, and re-reading it at every field focus would cost more
     * the more it is used.
     */
    const val EXPANSION_GENERATION = "pref_expansion_generation"

    /** StringSet of enabled language codes; cycle order is canonical (en, it). */
    const val ENABLED_LANGUAGES = "pref_enabled_languages"

    /**
     * Legacy: the reserved language-cycle letter ("none" when off). Read once by [ChordDefaults],
     * which turns it into a chord and removes it; an old backup can bring it back.
     */
    const val LANG_CYCLE_KEY = "pref_lang_cycle_key"

    /** The old "Mix enabled languages" switch, read only to migrate ([LanguageMode.migrate]). */
    const val AUTO_DETECT_LANGUAGE = "pref_auto_detect_language"

    /**
     * British spelling for English. Both spellings of every pair are in the bundled wordlist with
     * the American form the more frequent, so this exchanges the two counts at load time and adds
     * no word. No effect on other languages.
     */
    const val BRITISH_SPELLING = "pref_british_spelling"

    /** Width of the retype button in dp; the shortcuts button ([SHORTCUTS_BUTTON]) takes the same. */
    const val RETYPE_BUTTON_DP = "pref_retype_button_dp"

    /**
     * Side inset around the key block, per side, in dp. The keys scale to fit so every distance in
     * kw is unchanged; see LayoutTransforms.blockScale.
     */
    const val SIDE_PAD_DP = "pref_side_pad_dp"
    const val HOME_ROW_SPREAD_PCT = "pref_home_row_spread"

    /**
     * The spaceless zone's share of the spacebar's layout width, in percent. Per posture: a
     * split board's left thumb asked for a narrower one than upright.
     */
    const val SPACELESS_WIDTH_PCT = "pref_spaceless_width_pct"

    /**
     * Gap below the keyboard in dp. Adds height instead of shrinking keys.
     */
    const val BOTTOM_PAD_DP = "pref_bottom_pad_dp"

    /**
     * Sizes landscape keeps a copy of, each under its key plus [LANDSCAPE_SUFFIX], as the height
     * already was. Filled from the portrait value by OrientationPrefs.migrate.
     */
    val LANDSCAPE_TWINS: List<String> = listOf(
        SIDE_PAD_DP, BOTTOM_PAD_DP, HOME_ROW_SPREAD_PCT, DRAG_HANDLE_DP,
        SUGGESTION_BAR_DP, BAR_TEXT_PCT, RECENT_TEXT_PCT,
    )
    const val LANDSCAPE_SUFFIX = "_landscape"

    fun landscapeTwin(key: String): String = key + LANDSCAPE_SUFFIX

    /**
     * What each posture keeps a copy of, under its key plus the posture's suffix (Posture). The
     * height's landscape copy is already [KEYBOARD_HEIGHT_PCT_LANDSCAPE], so no key is renamed.
     */
    val POSTURE_KEYS: List<String> = listOf(KEYBOARD_HEIGHT_PCT, LAYOUT_MODE) + LANDSCAPE_TWINS + SPACELESS_WIDTH_PCT

    /**
     * Arranged only sideways or on a large screen: the outer screen's are the keys themselves,
     * since held upright it never arranges, and the large screen's take its suffix.
     */
    val ARRANGEMENT_KEYS: List<String> = listOf(LANDSCAPE_ARRANGEMENT, LANDSCAPE_SPLIT_GAP_PCT)

    /** Where [posture] stores [key], one of [POSTURE_KEYS] or [ARRANGEMENT_KEYS]. */
    fun postureKey(key: String, posture: Posture): String =
        if (key in ARRANGEMENT_KEYS && !posture.inner) key else key + posture.suffix

    /** Set once a large-screen posture has been shown and filled from its nearest (PosturePrefs). */
    const val POSTURE_SEEN = "pref_posture_seen"

    fun postureSeenKey(posture: Posture): String = POSTURE_SEEN + posture.suffix

    /**
     * Peck-type mode: swipes and predictions off, taps commit literally, for text the engine would
     * mangle (slang, codes).
     */
    const val PECK_MODE = "pref_peck_mode"

    /** Legacy: the reserved peck-toggle letter, converted the same way as [LANG_CYCLE_KEY]. */
    const val PECK_CHORD_KEY = "pref_peck_chord_key"
    const val THEME_MODE = "pref_theme_mode"

    /** The palette look's [com.kinetica.keyboard.ui.ThemePalette] id, read under the palette mode only. */
    const val THEME_PALETTE = "pref_theme_palette"
    const val DEFAULT_THEME_PALETTE = "catppuccin_mocha"
    /** The Theme preset row's key; never stored, the preset is read off the values ([ThemePreset]). */
    const val THEME_PRESET = "pref_theme_preset"

    /** The retired thirteen-colour list's pick, read only to migrate ([ColorPrefs.migrate]). */
    const val THEME_COLOR = "pref_theme_color"

    /** dark | light | system. Orthogonal to THEME_MODE, which picks the source. */
    const val THEME_BRIGHTNESS = "pref_theme_brightness"

    /** The retired accent hue slider, read only to migrate ([ColorPrefs.migrate]). */
    const val THEME_HUE = "pref_theme_hue"

    /** The custom theme's colour, `#RRGGBB`; every surface is derived from it. */
    const val THEME_COLOR_HEX = "pref_theme_color_hex"
    /** A custom look's board and bar in the typed colour itself ([com.kinetica.keyboard.ui.KeyboardTheme.exactBackground]). */
    const val THEME_EXACT = "pref_theme_exact"
    const val DEFAULT_THEME_EXACT = false
    /** How far special keys differ from letter keys, percent ([com.kinetica.keyboard.ui.KeyboardTheme.withSpecialShade]). */
    const val KEY_SPECIAL_SHADE = "pref_key_special_shade"
    const val DEFAULT_KEY_SPECIAL_SHADE = 100
    /** Key labels and bar words in their own colour, not the theme's ([KEY_TEXT_COLOR_HEX]). */
    const val KEY_TEXT_OWN = "pref_key_text_own"
    const val DEFAULT_KEY_TEXT_OWN = false
    /** The labels' own colour, `#RRGGBB`. */
    const val KEY_TEXT_COLOR_HEX = "pref_key_text_color_hex"
    /** The dark table's label colour, so a first switch-on on the default look changes nothing. */
    const val DEFAULT_KEY_TEXT_COLOR_HEX = "#EDEDF2"

    /**
     * What a look holds, each under its key plus [NIGHT_SUFFIX] for the night look. Zen and the
     * kept trail are how the keyboard behaves, not how it looks, so they stay one setting.
     */
    val NIGHT_TWINS: List<String> = listOf(
        THEME_MODE, THEME_PALETTE, THEME_BRIGHTNESS, THEME_COLOR_HEX, THEME_EXACT, KEY_SPECIAL_SHADE, KEY_TEXT_OWN, KEY_TEXT_COLOR_HEX,
        BACKDROP, BACKDROP_CROP, BACKDROP_CROP_LANDSCAPE, BACKDROP_CROP_INNER, BACKDROP_CROP_INNER_LANDSCAPE,
        BACKDROP_ALPHA, KEY_ALPHA, SWIPE_LOOK, TRAIL_COLOR, TRAIL_COLOR_HEX, TRAIL_GRADIENT, TRAIL_GRADIENT_HEX, TRAIL_STYLE, TRAIL_SPLIT, TRAIL_WIDTH, TRAIL_ALPHA, KEY_BORDERS, KEY_BORDER_WIDTH,
        KEY_BORDER_OWN, KEY_BORDER_COLOR_HEX, KEY_BORDER_STYLE, KEY_BORDER_COLOR2_HEX,
    )
    const val NIGHT_SUFFIX = "_night"

    fun nightTwin(key: String): String = key + NIGHT_SUFFIX

    /** The day key of a night twin, or [key] itself. */
    fun dayKey(key: String): String =
        key.removeSuffix(NIGHT_SUFFIX).takeIf { key.endsWith(NIGHT_SUFFIX) && it in NIGHT_TWINS } ?: key

    const val DEFAULT_HEIGHT_PCT = 35

    /**
     * 45% of a Pixel 7 held sideways, about 390 dp, is a 44 dp row, near the portrait key's
     * 41 dp width. Key width comes from [DEFAULT_LANDSCAPE_SPLIT_GAP_PCT] in split.
     */
    const val DEFAULT_HEIGHT_PCT_LANDSCAPE = 45

    /** On: no phone screen reaches the width, so only the screens it is for change. */
    const val DEFAULT_WIDE_ARRANGEMENT = true

    /** On: no phone screen is near-square and 600 dp on its short side, so only foldables change. */
    const val DEFAULT_SQUARE_AS_LANDSCAPE = true

    /** Split, because both thumbs hold a phone turned sideways at its two ends. */
    const val DEFAULT_LANDSCAPE_ARRANGEMENT = "split"

    /**
     * 30%: about 64 dp keys on a Pixel 7 held sideways, inside the
     * measured plateau of key sizes, which holds down to 46 dp keys at 50%.
     */
    const val DEFAULT_LANDSCAPE_SPLIT_GAP_PCT = 30
    const val MAX_LANDSCAPE_SPLIT_GAP_PCT = 70
    /** The shipped strip height, so an existing install does not move. */
    const val DEFAULT_SUGGESTION_BAR_DP = 44
    const val DEFAULT_DRAG_HANDLE = true

    /**
     * One of two floors: `KeyboardHeights.minPx` takes the larger of this and an absolute dp
     * height, and on a tall phone or an unfolded foldable the dp floor decides. `app:min` in
     * keyboard_prefs.xml has to match this or the slider cannot reach it.
     */
    const val MIN_HEIGHT_PCT = 10
    const val MAX_HEIGHT_PCT = 50
    const val DEFAULT_AUTOSPACE = true
    const val DEFAULT_AUTO_CAPITALIZE = true
    const val DEFAULT_CAPITALIZE_I = true
    const val DEFAULT_AUTOSPACE_DELAY_MS = 300

    /** Both delays share a default; see AUTOSPACE_TAP_DELAY_MS for why. */
    const val DEFAULT_AUTOSPACE_TAP_DELAY_MS = DEFAULT_AUTOSPACE_DELAY_MS

    /** The retraction window's default multiple of the tap delay. */
    const val DEFAULT_AUTOSPACE_RETRACT_MULTIPLE = 2

    // Slider ranges, shared by KeyboardConfig's clamps and the step tables in arrays.xml
    // (TimingStepsTest holds the two together). The low floors were asked for on #2.
    const val AUTOSPACE_DELAY_MIN_MS = 10
    const val AUTOSPACE_DELAY_MAX_MS = 800
    const val AUTOSPACE_RETRACT_MIN_MS = 10
    const val AUTOSPACE_RETRACT_MAX_MS = 2000

    // The floor is 25 ms. Below the length of an ordinary tap, roughly
    // 60-150 ms, the hold timer fires first: a letter tap types its first alternate and a
    // swipe that has not yet moved 12 dp opens the popup instead.
    const val LONG_PRESS_MIN_MS = 25
    const val LONG_PRESS_MAX_MS = 700
    const val DEFAULT_WORD_ENDS_ON_SPACE = false
    const val DEFAULT_AUTOSPACE_TAPPED_WORDS = false
    const val DEFAULT_ZEN = false
    const val DEFAULT_KEEP_TRAIL = false
    // Off: motion is an extra, and an upgrade draws as before.
    const val DEFAULT_MOTION = false
    const val DEFAULT_MOTION_RINGS_AT = "touch"
    const val DEFAULT_VIBRATION = true
    const val DEFAULT_VIBRATION_INTENSITY = 2
    // Off: an upgrade feels as before.
    const val DEFAULT_SWIPE_TICKS = false
    const val DEFAULT_TRAIL_COLOR = "rainbow"
    /** Hue 200, as the retired slider drew it. */
    const val DEFAULT_TRAIL_COLOR_HEX = "#26B7FF"
    const val DEFAULT_SWIPE_LOOK = "trail"
    // Off: an upgrade draws the trail in one colour, as before.
    const val DEFAULT_TRAIL_GRADIENT = "off"
    /** A pink far from the default cyan, so a first try shows the gradient. */
    const val DEFAULT_TRAIL_GRADIENT_HEX = "#FF4FA3"
    // Classic: an upgrade draws the trail as before.
    const val DEFAULT_TRAIL_STYLE = "classic"
    const val DEFAULT_TRAIL_SPLIT = false
    // Off: an upgrade draws the keys as before.
    const val DEFAULT_KEY_BORDERS = false
    const val DEFAULT_KEY_BORDER_WIDTH = 1
    const val DEFAULT_KEY_BORDER_OWN = false
    /** The trail's default, so a border colour first switched on matches the swipe. */
    const val DEFAULT_KEY_BORDER_COLOR_HEX = DEFAULT_TRAIL_COLOR_HEX
    const val DEFAULT_KEY_BORDER_STYLE = "one"
    /** The trail gradient's second colour, so the two gradients start as one pair. */
    const val DEFAULT_KEY_BORDER_COLOR2_HEX = DEFAULT_TRAIL_GRADIENT_HEX
    // Off: one look, as before.
    const val DEFAULT_LOOK_SETS = false
    const val DEFAULT_LANGUAGE = "en"
    const val DEFAULT_KEY_ARRANGEMENT = "qwerty"
    const val DEFAULT_ARRANGEMENT_AUTO_APPLIED = false
    const val DEFAULT_KEEP_ARRANGEMENT = false
    const val DEFAULT_LONG_PRESS_MS = 500
    const val DEFAULT_HOLD_MENU_ON_LIFT = false
    const val DEFAULT_CHORD_ARM_MS = 150

    /**
     * 50 ms, with no stray chord in use. The guard against rollover is
     * the lift rule (a chord fires only while the spacebar is still held when the key lifts), not
     * this wait; the `chord missed` trace lines measure it.
     */
    const val DEFAULT_SPACE_CHORD_ARM_MS = 50
    const val DEFAULT_RETYPE_AVOIDS_REJECTED = false
    const val DEFAULT_RETYPE_CHAIN = false
    const val DEFAULT_PRIVATE_WEIGHT_SLIDE = false
    const val DEFAULT_AUTOCORRECT_LEVEL = "normal"
    const val DEFAULT_REINFORCE_INCREMENT = "medium"
    const val DEFAULT_EMOJI_KEY = false
    const val DEFAULT_EMOJI_TONE = "none"
    const val DEFAULT_KAOMOJI = "off"
    const val DEFAULT_NUMBER_PRIORITY = true

    /** Full width, the mode the one-handed toggle leaves and returns to. */
    const val DEFAULT_LAYOUT_MODE = "full"
    const val DEFAULT_PLAIN_LETTER_ALTERNATES = false
    const val DEFAULT_POPUP_SHAPE = "row"
    const val DEFAULT_ALTERNATE_SWIPES = true
    const val DEFAULT_BACKSPACE_CHAR_SLIDE = false
    const val DEFAULT_BACKSPACE_STEP_DP = 40
    const val DEFAULT_WORD_SLIDE_STOPS = "words"
    const val DEFAULT_BACKSPACE_UNDO = false
    const val DEFAULT_RETYPE_BUTTON = false
    const val DEFAULT_SHORTCUTS_BUTTON = false
    const val DEFAULT_SPACEBAR_STEP_DP = 20
    const val DEFAULT_REINFORCE_STEP_DP = 24
    // A cleaner bar: the rank shows only on the word being slid.
    const val DEFAULT_BADGES_WHILE_ADJUSTING = true
    const val DEFAULT_SPACEBAR_WORD_SLIDE = false
    const val DEFAULT_SHIFT_SLIDE = "off"
    const val DEFAULT_SHIFT_TAP_RECASES = false

    const val DEFAULT_SPACELESS_SPACE = false
    const val DEFAULT_DOUBLE_SPACE_PERIOD = false
    const val DEFAULT_TIDY_SPACES = false

    /** On: `hello.World` after a swiped word is never what was meant. Tapped text is left alone. */
    const val DEFAULT_SPACE_AFTER_MARK = true

    /**
     * Sentence and clause punctuation and the closing brackets: "Hi" + "!" is "Hi!". Opening
     * brackets, dashes and quotes keep their space, as in "a (b)" and "one - two".
     */
    const val DEFAULT_NO_SPACE_BEFORE = ".,!?;:)]}\u00bb\u2026"

    /** On: a chord is hard to remember unseen, and a quick ?123 tap shows nothing. */
    const val DEFAULT_CHORD_LABELS = true

    /** On: a held thumb drifts, and a hold that shows the labels is not a cursor slide yet. */
    const val DEFAULT_SPACE_CHORD_WIGGLE = true

    /** Off: a block changes only the bar; some block a word they still mean to type. */
    const val DEFAULT_DELETE_ON_BLOCK = false

    /** Exact: every stored expansion keeps the meaning it was written with. */
    const val DEFAULT_TRIGGER_CASE = "exact"
    const val DEFAULT_EXPANSION_QUICK_ADD = false

    /** Off: down for the word above is how a list scrolls under a thumb. */
    const val DEFAULT_RECENT_SWIPE_REVERSED = false

    /** Off: a column a thumb's width at least is the easier target. */
    const val DEFAULT_RECENT_COMPACT = false

    /** On: words a gap apart read as one line and fit more to a page; a word is still its own target. */
    const val DEFAULT_BAR_COMPACT = true

    /** Off: every earlier version cut the end; the middle cut is chosen, not imposed. */
    const val DEFAULT_BAR_MIDDLE_CUT = false

    /** Off: a range or a code typed with digits would offer a result nobody asked for. */
    const val DEFAULT_BAR_CALCULATOR = false

    /** Off: 10 to 20 more decodes a stroke, and a wrong word first on about one two-thumb word in eleven. */
    const val DEFAULT_BAR_PROVISIONAL = false

    /** The phone's region: the format its owner already writes, never the typing language's guess. */
    const val DEFAULT_CALC_FORMAT = CalcFormat.REGION

    /** The toggle: what the button did before the choice existed, so an upgrade changes nothing. */
    const val DEFAULT_ONE_HANDED_ACTION = ActionRow.ONE_HANDED_TOGGLE

    /** Off: the typed letters stay last, so a sloppy typist's first page holds the decodes. */
    const val DEFAULT_BAR_SPACE_BOLD = false

    /** Off: emoji cells take width from the words, so they are asked for, not imposed. */
    const val DEFAULT_BAR_EMOJI = false

    /** Off: under autospace the cells go with the word, as they did before the switch. */

    /** On: without it a password manager falls back to its own dropdown, or shows nothing. */
    const val DEFAULT_AUTOFILL_PILLS = true

    /** Off: the bar's words stay plain unless asked; the tier badge already marks the personal ones. */
    const val DEFAULT_BAR_WORD_MARKS = false

    /** Off: by score, rare words pushed 35 of 3 600 kept words off the first page; behind the list's four, none. */
    const val DEFAULT_BAR_RARE_FIRST_PAGE = false

    /** Off: on the captured taps it wrote 2 words more and moved 5 bar leads off a word typed as meant. */
    const val DEFAULT_TAP_TOLERANCE = false

    /** Off until a run gains: S8's card fitted on one set lost 3 taps on a paragraph it never saw. */
    const val DEFAULT_TAP_CALIBRATION = false

    /** On: a pause that ends a word is easier to time when the wait can be seen. */
    const val DEFAULT_AUTOSPACE_TIMER = true

    /** On: enter searches or sends where the app asks it to, the way Android defines it. */
    const val DEFAULT_ENTER_ACTION = true

    /** Off: a hold to send is a habit some chat users want and most never asked for. */
    const val DEFAULT_ENTER_HOLD_SENDS = false
    const val DEFAULT_ENTER_CORRECTS = "always"

    /** On: a comma is never part of an address, and the key keeps it in its menu. */
    const val DEFAULT_FIELD_KEYS = true
    const val DEFAULT_CLEAN_LINKS_ON_PASTE = false
    const val DEFAULT_CLIP_HISTORY = false
    const val DEFAULT_CLIP_SHORT = false
    const val DEFAULT_DAILY_BACKUP = false
    const val DEFAULT_DAILY_BACKUP_PHRASES = false

    /** The phone's format: what the date action wrote before the choice existed. */
    const val DEFAULT_DATE_STYLE = "system"
    const val DEFAULT_TIME_STYLE = "system"

    /** ISO with seconds: a stamp is for logs and file names, where it must sort. */
    const val DEFAULT_STAMP_STYLE = "iso"

    /** Off: some type a word into a number field and expand it to the number. */
    const val DEFAULT_NUMPAD_FOR_NUMBERS = false

    /** On: what other keyboards do, and a symbols page carried into a search box is a surprise. */
    const val DEFAULT_LETTERS_ON_NEW_FIELD = true

    /** Off: a run of symbols with spaces between them stays on its page, as it always has. */
    const val DEFAULT_LETTERS_AFTER_SPACE = false

    /** Off: a number on the spacebar is shown only to those who ask for it. */
    const val DEFAULT_TYPING_SPEED = false

    /**
     * One: the equal-footing mode changes 6% of captured leads, more than an engine change may
     * move by default, so it is the user's to choose, and mix was off too.
     */
    const val DEFAULT_LANGUAGE_MODE = "one"
    const val DEFAULT_EDIT_FROM_MENU = false
    const val DEFAULT_LEARN_PHRASES = false
    const val DEFAULT_NEXT_WORD = true
    const val DEFAULT_NEXT_WORD_BESIDE = true
    const val DEFAULT_NEXT_WORD_BESIDE_COUNT = "2"
    const val DEFAULT_RECENT_WORDS = false
    const val DEFAULT_WORD_DROPDOWNS = false
    const val DEFAULT_NUMBER_ROW = false
    const val DEFAULT_ENTER_ALTERNATES = "? ! ,"
    const val DEFAULT_APOSTROPHE_KEY = false
    const val DEFAULT_APOSTROPHE_STROKES = false
    const val DEFAULT_COMMA_MODE = "keep"
    const val DEFAULT_COMMA_CUSTOM = ""
    const val DEFAULT_PERIOD_MODE = "keep"
    const val DEFAULT_PERIOD_CUSTOM = ""
    const val DEFAULT_THEME_MODE = "default"
    const val DEFAULT_THEME_COLOR = "#5468FF"

    /** The shipped blue as the hue slider drew it, so a fresh install looks as before. */
    const val DEFAULT_THEME_COLOR_HEX = "#475DFF"

    /** The default of a typed-colour key. */
    /** The typed-colour rows, each with its own default ([colorHexDefault]). */
    val COLOR_HEX_KEYS: Set<String> = setOf(
        THEME_COLOR_HEX, TRAIL_COLOR_HEX, TRAIL_GRADIENT_HEX, KEY_BORDER_COLOR_HEX, KEY_TEXT_COLOR_HEX,
        KEY_BORDER_COLOR2_HEX,
    )

    fun colorHexDefault(key: String?): String = when (key?.let(::dayKey)) {
        TRAIL_COLOR_HEX -> DEFAULT_TRAIL_COLOR_HEX
        TRAIL_GRADIENT_HEX -> DEFAULT_TRAIL_GRADIENT_HEX
        KEY_BORDER_COLOR_HEX -> DEFAULT_KEY_BORDER_COLOR_HEX
        KEY_TEXT_COLOR_HEX -> DEFAULT_KEY_TEXT_COLOR_HEX
        KEY_BORDER_COLOR2_HEX -> DEFAULT_KEY_BORDER_COLOR2_HEX
        else -> DEFAULT_THEME_COLOR_HEX
    }
    const val DEFAULT_THEME_BRIGHTNESS = "dark"
    const val DEFAULT_SYNC_SYSTEM_LANGUAGE = true
    const val DEFAULT_BRITISH_SPELLING = false

    /**
     * Retype button width in dp. The default is the original width; the slider is for users who
     * cannot hit it with a phone case on. Must match BarMetrics.RETYPE_DEFAULT_DP and the XML's
     * app:min, or the slider cannot reach its own floor.
     */
    const val DEFAULT_RETYPE_BUTTON_DP = 34
    const val DEFAULT_SIDE_PAD_DP = 0
    // Opt-in: 0 keeps QWERTY's half-key indent, the geometry every capture was typed on.
    const val DEFAULT_HOME_ROW_SPREAD_PCT = 0
    const val DEFAULT_SPACELESS_WIDTH_PCT = LayoutTransforms.SPACELESS_DEFAULT_PCT
    const val DEFAULT_BOTTOM_PAD_DP = 0
    const val DEFAULT_PECK_MODE = false

    /**
     * Canonical order of all bundled languages; cycling follows this order.
     *
     * A new language goes after every language enabled by default, before the experimental ones:
     * auto-detect takes the first enabled non-active language as its secondary predictor, so a
     * code inserted earlier would change which language competes in an existing user's decode.
     */
    val ALL_LANGUAGES =
        listOf("en", "it", "es", "pl", "cs", "nl", "de", "fr", "no", "ro", "pt", "pt_pt", "ru", "he", "ar", "uk")

    /**
     * Languages in another script, experimental: no capture from a native typist has checked
     * them. Never enabled for a user who has not chosen them.
     */
    val EXPERIMENTAL_LANGUAGES = setOf("ru", "he", "ar", "uk")

    /** What an unset enabled-languages preference means: every language but the experimental. */
    val DEFAULT_ENABLED_LANGUAGES = ALL_LANGUAGES.filter { it !in EXPERIMENTAL_LANGUAGES }
}
