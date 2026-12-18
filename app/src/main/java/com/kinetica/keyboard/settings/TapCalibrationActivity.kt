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

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.ime.CalibrationSession
import com.kinetica.keyboard.ime.EditorState

/**
 * The tap calibration run: the card's words, one at a time, tapped with Kinetica into a field that
 * names the word to the keyboard. The keyboard labels the taps, says whether it took the word, and
 * at the last one stores the fit for this orientation; this screen only shows where the run is.
 */
class TapCalibrationActivity : AppCompatActivity(), CalibrationSession.Listener {

    private lateinit var run: LinearLayout
    private lateinit var step: TextView
    private lateinit var thumbs: TextView
    private lateinit var word: TextView
    private lateinit var note: TextView
    private lateinit var field: EditText
    private lateinit var done: LinearLayout
    private lateinit var result: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val pad = (16 * resources.displayMetrics.density).toInt()
        // A rotation lands here again: the run starts over, since a fit holds for one orientation.
        CalibrationSession.begin()
        CalibrationSession.listener = this
        val intro = TextView(this).apply { setText(R.string.tap_calibration_intro) }
        step = TextView(this).apply { setPadding(0, pad, 0, 0) }
        thumbs = TextView(this)
        word = TextView(this).apply {
            textSize = 32f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        note = TextView(this)
        field = EditText(this).apply {
            setHint(R.string.tap_calibration_field_hint)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        run = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(intro)
            addView(step)
            addView(thumbs)
            addView(word)
            addView(field)
            addView(note)
        }
        result = TextView(this)
        val again = Button(this).apply {
            setText(R.string.tap_calibration_again)
            setOnClickListener { restart() }
        }
        val close = Button(this).apply {
            setText(R.string.tap_calibration_close)
            setOnClickListener { finish() }
        }
        done = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(result)
            addView(again)
            addView(close)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
            addView(run)
            addView(done)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        show()
    }

    override fun onDestroy() {
        if (CalibrationSession.listener === this) CalibrationSession.listener = null
        super.onDestroy()
    }

    override fun onOutcome(outcome: CalibrationSession.Outcome) {
        if (isFinishing || isDestroyed) return
        when (outcome) {
            is CalibrationSession.Outcome.Accepted -> {
                note.text = ""
                show()
            }
            is CalibrationSession.Outcome.Refused -> {
                note.text = refusal(outcome)
                clearField()
            }
            CalibrationSession.Outcome.Restarted -> {
                note.setText(R.string.tap_calibration_restarted)
                show()
            }
            // A word typed in a field the run had moved past: the field gets the word due.
            CalibrationSession.Outcome.Stale -> show()
            is CalibrationSession.Outcome.Done -> showResult(outcome.record)
        }
    }

    private fun restart() {
        CalibrationSession.begin()
        note.text = ""
        done.visibility = View.GONE
        run.visibility = View.VISIBLE
        show()
    }

    private fun show() {
        val due = CalibrationSession.due ?: return
        step.text = getString(
            R.string.tap_calibration_step,
            CalibrationSession.index + 1, CalibrationSession.total,
            CalibrationSession.pass + 1, CalibrationSession.PASSES,
        )
        thumbs.text = getString(R.string.tap_calibration_thumbs, CalibrationSession.leftTaps, CalibrationSession.rightTaps)
        word.text = due
        field.privateImeOptions = EditorState.calibrationField(due)
        clearField()
    }

    /** The keyboard reads the word due from the field's options when its input starts again. */
    private fun clearField() {
        field.setText("")
        field.requestFocus()
        getSystemService(InputMethodManager::class.java)?.restartInput(field)
    }

    private fun refusal(outcome: CalibrationSession.Outcome.Refused): String = when (outcome.refusal) {
        TapCalibration.Refusal.COUNT -> getString(R.string.tap_calibration_refused_count, outcome.taps, outcome.letters)
        TapCalibration.Refusal.NOT_TAPS -> getString(R.string.tap_calibration_refused_taps)
        TapCalibration.Refusal.OFF_BOARD -> getString(R.string.tap_calibration_refused_board)
    }

    private fun showResult(record: CalibrationRecord) {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
        run.visibility = View.GONE
        val r = record.run
        // The record is the posture's (TapCalibrationStore.key): named by how the screen is held.
        val sideways = ScreenOrientation.posture(resources.configuration).sideways
        val orientation = getString(if (sideways) R.string.tap_calibration_landscape else R.string.tap_calibration_portrait)
        val verdict = if (record.state == CalibrationRecord.State.APPLIED) {
            getString(R.string.tap_calibration_applied, orientation)
        } else {
            getString(R.string.tap_calibration_not_applied)
        }
        result.text = listOf(
            getString(R.string.tap_calibration_result, r.taps, r.rawHits, r.fitHits, r.gained, r.lost),
            getString(R.string.tap_calibration_thumb_means, r.leftDx, r.leftDy, r.rightDx, r.rightDy),
            verdict,
        ).joinToString("\n\n")
        done.visibility = View.VISIBLE
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
