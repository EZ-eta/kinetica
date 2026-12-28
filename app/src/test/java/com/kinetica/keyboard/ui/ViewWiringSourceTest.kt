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

import com.kinetica.keyboard.settings.PrefsXml
import com.kinetica.keyboard.settings.SettingsActivity
import com.kinetica.keyboard.settings.SettingsSynonyms
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * View wiring a JVM test cannot construct: a View needs a Context. Each guard is a source scan
 * of the one line that carries the behaviour.
 *
 * Read off disk, so a fail-first check here needs `--rerun-tasks`.
 */
class ViewWiringSourceTest {

    private fun source(file: String): String {
        val rel = "src/main/java/com/kinetica/keyboard/$file"
        val direct = Paths.get(rel)
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/$rel")
        assumeTrue("$file not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        require(start >= 0) { "$signature not found" }
        return src.substring(start, src.indexOf("\n    }\n", start))
    }

    /**
     * A swipe's tick is felt, not drawn: asked before the zen and trail return, from the same crossing
     * the lit keys take, and counted into the DEV trace at the stroke's lift.
     */
    @Test
    fun theSwipeTickComesBeforeTheDrawnCrossing() {
        val crossing = body(source("ui/KeyboardView.kt"), "fun onEngineKeyTransition(")
        val tick = crossing.indexOf("listener?.onSwipeKeyCrossed()")
        assertTrue(crossing, tick in 0 until crossing.indexOf("if (zenMode || !trailsEnabled) return"))
        val ime = source("ime/KineticaIME.kt")
        assertTrue(body(ime, "override fun onSwipeKeyCrossed(").contains("views.tickForSwipeKey(SystemClock.uptimeMillis())"))
        val swipe = ime.substringAfter("is SwipeToken -> {").substringBefore("\n            }\n")
        assertTrue(swipe, swipe.indexOf("views.traceSwipeTicks()") > swipe.indexOf("comp.onToken(token)"))
        val views = source("ime/KeyboardViews.kt")
        val give = body(views, "fun tickForSwipeKey(")
        assertTrue(give, give.indexOf("if (!ime.config.swipeTicks) return") in 0 until give.indexOf("swipeTicks.fires(now)"))
        assertTrue(give, give.contains("SwipeTicks.amplitude(ime.config.swipeTickStrength)"))
        assertTrue(body(views, "fun traceSwipeTicks(").contains("if (!ime.config.swipeTicks || !swipeTicks.counted) return"))
    }

    /**
     * The active tail joined after the bar showed its list reaches the bar alone: the word in hand is the
     * list's, so nothing is written, the automatic space keeps its time and the latency line its first draw.
     */
    @Test
    fun aTailJoinedAfterTheBarChangesOnlyTheBar() {
        val joined = body(source("ime/KineticaIME.kt"), "override fun onTailJoined(")
        assertTrue(joined, joined.contains("barContents.pushSuggestions()"))
        for (touch in listOf("replaceTentative", "autospace", "latency", "lastTentative", "commit")) {
            assertFalse("$touch in $joined", joined.contains(touch))
        }
    }

    /**
     * The board the engine, the predictors and the trace see holds the apostrophe key only with the
     * apostrophe in strokes on; the switch rebuilds it at once and follows the config.
     */
    /**
     * Every bar lift that picks, swaps or is refused leaves a `bar tap` line, so a letter aimed at the
     * top row that lands on the bar can be told from a pick meant: each call that acts has its record
     * right before it, and the IME writes the line.
     */
    @Test
    fun everyBarPickSwapAndRefusalIsTraced() {
        val touch = body(source("ui/SuggestionBarView.kt"), "override fun onTouchEvent(ev: MotionEvent): Boolean {")
        val lines = touch.lines()
        val acts = Regex("""listener\?\.on(SuggestionPicked|CorrectionPicked|RecentPicked|Retype|BarAction|ShortcutsButton|EmojiForWord)\(""")
        var n = 0
        for ((i, line) in lines.withIndex()) {
            if (!acts.containsMatchIn(line)) continue
            n++
            assertTrue("no lift before: $line", lines.subList(maxOf(0, i - 2), i).any { it.contains("lift(\"") })
        }
        assertEquals(10, n)
        assertEquals(8, Regex("""lift\("refuse", ev, why = "(off|empty|cell|selected|zone)"\)""").findAll(touch).count())
        val ime = body(source("ime/KineticaIME.kt"), "override fun onBarLift(lift: BarLift)")
        assertTrue(ime, ime.contains("BarLift.line(lift, currentGeometry?.keyWidthPx ?: 0f, since, lastKeyLabel, inHand)"))
        assertTrue(source("ime/KineticaIME.kt").contains("lastKeyDown = keyDownAt[key.id] ?: 0L"))
    }

    /**
     * A letter aimed at the top row that lands on the bar's edge mid-word: the bar asks the rule before any
     * pick, swap or refusal, the IME traces it, and the keyboard types it as a touch on no key, which snaps.
     */
    @Test
    fun aBarEdgeSlipIsAskedFirstTracedAndTypedBelow() {
        val bar = source("ui/SuggestionBarView.kt")
        val touch = body(bar, "override fun onTouchEvent(ev: MotionEvent): Boolean {")
        val up = touch.substring(touch.indexOf("MotionEvent.ACTION_UP ->"))
        // A word held in place at the bar's edge takes weight: the hold armed, so the edge is not asked.
        val edge = up.indexOf("if (!adjustArmed && listener?.onBarEdgeTap(")
        assertTrue(up, edge > 0)
        for (later in listOf("adjustArmed && BarAdjust.appliesOnLift", "if (pageSwipeConsumed)", "lift(\"")) {
            assertTrue(later, up.indexOf(later) > edge)
        }
        val ime = body(source("ime/KineticaIME.kt"), "override fun onBarEdgeTap(lift: BarLift): Boolean")
        val rule = ime.indexOf("BarEdgeKey.takesKey(")
        val traced = ime.indexOf("DecodeTrace.log { BarLift.line(lift, kw, since, lastKeyLabel, inHand) }")
        val typed = ime.indexOf("keys.tapFromBar(")
        assertTrue(ime, rule in 1 until traced && traced < typed)
        // No letter below (a digit, a gap): the bar keeps the touch, and no trace line says it was typed.
        val below = ime.indexOf("val key = keys.letterBelow(bar, lift.downX)")
        assertTrue(ime, below in rule until ime.indexOf("if (key == -1) return false") && below < traced)
        val view = source("ui/KeyboardView.kt")
        val tap = body(view, "fun tapFromBar(")
        val down = tap.indexOf("handleDown(BAR_POINTER_ID, kx, ky, downTime)")
        assertTrue(tap, down > 0 && tap.indexOf("handleUp(BAR_POINTER_ID, kx, ky, upTime)") > down)
        assertTrue(body(view, "private fun handleDown(").contains("val snap = hit == -1 && engineActive"))
        // On the key itself, never the bar's own height above the letters, where the tap was lost.
        assertTrue(tap, tap.contains("val ky = keyRects.getOrNull(key)?.top ?: return"))
        val letter = body(view, "fun letterBelow(")
        assertTrue(letter, letter.contains("?.isLetter == true) i else -1"))
    }

    @Test
    fun theApostropheKeyReachesTheEngineOnlyWithStrokesOn() {
        val view = source("ui/KeyboardView.kt")
        val build = body(view, "private fun buildGeometry(")
        val keyed = build.indexOf("val g = TouchRules.engineBoard(letters, keyKw, apostropheStrokes)")
        assertTrue(build, keyed > 0)
        assertTrue(build.contains("val ak = apostropheKeyIdx"))
        assertTrue(!build.contains("withApostropheKey("))
        assertTrue(build.indexOf("engine?.setGeometry(g,") > keyed)
        assertTrue(build.indexOf("listener?.onGeometryChanged(g)") > keyed)
        val setter = view.substring(view.indexOf("var apostropheStrokes = false"), view.indexOf("var apostropheStrokes = false") + 300)
        assertTrue(setter, setter.contains("if (keyRects.size == l.keys.size) buildGeometry(l)"))
        assertTrue(source("ime/KeyboardViews.kt").contains("kv.apostropheStrokes = ime.config.apostropheStrokes"))
        // The predictors take their flags at load: a change of the switch asks one.
        assertTrue(source("ime/KineticaIME.kt").contains("config.apostropheStrokes != previous.apostropheStrokes ||"))
        val load = source("ime/ResidentDictionaries.kt")
        assertTrue(load.contains("val strokes = config().apostropheStrokes"))
        // The three residents, and each one's tail with its list's flags.
        assertTrue(Regex("strokeApostrophes\\(\\w+, strokes\\)").findAll(load).count() == 4)
        assertTrue(!load.contains(".possessive =") && !load.contains(".elisionHeads =") && !load.contains(".ridesApostrophes ="))
    }

    /** The directional swipes reach both symbol pages as shown, and only them (#57). */
    @Test
    fun theDirectionalSwipesReadBothSymbolPages() {
        val src = source("ime/KeyboardViews.kt")
        assertTrue(src.contains("alphaLayout(), ime.config.edgeSwipes, listOf(symbolLayout(SYMBOLS), symbolLayout(SYMBOLS2)),"))
    }

    /**
     * The long-press lists follow the enabled languages (LanguageAccents), so a language turned on
     * or off redraws the letters at once, not at the next field.
     */
    @Test
    fun aLanguageChangeRedrawsTheLongPressLists() {
        val ime = source("ime/KineticaIME.kt")
        assertTrue(
            ime.contains(
                "if (config.enabledLanguages != previous.enabledLanguages && keyboardView?.showsLetters == true) {\n" +
                    "                    keyboardView?.setKeyboardLayout(views.alphaLayout())",
            ),
        )
    }

    /**
     * A held shift swaps both slides' step or selects (Prefs.SHIFT_SLIDE): the slot is taken on a shift

     * down with the switch on and freed at its lift or a cancel; a step under it spends the shift,
     * so no case menu opens and its lift does nothing; backspace reads its unit at every step.
     */
    @Test
    fun aSlideUnderAHeldShiftSpendsIt() {
        val src = source("ui/KeyboardView.kt")
        assertTrue(src.contains("shiftSlide != ShiftSlide.OFF && key?.type == KeyType.SHIFT && routeByPointer[pid] == ROUTE_SPECIAL && shiftPointer == -1"))
        val spend = body(src, "private fun spendShift(")
        assertTrue(spend.contains("if (pid == pendingHoldPid) cancelHold()"))
        assertTrue(spend.contains("if (pid == popupPointer) dismissPopup()"))
        assertTrue(spend.contains("routeByPointer[pid] = ROUTE_NONE"))
        assertTrue(src.contains("        val select = shiftSelects()\n        spendShift()\n        listener?.onCursorMove(dir, byWord, select)"))
        assertTrue(src.contains("            if (shiftSelects()) backspaceSelects = true\n            spendShift()\n            listener?.onStageDelete(forward, unit)"))
        assertTrue(body(src, "private fun handleUp(").contains("if (pid == shiftPointer) {\n            shiftPointer = -1\n            applySlideFlip()"))
        assertTrue(body(src, "private fun cancelActivePointers(").contains("shiftPointer = -1\n        applySlideFlip()"))
        val slide = body(source("keys/BackspaceSlide.kt"), "fun move(")
        assertTrue("the unit is not read per step", slide.contains("val next = granularity"))
        assertTrue(source("ime/KeyboardViews.kt").contains("kv.shiftSlide = ime.config.shiftSlide"))
    }

    /**
     * Under a selecting shift the step is never swapped; a backspace slide stepped under it keeps
     * its span selected at the lift, deleting nothing; the latch clears at the next down and a cancel.
     */
    @Test
    fun aSelectingShiftKeepsTheBackspaceSpanAndSwapsNoStep() {
        val src = source("ui/KeyboardView.kt")
        assertTrue(body(src, "private fun applySlideFlip(").contains("val flipped = shiftSlide == ShiftSlide.STEP && shiftPointer != -1"))
        assertTrue(src.contains("private fun shiftSelects(): Boolean = shiftSlide == ShiftSlide.SELECT && shiftPointer != -1"))
        assertTrue(src.contains("if (backspaceSelects) listener?.onKeepStagedSelected() else listener?.onCommitStagedDelete()"))
        assertTrue(src.contains("backspacePointer = pid\n                backspaceSelects = false"))
        assertTrue(src.contains("onStageCleared = {\n            backspaceSelects = false"))
        val ime = source("ime/KineticaIME.kt")
        val cursor = body(ime, "override fun onCursorMove(")
        assertTrue(cursor.indexOf("if (emojiSearch.active) return") < cursor.indexOf("selectStep(direction, byWord)"))
        assertTrue(body(ime, "override fun onKeepStagedSelected(").contains("backspace.keepStagedSelected()"))
    }

    /**
     * The shortcut row the bar's button forced gives the words back at the next key down, which

     * every token and key passes through, and in a new field; and over words it owns the space.
     */
    @Test
    fun theForcedShortcutRowEndsWhenTypingResumes() {
        val ime = source("ime/KineticaIME.kt")
        assertTrue(body(ime, "override fun onKeyPressFeedback(").contains("suggestionBar?.endShortcuts()"))
        assertTrue(body(ime, "override fun onStartInputView(").contains("suggestionBar?.endShortcuts()"))
        val bar = source("ui/SuggestionBarView.kt")
        assertTrue(bar.contains("if (value) shortcutsForced = false"))
        val draw = body(bar, "private fun drawWords(")
        assertTrue(draw.indexOf("            return\n") in 0 until draw.indexOf("if (vis.isEmpty()) return"))
        assertTrue(bar.contains("downZone != ZONE_SHORTCUTS && !actionsVisible()"))
        assertTrue(source("ime/KeyboardViews.kt").contains("suggestionBar?.shortcutsButton = ime.config.shortcutsButton"))
    }

    /**
     * The editing page's held keys repeat (EditPage.repeats): armed on down at backspace's delay, a

     * lift after a repeat sends nothing, a cancel stops it.
     */
    @Test
    fun aHeldMoveOrDeleteRepeats() {
        val src = source("ui/KeyboardView.kt")
        assertTrue(src.contains("key?.type == KeyType.CHAR && EditPage.repeats(key.output) && repeatPointer == -1 -> {"))
        assertTrue(src.contains("keyRepeat.onDown(backspaceHoldArmMs)"))
        assertTrue(src.contains("if (!keyRepeat.onUp() && !repeatLeft) dispatchTap(pid, t)"))
        assertTrue(body(src, "private fun cancelActivePointers(").contains("keyRepeat.cancel()"))
    }

    /**
     * Select belongs to the editing page and the field: another board, a new field, or a copy, cut
     * or paste ends it; its key is drawn pressed while it is on; a move under it holds Shift.
     */
    @Test
    fun selectEndsOffThePageAndShowsOnItsKey() {
        val view = source("ui/KeyboardView.kt")
        assertTrue(body(view, "fun setKeyboardLayout(").contains("if (l.name != before) listener?.onBoardShown(l.name)"))
        assertTrue(view.contains("selectLit && key.output == EditorAction.SELECT_MODE.output -> pressedPaint"))
        val ime = source("ime/KineticaIME.kt")
        assertTrue(body(ime, "override fun onBoardShown(").contains("if (name != EditPage.NAME) commands.setSelecting(false)"))
        assertTrue(body(ime, "override fun onStartInput(").contains("commands.setSelecting(false)"))
        val commands = source("ime/EditorCommands.kt")
        assertTrue(body(commands, "fun setSelecting(").contains("ime.keyboardView?.selectLit = on"))
        val perform = body(commands, "fun performIfAction(")
        assertTrue(perform.contains("SelectMode.withShift(text)"))
        assertTrue(perform.contains("if (SelectMode.clearsAfter(action)) setSelecting(false)"))
        assertTrue(commands.contains("EditorAction.SELECT_MODE -> setSelecting(!selecting)"))
    }

    /**
     * Leaving the editing page with Select on crashed the keyboard: Select's light went out and
     * redrew the letters with the page's key rects, before the rebuild made the letters' own.
     */
    @Test
    fun selectEndingOffThePageDrawsTheNewBoard() {
        val view = source("ui/KeyboardView.kt")
        val set = body(view, "fun setKeyboardLayout(")
        val rebuilt = set.indexOf("rebuild()")
        assertTrue("no rebuild", rebuilt >= 0)
        assertTrue("the board is announced before its rects exist", rebuilt < set.indexOf("listener?.onBoardShown(l.name)"))
        assertTrue("a redraw reads another board's rects", body(view, "private fun renderStaticLayer(").contains("if (keyInsets.size != l.keys.size) return"))
    }

    /**
     * Home or End again steps past the line edge first (LineEdgeRepeat): every command passes
     * through the run, any other key down or a user move ends it, and so does a new field.
     */
    @Test
    fun homeOrEndAgainGoesOnALine() {
        val commands = source("ime/EditorCommands.kt")
        val perform = body(commands, "fun performIfAction(")
        assertTrue("the run is not asked", perform.contains("if (lineEdges.press(edge, SystemClock.uptimeMillis()) && edge != null) stepPastLineEdge(edge)"))
        assertTrue("the step runs after the move", perform.indexOf("stepPastLineEdge(edge)") < perform.indexOf("SelectMode.withShift(text)"))
        val step = body(commands, "private fun stepPastLineEdge(")
        assertTrue("a pending Ctrl is spent by the step", step.contains("if (ctrlPending) return"))
        assertTrue("the step does not select", step.contains("SelectMode.withShift(step.output)"))
        val ime = source("ime/KineticaIME.kt")
        assertTrue("a key down does not end the run", body(ime, "override fun onKeyPressFeedback(").contains("commands.onKeyDown(key.output)"))
        assertTrue("a user move does not end the run", body(ime, "override fun onUpdateSelection(").contains("commands.onUserMove(SystemClock.uptimeMillis())"))
        assertTrue("a new field does not end the run", body(ime, "override fun onStartInput(").contains("commands.clearLineEdge()"))
    }

    /** Every key sent with modifiers goes out as KeyCombo.strokes, so a shifted move selects. */
    @Test
    fun aKeySentWithShiftPressesShiftAsAKey() {
        val ich = source("ime/InputConnectionHelper.kt")
        assertTrue(body(ich, "fun sendKey(").contains("for (s in KeyCombo.strokes(keyCode, metaState)) {"))
        assertTrue(body(source("ime/EditorCommands.kt"), "fun sendKeyCombo(").contains("ime.ich.sendKey(combo.keyCode(), combo.metaState())"))
    }

    /** Undo and redo go out as keys only: the menu call as well would undo twice where both work. */
    @Test
    fun undoAndRedoAreSentAsKeysAlone() {
        val commands = source("ime/EditorCommands.kt")
        val perform = body(commands, "fun performIfAction(")
        assertTrue(perform.contains("SpecialKeys.comboFor(action)?.let { combo ->"))
        assertTrue(!commands.contains("android.R.id.undo") && !commands.contains("android.R.id.redo"))
    }

    /** The editing page opens and closes by one action, and a new field opens on the letters. */
    @Test
    fun theEditingPageOpensClosesAndLeavesWithTheField() {
        val commands = source("ime/EditorCommands.kt")
        assertTrue(commands.contains("EditorAction.EDIT_PAGE -> ime.toggleEditPage()"))
        val ime = source("ime/KineticaIME.kt")
        val toggle = body(ime, "internal fun toggleEditPage(")
        assertTrue(toggle.contains("if (keyboardView?.shownBoard == EditPage.NAME) {"))
        assertTrue(toggle.contains("keyboardView?.setKeyboardLayout(views.editPageLayout())"))
        assertTrue(body(ime, "override fun onStartInputView(").contains("|| keyboardView?.shownBoard == EditPage.NAME"))
        assertTrue(ime.contains("config.editPage != previous.editPage && keyboardView?.shownBoard == EditPage.NAME"))
    }

    /**
     * Each screen the keyboard asks settings to open is one settings opens, and a screen: a key left
     * out of OPENABLE_SCREENS opened settings at the top, as the symbol key's list editor did.
     */
    @Test
    fun everyScreenTheKeyboardOpensMayBeOpened() {
        val asked = Regex("""openSettings\(SettingsSynonyms\.(\w+)""")
        val names = listOf("ime/KineticaIME.kt", "ime/EditorCommands.kt")
            .flatMap { f -> asked.findAll(source(f)).map { it.groupValues[1] }.toList() }
            .distinct()
        assertTrue(names.containsAll(listOf("LONGPRESS_GROUP", "SYMBOL_PAGES_GROUP")))
        val screens = PrefsXml.walk(PrefsXml.read()).second
        for (n in names) {
            val key = SettingsSynonyms::class.java.getField(n).get(null) as String
            assertTrue("$n may be opened", key in SettingsActivity.OPENABLE_SCREENS)
            assertTrue("$n is a screen", key in screens)
        }
    }

    /**
     * A held letter remembers a swipe drawn beside it, from its down to its timer, and the timer
     * reads it: the other thumb usually lifts before the hold fires, so asking only at fire time
     * typed `@` in the middle of words.
     */
    @Test
    fun aHoldRemembersASwipeBesideIt() {
        val src = source("ui/KeyboardView.kt")
        val schedule = body(src, "private fun scheduleHold(")
        assertTrue("the hold's down does not ask", schedule.contains("holdBesideSwipe = engine?.otherSwipeCommitted(pid) == true"))
        val move = body(src, "private fun handleMove(")
        assertTrue("a swipe during the hold is not noted", move.contains("engine?.otherSwipeCommitted(pendingHoldPid) == true") && move.contains("holdBesideSwipe = true"))
        val fired = body(src, "private fun onHoldTimerFired(")
        assertTrue("the timer does not read it", fired.contains("swipeBeside = beside"))
    }

    /**
     * A held letter's menu gives way to the other thumb landing (gate capture 73, `z` wrote `'`):
     * asked before the new touch is routed, the held stream given back at its own down time, and
     * never dropped as a resting finger at its lift.
     */
    @Test
    fun aHeldLetterYieldsToTheOtherThumb() {
        val src = source("ui/KeyboardView.kt")
        val down = body(src, "private fun handleDown(")
        val ask = down.indexOf("yieldHoldToTap(")
        assertTrue("the down does not ask", ask != -1)
        assertTrue("asked after the extra-finger check", ask < down.indexOf("TouchRules.ignoresExtraFinger("))
        assertTrue("asked after the new touch is routed", ask < down.indexOf("engine?.onPointerDown(pid"))
        val yieldBody = body(src, "private fun yieldHoldToTap(")
        assertTrue("not the pure rule", yieldBody.contains("TouchRules.holdYieldsToTap("))
        assertTrue("not at its own down time", yieldBody.contains("downTimeByPointer[held], snapByPointer[held]"))
        assertTrue("the armed lift menu stays", yieldBody.contains("liftMenu.clear()"))
        val up = body(src, "private fun handleUp(")
        assertTrue("a turned tap is dropped as resting", up.contains("!holdTurnedTap[pid] && TouchRules.isRestingFinger("))
    }

    /**
     * Every picked image failed with "could not be read": a bounds-only decode returns null by
     * design, and that null was taken for a stream that would not open.
     */
    @Test
    fun theImageSizeReadIsNotTakenForAFailedOpen() {
        val import = body(source("settings/BackdropStore.kt"), "fun import(")
        val decode = Regex("""decodeStream\(it, null, bounds\)[^\n]*\n[^\n]*""").find(import)?.value
        requireNotNull(decode) { "the bounds read is gone" }
        assertTrue("the bounds read's result is checked: $decode", "?:" !in decode)
    }

    /** Left plain, the bottom margin would show the window's colour, a band unlike the keys. */
    @Test
    fun theBottomGapTakesTheThemeBackground() {
        val applyTheme = body(source("ui/InputContainerView.kt"), "fun applyTheme(")
        assertTrue(
            "applyTheme leaves the bottom gap unpainted",
            applyTheme.contains("bottomGap.setBackgroundColor(theme.background)"),
        )
    }

    /** Without the wake in the frame loop, the lit keys freeze at full brightness after a lift. */
    @Test
    fun theFrameLoopRunsWhileKeysAreLit() {
        val src = source("ui/KeyboardView.kt")
        val frame = src.substring(src.indexOf("override fun doFrame("), src.indexOf("invalidate()", src.indexOf("override fun doFrame(")))
        assertTrue("doFrame asks every effect", frame.contains("val moving = movingEffects(now)"))
        assertTrue("doFrame stops before the lit keys fade", body(src, "private fun movingEffects(").contains("keyWake.anyLit(now)"))
    }

    /** The search panel takes the bar's place and leaves the keys up: they type the query. */
    @Test
    fun theEmojiSearchHidesTheBarNotTheKeys() {
        val show = body(source("ui/InputContainerView.kt"), "fun showEmojiSearch(")
        assertTrue("the panel goes where the bar is", show.contains("indexOfChild(suggestionBar)"))
        assertTrue("the bar steps aside", show.contains("coverBarSlot()"))
        assertTrue("the keys must stay", !show.contains("keyboardView.visibility"))
    }

    /** The pane takes the bar's place too, at the search panel's height: more emoji a page. */
    @Test
    fun theEmojiPaneCoversTheBar() {
        val show = body(source("ui/InputContainerView.kt"), "fun showEmojiPicker(")
        assertTrue("the bar stays over the pane", show.contains("coverBarSlot()"))
        assertTrue("the pane is the keys' height only", show.contains("keyboardView.layoutParams.height + maxOf(topPx"))
        val hide = body(source("ui/InputContainerView.kt"), "fun hideEmojiPicker(")
        assertTrue("the bar comes back over the search panel", hide.contains("if (picker?.visibility == VISIBLE) restoreBarSlot()"))
        val open = body(source("ime/KeyboardViews.kt"), "fun openEmojiPicker(")
        assertTrue(open.contains("showEmojiPicker(picker, dpToPx(KeyboardHeights.emojiSearchDp("))
    }

    /** The skin tone reaches the pane when it opens and when the setting changes, and the search through `shown`. */
    @Test
    fun theEmojiToneReachesThePaneAndTheSearch() {
        val views = source("ime/KeyboardViews.kt")
        // Both panes, through the one preparation each open runs.
        assertTrue(body(views, "fun openEmojiPicker(").contains("preparePane(picker)"))
        assertTrue(body(views, "fun openKaomojiPane(").contains("preparePane(pane)"))
        assertTrue(body(views, "private fun preparePane(").contains("pane.tone = ime.config.emojiTone"))
        assertTrue(body(views, "fun applyViewConfig(").contains("ime.emojiPicker?.tone = ime.config.emojiTone"))
        val refresh = body(source("ime/EmojiSearchMode.kt"), "private fun refresh(")
        assertTrue(refresh.contains("shown = { assets.shown(it, tone) }"))
        assertTrue(refresh.contains(".map { assets.shown(it, tone) }"))
        assertTrue(body(source("ui/EmojiPickerView.kt"), "override fun getView(").contains("assets.shown(entry, tone)"))
    }

    /** A view per emoji was built on a tab's first showing: thousands of symbols would stall the pane. */
    @Test
    fun thePanesCellsAreRecycled() {
        val pane = source("ui/EmojiPickerView.kt")
        val cell = body(pane, "override fun getView(")
        assertTrue("a scrolled cell is not reused", cell.contains("convertView as? TextView ?: newCell()"))
        // The tap goes with the text: a reused cell must not type the emoji it held before.
        assertTrue(cell.contains("cell.setOnClickListener { onEmoji(ch) }"))
        assertTrue("rows take the height of whichever script leads", body(pane, "private fun newCell(").contains("AbsListView.LayoutParams("))
        assertTrue(body(pane, "private fun showCategory(").contains("grid.adapter = Cells(shown)"))
    }

    /** Frequently used in both panes and the strip comes filtered; a second font check hid the kaomoji. */
    @Test
    fun theRecentsAreFilteredOnceByTheirSet() {
        val views = source("ime/KeyboardViews.kt")
        assertEquals(2, Regex("recents = emojiAssets\\.recents\\(").findAll(views).count())
        assertTrue(body(source("ime/EmojiSearchMode.kt"), "private fun refresh(").contains("assets.recents(uses, mode, pane)"))
        for (f in listOf("ui/EmojiPickerView.kt", "ime/EmojiSearchMode.kt")) {
            assertTrue("$f checks the font itself", !source(f).contains("canDraw("))
        }
    }

    /** The second set is read ahead on the worker, only once its switch is on, each set with its own Paint. */
    @Test
    fun theSymbolsLoadOffTheMainThread() {
        val warm = body(source("ime/KeyboardViews.kt"), "fun warmSymbols(")
        val gate = warm.indexOf("!ExtraCatalog.offered(ime.config.kaomoji)) return")
        assertTrue("off reads the second set", gate in 0 until warm.indexOf("ime.dbExecutor.execute"))
        assertTrue(warm.indexOf("ime.dbExecutor.execute") < warm.indexOf("assets.warm()"))
        assertTrue(body(source("ime/KineticaIME.kt"), "override fun onStartInputView(").contains("views.warmSymbols()"))
        assertTrue("a Paint shared across threads", body(source("ui/EmojiAssets.kt"), "private fun readText(").contains("val paint = Paint()"))
    }

    /** The user's own entries reach both panes and the search as each opens, and lead the bundled ones there. */
    @Test
    fun theUsersOwnSymbolsReachThePanesAndTheSearch() {
        val views = source("ime/KeyboardViews.kt")
        for (open in listOf("fun openEmojiPicker(", "fun openKaomojiPane(")) assertTrue(open, body(views, open).contains("readOwnSymbols()"))
        assertTrue(body(views, "fun openEmojiPicker(").contains("own = emojiAssets.own.groups"))
        assertTrue(body(views, "fun openKaomojiPane(").contains("pane.leading = emojiAssets.own.groups"))
        assertTrue(body(source("ime/EmojiSearchMode.kt"), "fun open(").contains("ime.views.readOwnSymbols()"))
        val assets = source("ui/EmojiAssets.kt")
        assertTrue(assets.contains("get() = listOf(ownSource) + bundledSources"))
        assertTrue("a picked entry is no recent", assets.contains("fun isExtra(text: String): Boolean = text in own.texts ||"))
        // The worker reads the bundled sets alone: the user's change on the main thread.
        assertTrue(!body(assets, "fun warm(").contains("extraSources"))
    }

    /** The bar offers emoji for a word and nothing of the second set, the user's own included. */
    @Test
    fun theBarNeverReadsTheSecondSet() {
        for (f in listOf("ime/BarEmoji.kt", "ime/BarContents.kt", "ui/EmojiForWord.kt")) {
            val src = source(f)
            for (set in listOf("kaomoji", "symbols", "ownSymbols", "extraSources", "assets.own")) {
                assertTrue("$f reads $set", !Regex("\\b${Regex.escape(set)}\\b").containsMatchIn(src))
            }
        }
        assertTrue(source("ime/BarEmoji.kt").contains("read(\"emoji/emoji.tsv\")"))
    }

    /** The kaomoji pane: closed wherever the emoji pane is, rebuilt with the views, a pick as text. */
    @Test
    fun theKaomojiPaneFollowsTheEmojiPane() {
        val views = source("ime/KeyboardViews.kt")
        assertTrue(body(views, "fun closeEmojiPicker(").contains("hideEmojiPicker(ime.kaomojiPicker)"))
        val open = body(views, "fun openKaomojiPane(")
        assertTrue(open.contains("ExtraCatalog.opens(mode)"))
        assertTrue(open.contains("hidePane(ime.emojiPicker)"))
        assertTrue(body(views, "fun openEmojiPicker(").contains("hidePane(ime.kaomojiPicker)"))
        // A pick records its use and is written as text: no tone, no autospace of its own.
        assertTrue(body(views, "private fun buildPane(").contains("onEmoji = { ime.learner.recordEmojiUse(it); ime.commitTracked(it) }"))
        val ime = source("ime/KineticaIME.kt")
        assertTrue(ime.contains("kaomojiPicker = null"))
        assertTrue(ime.contains("config.kaomoji != previous.kaomoji"))
        // The key mode opens it before Ctrl could take the key, in the search as in the field.
        assertTrue(body(ime, "private fun onPunctuation(").contains("views.openKaomojiPane(\"key\")"))
        assertTrue(body(source("ime/EmojiSearchMode.kt"), "fun onKeyTap(").contains("ime.views.openKaomojiPane(\"key\")"))
        assertTrue(source("ime/EditorCommands.kt").contains("EditorAction.KAOMOJI -> ime.views.openKaomojiPane(\"action\")"))
        // The bar and the menu drop the action under off; the settings lists follow the switch.
        val apply = body(views, "fun applyViewConfig(")
        assertEquals(2, Regex("kaomoji = ExtraCatalog.offered\\(ime.config.kaomoji\\)").findAll(apply).count())
        assertTrue(source("settings/KeyboardPrefsFragment.kt").contains("wireKaomojiKeyModes()"))
        for (f in listOf("ChordSettingsActivity", "EdgeSwipeSettingsActivity", "ExpansionSettingsActivity", "EditPageActivity")) {
            assertTrue(f, source("settings/$f.kt").contains("KaomojiOffer.shortcutKinds("))
        }
        assertTrue(source("settings/ShortcutSetActivity.kt").contains("KaomojiOffer.listed("))
    }

        /** A hidden trail still steps its hue, or rainbow lit keys stay one colour. */
    @Test
    fun theHueStepsWhenOnlyKeysLight() {
        val transition = body(source("ui/KeyboardView.kt"), "fun onEngineKeyTransition(")
        val bump = transition.indexOf("trailRenderer.bumpHue(streamId)")
        assertTrue("no hue step", bump >= 0)
        assertTrue("the hue steps only with the trail drawn", bump < transition.indexOf("swipeLook.drawsTrail"))
    }

    /**
     * A symbol's own long-press list reaches its key on both pages, an action written by name runs,
     * an edit shows on a page that is up, and the held menu's edit jump opens the symbol's row.
     */
    @Test
    fun aSymbolsListReachesItsKey() {
        val page = body(source("ime/KeyboardViews.kt"), "private fun symbolPage(")
        assertTrue("the lists laid over the page", page.contains("SymbolRows.withLists(rows, lists)"))
        assertTrue("an action written by name runs", page.contains("list.map(AlphaLayouts::cell)"))
        assertTrue("an edit shows at once", source("ime/KineticaIME.kt").contains("config.symbolAlternates != previous.symbolAlternates"))
        val kv = source("ui/KeyboardView.kt")
        assertTrue("the edit jump knows a symbol", kv.contains("val symbolList = SymbolRows.carriesList(layout?.name, key)"))
        assertTrue("and opens it", kv.contains("if (symbol != null) listener?.onEditSymbolAlternates(symbol)"))
    }

    /** With the numbers row on, both symbol pages carry it, its digits' lists as on the letters. */
    @Test
    fun theSymbolPagesTakeTheNumbersRow() {
        val page = body(source("ime/KeyboardViews.kt"), "fun symbolLayout(")
        assertTrue("only with the row on", page.contains("if (!ime.config.numberRow) return built"))
        assertTrue("page 2's top row offered to page 1", page.contains("SymbolRows.withNumberRow(built, symbolPage(SYMBOLS2))"))
        assertTrue("the digits' lists", page.contains("LayoutMutations.withNumberRowLists("))
    }

    /**
     * Every page's keys are placed in the arrangement its name allows: split mode leaves the numpad
     * whole, the landscape split twins it, and a page with no letter takes the block too.
     */
    @Test
    fun keysArePlacedInTheirPagesOwnArrangement() {
        val rebuild = body(source("ui/KeyboardView.kt"), "private fun rebuild(")
        assertTrue(
            "the view places keys by the projection",
            Regex("""LayoutTransforms\.project\(\s*src, layoutMode, landscapeArrangement,""").containsMatchIn(rebuild),
        )
        assertTrue("the spaceless zone from the same projection", rebuild.contains("spacelessWidthPct,") && rebuild.contains("spacelessEdges = p.spaceless"))
        assertTrue("touch reads what is drawn", rebuild.contains("val l = p.layout") && rebuild.contains("layout = l"))
        val project = body(source("layout/LayoutTransforms.kt"), "fun project(")
        assertTrue("the page's own mode", project.contains("val mode = modeFor(layoutMode, src.name)"))
        assertTrue("keys placed in it", project.contains("edges(mode, k, viewW, viewH, sidePadPx)"))
        assertTrue("the twin asked", project.contains("val twinned = twinsPad(src.name, mode, arrangement)"))
        assertTrue("and drawn", project.contains("val l = if (twinned) twinPad(src) else src"))
        assertTrue("the block's key", project.contains("val letter = blockReference(l, twinned)"))
        assertTrue("twin spacebars stay home", project.contains("bridge = !twinned"))
        assertTrue("the size preview places keys the same way", source("ui/SizePreviewView.kt").contains("LayoutTransforms.project("))
        assertTrue("the gap from the page's key width, before the insets", rebuild.indexOf("keyGapPx = KeyGlyphs.gapPx(density, p.unitPx)") in 0 until rebuild.indexOf("insetRect(rect)"))
    }

    /**
     * Both the bar's words and its recent columns are shortened by one rule, which follows the
     * switch; each page and each column as a group, so words cut alike are told apart.
     */
    @Test
    fun barWordsAreShortenedThroughTheMiddleCutSwitch() {
        val bar = source("ui/SuggestionBarView.kt")
        val fit = body(bar, "private fun fit(")
        assertTrue("the bar's fit goes through BarFit", fit.contains("BarFit.fit(word, maxW - inset, middleCut)"))
        val group = body(bar, "private fun fitAll(")
        assertTrue("a group fit goes through BarFit", group.contains("BarFit.fitGroup(words, widths.map { it - inset }, middleCut)"))
        assertTrue("the page's words fitted together", body(bar, "private fun drawWords(").contains("val shown = fitted[i]"))
        assertTrue("a recent column fitted together", body(bar, "private fun drawRecent(").contains("val shown = fitted[present.indexOf(r)]"))
        assertTrue("the switch reaches the bar", source("ime/KeyboardViews.kt").contains("middleCut = ime.config.barMiddleCut"))
    }

    /**
     * A touch on no key goes to the nearest letter: only when the view has no key there, so a
     * shift or a comma is never taken, and the letter's key gets the press as a tap on it would.
     */
    @Test
    fun aTouchOnNoKeyIsSnappedToTheNearestLetter() {
        val down = body(source("ui/KeyboardView.kt"), "private fun handleDown(")
        assertTrue("snapped over a key of the view's own", down.contains("val snap = hit == -1 && engineActive"))
        assertTrue("the press is not the letter's", down.contains("engine?.letterNear(x, y)?.let { keyOfCode.getOrElse(it) { -1 } }"))
        assertTrue("the engine is not told", down.contains("engine?.onPointerDown(pid, x, y, t, snap) == true"))
    }

    /** A word's mark is set by the switch, drawn left of it, and its width is reserved. */
    @Test
    fun barWordsAreMarkedThroughTheSwitch() {
        val bar = source("ui/SuggestionBarView.kt")
        val draw = body(bar, "private fun drawWords(")
        assertTrue("the mark is not drawn", draw.contains("s.mark.glyph?.let"))
        assertTrue("the word does not leave room for it", draw.contains("- markReach(vis[i].mark, paints[i], orn)"))
        assertTrue("the packing does not reserve it", body(bar, "private fun zoneWidths(").contains("markReach(it.mark, primaryPaint, orn)"))
        val build = body(source("ime/BarContents.kt"), "fun barSuggestion(")
        assertTrue("the switch does not reach the bar", build.contains("mark = if (ime.config.barWordMarks) markOf(display) else BarMark.NONE"))
    }

    /** With the switch, bold follows the word space writes, and the letters ride second. */
    @Test
    fun theBarBoldsTheWordSpaceWritesThroughTheSwitch() {
        val draw = body(source("ui/SuggestionBarView.kt"), "private fun drawWords(")
        assertTrue("bold is drawn where it is set", draw.contains("fullIdx == besideZones + boldAt"))
        val push = body(source("ime/BarContents.kt"), "fun pushSuggestions(")
        assertTrue("the letters follow the switch", push.contains("literalSecond = spaceBold"))
        assertTrue("bold follows the switch", push.contains("val bold = if (spaceBold) boldIndex(words, spaceWord()) else 0"))
        assertTrue(push.contains("setSuggestions(words.map { barSuggestion(it) }, bold)"))
        val commit = body(source("ime/CommitPath.kt"), "fun finalizePendingWord(")
        assertTrue("the commit and the bold share one gate", commit.contains("tapCommitMayCorrect(") && source("ime/BarContents.kt").contains("spaceCommitWord("))
    }

    /**
     * The action icons replace the symbols where an action is drawn; the symbol is the fallback.
     * The `?123` menu's cells are all actions, a long-press list's are text unless marked.
     */
    @Test
    fun actionsDrawTheirIconsBeforeTheirSymbols() {
        val bar = body(source("ui/SuggestionBarView.kt"), "private fun drawWords(")
        assertTrue("the bar draws symbols only", bar.contains("icons.draw(canvas, GlyphIcons.actionOfSymbol(acts[i])"))
        val kv = source("ui/KeyboardView.kt")
        val popup = body(kv, "private fun drawPopup(")
        assertTrue("a popup draws symbols only", popup.contains("icons.draw(canvas, p.actionOf(p.cells[i])"))
        val grid = body(kv, "private fun drawPopupGrid(")
        assertTrue("a grid draws symbols only", grid.contains("icons.draw(canvas, p.actionOf(p.cells[i])"))
        assertTrue("the ?123 menu reads its cells as text", kv.contains("overIdx = space, actionCells = true,"))
        val chords = body(kv, "private fun drawChordLabels(")
        assertTrue("chord labels draw symbols only", chords.contains("val action = ActionRow.actionForGlyph(s)"))
        val key = body(kv, "private fun drawKey(")
        assertTrue("an action key draws its symbol only", key.contains("val keyAction = EditorAction.of(key.output)"))
    }

    /**
     * A bar lift off the bar picks nothing: a word stroke started on the bar's edge swapped or
     * corrected the word before. The check sits after the slide, the paging and a column's
     * swap, which are the bar's own travel, and before every other pick.
     */
    @Test
    fun aBarLiftOffTheBarPicksNothing() {
        val up = barLift()
        val check = up.indexOf("if (!BarAdjust.liftInBar(ev.x, ev.y, width, height))")
        assertTrue("ACTION_UP never asks liftInBar", check > 0)
        assertTrue("the slide is checked first", up.indexOf("if (adjustArmed && BarAdjust.appliesOnLift(") in 0 until check)
        for (pick in listOf("onRetype()", "onBarAction(", "onCorrectionPicked(", "onSuggestionPicked(", "onShortcutsButton()")) {
            val at = up.indexOf("listener?.$pick")
            assertTrue("$pick not on the lift", at > 0)
            assertTrue("$pick runs before liftInBar", at > check)
        }
        val tap = up.lastIndexOf("listener?.onRecentPicked(")
        assertTrue("a recent cell's tap runs before liftInBar", tap > check)
        val refusal = up.substring(check, up.indexOf("velocityTracker?.addMovement(ev)", check))
        assertTrue("a refused lift returns", refusal.contains("return true"))
    }

    /**
     * A column's swap is decided by its own vertical travel, wherever it lifts: at the vc130 gate
     * the guard above refused 45 of 47 column lifts, each past the 137 px bar.
     */
    @Test
    fun aColumnSwapLandsWhereverItLifts() {
        val up = barLift()
        val check = up.indexOf("if (!BarAdjust.liftInBar(ev.x, ev.y, width, height))")
        val swap = up.indexOf("BarAdjust.recentSwap(dx, dy, RECENT_SWIPE_DP * density)")
        assertTrue("the swap is not decided before liftInBar", swap in 0 until check)
        val swapPick = up.indexOf("listener?.onRecentPicked(", swap)
        assertTrue("the swap picks nothing before liftInBar", swapPick in swap until check)
        assertFalse("the swap asks where it lifted", up.substring(0, swapPick).contains("liftInBar"))
        assertTrue("the swap branch does not end before liftInBar", up.indexOf("return true", swapPick) < check)
        assertTrue("the swap reaches beyond a recent column",
            up.substring(0, swap).contains("downZone == ZONE_RECENT && recentDownCell >= 0"))
    }

    private fun barLift(): String {
        val touch = body(source("ui/SuggestionBarView.kt"), "override fun onTouchEvent(")
        return touch.substring(touch.indexOf("MotionEvent.ACTION_UP ->"), touch.indexOf("MotionEvent.ACTION_CANCEL ->"))
    }

    /**
     * The trail starts where the thumb went down: samples before the engine calls the touch a
     * swipe are held and laid first once it is one. A tap leaves a dot at its down point.
     */
    @Test
    fun theTrailStartsAtTouchDownAndTapsLeaveADot() {
        val view = source("ui/KeyboardView.kt")
        val add = body(view, "private fun addTrailPoint(")
        val notYet = add.indexOf("if (!e.isSwipeCommitted(pid)) {")
        assertTrue("a sample before the swipe is dropped", notYet > 0 && add.indexOf("trailLeadIn.hold(pid, x, y, t)", notYet) > notYet)
        val drain = add.indexOf("trailLeadIn.drain(pid)")
        assertTrue("the held samples are never laid", drain > notYet)
        assertTrue("the held samples are laid after the new one", drain < add.lastIndexOf("trailRenderer.addPoint(stream, x, y, t)"))
        val down = body(view, "private fun handleDown(")
        assertTrue("the down point is not held", down.contains("trailRenderer.startStream(stream)\n                    trailLeadIn.begin(pid, x, y, t)"))
        val up = body(view, "private fun handleUp(")
        assertTrue("the lift lays no dot", up.contains("val token = engine?.onPointerUp(pid, x, y, t)\n                    trailAtLift(token, pid, x, y, t)"))
        val lift = body(view, "private fun trailAtLift(")
        assertTrue("a tap lays no dot", lift.contains("is TapToken -> trailRenderer.addDot(token.streamId, downXByPointer[pid], downYByPointer[pid], t)"))
    }

    /** An editing page key names what it did on the spacebar; a held key's repeat says nothing. */
    @Test
    fun anEditingPageKeySaysWhatItDidButNotOnARepeat() {
        val view = source("ui/KeyboardView.kt")
        assertTrue(view.contains("repeatKey?.let { listener?.onKeyTap(it, repeat = true) }"))
        val ime = source("ime/KineticaIME.kt")
        val tap = body(ime, "override fun onKeyTap(key: Key, repeat: Boolean)")
        val decide = tap.indexOf("if (!repeat && keyboardView?.shownBoard == EditPage.NAME) {")
        val run = tap.indexOf("onPunctuation(key.output, key)")
        assertTrue("no notice for a page key", decide > 0 && tap.indexOf("commands.pageKeyNoticeText(key.output)", decide) > decide)
        assertTrue("the notice is decided after the key ran", decide < run)
        assertTrue("the notice is never shown", tap.indexOf("notice?.let { commands.showSpacebarNotice(it) }", run) > run)
    }

    /**
     * With the switch on, the hold timer arms the menu and the lift opens it, before the lift runs
     * as a tap; the menu stays inside the view, where the tap that picks can reach it.
     */
    @Test
    fun theLongPressMenuOpensOnLiftUnderItsSwitch() {
        val view = source("ui/KeyboardView.kt")
        val fired = body(view, "private fun onHoldTimerFired(")
        val arm = fired.indexOf("if (holdMenuOnLift) {")
        assertTrue("the timer never arms", arm > 0 && fired.indexOf("liftMenu.arm(", arm) > arm)
        assertTrue("the armed hold opens at once", fired.indexOf("return", arm) < fired.indexOf("openHoldMenu(pid, keyIdx)"))
        val up = body(view, "private fun handleUp(")
        val take = up.indexOf("liftMenu.takeAtLift(pid)")
        assertTrue("the lift never opens it", take > 0 && take < up.indexOf("when (routeByPointer[pid]) {"))
        val opened = body(view, "private fun openAtLift(")
        assertTrue(opened.contains("routeByPointer[pid] = ROUTE_NONE"))
        assertTrue(opened.contains("stickyPopup = true"))
        val down = body(view, "private fun handleDown(")
        assertTrue("a tap never reaches the open menu", down.contains("if (stickyPopup && takeStickyTouch(pid, x, y)) return"))
        val move = body(view, "private fun handleMove(")
        assertTrue("a slide never disarms", move.contains("liftMenu.onMove(pid, x, y, holdSlopPx)"))
        assertEquals(2, Regex("""!holdMenuOnLift &&""").findAll(view).count())
        assertTrue(source("ime/KeyboardViews.kt").contains("kv.holdMenuOnLift = ime.config.holdMenuOnLift"))
    }

    /**
     * The bar's place: a panel or the picker covers the bar and the autofill strip alike, and its
     * close gives the place back to whichever held it. A close that set the bar visible put the
     * bar over pills the manager still offered.
     */
    @Test
    fun aPanelCoversTheAutofillStripAndItsCloseRestoresIt() {
        val src = source("ui/InputContainerView.kt")
        for (show in listOf("fun showEmojiPicker(", "fun showEmojiSearch(")) {
            assertTrue(show, body(src, show).contains("coverBarSlot()"))
        }
        for (hide in listOf("fun hideEmojiPicker(", "fun hideEmojiSearch(")) {
            assertTrue(hide, body(src, hide).contains("restoreBarSlot()"))
            assertTrue(hide, !body(src, hide).contains("suggestionBar.visibility = VISIBLE"))
        }
        assertTrue(src.contains("fun showClipPane(pane: View, heightPx: Int) = showEmojiSearch(pane, heightPx)"))
        assertTrue(src.contains("fun hideClipPane(pane: View?) = hideEmojiSearch(pane)"))
        val cover = body(src, "private fun coverBarSlot(")
        assertTrue(cover.contains("suggestionBar.visibility = GONE"))
        assertTrue(cover.contains("autofillStrip?.visibility = GONE"))
        val restore = body(src, "private fun restoreBarSlot(")
        assertTrue(restore.contains("if (autofillHeld && strip != null) strip.visibility = VISIBLE else suggestionBar.visibility = VISIBLE"))
        // Shown only on an open place: under a panel the strip waits for the panel's close.
        val show = body(src, "fun showAutofill(")
        assertTrue(show.contains("if (open) {"))
        assertTrue(show.contains("autofillHeld = true"))
        assertTrue(body(src, "fun hideAutofill(").contains("autofillHeld = false"))
    }

    @Test
    fun aBoundSpacebarSwipeFiresInsteadOfTheSpace() {
        // The spacebar's lift reads the edge swipe before the space, and only when it slid
        // no cursor; the binding set tells the controller whether to hold the slide back.
        val src = source("ui/KeyboardView.kt")
        val up = body(src, "private fun handleUp(")
        assertTrue(up.contains("} else if (shortcut != null && !spaceController.sliding) {\n" +
            "                    // A bound swipe up or down on the spacebar: no space"))
        assertTrue(up.contains("spaceController.consume()\n                    listener?.onEdgeSwipe(shortcut)"))
        assertTrue(src.contains("spaceController.verticalSwipeBound =\n" +
            "                value.outputFor(\"space\", EdgeSwipeBinding.Direction.UP) != null ||"))
        assertTrue(src.contains("spaceController.onMove(x, y)"))
    }

    /**
     * A plain spacebar tap logs where it landed before the space goes out, read from the down
     * point and the key's rect; a slide, a double space or a bound swipe logs nothing.
     */
    @Test
    fun aSpacebarTapLogsWhereItLanded() {
        val src = source("ui/KeyboardView.kt")
        val up = body(src, "private fun handleUp(")
        assertTrue(up, up.contains("SpacebarCursorController.Lift.SPACE -> {\n" +
            "                        traceSpaceTap(pid)\n                        dispatchTap(pid, t)"))
        assertEquals(1, Regex("traceSpaceTap\\(pid\\)").findAll(src).count())
        val trace = body(src, "private fun traceSpaceTap(")
        assertTrue(trace, trace.contains("if (!DecodeTrace.enabled) return"))
        assertTrue(trace, trace.contains("keyRects.getOrNull(downKeyByPointer[pid])"))
        assertTrue(trace, trace.contains("engine?.traceSpaceTap(downXByPointer[pid], downYByPointer[pid], r.left, r.top, r.right, r.bottom)"))
    }
}
