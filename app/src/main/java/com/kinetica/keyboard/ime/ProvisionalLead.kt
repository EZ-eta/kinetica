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
import com.kinetica.keyboard.engine.models.WordCandidate

/**
 * Words before the lift, under its switch: while a stroke is down the buffer is read as if lifted now, every
 * [KineticaConstants.PROVISIONAL_TICK_MS], and the bar shows that list. Nothing is written, armed or learned
 * until the lift; a bar pick made meanwhile lifts the stroke where it is, then picks.
 */
internal class ProvisionalLead(private val ime: KineticaIME) {

    /** The bar holds a provisional list, not the last lift's. Main thread, as every member. */
    var shown = false
        private set

    private var ticking = false
    private var lastSamples = -1
    private var barBefore: List<WordCandidate>? = null

    private val tick = Runnable { onTick() }

    /** A stroke entered a key: start reading it, once. */
    fun onStrokeMoved() {
        if (ticking || !runs()) return
        ticking = true
        ime.mainHandler.post(tick)
    }

    private fun onTick() {
        ticking = false
        val comp = ime.composer
        val strokes = ime.engine.provisionalStrokes()
        if (comp == null || !runs() || strokes.isEmpty()) {
            stop()
            return
        }
        // A stroke at rest reads as it did: no decode is spent on the same samples twice.
        val samples = ime.engine.sampleTotal()
        if (samples != lastSamples) {
            lastSamples = samples
            comp.provisional(strokes)
        }
        ticking = true
        ime.mainHandler.postDelayed(tick, KineticaConstants.PROVISIONAL_TICK_MS)
    }

    /** A list for the strokes still down: the bar takes it while they are. */
    fun onList(candidates: List<WordCandidate>) {
        if (!runs() || !ime.engine.strokeDown()) return
        if (!shown) barBefore = ime.wordState.lastCandidates
        shown = true
        val blocked = ime.residents.blockedSpellings
        val list = if (blocked.isEmpty()) candidates else candidates.filter { it.word.lowercase() !in blocked }
        putList(list)
        ime.barContents.pushSuggestions()
        DecodeTrace.log { "  provisional lead=${list.firstOrNull()?.word ?: "-"} n=${list.size}" }
    }

    /** A stroke lifted: its own decode takes the bar from here, so the provisional list stays until then. */
    fun onLift() {
        halt()
        shown = false
        barBefore = null
    }

    /** The lift's list arrived, or the word it belonged to is gone: there is nothing to put back. */
    fun onLiftShown() {
        shown = false
        barBefore = null
    }

    /**
     * A space or a mark tapped while a stroke is down ends the word its lifts wrote: the commit reads that
     * word's own list, not the unfinished stroke's, for its alternatives and its language.
     */
    fun settle() {
        if (!shown) return
        barBefore?.let(::putList)
        onLiftShown()
    }

    private fun putList(list: List<WordCandidate>) {
        ime.wordState.lastCandidates = list
        ime.wordState.candidateLanguages = provenanceOf(list)
    }

    /**
     * A bar pick: with a provisional list up and a stroke down, the stroke is lifted where it is, so the
     * word picked ends it. The thumb's own lift then does nothing.
     */
    fun liftForPick(word: String) {
        if (!shown) return
        if (ime.keyboardView?.liftStrokesNow(SystemClock.uptimeMillis()) != true) return
        DecodeTrace.log { "  provisional pick word=$word" }
        // The bar showed this word, not the next-word offers it held before the stroke began.
        ime.barContents.barPredictions = emptyList()
    }

    /** The strokes went away with no lift (cancelled), or the field or switch changed: the bar goes back. */
    fun stop() {
        halt()
        ime.composer?.endProvisional()
        if (!shown) return
        shown = false
        barBefore?.let { before ->
            putList(before)
            if (!ime.editorState.privateMode) ime.barContents.pushSuggestions()
        }
        barBefore = null
    }

    private fun halt() {
        ime.mainHandler.removeCallbacks(tick)
        ticking = false
        lastSamples = -1
    }

    private fun runs(): Boolean = provisionalRuns(
        on = ime.config.barProvisional,
        privateField = ime.editorState.privateMode,
        raw = ime.editorState.raw,
        peck = ime.config.peckMode,
        search = ime.emojiSearch.active,
        calibrating = ime.editorState.calibrationWord != null,
        guessOpen = ime.wordState.guessOpen,
    )
}

/**
 * Whether a stroke is read before its lift: under the switch, in a field that shows suggestions and decodes
 * strokes. A private field shows none; raw fields and peck mode write taps only; the emoji search and the
 * calibration run read the word their own way. An open guess is replaced at the lift, so a list read before it
 * would join the guess's strokes to the new one.
 */
internal fun provisionalRuns(
    on: Boolean,
    privateField: Boolean,
    raw: Boolean,
    peck: Boolean,
    search: Boolean,
    calibrating: Boolean,
    guessOpen: Boolean,
): Boolean = on && !privateField && !raw && !peck && !search && !calibrating && !guessOpen
