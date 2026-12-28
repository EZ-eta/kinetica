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

import android.os.SystemClock
import android.view.KeyEvent
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.WordComposer
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.keys.DeleteSpan
import com.kinetica.keyboard.keys.ShiftState
import com.kinetica.keyboard.keys.StagedSteps

/**
 * The backspace key and its slide.
 *
 * A tap first takes back what the keyboard just did, in order: an autocorrect, the last gesture of
 * the word in hand, the word the automatic space committed with its space. Otherwise it deletes and
 * reopens the word before the cursor. The slide stages a span, shown struck through, and deletes
 * it on lift.
 */
internal class Backspace(private val ime: KineticaIME) {

    // The last autocorrect, until anything else is typed: see undoAutocorrect.
    var autocorrectUndo: AutocorrectUndo? = null

    // The last commit while backspace eats into it, for the trace only. Kept apart
    // from lastCommit because the first backspace's abandonWord clears that.
    var target: String? = null

    /**
     * Takes the word's last tap or swipe back (#38): the editor shows the word as it stood before
     * it and the composer decodes the tokens before it again, so the bar comes back as it was.
     * Until the next gesture the word stays open: no automatic space arms on the decode.
     */
    private fun undoLastGesture(): Boolean {
        val comp = ime.composer ?: return false
        val state = ime.gestureUndo.pop() ?: return false
        val from = comp.tokenCount
        if (state.tokens >= from) {
            ime.gestureUndo.clear()
            return false
        }
        DecodeTrace.log { "  backspace undo tokens=$from->${state.tokens} text=${state.text}" }
        backToGesture(comp, state, kept = null)
        return true
    }

    /**
     * Takes back the last tap or swipe of the word the automatic space committed, and the
     * space: the commit was not the word, so what it taught goes back and it leaves the context.
     * The word then stands as before that gesture, and the next tap goes on as inside a word.
     */
    private fun undoSpacedGesture(): Boolean {
        val comp = ime.composer ?: return false
        val kept = ime.gestureUndo.takeCommitted() ?: return false
        val before = ime.ich.textBeforeCursor(kept.word.length + 1) ?: return false
        if (!committedStillThere(before, ime.cursorExpected(), kept)) return false
        val state = kept.states.last()
        ime.ich.deleteBeforeCursor(1)
        ime.expectAfter(1, 0)
        ime.autospace.forget()
        ime.commitMarks.newest?.takeIf { it.end == ime.cursorExpected() && it.word == ime.lexical(kept.word).lowercase() }?.let { mark ->
            mark.lesson?.let { ime.learner.takeBack(it) }
            ime.commitMarks.drop(mark)
        }
        // Its answer is not needed: a userdict reload since the commit starts an empty context.
        comp.reopenLastCommit(ime.lexical(kept.word))
        ime.barContents.recentWords.dropNewest()
        ime.barContents.clearCorrection()
        ime.wordState.tentativeLength = kept.word.length
        ime.wordState.tentativeWord = kept.word
        DecodeTrace.log { "  backspace undo tokens=${kept.tokens.size}->${state.tokens} text=${state.text} space=true" }
        ime.gestureUndo.restore(kept.states.dropLast(1))
        backToGesture(comp, state, kept.tokens)
        return true
    }

    /**
     * The word as it stood before one gesture: its text and flags, and the tokens before that
     * gesture decoded again, cut from the composer's own or from the [kept] ones put back.
     */
    private fun backToGesture(comp: WordComposer, state: GestureUndo.State, kept: List<InputToken>?) {
        ime.replaceTentative(state.text)
        if (state.tokens == 0) {
            ime.commit.abandonWord()
        } else {
            ime.wordState.wordShift = state.wordShift
            if (ime.config.apostropheStrokes) ime.wordState.takeApostropheOf(state.text)
            ime.wordState.caseChosen = false
            ime.wordState.swipeDecodeEmpty = state.noWords
            // The decode of the tokens kept writes a guess again if it finds nothing.
            ime.wordState.literalGuess = null
            ime.wordState.guessOpen = false
            ime.wordState.seededWithoutTokens = true
            ime.provisional.onLiftShown()
            ime.wordState.lastCandidates = emptyList()
            ime.wordState.lastTentative = null
            ime.wordState.lastLiteral = ""
            ime.suggestionBar?.clearSuggestions()
            if (kept == null) comp.truncate(state.tokens) else comp.seed(kept.take(state.tokens))
            ime.barContents.updateBarWordPending()
        }
        // A capital the undone letter spent comes back with it.
        if (state.shift == ShiftState.State.SHIFT && ime.shift.state == ShiftState.State.NONE) {
            ime.shift.autoShift(true)
            ime.keyboardView?.setShiftUppercase(ime.shift.isShifted)
        }
    }

    /**
     * Takes the guess on screen back whole: the word as it stood before its first gesture. A new
     * word goes; a word reloaded from the editor keeps its reloaded letters. Backspace and a
     * gesture after the stale pause both come here ([src], for the trace).
     */
    fun dropGuess(src: String) {
        val comp = ime.composer ?: return
        val guess = ime.wordState.literalGuess
        DecodeTrace.log { "  literal guess dropped src=$src word=$guess" }
        val first = ime.gestureUndo.oldest()
        if (first == null) {
            ime.replaceTentative("")
            ime.commit.abandonWord()
            return
        }
        backToGesture(comp, first, kept = null)
    }

    /**
     * Puts back the letters an autocorrect replaced, when the backspace comes right after it: the
     * corrected word and at most the space or mark that followed. The corrected word's +1 is
     * taken back, as a retype does.
     */
    private fun undoAutocorrect(): Boolean {
        val undo = autocorrectUndo ?: return false
        autocorrectUndo = null
        if (ime.selectionLength() != 0) return false
        val after = ime.cursorExpected() - undo.end
        val before = ime.ich.textBeforeCursor(undo.corrected.length + 1) ?: return false
        val span = autocorrectUndoSpan(before, undo.corrected, after)
        if (span < 0) return false
        ime.commit.abandonWord()
        ime.ich.replaceBeforeCursor(span, undo.typed)
        ime.expectAfter(span, undo.typed.length)
        ime.autospace.inserted = false
        ime.forgetCommitMarks()
        ime.learner.unlearnWord(undo.corrected)
        // Backspace taking a learned capital off the letters typed says the lowercase was meant.
        if (undo.corrected != undo.typed && undo.corrected.equals(undo.typed, ignoreCase = true)) {
            ime.learner.voteCase(undo.typed, ime.languageOf(undo.typed), CaseVote(-1, null))
        }
        DecodeTrace.log { "  autocorrect undo word=${undo.corrected} typed=${undo.typed}" }
        ime.updateAutoShift()
        return true
    }

    /**
     * Traces how often a commit is backspaced away and how far, to price taking a word's weight
     * back on backspace as a retype does: `left=0` is the whole word gone.
     */
    private fun traceInto(word: String, src: String) {
        val before = ime.ich.textBeforeCursor(word.length + KineticaIME.COMMIT_TAIL_CHARS) ?: ""
        val left = backspaceLeft(before, word, KineticaIME.COMMIT_TAIL_CHARS, ime.config.apostropheStrokes)
        target = if (left == null || left == 0) null else word
        if (left != null && left >= 0) DecodeTrace.log { "  backspace into commit word=$word left=$left src=$src" }
    }

    // Reversible backspace slide: the steps staged, previewed struck-through above the backspace
    // key and highlighted in the text. Nothing is deleted until the finger lifts; sliding back
    // returns steps down to a no-op. Null until the slide's first step.
    private var steps: StagedSteps? = null

    // A raw field gives no text to stage and the emoji search keeps its own query: the steps are
    // counted on an empty snapshot, shown nowhere.
    private var stepsHidden = false

    // The snapshot's own offsets, captured once at the first step. The live selection is one
    // this class makes from then on, and reading it as the user's would walk the span a step at
    // a time. [stageAnchor] is the selection's end, -1 when the editor gave none.
    private var stageAnchor = -1

    private var stageSelected = 0

    private var stageSelectedText = ""

    /**
     * One step of the slide in [unit], staged ([forward]) or returned; answers the unit the step
     * covered, null when nothing was staged. [shown] false: counted, not shown (emoji search).
     */
    fun step(forward: Boolean, unit: DeleteSpan.Granularity, shown: Boolean = true): DeleteSpan.Granularity? {
        val s = steps ?: if (forward) snapshot(shown) else return null
        val was = s.span
        val covered = if (forward) {
            s.forward(unit)
            unit
        } else {
            s.back(unit) ?: return null
        }
        if (stepsHidden) {
            if (forward && ime.editorState.raw) DecodeTrace.log { "  backspace stage raw" }
            return covered
        }
        ime.autospace.cancel()
        // One tick per step, forward or back, or a slide deletes less than meant unnoticed.
        // Honours the vibration setting.
        ime.views.vibrateForKeyPress()
        DecodeTrace.log {
            "  backspace step dir=${if (forward) "+" else "-"} unit=$covered " +
                "chars=${kotlin.math.abs(s.span - was)} staged=${s.span} depth=${s.depth}"
        }
        show(s)
        return covered
    }

    /** The editor read once, at the slide's first step: the snapshot every step walks. */
    private fun snapshot(shown: Boolean): StagedSteps {
        stepsHidden = !shown || ime.editorState.raw
        if (stepsHidden) return StagedSteps("", 0).also { steps = it }
        ime.autospace.cancel()
        if (ime.composer?.hasPendingWord == true || ime.wordState.tentativeLength > 0) ime.commit.abandonWord()
        // Read from the editor, not the cache: the highlight is placed by it.
        val live = ime.ich.liveSelection()
        stageAnchor = live?.second ?: -1
        // A selection the user had when the slide began is the first staged step
        // (StagedSteps); its text is captured for the chip while still readable.
        stageSelected = live?.let { it.second - it.first } ?: ime.selectionLength()
        val before = ime.ich.textBeforeCursor(STAGE_FETCH_CHARS)?.toString() ?: ""
        stageSelectedText = if (stageSelected > 0) {
            ime.ich.selectedText()?.toString()?.takeIf { it.length == stageSelected }
                ?: UNREADABLE.repeat(stageSelected)
        } else {
            ""
        }
        return StagedSteps(before, stageSelected, ime.reopen::holdsHyphenated).also { steps = it }
    }

    /**
     * Highlights what would go, in the text itself, and in the chip: the text may have scrolled
     * out of view or be a password field. Presentation only: the span deleted on lift is the same
     * either way. With every step returned the user's own selection comes back.
     */
    private fun show(s: StagedSteps) {
        val span = s.span
        if (stageAnchor >= 0) {
            val start = if (span > 0) stageAnchor - span else stageAnchor - stageSelected
            if (start >= 0) {
                ime.ich.setSelection(start, stageAnchor)
                ime.expectAt(start, stageAnchor)
            }
        }
        ime.keyboardView?.setDeletePreview(
            when {
                span <= 0 -> null
                // Never echo password characters into the preview chip.
                ime.editorState.privateMode -> "\u2022".repeat(span.coerceAtMost(24))
                else -> s.text(stageSelectedText)
            },
        )
    }

    /** The touch was cancelled: what was staged is dropped and the user's selection comes back. */
    fun clearStaged() {
        val s = steps ?: return
        if (!stepsHidden && s.span > 0 && stageAnchor >= 0) {
            ime.ich.setSelection((stageAnchor - stageSelected).coerceAtLeast(0), stageAnchor)
            ime.expectAt((stageAnchor - stageSelected).coerceAtLeast(0), stageAnchor)
        }
        forgetStaged()
    }

    /**
     * The slide lifted after a step under a selecting shift: nothing is deleted, and what it marked
     * stays selected, as the highlight already shows it. Returned to nothing, the user's own
     * selection comes back, as on a cancel.
     */
    fun keepStagedSelected() {
        val s = steps ?: return
        if (stepsHidden || s.span <= 0 || stageAnchor < 0) {
            clearStaged()
            return
        }
        DecodeTrace.log { "  backspace stage kept selected chars=${s.span}" }
        forgetStaged()
    }

    private fun forgetStaged() {
        steps = null
        stepsHidden = false
        stageAnchor = -1
        stageSelected = 0
        stageSelectedText = ""
        ime.keyboardView?.setDeletePreview(null)
    }

    /** Steps staged and not returned when the slide lifted, the hidden ones included. */
    val stagedDepth: Int get() = steps?.depth ?: 0

    fun commitStaged() {
        val s = steps
        val span = if (stepsHidden) 0 else s?.span ?: 0
        val anchor = stageAnchor
        val staged = s?.text(stageSelectedText) ?: ""
        val selectedPart = if (s?.selectionStaged == true) stageSelected else 0
        val placeholder = selectedPart > 0 && stageSelectedText.startsWith(UNREADABLE)
        // No cursor restore here: the span is about to go, and collapsing the selection
        // first would make the delete flicker.
        forgetStaged()
        if (span <= 0) return
        // Whether the span holds the keyboard's own space is decided before the delete, as
        // onBackspace does: afterwards the evidence is gone.
        val deletedAutospace = ime.autospace.inserted && staged.endsWith(" ")
        val eating = if (DecodeTrace.enabled) ime.lastCommit.retypeWord ?: target else null
        if (anchor >= span) {
            // The span is highlighted by now. What goes is the editor's live selection, and
            // only when it is the staged text: a selection moved meanwhile is left alone.
            val live = ime.ich.selectedText()?.toString()
            val tail = if (placeholder) selectedPart else 0
            if (!stagedStillSelected(live, staged, tail) &&
                !stagedTailSelected(live, staged, tail, ime.ich.liveSelection()?.second, anchor)
            ) {
                // Nothing is deleted, so the highlight this slide put up must not outlive it:
                // some editors (OnePlus Notes) report another selection while still showing it.
                ime.ich.setSelection(anchor, anchor)
                ime.expectAt(anchor)
                DecodeTrace.log { "  backspace stage stale span=$span live=${live?.length} collapsed=$anchor" }
                return
            }
            if (live != null && live.length < staged.length) {
                DecodeTrace.log {
                    val head = staged.take(staged.length - live.length).map { "U+%04X".format(it.code) }
                    "  backspace stage clamped span=$span live=${live.length} kept=${head.joinToString(",")}"
                }
            }
            ime.ich.deleteLiveSelection()
            ime.selectionLedger.expectAny(SystemClock.uptimeMillis())
            ime.forgetCommitMarks()
        } else {
            ime.ich.deleteBeforeCursor(span)
            ime.expectAfter(span, 0)
        }
        if (eating != null) traceInto(eating, "slide")
        ime.commit.abandonWord()
        if (deletedAutospace) {
            ime.autospace.forget()
            DecodeTrace.log { "  autospace refuse src=slide" }
        }
        ime.updateAutoShift()
    }

    /** [tap]: a tap on the key, which may take a gesture back; a repeat or an action may not. */
    fun onKey(tap: Boolean = false) {
        if (ime.commands.consumeCtrl("backspace")) return
        // A raw field: one delete key per press, as AOSP's keyboard sends there. Nothing is read
        // back, no word or guess is in hand, and the selection is the app's to delete.
        if (ime.editorState.raw) {
            ime.ich.sendKey(RawKeys.DELETE_KEY, 0)
            DecodeTrace.log { "  backspace raw" }
            return
        }
        ime.autospace.cancel()
        if (undoAutocorrect()) return
        // Before the gesture undo, and whatever its setting: a guess goes whole, not by its last stroke.
        if (removesGuess(ime.wordState.literalGuess, ime.selectionLength())) {
            dropGuess("backspace")
            return
        }
        if (undoesGesture(tap, ime.config.backspaceUndo, ime.wordState.tentativeLength, ime.selectionLength(), ime.gestureUndo.size) &&
            undoLastGesture()
        ) {
            return
        }
        if (undoesSpacedGesture(tap, ime.config.backspaceUndo, ime.wordState.tentativeLength, ime.selectionLength(), ime.gestureUndo.committed != null) &&
            undoSpacedGesture()
        ) {
            return
        }
        val eating = if (DecodeTrace.enabled) ime.lastCommit.retypeWord ?: target else null
        // Whether this delete is aimed at the keyboard's own space, decided before the
        // deletion because afterwards the evidence is gone. Deleting the space itself makes
        // the flags describing it stale; deleting a letter says nothing about it.
        val deletedAutospace = ime.autospace.inserted && ime.ich.textBeforeCursor(1)?.toString() == " "
        // Selected text is what backspace deletes, and only the whole of it: the
        // standard editing contract, and the one case where deleting a single
        // character would destroy text the user did not point at.
        val selected = ime.selectionLength()
        val before = if (selected == 0) ime.ich.textBeforeCursor(TAP_READ_CHARS) ?: "" else ""
        val span = if (selected == 0) tapSpan(before) else 1
        val deleted = before.takeLast(span)
        if (selected > 0) {
            // The editor's live selection, never the cached offsets: a cache behind the editor
            // put this delete somewhere else in the text. An editor that cannot report its
            // selection gets the key instead, which deletes what it holds selected itself.
            val live = ime.ich.deleteLiveSelection()
            if (live == 0) ime.ich.sendKey(KeyEvent.KEYCODE_DEL, 0)
            DecodeTrace.log { "  selection delete cached=$selected live=$live" }
            ime.selectionLedger.expectAny(SystemClock.uptimeMillis())
            ime.forgetCommitMarks()
        } else {
            ime.ich.deleteBeforeCursor(span)
            ime.expectAfter(span, 0)
        }
        if (span > 1) {
            DecodeTrace.log {
                if (deleted.isBlank()) "  backspace collapsed spaces=${span + 1}" else "  backspace whole char=$span"
            }
        }
        if (eating != null) traceInto(eating, "key")
        // Editing inside a decoded word invalidates gesture tracking; the
        // remaining text becomes plain committed text, then reloads as exact
        // anchors so continued typing corrects the word instead of starting a
        // disconnected fragment.
        ime.commit.abandonWord()
        if (deletedAutospace && selected == 0) {
            ime.autospace.forget()
            DecodeTrace.log { "  autospace refuse src=backspace" }
        }
        ime.reopen.reloadWordUnderCursor(reopens = selected == 0)
        // The shift was decided for the text before this delete: a period taken back takes its
        // capital with it, or `great. ` minus two taps gives `greatEst`. Own edits skip
        // onUpdateSelection's re-read, so it is asked here.
        ime.updateAutoShift()
    }

    /**
     * What one tap takes from [before]: a run of spaces down to one with tidy spaces on,
     * otherwise the last whole character, an emoji never cut in half. At least 1, so an editor
     * that reports no text still gets its delete.
     */
    private fun tapSpan(before: CharSequence): Int {
        if (ime.config.tidySpaces) backspaceSpan(before).let { if (it > 1) return it }
        return DeleteSpan.grapheme(before).coerceAtLeast(1)
    }

    private companion object {
        // Backspace slide: how much text to fetch for word-span staging.
        const val STAGE_FETCH_CHARS = 256

        /**
         * Text read back for one tap: a run of spaces to collapse, a longer one in steps, and
         * the longest emoji, a subdivision flag at 14 chars.
         */
        const val TAP_READ_CHARS = 32

        /** Stands for a selected character the editor would not hand over, in the chip. */
        const val UNREADABLE = "\u00b7"
    }
}

/** The last autocorrect, until anything else is typed: a backspace puts the letters back. */
internal class AutocorrectUndo(val typed: String, val corrected: String, val end: Int)
