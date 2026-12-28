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

package com.kinetica.keyboard.ime

import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.WindowManager
import androidx.core.view.WindowInsetsControllerCompat
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.EdgeSwipeBindings
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutLoader
import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.layout.SymbolRows
import com.kinetica.keyboard.settings.KeyboardHeights
import com.kinetica.keyboard.settings.LanguageMode
import com.kinetica.keyboard.settings.OwnSymbols
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.ScreenOrientation
import com.kinetica.keyboard.ui.BackdropCrop
import com.kinetica.keyboard.ui.BackdropFit
import com.kinetica.keyboard.ui.BarShade
import com.kinetica.keyboard.ui.EmojiAssets
import com.kinetica.keyboard.ui.EmojiCatalog
import com.kinetica.keyboard.ui.EmojiPickerView
import com.kinetica.keyboard.ui.ExtraCatalog
import com.kinetica.keyboard.ui.Hsv
import com.kinetica.keyboard.ui.KeyboardTheme

/**
 * How the config dresses the keyboard's views: theme, heights and bounds, the board built for the
 * field and the language, the emoji panel, and the key-press buzz. The views themselves are the
 * service's, made in onCreateInputView.
 */
internal class KeyboardViews(private val ime: KineticaIME) {

    // Bundled layout names, listed once. The alpha layer falls back to plain qwerty when no
    // qwerty_<lang>.json is bundled, so a new language never inherits another language's
    // accent alternates.
    private val bundledLayouts: Set<String> by lazy {
        (ime.assets.list("layouts") ?: emptyArray())
            .map { it.removeSuffix(".json") }
            .toSet()
    }

    private val layouts = HashMap<String, KeyboardLayout>()

    /** Alpha layout with settings-driven mutations applied; the chain is [AlphaLayouts]. */
    // The field kind the letters on screen were built for: a new field of another kind
    // rebuilds them, so an email field's `@` does not follow the user into a message.
    var layoutFieldKind = FieldKind.TEXT

    // The number pad was put up by a number field, not chosen: the next field takes it down.
    var numpadAuto = false

    var vibrator: Vibrator? = null

    val backdrop = BackdropLoader(ime, ime.mainHandler)

    /** Read on the first pane or search, then kept: a view rebuild must not reload 1 900 glyphs. */
    val emojiAssets: EmojiAssets by lazy { EmojiAssets(ime) }

    private var ownRead: List<OwnSymbols.Entry> = emptyList()

    /** The user's own entries as the settings hold them now; each open of a pane or a search reads them. */
    fun readOwnSymbols() {
        val entries = ime.config.ownSymbols
        if (entries == ownRead) return
        ownRead = entries
        emojiAssets.own = EmojiCatalog.own(ime.getString(R.string.own_symbols_tab), OWN_TAB_ICON, entries.map { it.text to it.words })
    }

    private var symbolsWarmed = false

    /**
     * Reads the kaomoji and symbols on the database thread once Keys > Kaomoji and symbols is on:
     * the font is asked about every symbol, too long to wait for on a tap. Off reads nothing.
     */
    fun warmSymbols() {
        if (symbolsWarmed || !ExtraCatalog.offered(ime.config.kaomoji)) return
        symbolsWarmed = true
        val assets = emojiAssets
        ime.dbExecutor.execute {
            val t0 = SystemClock.elapsedRealtime()
            assets.warm()
            val ms = SystemClock.elapsedRealtime() - t0
            ime.mainHandler.post { DecodeTrace.log { "  symbols warm ms=$ms kaomoji=${assets.kaomoji.entries.size} symbols=${assets.symbols.entries.size} more=${assets.symbolsMore.entries.size}" } }
        }
    }

    fun alphaLayout(): KeyboardLayout =
        AlphaLayouts.build(layoutFor(AlphaLayouts.name(ime.config, bundledLayouts)), ime.config, ime.editorState.fieldKind)
            .also { layoutFieldKind = ime.editorState.fieldKind }

    /**
     * Symbol page `symbols` or `symbols2` with the user's rows over the bundled ones, and the
     * user's long-press lists over theirs; an action written by name in a list runs, as in a
     * letter's.
     */
    fun symbolLayout(name: String): KeyboardLayout {
        val built = symbolPage(name)
        if (!ime.config.numberRow) return built
        // The numbers row as the letters carry it, the user's lists on its digits included.
        val digitLists = ime.config.letterAlternates.mapValues { (_, list) -> list.map(AlphaLayouts::cell) }
        return LayoutMutations.withNumberRowLists(SymbolRows.withNumberRow(built, symbolPage(SYMBOLS2)), digitLists)
    }

    private fun symbolPage(name: String): KeyboardLayout {
        val page = if (name == SYMBOLS2) 2 else 1
        val rows = SymbolRows.apply(layoutFor(name), page, ime.config.symbolRows(page))
        val lists = ime.config.symbolAlternates.mapValues { (_, list) -> list.map(AlphaLayouts::cell) }
        return SymbolRows.withLists(rows, lists)
    }

    /** The editing page as the settings hold it. */
    fun editPageLayout(): KeyboardLayout = ime.config.editPage.layout()

    /**
     * The emoji pane. [tab] names a tab to land on: the action under Keys > Kaomoji and symbols >
     * Tabs lands on Kaomoji.
     */
    fun openEmojiPicker(tab: String? = null) {
        val container = ime.containerView ?: return
        ime.emojiSearch.close("emoji")
        ime.clips.close("emoji")
        hidePane(ime.kaomojiPicker)
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        val mode = ime.config.kaomoji
        // Built lazily and guarded: a throw from the picker's construction on this key path
        // kills the service. An optional panel that does not open is the right failure.
        val picker = ime.emojiPicker ?: buildPane(emojiAssets.catalog.groups, ExtraCatalog.Pane.EMOJI)
            ?.also { ime.emojiPicker = it } ?: return
        preparePane(picker)
        readOwnSymbols()
        // The folded tabs are kept: the same ones again leave the pane as it stands.
        picker.extras = ExtraCatalog.emojiPaneTabs(
            mode,
            own = emojiAssets.own.groups,
            kaomoji = { folded(R.string.kaomoji_tab) { emojiAssets.kaomoji.folded(it, KAOMOJI_TAB_ICON) } },
            symbols = { folded(R.string.symbols_tab) { emojiAssets.symbols.folded(it, SYMBOLS_TAB_ICON, emojiAssets.symbolsMore) } },
        )
        // On open, not on every pick: the panel stays up while the user taps, and
        // re-ordering the first tab under a moving finger would shift the next cell.
        picker.recents = emojiAssets.recents(ime.learner.emojiUses.values, mode, ExtraCatalog.Pane.EMOJI)
        tab?.let { picker.showTab(it) }
        container.showEmojiPicker(picker, dpToPx(KeyboardHeights.emojiSearchDp(ime.config.suggestionBarDp)))
        applyNavigationBarColor()
    }

    /**
     * The kaomoji and symbols, where Keys > Kaomoji and symbols puts them: the emoji pane's
     * Kaomoji tab, or their own pane. Off opens nothing: the action and the key mode are hidden
     * there, so only a binding stored before the switch reaches this.
     */
    fun openKaomojiPane(src: String) {
        val mode = ime.config.kaomoji
        readOwnSymbols()
        DecodeTrace.log { "  kaomoji pane open src=$src mode=$mode recents=${ime.learner.emojiUses.size} " +
            "kaomoji=${emojiAssets.kaomoji.entries.size} symbols=${emojiAssets.symbols.entries.size} " +
            "more=${emojiAssets.symbolsMore.entries.size} own=${emojiAssets.own.entries.size}" }
        when (ExtraCatalog.opens(mode)) {
            ExtraCatalog.Opens.NOTHING -> return
            ExtraCatalog.Opens.EMOJI_PANE_TAB -> {
                openEmojiPicker(tab = ime.getString(R.string.kaomoji_tab))
                return
            }
            ExtraCatalog.Opens.OWN_PANE -> Unit
        }
        val container = ime.containerView ?: return
        ime.emojiSearch.close("kaomoji")
        ime.clips.close("kaomoji")
        hidePane(ime.emojiPicker)
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        val pane = ime.kaomojiPicker
            ?: buildPane(emojiAssets.kaomoji.groups + emojiAssets.symbols.groups + emojiAssets.symbolsMore.groups, ExtraCatalog.Pane.OWN)
                ?.also { ime.kaomojiPicker = it } ?: return
        preparePane(pane)
        pane.leading = emojiAssets.own.groups
        pane.recents = emojiAssets.recents(ime.learner.emojiUses.values, mode, ExtraCatalog.Pane.OWN)
        container.showEmojiPicker(pane, dpToPx(KeyboardHeights.emojiSearchDp(ime.config.suggestionBarDp)))
        applyNavigationBarColor()
    }

    private val foldedTabs = HashMap<String, EmojiCatalog.Group?>()

    private fun folded(nameRes: Int, build: (String) -> EmojiCatalog.Group?): EmojiCatalog.Group? =
        ime.getString(nameRes).let { name -> foldedTabs.getOrPut(name) { build(name) } }

    private fun buildPane(groups: List<EmojiCatalog.Group>, pane: ExtraCatalog.Pane): EmojiPickerView? = try {
        EmojiPickerView(
            ime,
            emojiAssets,
            groups,
            // A kaomoji is text: no tone, no space of the keyboard's; the picks table is shared.
            onEmoji = { ime.learner.recordEmojiUse(it); ime.commitTracked(it) },
            onBackspace = { ime.backspace.onKey() },
            onClose = { closeEmojiPicker() },
            onSearch = { ime.emojiSearch.open(if (pane == ExtraCatalog.Pane.OWN) "kaomoji" else "pane", ExtraCatalog.scope(pane, ime.config.kaomoji)) },
        )
    } catch (e: RuntimeException) {
        Log.w(KineticaIME.TAG, "emoji picker unavailable", e)
        null
    }

    /** Built lazily, so a pane misses the applyViewConfig that ran at startup. */
    private fun preparePane(pane: EmojiPickerView) {
        pane.theme = ime.config.theme(ime)
        pane.tone = ime.config.emojiTone
    }

    private fun hidePane(pane: EmojiPickerView?) {
        if (pane?.visibility == android.view.View.VISIBLE) ime.containerView?.hideEmojiPicker(pane)
    }

    /** Closes either pane: every close site of the emoji pane covers the kaomoji pane too. */
    fun closeEmojiPicker() {
        val shown = paneShown()
        ime.containerView?.hideEmojiPicker(ime.emojiPicker)
        ime.containerView?.hideEmojiPicker(ime.kaomojiPicker)
        if (shown) applyNavigationBarColor()
    }

    private fun paneShown(): Boolean =
        listOf(ime.emojiPicker, ime.kaomojiPicker).any { it?.visibility == android.view.View.VISIBLE }

    fun layoutFor(name: String): KeyboardLayout =
        layouts.getOrPut(name) { LayoutLoader.load(ime.assets, "layouts/$name.json") }

    // Bounds arithmetic lives in KeyboardHeights, which is pure and testable: an inverted
    // min..max range once made coerceIn throw and crashed the process.
    fun minKeyboardPx(): Int = numberRowPx(
        KeyboardHeights.minPx(ime.resources.displayMetrics.heightPixels, ime.resources.displayMetrics.density),
    )

    fun maxKeyboardPx(): Int =
        numberRowPx(KeyboardHeights.maxPx(ime.resources.displayMetrics.heightPixels))

    /**
     * The board's height for a letter area of [letterPx]: a row taller with the numbers row, so
     * the height setting and its bounds keep meaning the letters.
     */
    private fun numberRowPx(letterPx: Int): Int = KeyboardHeights.boardPx(letterPx, ime.config.numberRow)

    fun persistHeightPct(px: Int) {
        val letterPx = KeyboardHeights.letterPx(px, ime.config.numberRow)
        val pct = KeyboardHeights.pctFor(letterPx, ime.resources.displayMetrics.heightPixels)
        // The posture shown owns the height: a drag on the large screen leaves the outer one.
        val key = Prefs.postureKey(Prefs.KEYBOARD_HEIGHT_PCT, ime.posture)
        PreferenceManager.getDefaultSharedPreferences(ime)
            .edit().putInt(key, pct).apply()
    }

    private fun isLandscape(): Boolean = ScreenOrientation.landscape(
        ime.resources.configuration, PreferenceManager.getDefaultSharedPreferences(ime),
    )

    /** The phone's animator duration scale into the keys: read per field and on each change ([KineticaIME]'s observer). */
    fun applyAnimatorScale() {
        val kv = ime.keyboardView ?: return
        kv.animatorScale = Settings.Global.getFloat(ime.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /** Pushes the current [config] and editor-derived flags into the views. */
    fun applyViewConfig() {
        val kv = ime.keyboardView ?: return
        kv.zenMode = ime.config.zenMode
        applyAnimatorScale()
        // A swipe trail visually leaks what was typed, so a password field never draws
        // one. A no-learning field does: the trail shows the user their own thumb and is
        // gone in 250 ms. In peck mode swipes do nothing, so a trail would advertise a
        // gesture that has no effect.
        kv.trailsEnabled = !ime.editorState.privateMode && !ime.config.peckMode
        // A kept trail spells the word until it ends: the field's own rule says where it may.
        kv.keepTrail = ime.config.keepTrail && ime.editorState.keepsTrail
        kv.apostropheStrokes = ime.config.apostropheStrokes
        // Per field: the key names the action enter will run, and its hold offers a newline
        // whenever enter itself will not write one.
        kv.enterNewlineCell =
            EnterBehavior.tap(ime.editorState, ime.config.enterAction, ime.config.enterHoldSends) is EnterBehavior.Result.Action
        kv.enterActionCell = EnterBehavior.holdAction(ime.editorState, ime.config.enterHoldSends) != null
        kv.enterLabel = EnterBehavior.labelKind(ime.editorState, ime.config.enterAction, ime.config.enterHoldSends)
            ?.let { enterLabelText(it) }
        if (!ime.config.typingSpeed || ime.editorState.privateMode) kv.speedLabel = null
        val theme = ime.config.theme(ime)
        kv.theme = theme
        ime.suggestionBar?.theme = theme
        ime.containerView?.applyTheme(theme)
        navTheme = theme
        ime.containerView?.onBackdropEdge = { applyNavigationBarColor() }
        ime.emojiPicker?.theme = theme
        ime.emojiPicker?.tone = ime.config.emojiTone
        ime.kaomojiPicker?.theme = theme
        backdrop.refresh(ime.config.backdropStamp, ime.config.nightLook) { applyBackdrop() }
        applyBackdrop()
        applyNavigationBarColor()
        applyCutoutMode()
        kv.trailBaseHue =
            if (ime.config.trailColorMode == "theme") theme.accentHue else ime.config.trailBaseHue
        kv.trailCycles = ime.config.trailColorMode == "rainbow"
        kv.trailShared = ime.config.trailColorMode == "shared"
        kv.setTrailTone(ime.config.trailSaturation, ime.config.trailValue)
        kv.trailWidthDp = ime.config.trailWidthDp
        kv.trailAlphaPct = ime.config.trailAlphaPct
        kv.keyBorderDp = ime.config.keyBorderDp
        kv.keyBorderColor = ime.config.keyBorderColor
        kv.keyBorderStyle = ime.config.keyBorderStyle
        kv.keyBorderColor2 = ime.config.keyBorderColor2
        kv.swipeLook = ime.config.swipeLook
        kv.motion = ime.config.motion
        kv.trailGradient = ime.config.trailGradient
        kv.trailGradientColor = ime.config.trailGradientColor
        kv.trailStyle = ime.config.trailStyle
        kv.trailSplit = ime.config.trailSplit
        kv.longPressMs = ime.config.longPressMs
        kv.holdMenuOnLift = ime.config.holdMenuOnLift
        kv.chordArmMs = ime.config.chordArmMs
        kv.chordLabelsEnabled = ime.config.chordLabels
        kv.spaceWiggle = ime.config.spaceChordWiggle
        kv.spaceChordArmMs = ime.config.spaceChordArmMs
        kv.layoutMode = ime.config.layoutMode
        kv.landscapeSplitGapPct = ime.config.landscapeSplitGapPct
        val arranged = LandscapeArrangement.appliesTo(
            isLandscape(), ime.resources.configuration.screenWidthDp, ime.config.wideArrangement,
        )
        kv.landscapeArrangement = if (arranged) ime.config.landscapeArrangement else null
        kv.popupColumns = ime.config.popupColumns
        kv.autospaceDot = ime.config.autospace
        kv.backspaceCharSlide = ime.config.backspaceCharSlide
        kv.backspaceStepDp = ime.config.backspaceStepDp
        kv.wordSlideUnit = ime.config.wordSlideStops.granularity
        kv.spacebarStepDp = ime.config.spacebarStepDp
        kv.spacebarWordSlide = ime.config.spacebarWordSlide
        kv.shiftSlide = ime.config.shiftSlide

        kv.spacelessWidthPct = ime.config.spacelessWidthPct
        kv.spacelessSpace = ime.config.spacelessSpace
        kv.doubleSpacePeriod = ime.config.doubleSpacePeriod
        kv.editFromMenu = ime.config.editFromMenu
        kv.languageLabel = spacebarLabel()
        // When enabled, layer the layout-derived implicit alternate
        // swipes under the user/built-in bindings (explicit shadows implicit).
        // Synthesized from the active-language alpha layout, so qwerty_es "n"
        // yields "!" and each language's digits/symbols follow its own keys; and from both
        // symbol pages as the user's rows and lists leave them. Not the number pad or editing page.
        kv.edgeSwipeBindings = if (ime.config.alternateSwipes) {
            EdgeSwipeBindings.withImplicitAlternates(
                alphaLayout(), ime.config.edgeSwipes, listOf(symbolLayout(SYMBOLS), symbolLayout(SYMBOLS2)),
            )
        } else {
            ime.config.edgeSwipes
        }
        ime.suggestionBar?.reinforceIncrement = ime.config.reinforceIncrement
        ime.suggestionBar?.reinforceStepDp = ime.config.reinforceStepDp
        ime.suggestionBar?.badgesWhileAdjusting = ime.config.badgesWhileAdjusting
        ime.suggestionBar?.textScale = ime.config.barTextScale
        ime.suggestionBar?.recentTextScale = ime.config.recentTextScale
        ime.suggestionBar?.compactWords = ime.config.barCompact
        ime.suggestionBar?.middleCut = ime.config.barMiddleCut
        ime.suggestionBar?.recentSwipeReversed = ime.config.recentSwipeReversed
        ime.suggestionBar?.compactRecent = ime.config.recentCompact
        ime.suggestionBar?.wordDropdowns = ime.config.wordDropdowns
        ime.suggestionBar?.retypeButton = ime.config.retypeButton
        ime.suggestionBar?.retypeButtonDp = ime.config.retypeButtonDp
        ime.suggestionBar?.shortcutsButton = ime.config.shortcutsButton

        // Resolved here, not in the views, so the language cell drops out below two enabled
        // languages on both surfaces alike.
        ime.commands.barActions = ActionRow.resolve(
            ime.config.barActions, ime.config.enabledLanguages.size, ActionRow.ALL.size, ime.config.barActionOrder,
            kaomoji = ExtraCatalog.offered(ime.config.kaomoji),
        )
        ime.commands.menuActions = ActionRow.resolve(
            ime.config.menuActions, ime.config.enabledLanguages.size, ActionRow.ALL.size, ime.config.menuActionOrder,
            kaomoji = ExtraCatalog.offered(ime.config.kaomoji),
        )
        ime.suggestionBar?.actions = ime.commands.barActions.map { ActionRow.glyph(it) }
        kv.modeMenuCells = ime.commands.menuActions.map { ActionRow.glyph(it) }
        ime.keyboardView?.sidePadDp = ime.config.sidePadDp
        ime.containerView?.setBottomGap(dpToPx(ime.config.bottomPadDp.toFloat()))
        ime.containerView?.setBarHeight(dpToPx(barHeightDp()))
        ime.containerView?.setHeightBounds(minKeyboardPx(), maxKeyboardPx())
        ime.suggestionBar?.tallFactor = if (ime.config.recentColumns) KeyboardHeights.RECENT_BAR_TALL else 1f
        ime.containerView?.setHandleHeight(dpToPx(ime.config.dragHandleDp.toFloat()))
        val targetH = keyboardHeightPx()
        val lp = kv.layoutParams
        if (lp != null && lp.height != targetH) {
            lp.height = targetH
            kv.requestLayout()
        }
    }

    /** The background image under the bar and keys, or each view's own fill when there is none. */
    private fun applyBackdrop() {
        val image = backdrop.bitmap
        val on = image != null
        ime.containerView?.setBackdrop(
            image, BackdropFit.alpha255(ime.config.backdropAlphaPct), BackdropCrop.parse(ime.config.backdropCrop),
        )
        ime.keyboardView?.setBackdropLook(on, BackdropFit.alpha255(ime.config.keyAlphaPct))
        ime.suggestionBar?.overBackdrop = on
        ime.autofill?.restyle()
    }

    /** The palette the navigation bar was last painted from. */
    private var navTheme: KeyboardTheme? = null

    /**
     * Paints the system navigation bar to match the keyboard; left alone it is a black band
     * under a themed keyboard. Over a background image it takes the image's drawn bottom edge
     * ([BarShade]): the theme's background alone left a grey bar under a white picture. An emoji or
     * kaomoji pane covers the image with the theme's background, so there the bar takes that.
     *
     * Icon contrast comes from the bar's luminance, so it holds for a custom hue too.
     * navigationBarColor is deprecated once targetSdk 35 enforces edge-to-edge; at 34 it still
     * applies, and raising the target is a reproducible-build change of its own.
     */
    private fun applyNavigationBarColor() {
        val theme = navTheme ?: return
        val w = ime.window?.window ?: return
        val edge = if (backdrop.bitmap != null && !paneShown()) ime.containerView?.backdropEdge else null
        val color = BarShade.of(theme.background, edge, BackdropFit.alpha255(ime.config.backdropAlphaPct))
        @Suppress("DEPRECATION")
        w.navigationBarColor = color
        DecodeTrace.log { "  navbar color=#%06X edge=%s".format(color and 0xFFFFFF, if (edge == null) "none" else "image") }
        WindowInsetsControllerCompat(w, w.decorView)
            .isAppearanceLightNavigationBars = Hsv.luminance(color) > 0.5
    }

    /**
     * Lets the window reach into a cutout on a short edge. Left out, a phone held sideways shifts
     * the whole keyboard off the camera side: a margin on one side only. The keys keep clear of
     * the hole through `KeyboardView`'s cutout inset.
     */
    private fun applyCutoutMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val w = ime.window?.window ?: return
        val lp = w.attributes
        val mode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (lp.layoutInDisplayCutoutMode == mode) return
        lp.layoutInDisplayCutoutMode = mode
        w.attributes = lp
    }

    /**
     * Spacebar status text. The language code shows only with several languages enabled,
     * since alone it carries no information. Peck mode appends a TAP marker so the disabled
     * gesture engine is visible at a glance.
     */
    private fun spacebarLabel(): String? {
        val parts = ArrayList<String>(2)
        // Under Follow the code is the language the typing leans to.
        val named = if (ime.config.languageMode == LanguageMode.FOLLOW) {
            ime.followCue.label(ime.config.language)
        } else {
            ime.config.language
        }
        if (ime.config.enabledLanguages.size > 1) parts.add(spacebarCode(named))
        if (ime.config.peckMode) parts.add("TAP")
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    /** Redraws the spacebar's code alone, after Follow's lean moves. */
    fun refreshSpacebarLabel() {
        ime.keyboardView?.languageLabel = spacebarLabel()
    }

    fun keyboardHeightPx(): Int = numberRowPx(
        KeyboardHeights.targetPx(
            ime.resources.displayMetrics.heightPixels,
            ime.resources.displayMetrics.density,
            ime.config.heightPct,
        ),
    )

    fun dpToPx(dp: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, dp, ime.resources.displayMetrics,
    ).toInt()

    /** The bar's height: one row, or taller while recent words share it. */
    fun barHeightDp(): Float = KeyboardHeights.barDp(ime.config.suggestionBarDp, ime.config.recentColumns)

    private fun enterLabelText(label: EnterBehavior.Label): String = when (label) {
        is EnterBehavior.Label.Custom -> label.text
        EnterBehavior.Label.SEARCH -> ime.getString(R.string.enter_label_search)
        EnterBehavior.Label.SEND -> ime.getString(R.string.enter_label_send)
        EnterBehavior.Label.GO -> ime.getString(R.string.enter_label_go)
        EnterBehavior.Label.NEXT -> ime.getString(R.string.enter_label_next)
        EnterBehavior.Label.DONE -> ime.getString(R.string.enter_label_done)
        EnterBehavior.Label.PREVIOUS -> ime.getString(R.string.enter_label_previous)
    }

    val swipeTicks = SwipeTicks()

    /** A swipe crossed into a new key at [now]: one short tick, unless inside the gap or off. */
    fun tickForSwipeKey(now: Long) {
        if (!ime.config.swipeTicks) return
        swipeTicks.gapMs = ime.config.swipeTickGapMs
        if (!swipeTicks.fires(now)) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val amplitude = if (v.hasAmplitudeControl()) {
            SwipeTicks.amplitude(ime.config.swipeTickStrength)
        } else {
            VibrationEffect.DEFAULT_AMPLITUDE
        }
        v.vibrate(VibrationEffect.createOneShot(SwipeTicks.TICK_MS, amplitude))
    }

    /** The DEV trace's count of a stroke's ticks, at its lift; nothing with the switch off. */
    fun traceSwipeTicks() {
        if (!ime.config.swipeTicks || !swipeTicks.counted) return
        DecodeTrace.log { "  ticks fired=${swipeTicks.fired} held=${swipeTicks.held} gap=${swipeTicks.gapMs}" }
        swipeTicks.takeCounts()
    }

    fun vibrateForKeyPress() {
        if (!ime.config.vibration) return
        val amplitude = when (ime.config.vibrationIntensity) {
            1 -> 60
            3 -> 255
            else -> 140
        }
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect = if (v.hasAmplitudeControl()) {
            VibrationEffect.createOneShot(12, amplitude)
        } else {
            VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        v.vibrate(effect)
    }

    companion object {
        /** The symbol pages' layout names, the bundled files' and the shown layout's. */
        const val SYMBOLS = "symbols"
        const val SYMBOLS2 = "symbols2"

        /** The folded tabs' icons under Keys > Kaomoji and symbols > Tabs. */
        const val KAOMOJI_TAB_ICON = "(^‿^)"
        const val SYMBOLS_TAB_ICON = "→"

        /** The user's own tab, in both panes. */
        const val OWN_TAB_ICON = "✎"
    }
}
