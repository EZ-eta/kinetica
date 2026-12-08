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

import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.engine.TapCalibration.LabelledTap
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.settings.CalibrationRecord

/**
 * A tap calibration run between its screen and the keyboard: the card, the word due, the taps
 * labelled so far. The screen and the keyboard share the app's process and main thread, as
 * `GhostPath` does, so a plain holder is enough. Pure: the run's rules are read on the JVM.
 */
object CalibrationSession {

    /** Three pangrams, every letter at least three times: the S8 card (`zzcal`). */
    val CARD: List<String> = (
        "the quick brown fox jumps over the lazy dog pack my box with five dozen liquor jugs " +
            "sphinx of black quartz judge my vow"
        ).split(" ")

    /** The card typed twice: the fit on one pass is read on the other, and the reverse. */
    const val PASSES = 2

    val total: Int get() = CARD.size * PASSES

    /** What the keyboard made of one word typed in the calibration field. */
    sealed class Outcome {
        class Accepted(val index: Int, val leftTaps: Int, val rightTaps: Int) : Outcome()
        class Refused(val index: Int, val refusal: TapCalibration.Refusal, val taps: Int, val letters: Int) : Outcome()

        /** The board changed under the run: it starts again on the new one. */
        object Restarted : Outcome()

        /** A word that is not the one due, from a field the screen has moved past. */
        object Stale : Outcome()
        class Done(val record: CalibrationRecord) : Outcome()
    }

    fun interface Listener {
        fun onOutcome(outcome: Outcome)
    }

    /** The screen, while it is open. */
    var listener: Listener? = null

    /** The word due, counted over both passes. */
    var index = 0
        private set
    var leftTaps = 0
        private set
    var rightTaps = 0
        private set
    private val taps = ArrayList<LabelledTap>()
    private var board: TapCalibration.Board? = null

    /** The run's labelled taps so far, each in its pass's group. */
    internal val labelled: List<LabelledTap> get() = taps

    fun begin() {
        index = 0
        leftTaps = 0
        rightTaps = 0
        taps.clear()
        board = null
    }

    /** The word to tap next, or null once the run is done. */
    val due: String? get() = if (index < total) CARD[index % CARD.size] else null

    /** The pass the word due belongs to: each pass is one half of the check. */
    val pass: Int get() = index / CARD.size

    /**
     * [word]'s taps, as the keyboard saw them in the calibration field, on [g] at [keyWidthDp]:
     * labelled and kept, or refused with the reason. The last word ends the run with its record.
     */
    fun wordTyped(word: String, tokens: List<InputToken>, g: KeyboardGeometry, keyWidthDp: Float, now: Long): Outcome {
        if (word != due) return Outcome.Stale
        val b = board
        if (b != null && !b.matches(g, keyWidthDp)) {
            begin()
            return Outcome.Restarted
        }
        val labelled = TapCalibration.label(word, tokens, g, pass, slides = true)
        val mine = labelled.taps ?: return Outcome.Refused(index, labelled.refusal!!, labelled.tapCount, labelled.letters)
        if (b == null) board = TapCalibration.Board.of(g, keyWidthDp)
        taps += mine
        leftTaps += mine.count { it.stream == StreamId.LEFT }
        rightTaps += mine.count { it.stream == StreamId.RIGHT }
        index++
        if (index < total) return Outcome.Accepted(index - 1, leftTaps, rightTaps)
        return Outcome.Done(result(g, now))
    }

    /**
     * Each pass read by the other's fit, the fit on both, and whether it applies: more taps on
     * their letter than raw, losses allowed and kept in the record.
     */
    private fun result(g: KeyboardGeometry, now: Long): CalibrationRecord {
        val check = TapCalibration.heldOut(taps, g)
        val fit = TapCalibration.fit(taps, g)
        val left = TapCalibration.thumbMean(taps, StreamId.LEFT, g) ?: floatArrayOf(0f, 0f)
        val right = TapCalibration.thumbMean(taps, StreamId.RIGHT, g) ?: floatArrayOf(0f, 0f)
        val run = CalibrationRecord.Run(
            check.taps, check.rawHits, check.fitHits, check.lost, check.gained, leftTaps, rightTaps,
            left[0], left[1], right[0], right[1],
        )
        val state = if (check.netGain) CalibrationRecord.State.APPLIED else CalibrationRecord.State.NO_GAIN
        return CalibrationRecord(state, now, board!!, fit, run, TapCalibration.Tally())
    }
}
