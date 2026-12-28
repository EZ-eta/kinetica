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
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.keys.heldHyphen

/**
 * The word under the cursor taken up again: reloaded as tap anchors when the cursor ends it, so typing
 * goes on and the bar offers its neighbours, or offered whole when the cursor sits inside it, with the
 * pick that replaces it. A reload at a recent commit's place reopens that commit (CommitMarks).
 */
internal class WordReopen(private val ime: KineticaIME) {

    /** Whether a resident lexicon or its tail holds [word], case aside: English `don't` with Italian active. */
    private fun isResidentWord(word: String): Boolean {
        val w = ime.lexical(word)
        return ime.residentLanguages().any { lang ->
            ime.predictorFor(lang)?.let { it.isWordIgnoringCase(w) || it.holdsInTail(w, ignoringCase = true) } == true
        }
    }

    /**
     * Whether a resident lexicon spells [word] with its hyphen, a learned word too: what [heldHyphen] asks
     * of every word run. Not [isResidentWord]: the key drops the hyphen, so there `email` answers for `e-mail`.
     */
    internal fun holdsHyphenated(word: String): Boolean {
        val w = ime.lexical(word)
        return ime.residentLanguages().any { lang -> ime.predictorFor(lang)?.holdsSpelling(w) == true }
    }

    /**
     * If the cursor now sits at the end of a word (letters immediately before
     * it, none after, no trailing delimiter), reload that word into the
     * composer as synthetic tap anchors at the key centers. Letters are
     * accent-folded onto their base keys, so an Italian "perch" continues to
     * "perché"; apostrophes are skipped (the trie search re-inserts
     * dictionary apostrophes for free).
     *
     * [reopens]: the word may be one of the last commits taken up again, by its place
     * ([CommitMarks]); a deleted selection is not one. See takeBack.
     */
    fun reloadWordUnderCursor(
        beforeTime: Long = SystemClock.uptimeMillis(),
        reopens: Boolean = true,
    ) {
        if (ime.editorState.privateMode) return
        // Peck mode has no prediction to re-seed; reloading would resurrect
        // the suggestion pipeline through the backspace path. A raw field types as peck mode.
        if (ime.config.peckMode || ime.editorState.raw) return
        val comp = ime.composer ?: return
        val g = ime.currentGeometry ?: return
        val after = ime.ich.textAfterCursor(1)
        if (after != null && after.isNotEmpty() && after[0].isLetter()) return
        val before = ime.ich.textBeforeCursor(CONTEXT_READ_CHARS) ?: return
        // What backspace left of the last commit reopens whole too, `diz-m` of `diz-me`: its letters are no
        // word, its place is the commit's, so another ending takes back what the commit taught.
        val held: (String) -> Boolean = { w ->
            holdsHyphenated(w) || reopens && leftOfCommit(ime.commitMarks, ime.cursorExpected(), ime.lexical(w))
        }
        val fragment = reloadFragment(reloadRun(before, held), ::isResidentWord, ime::joinsAtApostrophe, ime.config.apostropheStrokes)
        if (fragment.isEmpty() || fragment.length > KineticaConstants.MAX_WORD_LEN) return
        val taps = tapAnchors(fragment, g, beforeTime) ?: return
        ime.wordState.wordShift = shiftOf(fragment)
        if (ime.config.apostropheStrokes) ime.wordState.takeApostropheOf(fragment)
        ime.wordState.caseChosen = false
        ime.wordState.tentativeLength = fragment.length
        ime.wordState.tentativeWord = fragment
        ime.wordState.reloadedWord = fragment
        ime.gestureUndo.clear()
        val mark = if (reopens) ime.commitMarks.reopened(ime.cursorExpected() - fragment.length, ime.lexical(fragment)) else null
        if (mark != null) {
            // Not the previous word of its own decode, nor of the pair its commit learns.
            if (comp.reopenLastCommit(mark.word)) ime.wordState.reopenedContext = mark.word
            ime.wordState.reopenedLesson = mark.lesson?.takeIf { armsLesson(mark, fragment) }
            DecodeTrace.log { "  reopen commit word=${mark.word} left=${fragment.length} armed=${ime.wordState.reopenedLesson != null}" }
        }
        // Before seed: its decode takes the context as it stands.
        comp.followText(wordBefore(before, fragment, ime.config.apostropheStrokes, ::holdsHyphenated))
        // Whatever the timer was armed for, it is not what the composer holds now.
        ime.autospace.cancel()
        comp.seed(taps)
        // After seed, not before: the decode runs on decodeExecutor and its callback
        // cannot reach onCandidates until this method returns, so the flag is up before
        // either arm site reads it.
        ime.wordState.seededWithoutTokens = true
        // In the same message as the abandon that emptied the bar, so no frame draws the
        // shortcut row between the delete and the decode.
        ime.barContents.updateBarWordPending()
    }

    /** The next word's decode follows the word before the cursor. With a word in hand, its reload has asked already. */
    fun followText() {
        if (ime.editorState.privateMode || ime.editorState.raw) return
        val comp = ime.composer ?: return
        if (ime.wordState.tentativeLength > 0 || comp.hasPendingWord) return
        val before = ime.ich.textBeforeCursor(CONTEXT_READ_CHARS) ?: return
        val was = comp.contextSnapshot()
        comp.followText(wordBefore(before, "", ime.config.apostropheStrokes, ::holdsHyphenated))
        val now = comp.contextSnapshot()
        if (now != was) DecodeTrace.log { "  context follows text was=${was.lastOrNull() ?: "-"} now=${now.lastOrNull() ?: "-"}" }
    }

    /**
     * Fills the bar for the word the cursor is parked inside, as the end-of-word reload does,
     * without reopening it. The word is seeded as taps, so the alternatives are its spelling
     * neighbours, through the ordinary candidates path.
     *
     * True when the cursor was inside a word at all, offered or not, so the caller never
     * reloads the half before the cursor.
     */
    fun offerMidWord(): Boolean {
        val read = KineticaConstants.MAX_WORD_LEN + 1
        val before = ime.ich.textBeforeCursor(read) ?: return false
        val after = ime.ich.textAfterCursor(read) ?: return false
        if (!cursorInsideWord(before, after, ime.config.apostropheStrokes, ::holdsHyphenated)) return false
        if (ime.editorState.privateMode || ime.config.peckMode || ime.editorState.raw) return true
        val comp = ime.composer ?: return true
        val g = ime.currentGeometry ?: return true
        val around = wordAroundCursor(before, after, KineticaConstants.MAX_WORD_LEN, ime.config.apostropheStrokes, ::holdsHyphenated) ?: return true
        // An elision is offered as tapping wrote it, the piece after its apostrophe, as the reload
        // reopens it: whole, `l'altro` would seed `laltro`.
        val word = midWordPiece(around, ::isResidentWord, ime::joinsAtApostrophe, ime.config.apostropheStrokes) ?: return true
        val whole = word.head + word.tail
        val taps = tapAnchors(whole, g, SystemClock.uptimeMillis()) ?: return true
        ime.wordState.wordShift = shiftOf(whole)
        if (ime.config.apostropheStrokes) ime.wordState.takeApostropheOf(whole)
        ime.wordState.caseChosen = false
        ime.wordState.midWordOffer = word
        // A word this keyboard wrote here offers what its bar had then.
        ime.wordState.midWordHistory = ime.commitHistory.at(ime.selStart - word.head.length, whole)
        ime.autospace.cancel()
        DecodeTrace.log {
            "  midword offer head=${word.head} tail=${word.tail} from=${if (ime.wordState.midWordHistory != null) "history" else "letters"}"
        }
        // The decode follows the word before this one, not the commits made since, which can
        // include the word itself.
        comp.reset()
        ime.gestureUndo.clear()
        wordBefore(before, word.head, ime.config.apostropheStrokes, ::holdsHyphenated)?.let { comp.anchorContext(it) }
        comp.seed(taps)
        ime.wordState.seededWithoutTokens = true
        ime.barContents.updateBarWordPending()
        return true
    }

    /**
     * Puts [word] in place of the whole word the offer was made for, and the cursor after it.
     * Both halves are read again first: a pick against text that changed is refused, never
     * guessed.
     */
    fun pickMidWord(offer: WordAround, word: String) {
        val read = KineticaConstants.MAX_WORD_LEN + 1
        val before = ime.ich.textBeforeCursor(read) ?: ""
        val after = ime.ich.textAfterCursor(read) ?: ""
        val old = offer.head + offer.tail
        val history = ime.wordState.midWordHistory
        ime.commit.abandonWord()
        if (!midWordStillThere(before, after, offer, ::isResidentWord, ime::joinsAtApostrophe, ime.config.apostropheStrokes, ::holdsHyphenated)) {
            DecodeTrace.log { "  midword refused word=$word old=$old" }
            return
        }
        DecodeTrace.log { "  midword pick word=$word old=$old" }
        val start = ime.cursorExpected() - offer.head.length
        if (!ime.commitHistory.replaced(start, old, word)) ime.commitHistory.onEdit(start + old.length, old.length, word.length)
        ime.forgetCommitMarks()
        ime.ich.replaceAroundCursor(offer.head.length, offer.tail.length, word, "")
        ime.expectAfter(offer.head.length, word.length, rewritesWord = true)
        // The next word follows the one picked.
        ime.composer?.anchorContext(ime.lexical(word))
        // Learned as a pick is, the old word left alone: nothing says this keyboard wrote it.
        if (!word.equals(old, ignoreCase = true)) {
            val from = history?.languages?.get(word.lowercase()) ?: ime.languageOf(word)
            ime.learner.learnWord(word, lang = ime.filedLanguage(word, from))
        }
        ime.updateAutoShift()
        ime.barContents.refreshPredictions()
    }
}
