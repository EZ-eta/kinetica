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

import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.settings.CalibrationRecord
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.ScreenOrientation
import com.kinetica.keyboard.settings.TapCalibrationStore
import java.util.Locale

/**
 * The tap calibration on the keyboard's side: which fit the engine reads taps through, and the
 * run typed in the calibration screen's field. A fit is read only on the board and posture it was
 * made on, with the switch on, outside the calibration field itself.
 */
internal class TapCalibrator(private val ime: KineticaIME) {

    private val store by lazy { TapCalibrationStore(ime) }

    // The calibration field's taps since its word began.
    private val runTokens = ArrayList<InputToken>()

    // What the last apply decided, so a field start that changes nothing writes no line.
    private var applied = ""

    // The record whose fit the engine reads, and its posture: kept words add to its tally.
    private var inUse: CalibrationRecord? = null
    private var inUsePosture = Posture.OUTER_UPRIGHT
    private val watch = CalibrationWatch()

    /** Whether a fit is read now, so a commit's tokens are worth copying. */
    val watching: Boolean get() = inUse != null

    fun landscape(): Boolean =
        ScreenOrientation.landscape(ime.resources.configuration, PreferenceManager.getDefaultSharedPreferences(ime))

    /** The screen in hand and how it is held: a record is kept per posture. */
    fun posture(): Posture = ScreenOrientation.posture(ime.resources.configuration)

    /** The board's key width in dp: a fit is read on keys of the size it was made on. */
    fun keyWidthDp(g: KeyboardGeometry): Float = g.keyWidthPx / ime.resources.displayMetrics.density

    /** Sets the engine's fit for the board, orientation and field now on screen; [src] names the caller. */
    fun apply(src: String) {
        val g = ime.currentGeometry
        val posture = posture()
        val record = store.load(posture, landscape())
        val why = when {
            ime.editorState.calibrationWord != null -> "field"
            !ime.config.tapCalibration -> "off"
            record == null -> "none"
            g == null -> "board"
            record.state != CalibrationRecord.State.APPLIED -> record.state.name.lowercase(Locale.ROOT)
            !record.board.matches(g, keyWidthDp(g)) -> "board"
            else -> "on"
        }
        ime.engine.calibration = if (why == "on") record?.fit else null
        inUse = if (why == "on") record else null
        inUsePosture = posture
        val line = "orient=${TapCalibrationStore.key(posture)} on=${why == "on"} why=$why"
        if (line != applied) {
            applied = line
            DecodeTrace.log { "  calibration apply $line src=$src" }
        }
        // Once per run: the board it was made on is gone, so a new run is the way back.
        if (why == "board" && g != null && record != null && !record.boardNoticeShown) {
            store.save(posture, record.with(boardNoticeShown = true))
            ime.commands.showSpacebarNotice(ime.getString(R.string.tap_calibration_board_changed))
        }
    }

    /** A new field: the calibration field's word starts empty. */
    fun onStart() {
        runTokens.clear()
        // The last field's last word was kept, read against the fit it was typed under.
        watch.end()?.let { keep(it) }
        apply("start")
    }

    /** A tap from the engine: noted when a fit read it. */
    fun noteTap(token: TapToken) {
        if (ime.engine.calibration != null) watch.note(token)
    }

    /** [word] committed from [tokens]; [learned]: it taught the keyboard. The word held before it is kept. */
    fun committed(word: String, tokens: List<InputToken>?, learned: Boolean) {
        val kept = watch.committed(word, tokens.orEmpty(), learned && watching, ime.currentGeometry)
        kept?.let { keep(it) }
    }

    fun unlearned(word: String) = watch.cancel(word)

    fun retarget(from: String, to: String) = watch.retarget(from, to)

    /**
     * A kept word's taps added to the fit's tally, saved; a net loss over the last taps stops this
     * posture's fit, says so, and leaves the switch and the other postures alone.
     */
    private fun keep(p: CalibrationWatch.Pending) {
        val record = inUse ?: return
        val posture = inUsePosture
        // A new run replaced it while the word waited: the new one starts its own count.
        if (store.peek(posture)?.madeAt != record.madeAt) return
        val s = CalibrationWatch.score(p, record.fit, record.tally) ?: return
        store.save(posture, record)
        val t = record.tally
        DecodeTrace.log {
            "  calibration check word=${p.word} taps=${s.taps} raw=${s.raw} fit=${s.fit} " +
                "tally=${t.taps} raw=${t.rawHits} fit=${t.fitHits}"
        }
        if (!t.netLoss) return
        store.save(posture, record.with(state = CalibrationRecord.State.STOPPED))
        DecodeTrace.log {
            "  calibration stopped orient=${TapCalibrationStore.key(posture)} taps=${t.taps} raw=${t.rawHits} fit=${t.fitHits}"
        }
        ime.commands.showSpacebarNotice(ime.getString(R.string.tap_calibration_stopped))
        apply("check")
    }

    /** A gesture in the calibration field. */
    fun runToken(token: InputToken) {
        runTokens += token
    }

    /** A backspace in the calibration field drops the word's taps: it is typed again whole. */
    fun runReset() {
        runTokens.clear()
    }

    /** A space in the calibration field ends its word: the run takes its taps or says why not. */
    fun runWordEnd() {
        val word = ime.editorState.calibrationWord ?: return
        val g = ime.currentGeometry ?: return
        val tokens = ArrayList(runTokens)
        runTokens.clear()
        val i = CalibrationSession.index
        val outcome = CalibrationSession.wordTyped(word, tokens, g, keyWidthDp(g), System.currentTimeMillis())
        when (outcome) {
            is CalibrationSession.Outcome.Accepted ->
                DecodeTrace.log { "  calibration word i=$i pass=${i / CalibrationSession.CARD.size} taps=${tokens.size} ok" }
            is CalibrationSession.Outcome.Refused -> DecodeTrace.log {
                "  calibration word i=$i refused why=${outcome.refusal.name.lowercase(Locale.ROOT)} " +
                    "taps=${outcome.taps} letters=${outcome.letters}"
            }
            CalibrationSession.Outcome.Restarted -> DecodeTrace.log { "  calibration restarted why=board" }
            CalibrationSession.Outcome.Stale -> DecodeTrace.log { "  calibration word stale" }
            is CalibrationSession.Outcome.Done -> finish(outcome.record, g)
        }
        // Posted: the screen moves its field on after the keyboard has finished with this key.
        val listener = CalibrationSession.listener ?: return
        ime.mainHandler.post { listener.onOutcome(outcome) }
    }

    private fun finish(record: CalibrationRecord, g: KeyboardGeometry) {
        val posture = posture()
        store.save(posture, record)
        val r = record.run
        DecodeTrace.log {
            "  calibration result orient=${TapCalibrationStore.key(posture)} taps=${r.taps} raw=${r.rawHits} " +
                "fit=${r.fitHits} lost=${r.lost} gained=${r.gained} state=${record.state}"
        }
        for (s in StreamId.entries) DecodeTrace.log { offsetsLine(record.fit, s, g) }
        if (record.state == CalibrationRecord.State.APPLIED) {
            PreferenceManager.getDefaultSharedPreferences(ime).edit().putBoolean(Prefs.TAP_CALIBRATION, true).apply()
        }
        apply("run")
    }

    companion object {
        /** A thumb's fitted offset per key, kw, so a later read can replay the taps raw and fitted. */
        fun offsetsLine(fit: TapCalibration.Fit, stream: StreamId, g: KeyboardGeometry): String {
            val sb = StringBuilder("  calibration offsets stream=").append(stream).append(" keys=")
            var first = true
            for (code in 0 until g.letterCount) {
                if (!g.hasKey(code)) continue
                if (!first) sb.append(';')
                first = false
                sb.append(g.alphabet.charOf(code)).append(':')
                    .append("%.3f".format(Locale.ROOT, fit.dx(stream, code))).append(',')
                    .append("%.3f".format(Locale.ROOT, fit.dy(stream, code)))
            }
            return sb.toString()
        }
    }
}
