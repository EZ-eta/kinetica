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

import android.content.Context
import android.content.SharedPreferences
import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.ime.SwipeTicks
import com.kinetica.keyboard.ime.TriggerCase
import com.kinetica.keyboard.ime.singleLetterDelayMs
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.DeleteSpan
import com.kinetica.keyboard.keys.EdgeSwipeBindings
import com.kinetica.keyboard.keys.EditPage
import com.kinetica.keyboard.keys.SpacebarCursorController
import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.layout.LayoutTransforms
import com.kinetica.keyboard.layout.SymbolRows
import com.kinetica.keyboard.ui.BackdropFit
import com.kinetica.keyboard.ui.BarMetrics
import com.kinetica.keyboard.ui.EmojiTone
import com.kinetica.keyboard.ui.ExtraCatalog
import com.kinetica.keyboard.ui.Hsv
import com.kinetica.keyboard.ui.KeyBorder
import com.kinetica.keyboard.ui.KeyboardTheme
import com.kinetica.keyboard.ui.Motion
import com.kinetica.keyboard.ui.Ripples
import com.kinetica.keyboard.ui.SurfaceRises
import com.kinetica.keyboard.ui.SwipeLook
import com.kinetica.keyboard.ui.TrailGradient
import com.kinetica.keyboard.ui.TrailLook
import com.kinetica.keyboard.ui.TrailStyle
import com.kinetica.keyboard.ui.Wind

/**
 * Immutable snapshot of all preferences the keyboard consumes, rebuilt on any preference change
 * and pushed into the views. Views never read SharedPreferences directly.
 */
data class KeyboardConfig(
    /** The posture's own height, percent of the screen. */
    val heightPct: Int,
    val landscapeArrangement: LandscapeArrangement,
    /** The arrangement applies in portrait too on a wide screen (LandscapeArrangement.appliesTo). */
    val wideArrangement: Boolean,
    val landscapeSplitGapPct: Int,
    /** Suggestion-strip height in dp; its text and ornaments scale off it. */
    val suggestionBarDp: Int,
    /** Draw the resize handle strip above the suggestion bar. */
    val dragHandleDp: Int,
    val layoutMode: LayoutMode,
    /** Letter arrangement: qwerty | qwertz | qzerty. */
    val keyArrangement: String,
    /** [keyArrangement] for every language: a language change never writes it. */
    val keepArrangement: Boolean,
    val autospace: Boolean,
    /** Capitalize the first word of a sentence. */
    val autoCapitalize: Boolean,
    /** The English pronoun as `I`; see [Prefs.CAPITALIZE_I]. */
    val capitalizeI: Boolean = Prefs.DEFAULT_CAPITALIZE_I,
    val autospaceDelayMs: Long,
    val autospaceTapDelayMs: Long,
    /** The tap delay, floored so one letter never spaces quicker than a whole word. */
    val autospaceSingleLetterDelayMs: Long,
    val autospaceRetractMs: Long,

    /** The word ends at a delimiter only, never on the autospace timer. */
    val wordEndsOnSpace: Boolean,

    /** Autospace an all-tap word whose letters spell a dictionary word. */
    val autospaceTappedWords: Boolean,
    val zenMode: Boolean,
    /** The swipe trail stays until its word ends. */
    val keepTrail: Boolean,
    val vibration: Boolean,
    val vibrationIntensity: Int,
    /** A tick per key a swipe crosses, its strength (percent) and the least gap between ticks (ms). */
    val swipeTicks: Boolean = Prefs.DEFAULT_SWIPE_TICKS,
    val swipeTickStrength: Int = SwipeTicks.DEFAULT_STRENGTH,
    val swipeTickGapMs: Int = SwipeTicks.DEFAULT_GAP_MS,
    val trailBaseHue: Float,
    /** Saturation and value of the trail; the presets draw at the retired slider's. */
    val trailSaturation: Float,
    val trailValue: Float,
    /** A fresh trail's width, dp. */
    val trailWidthDp: Int,
    /** The trail's opacity, percent. */
    val trailAlphaPct: Int,
    /** The line round each key in dp; 0 = off. */
    val keyBorderDp: Int,
    /** The key borders' own colour, or null for the theme's hint colour. */
    val keyBorderColor: Int?,
    /** How the border colour runs across the board. */
    val keyBorderStyle: KeyBorder.Style = KeyBorder.Style.ONE,
    /** The border gradient's second colour. */
    val keyBorderColor2: Int = 0,
    /** The background image's pick stamp, empty for none ([Prefs.BACKDROP]). */
    val backdropStamp: String,
    /** The image's opacity, percent. */
    val backdropAlphaPct: Int,
    /** The keys' opacity over the image, percent. */
    val keyAlphaPct: Int,
    /** This orientation's cut of the image, as stored; blank for the centre. */
    val backdropCrop: String,
    /** The night look is drawn: the look rows were read from their night twins ([LookSets]). */
    val nightLook: Boolean,
    val swipeLook: SwipeLook,
    /** The Look > Motion switches. */
    val motion: Motion = Motion(),
    /** How the trail turns into [trailGradientColor] along it; a look key, twinned for night. */
    val trailGradient: TrailGradient = TrailGradient.OFF,
    /** The gradient's second colour, opaque ARGB. */
    val trailGradientColor: Int = HexColor.colorOr(Prefs.DEFAULT_TRAIL_GRADIENT_HEX, 0),
    /** How the trail is drawn; a look key, twinned for night. */
    val trailStyle: TrailStyle = TrailStyle.CLASSIC,
    /** The trail parts into colour channels with speed, in any style; twinned for night. */
    val trailSplit: Boolean = false,
    val longPressMs: Long,
    /** The long-press menu opens at the lift of a hold, never while the thumb dwells. */
    val holdMenuOnLift: Boolean = Prefs.DEFAULT_HOLD_MENU_ON_LIFT,
    val chordArmMs: Long,
    /** The spacebar's own lead-in before a tap is a spacebar chord. */
    val spaceChordArmMs: Long,
    val retypeAvoidsRejected: Boolean,
    /** A retype right after a retype takes the word before. */
    val retypeChain: Boolean = Prefs.DEFAULT_RETYPE_CHAIN,
    /** A weight slide learns in a no-learning field; the slide is the one deliberate learn there. */
    val privateWeightSlide: Boolean,
    val autocorrectConfidence: Float?,   // null = autocorrect off
    val language: String,
    val reinforceIncrement: Int,
    val emojiKey: Boolean,
    /** Skin tone of emoji that take one, 0 none to 5 dark ([EmojiTone]). */
    val emojiTone: Int,
    /** Digits/symbols before accents in long-press popups and key hints. */
    val numberPriority: Boolean,
    /** Accented letters removed from the letter keys' long-press popups. */
    val plainLetterAlternates: Boolean,
    /** Long-press grid width in cells, 0 for the strip. */
    val popupColumns: Int,
    /** Implicit directional alternate swipes on the letter rows. */
    val alternateSwipes: Boolean,
    /** Backspace slide stages single characters instead of whole words. */
    val backspaceCharSlide: Boolean,
    /** Travel per staged word of the backspace slide; lower is faster. */
    val backspaceStepDp: Float,
    /** Where the word slides stop; see [Prefs.WORD_SLIDE_STOPS]. */
    val wordSlideStops: WordSlideStops,
    /** A backspace tap takes the word's last gesture back; see [Prefs.BACKSPACE_UNDO]. */
    val backspaceUndo: Boolean,
    /** Suggestion bar reserves its right edge for a retype button. */
    val retypeButton: Boolean,
    /** Width of that button in dp, clamped to BarMetrics' settable range. */
    val retypeButtonDp: Int,
    /** A bar button brings the shortcut row back over the words; see [Prefs.SHORTCUTS_BUTTON]. */
    val shortcutsButton: Boolean,
    /** Side inset around the key block, per side, in dp. */
    val sidePadDp: Int,
    /** How far the middle letter row spreads toward the edges, 0 to 100%. */
    val homeRowSpreadPct: Int,
    /** The spaceless zone's share of the spacebar's layout width, percent, this posture's. */
    val spacelessWidthPct: Int,
    /** Gap below the keyboard in dp; added height, not smaller keys. */
    val bottomPadDp: Int,
    /** Travel that moves the spacebar's cursor slide one step; lower is faster. */
    val spacebarStepDp: Float,
    /** Travel per weight-slide step on the suggestion bar. */
    val reinforceStepDp: Float,
    /** Rank badges appear only on the word a slide is adjusting. */
    val badgesWhileAdjusting: Boolean,
    /** Spacebar cursor slide moves whole words instead of single characters. */
    val spacebarWordSlide: Boolean,
    /** What a held shift does to the space and backspace slides; see [Prefs.SHIFT_SLIDE]. */
    val shiftSlide: ShiftSlide,
    /** A shift tap re-cases the word the cursor is in, or the selection; see [Prefs.SHIFT_TAP_RECASES]. */
    val shiftTapRecases: Boolean = Prefs.DEFAULT_SHIFT_TAP_RECASES,
    /** Left 30% of the spacebar ends the word without writing a space. */
    val spacelessSpace: Boolean,
    val doubleSpacePeriod: Boolean,
    /** No double spaces, no autospace before a closer. */
    val tidySpaces: Boolean,
    /** Punctuation that takes back an automatic space, and that tidy spaces never put one before. */
    val noSpaceBefore: String,
    /** A mark that took the keyboard's space back writes it after itself; see [Prefs.SPACE_AFTER_MARK]. */
    val spaceAfterMark: Boolean = Prefs.DEFAULT_SPACE_AFTER_MARK,
    /** The autospace wait drawn on the suggestion bar. */
    val autospaceTimer: Boolean,
    /** The bar's word size as a multiplier, from the percentage setting. */
    val barTextScale: Float,
    /** The recent-word columns' text size as a multiplier, set apart from the live words'. */
    val recentTextScale: Float,
    /** The bar's words at their own width with a small gap. */
    val barCompact: Boolean,
    /** A bar word too wide for its place is cut in the middle, not at its end. */
    val barMiddleCut: Boolean,
    /** A sum typed before the cursor offers its result on the bar. */
    val barCalculator: Boolean,
    /** The bar shows the stroke still down, read as if lifted, before the lift. */
    val barProvisional: Boolean,
    /** The calculator's number format, the region's resolved here. */
    val calcFormat: CalcFormat,
    /** Bold on the word space writes; the typed letters second. */
    val barSpaceBold: Boolean,
    /** Emoji for the word in hand or the last commit, after the bar's words. */
    val barEmoji: Boolean,
    /** A password manager's inline pills in the bar's place (Android 11+), private fields too. */
    val autofillPills: Boolean,
    /** A mark on each bar word for what it is to the dictionaries. */
    val barWordMarks: Boolean,
    /** Rare words compete for the bar's first page by score. */
    val barRareFirstPage: Boolean,
    /** Words typed with taps only reach the next row's nearest keys. */
    val tapTolerance: Boolean,
    /** Taps are read through this device's calibration where one applies ([Prefs.TAP_CALIBRATION]). */
    val tapCalibration: Boolean,
    /** Recent-word columns swap up for the word above. */
    val recentSwipeReversed: Boolean,
    /** Recent-word columns as narrow as their words. */
    val recentCompact: Boolean,
    /** Keys show their ?123 chords while it is held. */
    val chordLabels: Boolean,
    /** The spacebar's labels hold through a small drift, as ?123's do. */
    val spaceChordWiggle: Boolean,
    /** How an expansion trigger's case is read. */
    val triggerCase: TriggerCase,
    /** A missed expand offers to add its trigger. */
    val expansionQuickAdd: Boolean,
    /** A block from the bar also deletes the word at the cursor. */
    val deleteOnBlock: Boolean,
    /** Enter runs the field's action unless the app asks for none (EnterBehavior). */
    val enterAction: Boolean,
    /** Enter: a tap writes a newline, a hold runs the field's action (EnterBehavior.holdAction). */
    val enterHoldSends: Boolean,
    /** When Enter lets a tapped word's correction in; see [Prefs.ENTER_CORRECTS]. */
    val enterCorrects: EnterCorrects,
    /** A new field opens on the letters page. */
    val lettersOnNewField: Boolean,
    /** A space on a symbol page goes back to the letters (lettersAfterSpace). */
    val lettersAfterSpace: Boolean,
    /** The comma key fits email and web-address fields. */
    val fieldKeys: Boolean,
    /** The keyboard keeps the clipboard's copies ([Prefs.CLIP_HISTORY]). */
    val clipHistory: Boolean,
    /** Each clip lives 5 minutes, not a day ([Prefs.CLIP_SHORT]). */
    val clipShort: Boolean,
    /** The keyboard's paste cleans the links it pastes; see [Prefs.CLEAN_LINKS_ON_PASTE]. */
    val cleanLinksOnPaste: Boolean,
    /** A number field opens on the number pad. */
    val numpadForNumbers: Boolean,
    /** The date, time and stamp actions' formats. */
    val dateFormat: NowFormat,
    val timeFormat: NowFormat,
    val stampFormat: NowFormat,
    /** Words per minute on the spacebar (TypingSpeed). */
    val typingSpeed: Boolean,
    /**
     * Which languages suggest. Follow: up to three decode as equals, weighted by what is being
     * typed (LanguageMomentum). Mix: the next enabled one beside the active one.
     */
    val languageMode: LanguageMode,
    /** A letter's menu held still opens its list in settings. */
    val editFromMenu: Boolean,
    /** Learn word pairs from this user's own typing; opt-in, on-device only. */
    val learnPhrases: Boolean,
    /** Enter popup symbols; first is the primary. Never empty. */
    val enterAlternates: List<String>,
    /** Period long-press alternates; empty keeps the layout's own list. */
    val periodAlternates: List<String>,
    /** Comma long-press alternates; empty keeps the layout's own list. */
    val commaAlternates: List<String>,
    /** The user's long-press list per letter; a letter absent keeps the layout's own. */
    val letterAlternates: Map<Char, List<String>>,
    /** Optional apostrophe key in the home-row right padding. */
    val apostropheKey: Boolean,
    /** The apostrophe in strokes ([Prefs.APOSTROPHE_STROKES]); off, `'` is a tap only. */
    val apostropheStrokes: Boolean,
    /** Comma-key role (pre-coerced: char/text without a custom fall to keep). */
    val commaMode: String,
    val commaCustom: String,
    val periodMode: String,
    val periodCustom: String,
    val themeMode: String,
    val themeColor: Int,
    /** The custom look's board in [themeColor] itself. */
    val themeExact: Boolean,
    /** The palette look's [com.kinetica.keyboard.ui.ThemePalette] id. */
    val themePalette: String = Prefs.DEFAULT_THEME_PALETTE,
    /** Special keys' shade against the letter keys, percent; 100 the palette's own. */
    val keySpecialShade: Int,
    /** The labels' and bar words' own colour, or null for the theme's ([KeyboardTheme.withText]). */
    val keyTextColor: Int? = null,
    /** dark | light | system; resolved against the configuration at use. */
    val themeBrightness: String,
    /** Raw trail selection; "theme" resolves against the active theme accent. */
    val trailColorMode: String,
    val edgeSwipes: EdgeSwipeBindings,
    val dictionaryGeneration: Int,
    /** Bumped by the expansion editor; a change reloads the trigger table. */
    val expansionGeneration: Int,
    /** Shortcut actions offered in the suggestion bar, by [EditorAction] name. */
    val barActions: Set<String>,
    /** Shortcut actions offered in the ?123 hold menu, by [EditorAction] name. */
    val menuActions: Set<String>,
    /** The user's order for [barActions] and [menuActions] (ActionRow.ordered). */
    val barActionOrder: List<String>,
    val menuActionOrder: List<String>,
    /** Next-word predictions in the idle bar. */
    val nextWord: Boolean,
    /** After a commit, one correction zone beside the next words instead of the whole strip. */
    val nextWordBeside: Boolean,
    /** How many corrections stand beside the next words, 1 to [BESIDE_COUNT_MAX]. */
    val nextWordBesideCount: Int,
    /** Recent words and their alternatives on a taller bar. */
    val recentWords: Boolean,
    /** The last few words as chips, each opening a list of its replacements; over [recentWords]. */
    val wordDropdowns: Boolean,
    /** Digits in their own row above the letters. */
    val numberRow: Boolean,
    /** Enabled languages in canonical cycle order; always contains [language]. */
    val enabledLanguages: List<String>,
    /** Android's selected subtype decides the language at input start. */
    val syncSystemLanguage: Boolean,
    /** Prefer British spellings in English; ignored for every other language. */
    val britishSpelling: Boolean,
    /** Peck-type mode: swipes/predictions off, taps commit literally. */
    val peckMode: Boolean,
    /** The symbol pages' edited rows, page 1's three then page 2's; null keeps a built-in row. */
    val symbolRowLines: List<String?> = emptyList(),
    /** The user's long-press list per symbol-page key; a symbol absent keeps its built-in one. */
    val symbolAlternates: Map<String, List<String>> = emptyMap(),
    /** The editing page's keys. */
    val editPage: EditPage = EditPage.DEFAULT,
    /** Where kaomoji and text symbols show ([ExtraCatalog]); off hides the action and the key mode. */
    val kaomoji: String = ExtraCatalog.OFF,
    /** The user's own kaomoji and symbols, in a tab of their own beside the bundled ones. */
    val ownSymbols: List<OwnSymbols.Entry> = emptyList(),
) {
    /**
     * The palette every surface draws with: mode, colour, brightness, the exact board, the palette,
     * the special keys' shade, the own text colour.
     */
    fun theme(context: Context): KeyboardTheme =
        KeyboardTheme.resolve(context, themeMode, themeColor, themeBrightness, themeExact, themePalette)
            .withSpecialShade(keySpecialShade)
            .withText(keyTextColor)

    /** The recent-word columns are drawn: the word dropdowns take the bar instead while on. */
    val recentColumns: Boolean get() = recentWords && !wordDropdowns

    /** Page [page]'s three rows, for SymbolRows.apply. */
    fun symbolRows(page: Int): List<String?> =
        List(SymbolRows.ROWS) { symbolRowLines.getOrNull((page - 1) * SymbolRows.ROWS + it) }

    companion object {
        /** The snapshot for the outer screen held [landscape]: every phone's two postures. */
        fun from(stored: SharedPreferences, landscape: Boolean = false, systemNight: Boolean = false): KeyboardConfig =
            from(stored, Posture.of(inner = false, sideways = landscape), landscape, systemNight)

        /**
         * The snapshot for one [posture]: its layout and sizes (Prefs.POSTURE_KEYS,
         * Prefs.ARRANGEMENT_KEYS) read through PosturePrefs.effective. [landscape] is the
         * landscape treatment (ScreenShape): the image cut and the bar's floor. With
         * [systemNight] and the day and night looks on, the look rows are the night look's.
         */
        fun from(
            stored: SharedPreferences,
            posture: Posture,
            landscape: Boolean,
            systemNight: Boolean = false,
        ): KeyboardConfig {
            val nightLook = LookSets.nightDrawn(stored, systemNight)
            val prefs = LookSets.view(stored, nightLook)
            fun sizeOf(key: String): Int = PosturePrefs.intOf(prefs, key, posture)
            // Read once: the tap delay defaults to it and the retraction window to twice the tap
            // delay, so an untouched keyboard keeps the single-slider behaviour.
            val swipeDelay = prefs.getInt(
                Prefs.AUTOSPACE_DELAY_MS, Prefs.DEFAULT_AUTOSPACE_DELAY_MS,
            ).coerceIn(Prefs.AUTOSPACE_DELAY_MIN_MS, Prefs.AUTOSPACE_DELAY_MAX_MS).toLong()
            return KeyboardConfig(
            heightPct = sizeOf(Prefs.KEYBOARD_HEIGHT_PCT).coerceIn(Prefs.MIN_HEIGHT_PCT, Prefs.MAX_HEIGHT_PCT),
            landscapeArrangement = LandscapeArrangement.fromPref(
                PosturePrefs.stringOf(prefs, Prefs.LANDSCAPE_ARRANGEMENT, posture),
            ),
            wideArrangement = prefs.getBoolean(Prefs.WIDE_ARRANGEMENT, Prefs.DEFAULT_WIDE_ARRANGEMENT),
            landscapeSplitGapPct = sizeOf(Prefs.LANDSCAPE_SPLIT_GAP_PCT).coerceIn(0, Prefs.MAX_LANDSCAPE_SPLIT_GAP_PCT),
            suggestionBarDp = sizeOf(Prefs.SUGGESTION_BAR_DP)
                .coerceIn(BarMetrics.minDp(landscape).toInt(), BarMetrics.maxDp(posture.inner).toInt()),
            dragHandleDp = sizeOf(Prefs.DRAG_HANDLE_DP).coerceIn(0, KeyboardHeights.MAX_HANDLE_DP),
            layoutMode = LayoutMode.fromPref(PosturePrefs.stringOf(prefs, Prefs.LAYOUT_MODE, posture)),
            keyArrangement = prefs.getString(
                Prefs.KEY_ARRANGEMENT, Prefs.DEFAULT_KEY_ARRANGEMENT,
            ) ?: Prefs.DEFAULT_KEY_ARRANGEMENT,
            keepArrangement = prefs.getBoolean(Prefs.KEEP_ARRANGEMENT, Prefs.DEFAULT_KEEP_ARRANGEMENT),
            autospace = prefs.getBoolean(Prefs.AUTOSPACE, Prefs.DEFAULT_AUTOSPACE),
            autoCapitalize = prefs.getBoolean(
                Prefs.AUTO_CAPITALIZE, Prefs.DEFAULT_AUTO_CAPITALIZE,
            ),
            capitalizeI = prefs.getBoolean(Prefs.CAPITALIZE_I, Prefs.DEFAULT_CAPITALIZE_I),
            autospaceDelayMs = swipeDelay,
            // Defaults to the swipe delay, not a literal, so a user who moved the old single
            // slider and never touches the new one sees no change.
            autospaceTapDelayMs = prefs.getInt(
                Prefs.AUTOSPACE_TAP_DELAY_MS, swipeDelay.toInt(),
            ).coerceIn(Prefs.AUTOSPACE_DELAY_MIN_MS, Prefs.AUTOSPACE_DELAY_MAX_MS).toLong(),
            autospaceSingleLetterDelayMs = singleLetterDelayMs(
                prefs.getInt(Prefs.AUTOSPACE_TAP_DELAY_MS, swipeDelay.toInt())
                    .coerceIn(Prefs.AUTOSPACE_DELAY_MIN_MS, Prefs.AUTOSPACE_DELAY_MAX_MS).toLong(),
                Prefs.SINGLE_LETTER_MIN_DELAY_MS.toLong(),
            ),
            // Ceiling is above 2 * 800 so the derived default is always reachable.
            autospaceRetractMs = prefs.getInt(
                Prefs.AUTOSPACE_RETRACT_MS,
                Prefs.DEFAULT_AUTOSPACE_RETRACT_MULTIPLE * prefs.getInt(
                    Prefs.AUTOSPACE_TAP_DELAY_MS,
                    prefs.getInt(Prefs.AUTOSPACE_DELAY_MS, Prefs.DEFAULT_AUTOSPACE_DELAY_MS),
                ),
            ).coerceIn(Prefs.AUTOSPACE_RETRACT_MIN_MS, Prefs.AUTOSPACE_RETRACT_MAX_MS).toLong(),
            wordEndsOnSpace = prefs.getBoolean(
                Prefs.WORD_ENDS_ON_SPACE,
                Prefs.DEFAULT_WORD_ENDS_ON_SPACE,
            ),
            autospaceTappedWords = prefs.getBoolean(
                Prefs.AUTOSPACE_TAPPED_WORDS,
                Prefs.DEFAULT_AUTOSPACE_TAPPED_WORDS,
            ),
            zenMode = prefs.getBoolean(Prefs.ZEN_MODE, Prefs.DEFAULT_ZEN),
            keepTrail = prefs.getBoolean(Prefs.KEEP_TRAIL, Prefs.DEFAULT_KEEP_TRAIL),
            vibration = prefs.getBoolean(Prefs.VIBRATION, Prefs.DEFAULT_VIBRATION),
            vibrationIntensity = prefs.getInt(
                Prefs.VIBRATION_INTENSITY, Prefs.DEFAULT_VIBRATION_INTENSITY,
            ).coerceIn(1, 3),
            swipeTicks = prefs.getBoolean(Prefs.SWIPE_TICKS, Prefs.DEFAULT_SWIPE_TICKS),
            swipeTickStrength = prefs.getInt(Prefs.SWIPE_TICK_STRENGTH, SwipeTicks.DEFAULT_STRENGTH)
                .coerceIn(SwipeTicks.STRENGTH_MIN, SwipeTicks.STRENGTH_MAX),
            swipeTickGapMs = prefs.getInt(Prefs.SWIPE_TICK_GAP_MS, SwipeTicks.DEFAULT_GAP_MS)
                .coerceIn(SwipeTicks.GAP_MIN_MS, SwipeTicks.GAP_MAX_MS),
            trailBaseHue = trailHue(prefs),
            trailSaturation = trailTone(prefs, Hsv::saturationOf, 0.85f),
            trailValue = trailTone(prefs, Hsv::valueOf, 1f),
            trailWidthDp = prefs.getInt(Prefs.TRAIL_WIDTH, TrailLook.WIDTH_DEFAULT)
                .coerceIn(TrailLook.WIDTH_MIN, TrailLook.WIDTH_MAX),
            trailAlphaPct = prefs.getInt(Prefs.TRAIL_ALPHA, TrailLook.ALPHA_DEFAULT)
                .coerceIn(TrailLook.ALPHA_MIN, TrailLook.ALPHA_MAX),
            swipeLook = SwipeLook.fromPref(prefs.getString(Prefs.SWIPE_LOOK, Prefs.DEFAULT_SWIPE_LOOK)),
            trailGradient = TrailGradient.fromPref(prefs.getString(Prefs.TRAIL_GRADIENT, Prefs.DEFAULT_TRAIL_GRADIENT)),
            trailGradientColor = HexColor.colorOr(
                prefs.getString(Prefs.TRAIL_GRADIENT_HEX, null),
                HexColor.colorOr(Prefs.DEFAULT_TRAIL_GRADIENT_HEX, 0),
            ),
            trailStyle = TrailStyle.fromPref(prefs.getString(Prefs.TRAIL_STYLE, Prefs.DEFAULT_TRAIL_STYLE)),
            trailSplit = prefs.getBoolean(Prefs.TRAIL_SPLIT, Prefs.DEFAULT_TRAIL_SPLIT),
            motion = Motion(
                rings = prefs.getBoolean(Prefs.MOTION_RINGS, Prefs.DEFAULT_MOTION),
                ringsOnKey = prefs.getString(Prefs.MOTION_RINGS_AT, Prefs.DEFAULT_MOTION_RINGS_AT) == Motion.RINGS_ON_KEY,
                ripple = prefs.getBoolean(Prefs.MOTION_RIPPLE, Prefs.DEFAULT_MOTION),
                rippleStrength = prefs.getInt(Prefs.MOTION_RIPPLE_STRENGTH, Ripples.DEFAULT_STRENGTH)
                    .coerceIn(Ripples.MIN_STRENGTH, Ripples.MAX_STRENGTH),
                spring = prefs.getBoolean(Prefs.MOTION_SPRING, Prefs.DEFAULT_MOTION),
                pill = prefs.getBoolean(Prefs.MOTION_PILL, Prefs.DEFAULT_MOTION),
                wind = prefs.getBoolean(Prefs.MOTION_WIND, Prefs.DEFAULT_MOTION),
                windStrength = prefs.getInt(Prefs.MOTION_WIND_STRENGTH, Wind.DEFAULT_STRENGTH)
                    .coerceIn(Wind.MIN_STRENGTH, Wind.MAX_STRENGTH),
                flight = prefs.getBoolean(Prefs.MOTION_FLIGHT, Prefs.DEFAULT_MOTION),
                flash = prefs.getBoolean(Prefs.MOTION_FLASH, Prefs.DEFAULT_MOTION),
                meter = prefs.getBoolean(Prefs.MOTION_METER, Prefs.DEFAULT_MOTION),
                surface = prefs.getBoolean(Prefs.MOTION_SURFACE, Prefs.DEFAULT_MOTION),
                surfaceSpeed = prefs.getInt(Prefs.MOTION_SURFACE_SPEED, SurfaceRises.DEFAULT_SPEED)
                    .coerceIn(SurfaceRises.MIN_SPEED, SurfaceRises.MAX_SPEED),
                drift = prefs.getBoolean(Prefs.MOTION_DRIFT, Prefs.DEFAULT_MOTION),
            ),
            keyBorderDp = if (prefs.getBoolean(Prefs.KEY_BORDERS, Prefs.DEFAULT_KEY_BORDERS)) {
                prefs.getInt(Prefs.KEY_BORDER_WIDTH, Prefs.DEFAULT_KEY_BORDER_WIDTH)
                    .coerceIn(KeyBorder.MIN_DP, KeyBorder.MAX_DP)
            } else {
                0
            },
            keyBorderColor = if (prefs.getBoolean(Prefs.KEY_BORDER_OWN, Prefs.DEFAULT_KEY_BORDER_OWN)) {
                HexColor.colorOr(
                    prefs.getString(Prefs.KEY_BORDER_COLOR_HEX, null),
                    HexColor.colorOr(Prefs.DEFAULT_KEY_BORDER_COLOR_HEX, 0),
                )
            } else {
                null
            },
            keyBorderStyle = KeyBorder.Style.of(prefs.getString(Prefs.KEY_BORDER_STYLE, Prefs.DEFAULT_KEY_BORDER_STYLE)),
            keyBorderColor2 = HexColor.colorOr(
                prefs.getString(Prefs.KEY_BORDER_COLOR2_HEX, null),
                HexColor.colorOr(Prefs.DEFAULT_KEY_BORDER_COLOR2_HEX, 0),
            ),
            backdropStamp = prefs.getString(Prefs.BACKDROP, "") ?: "",
            backdropAlphaPct = prefs.getInt(Prefs.BACKDROP_ALPHA, BackdropFit.IMAGE_ALPHA_DEFAULT).coerceIn(0, 100),
            keyAlphaPct = prefs.getInt(Prefs.KEY_ALPHA, BackdropFit.KEY_ALPHA_DEFAULT)
                .coerceIn(BackdropFit.KEY_ALPHA_MIN, 100),
            backdropCrop = BackdropCuts.of(prefs, posture, landscape),
            nightLook = nightLook,
            longPressMs = prefs.getInt(Prefs.LONG_PRESS_MS, Prefs.DEFAULT_LONG_PRESS_MS)
                .coerceIn(Prefs.LONG_PRESS_MIN_MS, Prefs.LONG_PRESS_MAX_MS).toLong(),
            holdMenuOnLift = prefs.getBoolean(Prefs.HOLD_MENU_ON_LIFT, Prefs.DEFAULT_HOLD_MENU_ON_LIFT),
            chordArmMs = prefs.getInt(Prefs.CHORD_ARM_MS, Prefs.DEFAULT_CHORD_ARM_MS)
                .coerceIn(0, CHORD_ARM_MAX_MS).toLong(),
            spaceChordArmMs = prefs.getInt(Prefs.SPACE_CHORD_ARM_MS, Prefs.DEFAULT_SPACE_CHORD_ARM_MS)
                .coerceIn(0, SPACE_CHORD_ARM_MAX_MS).toLong(),
            retypeAvoidsRejected = prefs.getBoolean(
                Prefs.RETYPE_AVOIDS_REJECTED, Prefs.DEFAULT_RETYPE_AVOIDS_REJECTED,
            ),
            retypeChain = prefs.getBoolean(Prefs.RETYPE_CHAIN, Prefs.DEFAULT_RETYPE_CHAIN),
            privateWeightSlide = prefs.getBoolean(
                Prefs.PRIVATE_WEIGHT_SLIDE, Prefs.DEFAULT_PRIVATE_WEIGHT_SLIDE,
            ),
            autocorrectConfidence = when (
                prefs.getString(Prefs.AUTOCORRECT_LEVEL, Prefs.DEFAULT_AUTOCORRECT_LEVEL)
            ) {
                "off" -> null
                "aggressive" -> KineticaConstants.AUTOCORRECT_CONF_AGGRESSIVE
                else -> KineticaConstants.AUTOCORRECT_CONF_NORMAL
            },
            language = prefs.getString(Prefs.LANGUAGE, Prefs.DEFAULT_LANGUAGE)
                ?: Prefs.DEFAULT_LANGUAGE,
            reinforceIncrement = when (
                prefs.getString(Prefs.REINFORCE_INCREMENT, Prefs.DEFAULT_REINFORCE_INCREMENT)
            ) {
                "small" -> 1
                "large" -> 10
                else -> 5
            },
            emojiKey = prefs.getBoolean(Prefs.EMOJI_KEY, Prefs.DEFAULT_EMOJI_KEY),
            emojiTone = EmojiTone.of(prefs.getString(Prefs.EMOJI_TONE, Prefs.DEFAULT_EMOJI_TONE)),
            numberPriority = prefs.getBoolean(
                Prefs.NUMBER_PRIORITY, Prefs.DEFAULT_NUMBER_PRIORITY,
            ),
            plainLetterAlternates = prefs.getBoolean(
                Prefs.PLAIN_LETTER_ALTERNATES, Prefs.DEFAULT_PLAIN_LETTER_ALTERNATES,
            ),
            popupColumns = popupColumns(
                prefs.getString(Prefs.POPUP_SHAPE, null),
                prefs.getBoolean(Prefs.POPUP_GRID, false),
            ),
            alternateSwipes = prefs.getBoolean(
                Prefs.ALTERNATE_SWIPES, Prefs.DEFAULT_ALTERNATE_SWIPES,
            ),
            backspaceCharSlide = prefs.getBoolean(
                Prefs.BACKSPACE_CHAR_SLIDE, Prefs.DEFAULT_BACKSPACE_CHAR_SLIDE,
            ),
            backspaceStepDp = prefs.getInt(Prefs.BACKSPACE_STEP_DP, Prefs.DEFAULT_BACKSPACE_STEP_DP)
                .coerceIn(DeleteSpan.MIN_WORD_STEP_DP, DeleteSpan.MAX_WORD_STEP_DP).toFloat(),
            wordSlideStops = WordSlideStops.from(prefs.all),
            backspaceUndo = prefs.getBoolean(Prefs.BACKSPACE_UNDO, Prefs.DEFAULT_BACKSPACE_UNDO),
            retypeButton = prefs.getBoolean(Prefs.RETYPE_BUTTON, Prefs.DEFAULT_RETYPE_BUTTON),
            shortcutsButton = prefs.getBoolean(Prefs.SHORTCUTS_BUTTON, Prefs.DEFAULT_SHORTCUTS_BUTTON),
            sidePadDp = sizeOf(Prefs.SIDE_PAD_DP)
                .coerceIn(0, LayoutTransforms.MAX_SIDE_PAD_DP),
            homeRowSpreadPct = sizeOf(Prefs.HOME_ROW_SPREAD_PCT)
                .coerceIn(0, 100),
            spacelessWidthPct = sizeOf(Prefs.SPACELESS_WIDTH_PCT)
                .coerceIn(LayoutTransforms.SPACELESS_MIN_PCT, LayoutTransforms.SPACELESS_MAX_PCT),
            bottomPadDp = sizeOf(Prefs.BOTTOM_PAD_DP)
                .coerceIn(0, LayoutTransforms.MAX_BOTTOM_PAD_DP),
            retypeButtonDp = BarMetrics.retypeDp(
                prefs.getInt(Prefs.RETYPE_BUTTON_DP, Prefs.DEFAULT_RETYPE_BUTTON_DP),
            ),
            // Clamped here as well as in the controller: the slider's bounds are what a user sees,
            // and this is the value the view is handed.
            reinforceStepDp = prefs.getInt(Prefs.REINFORCE_STEP_DP, Prefs.DEFAULT_REINFORCE_STEP_DP)
                .coerceIn(REINFORCE_STEP_MIN_DP, REINFORCE_STEP_MAX_DP).toFloat(),
            badgesWhileAdjusting = prefs.getBoolean(Prefs.BADGES_WHILE_ADJUSTING, Prefs.DEFAULT_BADGES_WHILE_ADJUSTING),
            spacebarStepDp = prefs.getInt(
                Prefs.SPACEBAR_STEP_DP, Prefs.DEFAULT_SPACEBAR_STEP_DP,
            ).coerceIn(
                SpacebarCursorController.ENTER_SLIDE_DP.toInt(),
                SpacebarCursorController.MAX_STEP_DP.toInt(),
            ).toFloat(),
            spacebarWordSlide = prefs.getBoolean(
                Prefs.SPACEBAR_WORD_SLIDE, Prefs.DEFAULT_SPACEBAR_WORD_SLIDE,
            ),
            shiftSlide = ShiftSlide.from(prefs.all),
            shiftTapRecases = prefs.getBoolean(Prefs.SHIFT_TAP_RECASES, Prefs.DEFAULT_SHIFT_TAP_RECASES),

            spacelessSpace = prefs.getBoolean(
                Prefs.SPACELESS_SPACE, Prefs.DEFAULT_SPACELESS_SPACE,
            ),
            tidySpaces = prefs.getBoolean(Prefs.TIDY_SPACES, Prefs.DEFAULT_TIDY_SPACES),
            noSpaceBefore = parseNoSpaceBefore(prefs.getString(Prefs.NO_SPACE_BEFORE, null)),
            spaceAfterMark = prefs.getBoolean(Prefs.SPACE_AFTER_MARK, Prefs.DEFAULT_SPACE_AFTER_MARK),
            autospaceTimer = prefs.getBoolean(Prefs.AUTOSPACE_TIMER, Prefs.DEFAULT_AUTOSPACE_TIMER),
            barTextScale = BarMetrics.textScale(sizeOf(Prefs.BAR_TEXT_PCT)),
            recentTextScale = BarMetrics.recentTextScale(
                sizeOf(Prefs.RECENT_TEXT_PCT),
            ),
            barCompact = prefs.getBoolean(Prefs.BAR_COMPACT, Prefs.DEFAULT_BAR_COMPACT),
            barMiddleCut = prefs.getBoolean(Prefs.BAR_MIDDLE_CUT, Prefs.DEFAULT_BAR_MIDDLE_CUT),
            barCalculator = prefs.getBoolean(Prefs.BAR_CALCULATOR, Prefs.DEFAULT_BAR_CALCULATOR),
            barProvisional = prefs.getBoolean(Prefs.BAR_PROVISIONAL, Prefs.DEFAULT_BAR_PROVISIONAL),
            calcFormat = CalcFormat.fromPref(prefs.getString(Prefs.CALC_FORMAT, Prefs.DEFAULT_CALC_FORMAT)),
            barSpaceBold = prefs.getBoolean(Prefs.BAR_SPACE_BOLD, Prefs.DEFAULT_BAR_SPACE_BOLD),
            barEmoji = prefs.getBoolean(Prefs.BAR_EMOJI, Prefs.DEFAULT_BAR_EMOJI),
            autofillPills = prefs.getBoolean(Prefs.AUTOFILL_PILLS, Prefs.DEFAULT_AUTOFILL_PILLS),
            barWordMarks = prefs.getBoolean(Prefs.BAR_WORD_MARKS, Prefs.DEFAULT_BAR_WORD_MARKS),
            barRareFirstPage = prefs.getBoolean(Prefs.BAR_RARE_FIRST_PAGE, Prefs.DEFAULT_BAR_RARE_FIRST_PAGE),
            tapTolerance = prefs.getBoolean(Prefs.TAP_TOLERANCE, Prefs.DEFAULT_TAP_TOLERANCE),
            tapCalibration = prefs.getBoolean(Prefs.TAP_CALIBRATION, Prefs.DEFAULT_TAP_CALIBRATION),
            chordLabels = prefs.getBoolean(Prefs.CHORD_LABELS, Prefs.DEFAULT_CHORD_LABELS),
            spaceChordWiggle = prefs.getBoolean(Prefs.SPACE_CHORD_WIGGLE, Prefs.DEFAULT_SPACE_CHORD_WIGGLE),
            triggerCase = TriggerCase.fromPref(prefs.getString(Prefs.TRIGGER_CASE, Prefs.DEFAULT_TRIGGER_CASE)),
            expansionQuickAdd = prefs.getBoolean(Prefs.EXPANSION_QUICK_ADD, Prefs.DEFAULT_EXPANSION_QUICK_ADD),
            deleteOnBlock = prefs.getBoolean(Prefs.DELETE_ON_BLOCK, Prefs.DEFAULT_DELETE_ON_BLOCK),
            recentSwipeReversed = prefs.getBoolean(
                Prefs.RECENT_SWIPE_REVERSED, Prefs.DEFAULT_RECENT_SWIPE_REVERSED,
            ),
            recentCompact = prefs.getBoolean(Prefs.RECENT_COMPACT, Prefs.DEFAULT_RECENT_COMPACT),
            enterAction = prefs.getBoolean(Prefs.ENTER_ACTION, Prefs.DEFAULT_ENTER_ACTION),
            enterHoldSends = prefs.getBoolean(Prefs.ENTER_HOLD_SENDS, Prefs.DEFAULT_ENTER_HOLD_SENDS),
            enterCorrects = EnterCorrects.fromPref(prefs.getString(Prefs.ENTER_CORRECTS, Prefs.DEFAULT_ENTER_CORRECTS)),
            lettersOnNewField = prefs.getBoolean(
                Prefs.LETTERS_ON_NEW_FIELD, Prefs.DEFAULT_LETTERS_ON_NEW_FIELD,
            ),
            lettersAfterSpace = prefs.getBoolean(
                Prefs.LETTERS_AFTER_SPACE, Prefs.DEFAULT_LETTERS_AFTER_SPACE,
            ),
            fieldKeys = prefs.getBoolean(Prefs.FIELD_KEYS, Prefs.DEFAULT_FIELD_KEYS),
            clipHistory = prefs.getBoolean(Prefs.CLIP_HISTORY, Prefs.DEFAULT_CLIP_HISTORY),
            clipShort = prefs.getBoolean(Prefs.CLIP_SHORT, Prefs.DEFAULT_CLIP_SHORT),
            cleanLinksOnPaste = prefs.getBoolean(Prefs.CLEAN_LINKS_ON_PASTE, Prefs.DEFAULT_CLEAN_LINKS_ON_PASTE),
            numpadForNumbers = prefs.getBoolean(Prefs.NUMPAD_FOR_NUMBERS, Prefs.DEFAULT_NUMPAD_FOR_NUMBERS),
            dateFormat = NowPreset.Kind.DATE.resolve(
                prefs.getString(Prefs.DATE_STYLE, Prefs.DEFAULT_DATE_STYLE),
                prefs.getString(Prefs.DATE_PATTERN, null),
            ),
            timeFormat = NowPreset.Kind.TIME.resolve(
                prefs.getString(Prefs.TIME_STYLE, Prefs.DEFAULT_TIME_STYLE),
                prefs.getString(Prefs.TIME_PATTERN, null),
            ),
            stampFormat = NowPreset.Kind.STAMP.resolve(
                prefs.getString(Prefs.STAMP_STYLE, Prefs.DEFAULT_STAMP_STYLE),
                prefs.getString(Prefs.STAMP_PATTERN, null),
            ),
            typingSpeed = prefs.getBoolean(Prefs.TYPING_SPEED, Prefs.DEFAULT_TYPING_SPEED),
            languageMode = LanguageMode.fromPref(prefs.getString(Prefs.LANGUAGE_MODE, Prefs.DEFAULT_LANGUAGE_MODE)),
            editFromMenu = prefs.getBoolean(Prefs.EDIT_FROM_MENU, Prefs.DEFAULT_EDIT_FROM_MENU),
            doubleSpacePeriod = prefs.getBoolean(
                Prefs.DOUBLE_SPACE_PERIOD, Prefs.DEFAULT_DOUBLE_SPACE_PERIOD,
            ),
            learnPhrases = prefs.getBoolean(
                Prefs.LEARN_PHRASES, Prefs.DEFAULT_LEARN_PHRASES,
            ),
            enterAlternates = parseEnterAlternates(
                prefs.getString(Prefs.ENTER_ALTERNATES, Prefs.DEFAULT_ENTER_ALTERNATES),
            ),
            periodAlternates = parseAlternates(
                prefs.getString(Prefs.PERIOD_ALTERNATES, null), MAX_PUNCTUATION_ALTERNATES,
            ),
            commaAlternates = parseAlternates(
                prefs.getString(Prefs.COMMA_ALTERNATES, null), MAX_PUNCTUATION_ALTERNATES,
            ),
            letterAlternates = letterAlternatesFrom { prefs.getString(it, null) },
            apostropheKey = prefs.getBoolean(
                Prefs.APOSTROPHE_KEY, Prefs.DEFAULT_APOSTROPHE_KEY,
            ),
            apostropheStrokes = prefs.getBoolean(Prefs.APOSTROPHE_STROKES, Prefs.DEFAULT_APOSTROPHE_STROKES),
            commaMode = punctuationMode(prefs, Prefs.COMMA_MODE, Prefs.COMMA_CUSTOM),
            commaCustom = punctuationCustom(prefs, Prefs.COMMA_CUSTOM),
            periodMode = punctuationMode(prefs, Prefs.PERIOD_MODE, Prefs.PERIOD_CUSTOM),
            periodCustom = punctuationCustom(prefs, Prefs.PERIOD_CUSTOM),
            themeMode = prefs.getString(Prefs.THEME_MODE, Prefs.DEFAULT_THEME_MODE)
                ?: Prefs.DEFAULT_THEME_MODE,
            themeColor = HexColor.colorOr(
                prefs.getString(Prefs.THEME_COLOR_HEX, null),
                HexColor.colorOr(Prefs.DEFAULT_THEME_COLOR_HEX, 0),
            ),
            themeExact = prefs.getBoolean(Prefs.THEME_EXACT, Prefs.DEFAULT_THEME_EXACT),
            themePalette = prefs.getString(Prefs.THEME_PALETTE, Prefs.DEFAULT_THEME_PALETTE)
                ?: Prefs.DEFAULT_THEME_PALETTE,
            keySpecialShade = prefs.getInt(Prefs.KEY_SPECIAL_SHADE, Prefs.DEFAULT_KEY_SPECIAL_SHADE)
                .coerceIn(KeyboardTheme.SPECIAL_SHADE_MIN, KeyboardTheme.SPECIAL_SHADE_MAX),
            keyTextColor = if (prefs.getBoolean(Prefs.KEY_TEXT_OWN, Prefs.DEFAULT_KEY_TEXT_OWN)) {
                HexColor.colorOr(
                    prefs.getString(Prefs.KEY_TEXT_COLOR_HEX, null),
                    HexColor.colorOr(Prefs.DEFAULT_KEY_TEXT_COLOR_HEX, 0),
                )
            } else {
                null
            },
            themeBrightness = prefs.getString(
                Prefs.THEME_BRIGHTNESS, Prefs.DEFAULT_THEME_BRIGHTNESS,
            ) ?: Prefs.DEFAULT_THEME_BRIGHTNESS,
            trailColorMode = prefs.getString(Prefs.TRAIL_COLOR, Prefs.DEFAULT_TRAIL_COLOR)
                ?: Prefs.DEFAULT_TRAIL_COLOR,
            edgeSwipes = EdgeSwipeBindings.parse(prefs.getString(Prefs.EDGE_SWIPES, null)),
            dictionaryGeneration = prefs.getInt(Prefs.DICT_GENERATION, 0),
            expansionGeneration = prefs.getInt(Prefs.EXPANSION_GENERATION, 0),
            barActions = prefs.getStringSet(Prefs.BAR_ACTIONS, null) ?: ActionRow.DEFAULT,
            menuActions = prefs.getStringSet(Prefs.MENU_ACTIONS, null) ?: ActionRow.DEFAULT,
            barActionOrder = ActionRow.decodeOrder(prefs.getString(Prefs.BAR_ACTIONS_ORDER, null)),
            menuActionOrder = ActionRow.decodeOrder(prefs.getString(Prefs.MENU_ACTIONS_ORDER, null)),
            nextWord = prefs.getBoolean(Prefs.NEXT_WORD, Prefs.DEFAULT_NEXT_WORD),
            nextWordBeside = prefs.getBoolean(Prefs.NEXT_WORD_BESIDE, Prefs.DEFAULT_NEXT_WORD_BESIDE),
            nextWordBesideCount = parseBesideCount(
                prefs.getString(Prefs.NEXT_WORD_BESIDE_COUNT, Prefs.DEFAULT_NEXT_WORD_BESIDE_COUNT),
            ),
            recentWords = prefs.getBoolean(Prefs.RECENT_WORDS, Prefs.DEFAULT_RECENT_WORDS),
            wordDropdowns = prefs.getBoolean(Prefs.WORD_DROPDOWNS, Prefs.DEFAULT_WORD_DROPDOWNS),
            numberRow = prefs.getBoolean(Prefs.NUMBER_ROW, Prefs.DEFAULT_NUMBER_ROW),
            enabledLanguages = enabledLanguages(prefs),
            britishSpelling = prefs.getBoolean(
                Prefs.BRITISH_SPELLING, Prefs.DEFAULT_BRITISH_SPELLING,
            ),
            syncSystemLanguage = prefs.getBoolean(
                Prefs.SYNC_SYSTEM_LANGUAGE, Prefs.DEFAULT_SYNC_SYSTEM_LANGUAGE,
            ),
            peckMode = prefs.getBoolean(Prefs.PECK_MODE, Prefs.DEFAULT_PECK_MODE),
            symbolRowLines = (1..2).flatMap { page ->
                (1..SymbolRows.ROWS).map { row -> prefs.getString(Prefs.symbolRowKey(page, row), null) }
            },
            symbolAlternates = symbolAlternatesFrom(prefs.all),
            editPage = EditPage.parse(prefs.getString(Prefs.EDIT_PAGE, null)),
            kaomoji = ExtraCatalog.mode(prefs.getString(Prefs.KAOMOJI, Prefs.DEFAULT_KAOMOJI)),
            ownSymbols = OwnSymbols.parse(prefs.getString(Prefs.OWN_SYMBOLS, null)),
        )
        }

        private val PUNCTUATION_MODES =
            setOf("keep", "remove", "char", "text", "paste", "select_all", "emoji", "kaomoji")

        /**
         * A char/text mode without usable custom content degrades to "keep" (never a blank key),
         * and so do unknown values from stale prefs and a kaomoji key under off. Shared by the comma
         * and the period, which have the same eight modes and both default to "keep".
         */
        private fun punctuationMode(
            prefs: SharedPreferences,
            modeKey: String,
            customKey: String,
        ): String {
            val mode = prefs.getString(modeKey, Prefs.DEFAULT_COMMA_MODE)
                ?.takeIf { it in PUNCTUATION_MODES } ?: Prefs.DEFAULT_COMMA_MODE
            return when {
                (mode == "char" || mode == "text") &&
                    punctuationCustom(prefs, customKey).isEmpty() -> "keep"
                // Under Kaomoji and symbols off the key would open nothing: the comma comes back.
                mode == "kaomoji" &&
                    !ExtraCatalog.offered(ExtraCatalog.mode(prefs.getString(Prefs.KAOMOJI, Prefs.DEFAULT_KAOMOJI))) -> "keep"
                else -> mode
            }
        }

        private fun punctuationCustom(prefs: SharedPreferences, customKey: String): String =
            (prefs.getString(customKey, Prefs.DEFAULT_COMMA_CUSTOM) ?: "")
                .trim().take(MAX_PUNCTUATION_TEXT)

        // A short-text insertion, not a chord expansion: keep it key-sized.
        private const val MAX_PUNCTUATION_TEXT = 16

        /** Enter popup can host at most three cells (see the popup strip). */
        private const val MAX_ENTER_ALTERNATES = 3

        /**
         * Punctuation popups may be longer than enter's. Not a renderer limit (showPopup divides
         * the width by the cell count, and English "a" ships nine), but past this the cells are
         * too narrow to hit.
         */
        private const val MAX_PUNCTUATION_ALTERNATES = 8

        /**
         * The grid width a stored shape asks for, 0 for the strip. With no shape stored the older
         * on/off grid switch decides, so a grid turned on there stays a 3 x 3 grid.
         */
        fun popupColumns(shape: String?, legacyGrid: Boolean): Int = when (shape) {
            "3" -> 3
            "4" -> 4
            "5" -> 5
            null -> if (legacyGrid) 3 else 0
            else -> 0
        }

        /** A grid holds 14 around the letter at 5 x 3; #8's longest list is 10. */
        const val MAX_LETTER_ALTERNATES = 14

        /** The weight slide's step range: under 8 dp a tremor steps; over 48 a slide runs off the screen. */
        const val REINFORCE_STEP_MIN_DP = 8
        const val REINFORCE_STEP_MAX_DP = 48

        /** Above this a `?123` lead-in stops helping: the hold reads as a slow press. */
        const val CHORD_ARM_MAX_MS = 300

        /** The spacebar's reach is longer: a fast typist's thumb rests on it for a while. */
        const val SPACE_CHORD_ARM_MAX_MS = 600

        /** Every letter the user gave a list, read through [get] so a test needs no prefs. */
        fun letterAlternatesFrom(get: (String) -> String?): Map<Char, List<String>> {
            val out = HashMap<Char, List<String>>()
            // Every board's letters, not a-z alone: a Cyrillic `й` has a list too. And the
            // numbers row's digits.
            for (c in LIST_LETTERS + LIST_DIGITS) {
                val list = parseAlternates(get(Prefs.letterAlternatesKey(c)), MAX_LETTER_ALTERNATES)
                if (list.isNotEmpty()) out[c] = list
            }
            return out
        }
        /** Every symbol the user gave a list, from every stored setting; a blank one is none. */
        fun symbolAlternatesFrom(all: Map<String, *>): Map<String, List<String>> {
            val out = HashMap<String, List<String>>()
            for ((key, value) in all) {
                val symbol = Prefs.symbolOfAlternatesKey(key) ?: continue
                val list = parseAlternates(value as? String, MAX_LETTER_ALTERNATES)
                if (list.isNotEmpty()) out[symbol] = list
            }
            return out
        }

        /** The letters a list can be written for: every letter of every alphabet, once. */
        val LIST_LETTERS: List<Char> = Alphabet.ALL.flatMap { it.letters.toList() }.distinct()

        /** The numbers row's keys, in the row's order, which a list can be written for too. */
        val LIST_DIGITS: List<Char> = "1234567890".toList()

        private val DEFAULT_ENTER_ALTERNATES_LIST = listOf("?", "!", ",")

        /** Most corrections beside the next words: past three the next words leave the first page. */
        const val BESIDE_COUNT_MAX = 3

        /** The stored count of corrections beside the next words; anything unreadable is the default. */
        fun parseBesideCount(raw: String?): Int =
            raw?.trim()?.toIntOrNull()?.takeIf { it in 1..BESIDE_COUNT_MAX }
                ?: Prefs.DEFAULT_NEXT_WORD_BESIDE_COUNT.toInt()

        /**
         * Space-separated symbols for enter's slide-up popup; the first is the primary (committed on
         * a straight up-slide). Whitespace-split so a literal comma is a valid symbol; capped at
         * three cells; a blank value falls back to the built-in default.
         */
        fun parseEnterAlternates(raw: String?): List<String> =
            parseAlternates(raw, MAX_ENTER_ALTERNATES).ifEmpty { DEFAULT_ENTER_ALTERNATES_LIST }

        /**
         * The no-space-before list as one string of characters, spaces dropped. Blank is the
         * default: a cleared field would otherwise leave every mark after a space.
         */
        fun parseNoSpaceBefore(raw: String?): String {
            val chars = raw.orEmpty().filterNot { it.isWhitespace() }
            return chars.ifEmpty { Prefs.DEFAULT_NO_SPACE_BEFORE }
        }

        /**
         * Whitespace-split symbol list, capped at [max]. Empty for a blank value, which every caller
         * reads as "no opinion": enter substitutes its built-in default, the punctuation keys keep
         * the layout's own list.
         */
        fun parseAlternates(raw: String?, max: Int): List<String> =
            raw.orEmpty().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(max)

        /**
         * Enabled set in canonical order; the active language is always a member so the cycle
         * cannot strand the keyboard on a language disabled while it was active.
         */
        private fun enabledLanguages(prefs: SharedPreferences): List<String> {
            val active = prefs.getString(Prefs.LANGUAGE, Prefs.DEFAULT_LANGUAGE)
                ?: Prefs.DEFAULT_LANGUAGE
            val set = prefs.getStringSet(Prefs.ENABLED_LANGUAGES, null)
                ?: Prefs.DEFAULT_ENABLED_LANGUAGES.toSet()
            val ordered = Prefs.ALL_LANGUAGES.filter { it in set || it == active }
            return ordered.ifEmpty { listOf(active) }
        }

        private fun trailCustom(prefs: SharedPreferences): Int = HexColor.colorOr(
            prefs.getString(Prefs.TRAIL_COLOR_HEX, null),
            HexColor.colorOr(Prefs.DEFAULT_TRAIL_COLOR_HEX, 0),
        )

        /** A typed trail colour keeps its own saturation and value; every preset is drawn at [preset]. */
        private fun trailTone(prefs: SharedPreferences, of: (Int) -> Float, preset: Float): Float =
            if (prefs.getString(Prefs.TRAIL_COLOR, Prefs.DEFAULT_TRAIL_COLOR) == "custom") {
                of(trailCustom(prefs))
            } else {
                preset
            }

        private fun trailHue(prefs: SharedPreferences): Float =
            when (prefs.getString(Prefs.TRAIL_COLOR, Prefs.DEFAULT_TRAIL_COLOR)) {
                "red" -> 0f
                "orange" -> 30f
                "green" -> 120f
                "cyan" -> 180f
                "violet" -> 275f
                "custom" -> Hsv.hueOf(trailCustom(prefs))
                // Both rainbows start at 0: TrailHue steps one per key, SharedHue by distance; theme takes the accent.
                else -> 0f
            }
    }
}
