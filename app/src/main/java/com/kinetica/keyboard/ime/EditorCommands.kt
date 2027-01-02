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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.SystemClock
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.keys.KeyCombo
import com.kinetica.keyboard.keys.SelectMode
import com.kinetica.keyboard.keys.SpecialKeys
import com.kinetica.keyboard.keys.WordCase
import com.kinetica.keyboard.settings.ActionLabels
import com.kinetica.keyboard.settings.LanguageMode
import com.kinetica.keyboard.settings.NowFormat
import com.kinetica.keyboard.settings.PosturePrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.SettingsActivity
import com.kinetica.keyboard.settings.WordSheetActivity
import com.kinetica.keyboard.speech.SpeechInput
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The commands a key, a chord, an edge swipe, an expansion or a shortcut row can run: editor actions
 * sent to the app, the ones the keyboard carries out itself, the one-shot Ctrl, the setting toggles,
 * and the spacebar notice that says what a shortcut did.
 */
internal class EditorCommands(private val ime: KineticaIME) {

    // The shortcut rows, resolved once per config change, so the index a surface reports and
    // the row it drew cannot disagree.
    var barActions: List<EditorAction> = emptyList()

    var menuActions: List<EditorAction> = emptyList()

    // The one-shot Ctrl: set by CTRL_NEXT, spent by the next key.
    var ctrlPending = false

    // Select on the editing page: moves extend the selection (SelectMode). Lit on its key.
    var selecting = false
        private set

    fun setSelecting(on: Boolean) {
        if (selecting == on) return
        selecting = on
        ime.keyboardView?.selectLit = on
        DecodeTrace.log { "  select=$on" }
    }

    // Home or End pressed again goes on a line (LineEdgeRepeat).
    private val lineEdges = LineEdgeRepeat()

    /** A key went down: any key but Home or End ends a run of them. */
    fun onKeyDown(output: String) {
        if (LineEdgeRepeat.edgeOf(output) == null) lineEdges.clear()
    }

    /** The user moved the cursor; the edge key's own report is told apart by time. */
    fun onUserMove(now: Long) = lineEdges.onUserMove(now)

    fun clearLineEdge() = lineEdges.clear()

    /**
     * One arrow past the line edge the cursor sits on, so the edge sent next lands on the line
     * before or after. Under Select it holds Shift as any move does. Not under a pending Ctrl:
     * Ctrl+Home is the text's start, and the arrow would spend the Ctrl.
     */
    private fun stepPastLineEdge(edge: EditorAction) {
        if (ctrlPending) return
        val step = LineEdgeRepeat.stepPast(
            edge,
            ime.ich.textBeforeCursor(WORD_STEP_LOOK_CHARS) ?: "",
            ime.ich.textAfterCursor(WORD_STEP_LOOK_CHARS) ?: "",
        )
        DecodeTrace.log { "  line edge again edge=${edge.name} step=${step.name}" }
        val shifted = if (selecting) KeyCombo.parse(SelectMode.withShift(step.output)) else null
        if (shifted != null) sendKeyCombo(shifted) else sendSpecialKey(step)
    }

    // Clears the spacebar's shortcut notice; the label has no timer of its own. See
    // showSpacebarNotice.
    private val spacebarNoticeRunnable = Runnable { ime.keyboardView?.spacebarNotice = null }

    /**
     * Runs [text] as an editor command when it names one, and reports whether it did. Every
     * surface that can hold a command goes through here, so none inserts "action:paste" as text.
     *
     * The pending word is settled first so the command applies to finished content. A string
     * with the reserved prefix but no command is swallowed: it is a typo in an expansion, and
     * typing it is the worse answer. RETYPE runs before the settling, since the pending word
     * is what it aims at.
     */
    fun performIfAction(text: String): Boolean {
        val edge = LineEdgeRepeat.edgeOf(text)
        if (lineEdges.press(edge, SystemClock.uptimeMillis()) && edge != null) stepPastLineEdge(edge)
        // Under Select a move holds Shift, so the selection grows from the cursor.
        if (selecting) {
            val shifted = SelectMode.withShift(text)
            if (shifted != text) KeyCombo.parse(shifted)?.let {
                sendKeyCombo(it)
                return true
            }
        }
        // A key combination is a target too, wherever an action name is.
        KeyCombo.parse(text)?.let {
            sendKeyCombo(it)
            return true
        }
        val action = EditorAction.of(text)
        if (action == null) return EditorAction.isUnknownAction(text)
        // Undo and redo are the app's, as Ctrl+Z and Ctrl+Shift+Z: the keyboard keeps no history.
        // The key only, never the menu call as well, or an editor answering both undoes twice.
        SpecialKeys.comboFor(action)?.let { combo ->
            sendKeyCombo(combo)
            ime.selectionLedger.expectAny(SystemClock.uptimeMillis())
            ime.forgetCommitMarks()
            return true
        }
        // performContextMenuAction reports delivery, not effect: an editor without the command is a
        // silent no-op.
        val menuId = when (action) {
            EditorAction.PASTE -> android.R.id.paste
            EditorAction.COPY -> android.R.id.copy
            EditorAction.CUT -> android.R.id.cut
            EditorAction.SELECT_ALL -> android.R.id.selectAll
            EditorAction.UNDO, EditorAction.REDO,
            EditorAction.RETYPE, EditorAction.EXPANDIFY, EditorAction.SETTINGS,
            EditorAction.NEXT_LANGUAGE, EditorAction.TOGGLE_AUTOSPACE,
            EditorAction.ONE_HANDED, EditorAction.DATE, EditorAction.TIME, EditorAction.STAMP,
            EditorAction.ENTER, EditorAction.COPY_LINE, EditorAction.CLEAN_LINKS,
            EditorAction.CUT_LINE_AFTER, EditorAction.CUT_LINE_BEFORE,
            EditorAction.TOGGLE_NEXT_WORD, EditorAction.TOGGLE_RECENT_WORDS, EditorAction.TOGGLE_NUMBER_ROW,
            EditorAction.TOGGLE_TIDY_SPACES, EditorAction.TOGGLE_TYPING_SPEED,
            EditorAction.TOGGLE_PECK_MODE,
            EditorAction.TAB, EditorAction.ESCAPE, EditorAction.FORWARD_DELETE, EditorAction.HOME,
            EditorAction.END, EditorAction.ARROW_UP, EditorAction.ARROW_DOWN, EditorAction.ARROW_LEFT,
            EditorAction.ARROW_RIGHT, EditorAction.PAGE_UP, EditorAction.PAGE_DOWN,
            EditorAction.BACKSPACE, EditorAction.CTRL_NEXT,
            EditorAction.CASE_LOWER, EditorAction.CASE_TITLE, EditorAction.CASE_UPPER,
            EditorAction.DICTATE, EditorAction.EMOJI_SEARCH, EditorAction.EDIT_PAGE, EditorAction.SELECT_MODE,
            EditorAction.CLIPS, EditorAction.WORD_SHEET, EditorAction.KAOMOJI,
            -> null
        }
        if (menuId == null) {
            performLocalAction(action)
            return true
        }
        if (action == EditorAction.PASTE && pasteCleaned()) return true
        ime.commit.finalizePendingWord()
        ime.ich.performContextMenuAction(menuId)
        ime.selectionLedger.expectAny(SystemClock.uptimeMillis())
        ime.forgetCommitMarks()
        if (SelectMode.clearsAfter(action)) setSelecting(false)
        return true
    }

    /**
     * The actions the keyboard carries out itself instead of asking the app.
     *
     * RETYPE owns the pending word, so it runs before the word is settled; EXPANDIFY reads
     * what the editor holds, so it settles first. The toggles change the keyboard, not the
     * text: each is a preference write, and the listener rebuilds the config.
     */
    private fun performLocalAction(action: EditorAction) {
        when (action) {
            EditorAction.RETYPE -> ime.edits.retypeCurrentWord()
            EditorAction.EXPANDIFY -> ime.expansions.expandifyAtCursor()
            EditorAction.SETTINGS -> openSettings()
            EditorAction.NEXT_LANGUAGE -> cycleLanguage()
            EditorAction.TOGGLE_AUTOSPACE -> toggleAutospace()
            EditorAction.ONE_HANDED -> toggleOneHanded()
            EditorAction.DATE -> insertNow(EditorAction.DATE)
            EditorAction.TIME -> insertNow(EditorAction.TIME)
            EditorAction.STAMP -> insertNow(EditorAction.STAMP)
            EditorAction.ENTER -> ime.onEnter()
            EditorAction.COPY_LINE -> copyLine()
            EditorAction.CUT_LINE_AFTER -> cutLine(newlineAfter = true)
            EditorAction.CUT_LINE_BEFORE -> cutLine(newlineAfter = false)
            EditorAction.CLEAN_LINKS -> cleanLinks()
            EditorAction.TOGGLE_NEXT_WORD -> togglePref(Prefs.NEXT_WORD, !ime.config.nextWord)
            EditorAction.TOGGLE_RECENT_WORDS -> togglePref(Prefs.RECENT_WORDS, !ime.config.recentWords)
            EditorAction.TOGGLE_NUMBER_ROW -> togglePref(Prefs.NUMBER_ROW, !ime.config.numberRow)
            EditorAction.TOGGLE_TIDY_SPACES -> togglePref(Prefs.TIDY_SPACES, !ime.config.tidySpaces)
            EditorAction.TOGGLE_TYPING_SPEED -> togglePref(Prefs.TYPING_SPEED, !ime.config.typingSpeed)
            EditorAction.TOGGLE_PECK_MODE -> togglePeckMode()
            EditorAction.TAB, EditorAction.ESCAPE, EditorAction.FORWARD_DELETE, EditorAction.HOME,
            EditorAction.END, EditorAction.ARROW_UP, EditorAction.ARROW_DOWN, EditorAction.ARROW_LEFT,
            EditorAction.ARROW_RIGHT, EditorAction.PAGE_UP, EditorAction.PAGE_DOWN,
            -> sendSpecialKey(action)
            EditorAction.BACKSPACE -> ime.backspace.onKey()
            EditorAction.CTRL_NEXT -> {
                ctrlPending = !ctrlPending
                DecodeTrace.log { "  ctrl pending=$ctrlPending" }
            }
            // The word in hand, not after it: like RETYPE, it runs before anything is settled.
            EditorAction.CASE_LOWER -> ime.edits.recaseWordInHand(WordCase.LOWER)
            EditorAction.CASE_TITLE -> ime.edits.recaseWordInHand(WordCase.TITLE)
            EditorAction.CASE_UPPER -> ime.edits.recaseWordInHand(WordCase.UPPER)
            EditorAction.DICTATE -> startDictation()
            EditorAction.EMOJI_SEARCH -> ime.emojiSearch.toggle("action")
            EditorAction.EDIT_PAGE -> ime.toggleEditPage()
            EditorAction.SELECT_MODE -> setSelecting(!selecting)
            EditorAction.CLIPS -> ime.clips.toggle("action")
            EditorAction.WORD_SHEET -> openWordSheet()
            EditorAction.KAOMOJI -> ime.views.openKaomojiPane("action")
            // The context-menu actions, undo and redo are handled by the caller.
            else -> Unit
        }
    }

    /** A key with modifiers, as a hardware keyboard sends it, once the word is settled. */
    fun sendKeyCombo(combo: KeyCombo) {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        DecodeTrace.log { "  combo sent keys=${combo.encode()}" }
        ime.ich.sendKey(combo.keyCode(), combo.metaState())
        ime.updateAutoShift()
    }

    /**
     * The one-shot Ctrl: when it is held, [key] goes out as Ctrl+key instead of being typed.
     * True when it went, false when Ctrl was not held or the key has no code to send.
     */
    fun consumeCtrl(key: String): Boolean {
        if (!ctrlPending) return false
        ctrlPending = false
        val combo = KeyCombo.ctrlOf(key)
        if (combo == null) {
            DecodeTrace.log { "  ctrl dropped key=$key" }
            return false
        }
        sendKeyCombo(combo)
        return true
    }

    /**
     * A key the keyboard has no key for, as a key event, after the word is settled so the event
     * lands behind it. A cursor the event moves reaches onUpdateSelection as the user's own move.
     */
    private fun sendSpecialKey(action: EditorAction) {
        SpecialKeys.comboKeyFor(action)?.let { if (consumeCtrl(it)) return }
        val code = SpecialKeys.keyCodeFor(action) ?: return
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        DecodeTrace.log { "  special key action=${action.name}" }
        ime.sendDownUpKeyEvents(code)
        ime.updateAutoShift()
    }

    /**
     * Today's date, the time or both, as the settings choose. The phone's format by default, so
     * a 24-hour phone gets 24-hour time with no setting of ours; a pattern otherwise, read on one
     * clock reading so the date and time of a stamp never straddle midnight.
     */
    private fun insertNow(action: EditorAction) {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        val now = java.util.Date()
        val format = when (action) {
            EditorAction.DATE -> ime.config.dateFormat
            EditorAction.TIME -> ime.config.timeFormat
            else -> ime.config.stampFormat
        }
        val text = when (format) {
            is NowFormat.Pattern -> format.format(LocalDateTime.ofInstant(now.toInstant(), ZoneId.systemDefault()))
            NowFormat.Phone -> if (action == EditorAction.TIME) {
                android.text.format.DateFormat.getTimeFormat(ime).format(now)
            } else {
                android.text.format.DateFormat.getDateFormat(ime).format(now)
            }
        }
        ime.commitTracked(text)
        ime.updateAutoShift()
    }

    /**
     * The line the cursor is on, onto the clipboard (#19). Read out of the editor in this
     * call and handed to the clipboard, so nothing is selected and no remembered offset is
     * trusted. A line longer than the read is refused, not half copied, and a private field
     * is never read for it.
     */
    private fun copyLine() {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        if (ime.editorState.privateMode) return
        val before = ime.ich.textBeforeCursor(COPY_LINE_READ_CHARS) ?: return
        val after = ime.ich.textAfterCursor(COPY_LINE_READ_CHARS) ?: return
        val selected = if (ime.selectionLength() > 0) ime.ich.selectedText() ?: return else ""
        val line = lineAroundCursor(before, selected, after, COPY_LINE_READ_CHARS)
        DecodeTrace.log { "  copy line len=${line?.length ?: "refused"}" }
        if (line.isNullOrBlank()) {
            ime.views.vibrateForKeyPress()
            return
        }
        ime.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(ime.getString(R.string.clip_label_line), line))
    }

    /**
     * The line the cursor is on and one newline, onto the clipboard and out of the text
     * ([lineCut]). Placed from the editor's own selection in this call, so no remembered offset
     * places it; refused where a line copy is, and in a private field.
     *
     * The span is selected, then written over with nothing, as the backspace on a selection
     * does: a WebView editor (Notesnook) dropped a surrounding delete across the line break and
     * left the span selected. Deleted only when the editor holds exactly the cut text.
     */
    private fun cutLine(newlineAfter: Boolean) {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        if (ime.editorState.privateMode) return
        if (ime.refusedRaw("cut line")) return
        val live = ime.ich.liveSelection() ?: return
        val before = ime.ich.textBeforeCursor(COPY_LINE_READ_CHARS) ?: return
        val after = ime.ich.textAfterCursor(COPY_LINE_READ_CHARS) ?: return
        val selected = if (live.second > live.first) ime.ich.selectedText() ?: return else ""
        // A selection the editor cannot hand over whole would be cut as something else.
        val cut = if (selected.length == live.second - live.first) {
            lineCut(before, selected, after, COPY_LINE_READ_CHARS, newlineAfter)
        } else {
            null
        }
        DecodeTrace.log { "  cut line after=$newlineAfter len=${cut?.text?.length ?: "refused"}" }
        if (cut == null) {
            ime.views.vibrateForKeyPress()
            return
        }
        // A WebView editor snaps a span ending inside a paragraph break back one: the second
        // newline is taken on a retry, only once the first span came back changed.
        val taken = sequenceOf(cut) + listOfNotNull(widenedAcrossBreak(before, selected, after, cut))
        val span = taken.firstOrNull { c ->
            ime.ich.setSelection(live.first - c.back, live.second + c.ahead)
            ime.expectAt(live.first - c.back, live.second + c.ahead)
            ime.ich.selectedText()?.toString() == c.text
        }
        if (span == null) {
            DecodeTrace.log { "  cut line stale len=${cut.text.length}" }
            ime.ich.setSelection(live.first, live.second)
            ime.expectAt(live.first, live.second)
            ime.views.vibrateForKeyPress()
            return
        }
        if (span !== cut) DecodeTrace.log { "  cut line widened len=${span.text.length}" }
        val start = live.first - span.back
        val end = live.second + span.ahead
        ime.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(ime.getString(R.string.clip_label_line), cut.text))
        ime.ich.deleteLiveSelection()
        ime.commitHistory.onEdit(end, span.text.length, 0)
        ime.expectAt(start)
        ime.forgetCommitMarks()
        ime.updateAutoShift()
    }

    /**
     * Tracking parameters out of the selection's links, or out of the link just before the
     * cursor, as after a paste (#26). Nothing to clean buzzes, as a refused line copy does. A
     * private field is never read for it.
     */
    private fun cleanLinks() {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        if (ime.editorState.privateMode) return
        if (ime.refusedRaw("clean links")) return
        if (ime.selectionLength() > 0) {
            val text = ime.ich.selectedText()?.toString() ?: return
            val cleaned = if (text.length > CLEAN_LINKS_READ_CHARS) text else LinkCleaner.clean(text)
            DecodeTrace.log { "  clean links src=selection len=${text.length}->${cleaned.length}" }
            if (cleaned == text) {
                ime.views.vibrateForKeyPress()
                return
            }
            // Re-selected from the editor's own offsets: the cached ones may lag it.
            val at = ime.ich.liveSelection()?.first ?: return
            ime.ich.replaceSelection(at, cleaned)
            // The length changes, unlike a re-case: the words recorded after it move.
            ime.commitHistory.onEdit(at + text.length, text.length, cleaned.length)
            ime.expectAt(at, at + cleaned.length)
            ime.forgetCommitMarks()
            return
        }
        val before = ime.ich.textBeforeCursor(CLEAN_LINKS_READ_CHARS) ?: return
        val found = LinkCleaner.cleanLastLink(before)
        DecodeTrace.log { "  clean links src=cursor changed=${found != null}" }
        if (found == null) {
            ime.views.vibrateForKeyPress()
            return
        }
        ime.ich.replaceBeforeCursor(found.span, found.text)
        ime.expectAfter(found.span, found.text.length)
        ime.updateAutoShift()
    }

    /**
     * The clipboard's text with its links cleaned, written by the keyboard, when the setting
     * asks and a link changes. False leaves the paste to the app, which keeps any formatting:
     * only the keyboard's own paste can be cleaned, the app's menu never comes here.
     *
     * One plain-text item only. The app joins several items, and a URI item would be read on
     * the main thread, so both are left to the app's paste.
     */
    private fun pasteCleaned(): Boolean {
        if (!ime.config.cleanLinksOnPaste || ime.editorState.privateMode) return false
        val clip = ime.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return false
        if (clip.itemCount != 1) return false
        val text = clip.getItemAt(0).text?.toString() ?: return false
        val cleaned = LinkCleaner.clean(text)
        if (cleaned == text) return false
        DecodeTrace.log { "  paste cleaned len=${text.length}->${cleaned.length}" }
        pasteText(cleaned)
        return true
    }

    /**
     * Writes [text] as the app's paste would: the word in hand settled first, a selection
     * replaced. The keyboard's own pastes go through here: a cleaned link, a clip from the history.
     */
    fun pasteText(text: String) {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        val replacing = ime.selectionLength() > 0
        ime.ich.commitText(text)
        // A replaced selection moves the cursor by its own length too, as the app's paste does.
        if (replacing) ime.selectionLedger.expectAny(SystemClock.uptimeMillis()) else ime.expectAfter(0, text.length)
        if (replacing) ime.forgetCommitMarks()
        ime.autospace.inserted = false
        ime.autospace.fromTaps = false
        ime.updateAutoShift()
        setSelecting(false)
    }

    /**
     * The word sheet on the word in hand ([wordSheetTarget]). Refused in a private field, where the
     * word may be a password, and in a raw one. The trace names the source and length, not the word.
     */
    private fun openWordSheet() {
        if (ime.refusedRaw("word sheet")) return
        if (ime.editorState.privateMode) {
            DecodeTrace.log { "  word sheet refused private" }
            return
        }
        // The retype's reads: inside a word nothing is guessed, a commit counts while the editor holds it.
        val after = ime.ich.textAfterCursor(1)
        val midWord = after != null && after.isNotEmpty() && after[0].isLetter()
        val run = if (midWord) {
            ""
        } else {
            trailingLetterRun(
                ime.ich.textBeforeCursor(KineticaConstants.MAX_WORD_LEN + 1) ?: "",
                curly = ime.config.apostropheStrokes,
                held = ime.reopen::holdsHyphenated,
            )
        }
        val committed = ime.lastCommit.retypeWord
        val held = committed != null && commitSpan(
            ime.ich.textBeforeCursor(committed.length + KineticaIME.COMMIT_TAIL_CHARS) ?: "", committed, KineticaIME.COMMIT_TAIL_CHARS,
        ) >= 0
        val inHand = if (ime.wordState.tentativeLength > 0) ime.wordState.tentativeWord else ""
        val target = wordSheetTarget(inHand, committed, held, run, ime.config.language, ime.learner.lastLearnedWordLang)
        DecodeTrace.log { "  word sheet src=${target.source} lang=${target.lang} len=${target.word.length}" }
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        ime.requestHideSelf(0)
        ime.startActivity(
            WordSheetActivity.intent(ime, ime.lexical(target.word).ifEmpty { null }, target.lang).apply {
                // A service context has no activity task to attach to.
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
        )
    }

    /** Opens settings, at [screen] with [reveal] scrolled to and flashed when given. */
    fun openSettings(screen: String? = null, reveal: String? = null) {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        ime.requestHideSelf(0)
        // In the try field the settings are already open behind the keyboard: starting them again
        // clears the screen in use back to the top. A named screen still goes there.
        if (screen == null && ime.editorState.ownTryField) return
        ime.startActivity(
            Intent(ime, SettingsActivity::class.java).apply {
                // A service context has no activity task to attach to.
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (screen != null) putExtra(SettingsActivity.EXTRA_SCREEN, screen)
                if (reveal != null) putExtra(SettingsActivity.EXTRA_REVEAL, reveal)
            },
        )
    }

    /**
     * The voice key: with speech input on this phone turned on, it starts or stops listening
     * (SpeechInput), and opens Voice input when a file or the microphone is still missing.
     * Otherwise the field goes to the voice keyboard the user installed, which hands it back
     * when done. With none turned on, or a switch the system refuses, the screen naming one opens.
     */
    private fun startDictation() {
        ime.autospace.cancel()
        ime.commit.finalizePendingWord()
        if (ime.speech.wanted()) {
            val missing = ime.speech.toggle() ?: return
            DecodeTrace.log { "  speech missing=$missing" }
            openSettings(SpeechInput.SCREEN, SPEECH_SETTINGS_ROW)
            return
        }
        val found = DictationHandoff.find(ime)
        if (found != null) {
            try {
                ime.languageSync.switchTo(found.info.id, found.subtype)
                DecodeTrace.log { "  dictation handoff to=${found.info.packageName}" }
                return
            } catch (e: RuntimeException) {
                // Disabled between the lookup and the switch.
                DecodeTrace.log { "  dictation refused ${e.javaClass.simpleName}" }
            }
        } else {
            DecodeTrace.log { "  dictation none" }
        }
        openSettings(DictationHandoff.SCREEN)
    }

    /** A shortcut chosen from the suggestion bar's row, by its index into [barActions]. */
    fun performBarAction(index: Int) = performShortcut(barActions.getOrNull(index))

    /** A shortcut chosen from the ?123 hold menu, by its index into [menuActions]. */
    fun performMenuAction(index: Int) = performShortcut(menuActions.getOrNull(index))

    fun performShortcut(action: EditorAction?) {
        if (action == null) return
        // Decided before the action runs: the toggles write a preference, and the notice
        // says what that write leaves behind.
        val notice = ActionRow.notice(action, shortcutState())
        // No buzz here: the actions that change the keyboard buzz themselves, and the editor
        // commands are silent on every other route, so paste feels the same from the row.
        performIfAction(action.output)
        notice?.let { noticeText(it) }?.let { showSpacebarNotice(it) }
    }

    private fun shortcutState(): ActionRow.KeyboardState {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ime)
        return ActionRow.KeyboardState(
            autospace = ime.config.autospace,
            languages = ime.config.enabledLanguages,
            language = ime.config.language,
            layoutMode = PosturePrefs.stringOf(prefs, Prefs.LAYOUT_MODE, ime.posture),
            rememberedOneHanded = prefs.getString(Prefs.LAYOUT_MODE_ONE_HANDED, null),
            oneHandedAction = prefs.getString(Prefs.ONE_HANDED_ACTION, Prefs.DEFAULT_ONE_HANDED_ACTION)
                ?: Prefs.DEFAULT_ONE_HANDED_ACTION,
            nextWord = ime.config.nextWord,
            recentWords = ime.config.recentWords,
            numberRow = ime.config.numberRow,
            tidySpaces = ime.config.tidySpaces,
            typingSpeed = ime.config.typingSpeed,
            peckMode = ime.config.peckMode,
            ctrlPending = ctrlPending,
            selecting = selecting,
            shown = followShown(),
        )
    }

    /** The lean the spacebar names under Follow, null when it names the active language. */
    private fun followShown(): String? =
        if (ime.config.languageMode == LanguageMode.FOLLOW) ime.followCue.shown else null

    private fun noticeText(notice: ActionRow.Notice): String? = when (notice) {
        is ActionRow.Notice.Sent -> ActionLabels.noticeRes(notice.action)?.let { ime.getString(it) }
        is ActionRow.Notice.Autospace -> ime.getString(
            if (notice.on) R.string.notice_autospace_on else R.string.notice_autospace_off,
        )
        is ActionRow.Notice.Toggle -> ActionLabels.toggleNameRes(notice.action)?.let {
            ime.getString(if (notice.on) R.string.notice_toggle_on else R.string.notice_toggle_off, ime.getString(it))
        }
        is ActionRow.Notice.Language ->
            entryFor(R.array.language_values, R.array.language_entries, notice.code)
        is ActionRow.Notice.Layout ->
            entryFor(R.array.layout_mode_values, R.array.layout_mode_entries, notice.mode)
        is ActionRow.Notice.Combo -> notice.label
    }

    /** Follow's lean moved to [code]: the spacebar shows the language's name, as a switch does. */
    fun showLanguageNotice(code: String) {
        noticeText(ActionRow.Notice.Language(code))?.let { showSpacebarNotice(it) }
    }

    /** The spacebar's line for a tap on an editing page key, decided before the key runs. */
    fun pageKeyNoticeText(output: String): String? =
        ActionRow.pageKeyNotice(output, shortcutState())?.let { noticeText(it) }

    /** The settings list's own wording for [value], so the spacebar and the chooser agree. */
    private fun entryFor(valuesRes: Int, entriesRes: Int, value: String): String {
        val values = ime.resources.getStringArray(valuesRes)
        val entries = ime.resources.getStringArray(entriesRes)
        return entries.getOrNull(values.indexOf(value)) ?: value
    }

    /**
     * Shows [text] on the spacebar for [SPACEBAR_NOTICE_MS]. A second notice replaces the
     * first and restarts the clock, so two quick taps never leave a stale one behind.
     */
    internal fun showSpacebarNotice(text: String) {
        ime.mainHandler.removeCallbacks(spacebarNoticeRunnable)
        ime.keyboardView?.spacebarNotice = text
        ime.mainHandler.postDelayed(spacebarNoticeRunnable, SPACEBAR_NOTICE_MS)
    }

    fun clearSpacebarNotice() {
        ime.mainHandler.removeCallbacks(spacebarNoticeRunnable)
        ime.keyboardView?.spacebarNotice = null
    }

    /** A boolean setting written from the keyboard; the preference listener does the rest. */
    private fun togglePref(key: String, value: Boolean) {
        ime.views.vibrateForKeyPress()
        PreferenceManager.getDefaultSharedPreferences(ime).edit().putBoolean(key, value).apply()
    }

    /** Autospace on or off for good. The spacebar dot follows through applyViewConfig. */
    private fun toggleAutospace() {
        ime.views.vibrateForKeyPress()
        PreferenceManager.getDefaultSharedPreferences(ime)
            .edit().putBoolean(Prefs.AUTOSPACE, !ime.config.autospace).apply()
    }

    /**
     * One-handed on or off, remembering which side; or, as the user chose, a cycle through
     * left, right and full width.
     *
     * Toggling to a fixed mode would take a left-hander back to the right-hand default every
     * time, so the mode being left is stored and handed back. The hand is part of LayoutMode's
     * value, so remembering it takes a second preference.
     */
    private fun toggleOneHanded() {
        ime.views.vibrateForKeyPress()
        val prefs = PreferenceManager.getDefaultSharedPreferences(ime)
        // Each posture keeps its own layout: the toggle changes the one shown, the hand is shared.
        val current = PosturePrefs.stringOf(prefs, Prefs.LAYOUT_MODE, ime.posture)
        val remembered = prefs.getString(Prefs.LAYOUT_MODE_ONE_HANDED, null)
        val action = prefs.getString(Prefs.ONE_HANDED_ACTION, Prefs.DEFAULT_ONE_HANDED_ACTION)
            ?: Prefs.DEFAULT_ONE_HANDED_ACTION
        val next = ActionRow.oneHandedNext(action, current, remembered)
        val edit = prefs.edit().putString(Prefs.postureKey(Prefs.LAYOUT_MODE, ime.posture), next.mode)
        if (next.remember != null) edit.putString(Prefs.LAYOUT_MODE_ONE_HANDED, next.remember)
        edit.apply()
    }

    /** Peck-type on or off; the pref listener applies the state change. */
    private fun togglePeckMode() {
        ime.views.vibrateForKeyPress()
        PreferenceManager.getDefaultSharedPreferences(ime)
            .edit().putBoolean(Prefs.PECK_MODE, !ime.config.peckMode).apply()
    }

    /** ?123-chord language switch: the next enabled language after the one the spacebar names. */
    private fun cycleLanguage() {
        // Shared with the shortcut notice, so the name it shows is the language this picks.
        val next = ActionRow.languageSwitch(ime.config.enabledLanguages, ime.config.language, followShown()) ?: return
        ime.views.vibrateForKeyPress()
        if (next == ime.config.language) {
            // The spacebar named the lean: the active language is the one asked for. No write,
            // which the listener would not see, so the lean is dropped here.
            ime.followCue.reset()
            ime.views.refreshSpacebarLabel()
            return
        }
        // The preference listener does the rest: layout swap now, predictions
        // when the new dictionary finishes parsing.
        PreferenceManager.getDefaultSharedPreferences(ime)
            .edit().putString(Prefs.LANGUAGE, next).apply()
    }

    private companion object {
        // How long a shortcut's notice stays on the spacebar. Chosen, not measured: long
        // enough to read two words, gone before the next word is typed.
        const val SPACEBAR_NOTICE_MS = 1500L

        /** The row the TinyASR screen reveals when speech input cannot start yet: its status. */
        const val SPEECH_SETTINGS_ROW = "pref_speech_status"

        // How far each way COPY_LINE reads for the line's ends. A longer line is refused,
        // not half copied.
        const val COPY_LINE_READ_CHARS = 2000

        // How far back the clean-links action reads for the link before the cursor, and the
        // longest selection it cleans. A link is rarely past a few hundred characters.
        const val CLEAN_LINKS_READ_CHARS = 4000
    }
}
