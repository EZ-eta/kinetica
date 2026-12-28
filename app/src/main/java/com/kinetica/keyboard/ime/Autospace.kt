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

/**
 * The automatic space after a word: its timer, the flags that describe the space once written,
 * and the retract that takes it back when the word was not over.
 *
 * The stale-buffer timeout lives here too: it shares the timer's cancel, so every path that drops a
 * pending space drops it as well.
 */
internal class Autospace(private val ime: KineticaIME) {

    // True while the space directly before the cursor is one autospace put there,
    // not one the user typed. Only an automatic space is taken back by punctuation:
    // a deliberate space before a dash is the user's own and stays.
    var inserted = false

    // A buffer whose decode came back empty is closed after a pause instead of
    // being left open. See staleBufferRunnable.
    private var stalePending = false
    private val staleBufferRunnable = Runnable {
        stalePending = false
        ime.latency?.let {
            it.staleFired(System.nanoTime())
            it.nextVia = BufferLatency.VIA_STALE
        }
        try {
            when (staleStep(ime.wordState.literalGuess != null, ime.wordState.lastCandidates.isNotEmpty())) {
                // The guess stays the word in hand, for a space to keep; the next gesture replaces it.
                StaleStep.OPEN -> {
                    ime.wordState.guessOpen = true
                    DecodeTrace.log { "  literal guess open" }
                }
                StaleStep.KEEP_BAR -> ime.commit.closeBufferKeepBar()
                StaleStep.ABANDON -> ime.commit.abandonWord()
            }
        } finally {
            ime.latency?.nextVia = null
        }
    }

    // True while the space before the cursor is an autospace that followed a tapped word.
    // Only that kind is provisional: a swipe's space follows a finished gesture, so a letter
    // after it starts a new word.
    var fromTaps = false
    // The space before the cursor was moved past a mark (spaceFollowsMark): one space tap takes
    // it, tidy spaces or not, so a habit of tapping a space after `.` still gives one.
    var afterMark = false
    // Where a word held its space against a closing quote or bracket, or -1; the space goes
    // in before the next word if it starts there. The kind of word held and when, for the gate.
    private var heldAt = -1
    private var heldFromTaps = false
    private var heldWhen = 0L
    // The key down that cut a swiped word's waiting space short; read by the mark it typed.
    private var cutAtKeyDown = false
    private var writtenAt = 0L
    // The shift press that stopped that space's retract clock, or -1; see stopRetractClockAtShift.
    private var shiftAt = -1L

    private var pending = false
    private val timer = Runnable {
        // A word this wake commits is the automatic space's: its time from the lift is a latency.
        ime.latency?.let {
            it.autospaceFired(System.nanoTime())
            it.nextVia = BufferLatency.VIA_AUTO
        }
        try {
            wake()
        } finally {
            ime.latency?.nextVia = null
        }
    }

    private fun wake() {
        pending = false
        ime.suggestionBar?.clearAutospaceTimer()
        val comp = ime.composer
        val hasSwipe = comp?.hasSwipeToken() == true
        // The text preceding the word being written, i.e. the word's own letters dropped
        // off the end of what the editor holds. Read once: both questions below are about
        // its last character.
        val wokeJoiner =
            ime.ich.textBeforeCursor(ime.wordState.tentativeLength + 1)?.dropLast(ime.wordState.tentativeLength) ?: ""
        val taps = autospacesTappedWord(
            enabled = ime.config.autospaceTappedWords,
            hasSwipeToken = hasSwipe,
            literal = ime.wordState.lastLiteral,
            literalIsWord = typedWordInAnyList(ime.residents.lists(), ime.wordState.lastLiteral),
            literalIsStandaloneLetter = standaloneLetter(ime.wordState.lastLiteral),
            addressField = ime.editorState.addressField,
            // Re-read when the timer fires, not at scheduling: this site inserts the space,
            // and the text can have moved since.
            joinedToWhatPrecedes = joinsPrecedingToken(wokeJoiner),
            joinedTokenIsWord = joinedTokenIsWord(),
            joinedByApostrophe = joinedByApostrophe(wokeJoiner),
            carriesNoToken = ime.wordState.seededWithoutTokens,
        )
        val swipes = autospacesSwipedWord(
            hasSwipeToken = hasSwipe,
            addressField = ime.editorState.addressField,
            carriesNoToken = ime.wordState.seededWithoutTokens,
        )
        DecodeTrace.log {
            "  autospace wake lit=${ime.wordState.lastLiteral} pending=${comp?.hasPendingWord} " +
                "taps=$taps swipes=$swipes"
        }
        if (comp?.hasPendingWord == true && (swipes || taps)) {
            // Read before the word is finalized, which can rewrite it but never what follows.
            val after = if (ime.config.tidySpaces) ime.ich.textAfterCursor(2) else null
            if (!autospaceWanted(ime.config.tidySpaces, after, ime.config.noSpaceBefore)) {
                // The word still ends; the editor already has what should follow it.
                if (ime.commit.finalizePendingWord()) {
                    DecodeTrace.log { "  autospace held before=${after?.firstOrNull()?.code}" }
                    noteHeld(after, fromTaps = !hasSwipe)
                    ime.updateAutoShift()
                    ime.barContents.refreshPredictions()
                }
                return
            }
            // Read before the commit clears them: one backspace tap can still take the last gesture
            // back, and the space with it.
            val gestures = ime.gestureUndo.snapshot()
            val tokens = comp.tokensSnapshot()
            if (ime.commit.finalizePendingWord()) {
                ime.commitMarks.spaceAt(ime.cursorExpected())
                ime.commitTracked(" ")
                inserted = true
                // Recorded after commitTracked, which clears the flag it sets.
                fromTaps = taps
                writtenAt = SystemClock.uptimeMillis()
                shiftAt = -1L
                val word = ime.lastCommit.retypeWord
                if (ime.config.backspaceUndo && word != null && gestures.isNotEmpty()) {
                    ime.gestureUndo.keep(GestureUndo.Committed(word, ime.cursorExpected(), tokens, gestures))
                }
                DecodeTrace.log { "  autospace fire" }
                ime.updateAutoShift()
                ime.barContents.refreshPredictions()
            }
        }
    }

    /**
     * Ends a buffer that decodes to nothing, once the user has paused.
     *
     * An empty decode cancels the autospace and cannot re-arm it, so without this the next
     * gesture appends to a dead buffer and fails too: 41% of captured empty decodes contain a
     * pause over 600 ms, against 2% of working ones.
     *
     * Nothing is committed or learned; this clears the composer so the next gesture starts a
     * word. A bar that still has candidates keeps them: see [CommitPath.closeBufferKeepBar]. A
     * guess on screen stays in hand instead, open to the next gesture ([staleStep]).
     *
     * The pause ends it, not the emptiness: a long word typed in pieces decodes to nothing in
     * between. Working decodes have a median inter-token gap of 0 ms and a p90 of 415 ms, so
     * twice the autospace delay (600 ms by default) sits above continuations and below retries.
     */
    fun scheduleStaleTimeout() {
        if (ime.editorState.privateMode || ime.editorState.raw || ime.config.wordEndsOnSpace) return
        cancelStaleTimeout()
        stalePending = true
        // Follows the swipe delay: the buffer this ends is a swipe buffer.
        ime.mainHandler.postDelayed(staleBufferRunnable, staleTimeoutMs(ime.config.autospaceDelayMs))
        ime.latency?.staleArmed(System.nanoTime())
    }

    private fun cancelStaleTimeout() {
        if (stalePending) {
            ime.mainHandler.removeCallbacks(staleBufferRunnable)
            stalePending = false
        }
    }

    /**
     * Whether [base] plus [next] could still become a word, asked of the whole run and then
     * of the tail after its last apostrophe.
     *
     * The tail makes an elision retractable: `dell'ann` earns a space because `ann` is an
     * entry, and the `o` that follows must take it back, but the wordlists hold no elided
     * forms, so only `anno` answers yes. The whole run is asked first and wins, so `don't`
     * and `it's` keep their retraction.
     */
    private fun fuseIsLivePrefix(base: String, next: Char): Boolean {
        val p = ime.residents.predictor ?: return false
        if (base.isEmpty()) return false
        if (p.isLivePrefix(base + next)) return true
        val tail = tailAfterLastApostrophe(base)
        return tail.isNotEmpty() && p.isLivePrefix(tail + next)
    }

    /** Whether [literal] is one letter that is a word by itself in the active language or the one the spacebar names. */
    private fun standaloneLetter(literal: String): Boolean =
        typedLoneLetter(literal, ime.config.language, ime.followCue.label(ime.config.language))

    /**
     * Whether the whole editor token this word belongs to is a word, which lets `don't`
     * autospace although the composer only saw `t`. `isWord` folds accents and checks
     * spellings, so `perche` does not pass as `perché`.
     */
    private fun joinedTokenIsWord(): Boolean {
        val lists = ime.residents.lists()
        if (lists.isEmpty()) return false
        val before = ime.ich.textBeforeCursor(2 * KineticaConstants.MAX_WORD_LEN) ?: return false
        val token = ime.lexical(joinedTokenForAutospace(before))
        return token.isNotEmpty() && lists.any { it.isWord(token) }
    }

    /** The shift press that stopped the retract clock, spent by the gesture that reads it. */
    fun takeShiftAt(): Long {
        val at = shiftAt
        shiftAt = -1L
        return at
    }

    /**
     * Takes the space back before [letter], typed at [tStart], when [retractsAutospace] says the
     * tapped word before it was not over. [shiftPressAt] is a shift press since the space, or -1;
     * after one, a learned camel-case word decides, within [shiftRetractMs].
     */
    fun retractBeforeLetter(letter: Char, tStart: Long, shiftPressAt: Long) =
        retractBefore(tStart, shiftPressAt, letterRejoins(letter))

    /**
     * Whether a word typed before [letter] is rejoined by it, asked of the dictionary, not the
     * clock. Read from the editor, not lastLiteral, so it agrees with what reloadWordUnderCursor
     * puts back. After a shift press, of the learned spellings instead.
     */
    private fun letterRejoins(letter: Char): (String, Boolean) -> Boolean = { fusedBase, shifted ->
        if (shifted) {
            learnedCamelPrefix(fusedBase, ime.shift.apply(letter), learnedDisplays())
        } else {
            fuseIsLivePrefix(fusedBase, letter)
        }
    }

    /** Records a word's space held by a closer after the cursor ([holdWaitsForNextWord]). */
    fun noteHeld(after: CharSequence?, fromTaps: Boolean) {
        if (!holdWaitsForNextWord(after)) {
            heldAt = -1
            return
        }
        heldAt = ime.cursorExpected()
        heldFromTaps = fromTaps
        heldWhen = SystemClock.uptimeMillis()
        DecodeTrace.log { "  autospace held closer at=$heldAt taps=$fromTaps" }
    }

    /** The held space no longer waits: other text was written, the field changed or the user moved. */
    fun forgetHeld() {
        heldAt = -1
    }

    /**
     * Before the first gesture of a word: the space a closer held goes in when the word starts right
     * after the held one ([spacesAfterHold]). [letter] is a tap's letter, null for a swipe. One try:
     * the mark is spent whatever the answer.
     */
    fun spaceAfterHold(letter: Char?, tStart: Long, shiftPressAt: Long) {
        val at = heldAt
        if (at < 0) return
        heldAt = -1
        if (ime.wordState.tentativeLength != 0 || ime.composer?.hasPendingWord == true) return
        val atCursor = at == ime.cursorExpected()
        val before = if (atCursor) ime.ich.textBeforeCursor(KineticaConstants.MAX_WORD_LEN) ?: "" else ""
        val after = if (atCursor) ime.ich.textAfterCursor(1) else null
        var why = if (letter == null) "swipe" else if (heldFromTaps) null else "word"
        val spaces = spacesAfterHold(
            atHeldCursor = atCursor,
            wordBefore = before.lastOrNull()?.isLetterOrDigit() == true,
            closerAfter = holdWaitsForNextWord(after),
            swipe = letter == null,
            heldFromTaps = heldFromTaps,
        ) {
            val run = trailingLetterRun(before, curly = ime.config.apostropheStrokes, held = ime.reopen::holdsHyphenated)
            retractGate(run, heldWhen, tStart, shiftPressAt, fromTappedWord = true, letterRejoins(letter!!))
                .why.also { why = it ?: "rejoins" }
        }
        DecodeTrace.log { "  autospace after hold space=$spaces why=$why" }
        if (!spaces) return
        ime.commitMarks.spaceAt(ime.cursorExpected())
        ime.commitTracked(" ")
    }

    /**
     * The same before a tapped apostrophe, at [tStart], when the tapped word before the space would join
     * it ([KineticaIME.joinsAtApostrophe]): `I`, a pause, `'` still writes `I'`. No shift reading.
     */
    fun retractBeforeApostrophe(tStart: Long) =
        retractBefore(tStart, -1L) { fusedBase, _ -> ime.joinsAtApostrophe(fusedBase) }

    /** The retract gate's answer ([retractRefusal]) and what it read, for the trace. */
    private class RetractGate(
        val why: String?,
        val elapsed: Long,
        val window: Long,
        val prefix: Boolean,
        val held: Boolean,
        val shifted: Boolean,
    )

    /**
     * The retract gate for a space written, or held, at [since] after [fusedBase]: shared by the
     * retract and by the space a closer held ([spaceAfterHold]), so the two never disagree.
     */
    private fun retractGate(
        fusedBase: String,
        since: Long,
        tStart: Long,
        shiftPressAt: Long,
        fromTappedWord: Boolean,
        rejoins: (String, Boolean) -> Boolean,
    ): RetractGate {
        val shifted = shiftPressAt >= 0
        val elapsed = retractClockMs(SystemClock.uptimeMillis(), since, shiftPressAt)
        val window = if (shifted) shiftRetractMs(ime.config.autospaceRetractMs) else ime.config.autospaceRetractMs
        val prefix = rejoins(fusedBase, shifted)
        val held = ime.engine.swipeHeldSince(tStart)
        val why = retractRefusal(
            fromTappedWord = fromTappedWord,
            tentativeLength = ime.wordState.tentativeLength,
            elapsedMs = elapsed,
            windowMs = window,
            fusedIsPrefix = prefix,
            swipeStartedFirst = held,
            shifted = shifted,
        )
        return RetractGate(why, elapsed, window, prefix, held, shifted)
    }

    private fun retractBefore(tStart: Long, shiftPressAt: Long, rejoins: (String, Boolean) -> Boolean) {
        val fusedBase = wordBeforeAutospace(
            ime.ich.textBeforeCursor(KineticaConstants.MAX_WORD_LEN + 2) ?: "",
            ime.config.apostropheStrokes,
            ime.reopen::holdsHyphenated,
        )
        val gate = retractGate(fusedBase, writtenAt, tStart, shiftPressAt, fromTaps && inserted, rejoins)
        if (gate.why == null) {
            // The letter that caused this: the reopened word must land before it.
            retract(tStart)
        } else if (fromTaps && inserted && ime.wordState.tentativeLength == 0) {
            // Once per kept space: the letter committed next clears the flags. With a shift
            // press, elapsed runs to the press.
            DecodeTrace.log {
                "  autospace keep why=${gate.why} elapsed=${gate.elapsed} window=${gate.window} " +
                    "prefix=${gate.prefix} held=${gate.held} shift=${gate.shifted}"
            }
        }
    }

    /** Every learned spelling in the resident languages, any votes: what a camel-case capital can rejoin. */
    private fun learnedDisplays(): List<String> =
        ime.residents.languages(ime.config.language).flatMap { lang -> ime.casesFor(lang).values.map { it.display } }

    /**
     * After a decode of an all-tap word, whose [literal] the editor already holds.
     *
     * Every tapped letter looks like the middle of a longer word, so an all-tap word
     * gets a timer only behind its own setting and only when its letters spell a
     * dictionary word. See autospacesTappedWord for the cost and why the space is
     * retractable.
     */
    fun armForTappedWord(literal: String) {
        val joiner =
            ime.ich.textBeforeCursor(ime.wordState.tentativeLength + 1)?.dropLast(ime.wordState.tentativeLength) ?: ""
        if (autospacesTappedWord(
                enabled = ime.config.autospaceTappedWords,
                hasSwipeToken = false,
                literal = literal,
                literalIsWord = typedWordInAnyList(ime.residents.lists(), literal),
                literalIsStandaloneLetter = standaloneLetter(literal),
                addressField = ime.editorState.addressField,
                // The word's own letters are already committed, so the character
                // before it sits one further back than the word itself.
                joinedToWhatPrecedes = joinsPrecedingToken(joiner),
                joinedTokenIsWord = joinedTokenIsWord(),
                joinedByApostrophe = joinedByApostrophe(joiner),
                carriesNoToken = ime.wordState.seededWithoutTokens,
            ) && !ime.engine.hasActivePointers()
        ) {
            schedule()
        }
    }

    /**
     * After a decode of a swiped word that put its lead in the editor.
     *
     * Autospace arms only once both thumbs are up; any new touch
     * cancels it via onKeyPressFeedback. What else arms it is
     * autospacesSwipedWord's decision, read here and again at the wake.
     */
    fun armForSwipedWord() {
        if (!ime.engine.hasActivePointers() &&
            autospacesSwipedWord(
                hasSwipeToken = true,
                addressField = ime.editorState.addressField,
                carriesNoToken = ime.wordState.seededWithoutTokens,
            )
        ) {
            schedule()
        }
    }

    /**
     * Arms the automatic space, on the delay belonging to the kind of word in hand.
     *
     * Swipe and tap delays are separate because their mid-word silences differ: the gap
     * between tokens runs to p99 878 ms while swiping against 569 ms while tapping. Both
     * default to 300 ms, since the middles barely differ; the sliders let a thumb find the rest.
     */
    private fun schedule() {
        if (!ime.config.autospace || ime.editorState.privateMode || ime.editorState.raw || ime.config.wordEndsOnSpace) {
            // Traced so a capture can say why no space came.
            DecodeTrace.log {
                "  autospace off autospace=${ime.config.autospace} wordEnds=${ime.config.wordEndsOnSpace} " +
                    "private=${ime.editorState.privateMode} raw=${ime.editorState.raw}"
            }
            return
        }
        cancel()
        pending = true
        val swipe = ime.composer?.hasSwipeToken() == true
        val letter = !swipe && ime.wordState.lastLiteral.length == 1
        val delay = when {
            swipe -> ime.config.autospaceDelayMs
            letter -> ime.config.autospaceSingleLetterDelayMs
            else -> ime.config.autospaceTapDelayMs
        }
        val kind = if (swipe) "swipe" else if (letter) "letter" else "tap"
        val now = SystemClock.uptimeMillis()
        val wait = autospaceWait(delay, ime.composer?.lastTokenEnd ?: -1L, now)
        DecodeTrace.log { "  autospace arm kind=$kind delay=$delay wait=$wait lit=${ime.wordState.lastLiteral}" }
        ime.latency?.autospaceArmed(delay, wait, System.nanoTime())
        ime.mainHandler.postDelayed(timer, wait)
        if (ime.config.autospaceTimer) ime.suggestionBar?.showAutospaceTimer(now - (delay - wait), delay)
    }

    /**
     * A shift press while a tapped word's automatic space can still be taken back: in camel case
     * the capital is the word's next letter, and the press alone outlasted the window. Only the
     * space in place: a press before it lands cancels the timer at key-down, so the word goes on.
     * Traced every time, so a capture shows how long the press took.
     */
    fun stopRetractClockAtShift() {
        if (!inserted || !fromTaps) return
        val now = SystemClock.uptimeMillis()
        DecodeTrace.log { "  autospace clock src=shift elapsed=${now - writtenAt} first=${shiftAt < 0}" }
        if (shiftAt < 0) shiftAt = now
    }

    /** [cancel] at a key's touch-down, remembering whether a swiped word's space was waiting. */
    fun cancelAtKeyDown() {
        cutAtKeyDown = pending && swipeWouldSpace()
        cancel()
    }

    /**
     * Whether the word before a mark had the keyboard's space: written after a swipe or a pick,
     * or cut short by this key's touch-down. Read once, before [eatBefore] clears the flags.
     */
    fun ownsSpace(): Boolean {
        val owned = (inserted && !fromTaps) || cutAtKeyDown
        cutAtKeyDown = false
        return owned
    }

    /** The timer's own swipe question, asked of the word in hand. */
    private fun swipeWouldSpace(): Boolean {
        val comp = ime.composer ?: return false
        return comp.hasPendingWord && autospacesSwipedWord(
            hasSwipeToken = comp.hasSwipeToken(),
            addressField = ime.editorState.addressField,
            carriesNoToken = ime.wordState.seededWithoutTokens,
        )
    }

    fun cancel() {
        cancelStaleTimeout()
        if (pending) {
            ime.mainHandler.removeCallbacks(timer)
            pending = false
        }
        ime.suggestionBar?.clearAutospaceTimer()
    }

    /**
     * Removes an automatically inserted space when [text] is punctuation that hugs the word
     * before it. No-op for a space the user typed, and once anything else has been committed:
     * every other path through commitTracked clears the flag.
     */
    fun eatBefore(text: String) {
        if (!inserted || !hugsPreviousWord(text, ime.config.noSpaceBefore)) return
        if (ime.ich.textBeforeCursor(1)?.toString() != " ") return
        ime.ich.deleteBeforeCursor(1)
        ime.expectAfter(1, 0)
        inserted = false
        fromTaps = false
        afterMark = false
        // Punctuation against the word says it was over.
        ime.commitMarks.unspaceAt(ime.cursorExpected())
        DecodeTrace.log { "  autospace eat punct=$text" }
    }

    /**
     * Removes an automatic space that followed a tapped word, and reopens that word.
     *
     * The edit [eatBefore] makes for punctuation, then [WordReopen.reloadWordUnderCursor]
     * re-seeds the word from the editor, as after a deleted space. So `car`, pause, space,
     * `pet` reaches the composer as one word, as tap anchors like the taps that wrote it.
     */
    fun retract(beforeTime: Long) {
        if (ime.ich.textBeforeCursor(1)?.toString() != " ") return
        ime.ich.deleteBeforeCursor(1)
        ime.expectAfter(1, 0)
        inserted = false
        fromTaps = false
        DecodeTrace.log { "  autospace retract" }
        ime.reopen.reloadWordUnderCursor(beforeTime)
    }

    /**
     * Forgets the automatic space this keyboard put before the cursor, because a backspace
     * or a slide has just deleted it.
     *
     * Only the two flags that describe that space. Nothing records what the user meant by
     * deleting it: such a flag outlives its word and silences correct spaces on later ones.
     */
    fun forget() {
        inserted = false
        fromTaps = false
        afterMark = false
    }

    /** Whether tapped [literal] is a word in [p]'s list or, read the same way, its tail. */
    /**
     * The [eatBefore] edit with no punctuation to judge, for the spaceless zone.
     *
     * Separate because the reasons differ: punctuation eats a space it would look wrong
     * beside, and this eats one the user has just asked not to have.
     */
    fun eatSpaceless() {
        if (!inserted) return
        if (ime.ich.textBeforeCursor(1)?.toString() != " ") return
        ime.ich.deleteBeforeCursor(1)
        ime.expectAfter(1, 0)
        inserted = false
        fromTaps = false
        ime.commitMarks.unspaceAt(ime.cursorExpected())
        DecodeTrace.log { "  autospace eat spaceless" }
    }
}
