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

import android.content.DialogInterface
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.setPadding
import com.kinetica.keyboard.R
import com.kinetica.keyboard.capture.CaptureCodec
import com.kinetica.keyboard.capture.CaptureReplay
import com.kinetica.keyboard.ime.TraceRecorder.captures
import java.io.IOException

/**
 * The debug build's only screen: what the decode trace has recorded, and how to
 * get it off the device.
 *
 * Declared in the debug manifest alone, so nothing about it merges into a release build. Export
 * goes through the storage-access framework, like the personal-dictionary export: no file
 * provider, no new permission, and the file lands wherever the user picks.
 */
class TraceActivity : AppCompatActivity() {

    private lateinit var stats: TextView
    private lateinit var crashView: TextView

    private var exportPickerLaunched = false
    private val exportDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        exportPickerLaunched = false
        val capture = captures.finishExport()
        if (uri == null) return@registerForActivityResult
        if (capture == null) {
            Toast.makeText(this, R.string.capture_export_unavailable, Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        Thread {
            val success = try {
                val bytes = CaptureCodec.encodeUtf8(capture)
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                    ?: throw IOException("Could not open capture destination")
                true
            } catch (error: Exception) {
                android.util.Log.w("KineticaCapture", "Capture export failed", error)
                false
            }
            runOnUiThread {
                if (!isDestroyed) Toast.makeText(this,
                    if (success) R.string.capture_export_saved else R.string.capture_export_failed,
                    Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun exportLastCapture() {
        if (!captures.beginExport()) {
            Toast.makeText(this, R.string.capture_export_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val word = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            setSingleLine(true)
            hint = getString(R.string.capture_export_label_hint)
            filters = arrayOf(android.text.InputFilter.LengthFilter(64))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.capture_export_title)
            .setMessage(R.string.capture_export_label_explanation)
            .setView(word)
            .setPositiveButton(R.string.capture_export_with_label, null)
            .setNeutralButton(R.string.capture_export_without_label) { _, _ -> launchCapturePicker() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> captures.cancelPending() }
            .setOnCancelListener { captures.cancelPending() }
            .create()
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            try {
                if (captures.labelIntendedWord(word.text.toString())) {
                    launchCapturePicker()
                    dialog.dismiss()
                } else {
                    dialog.dismiss()
                    Toast.makeText(this, R.string.capture_export_unavailable, Toast.LENGTH_SHORT).show()
                }
            } catch (_: IllegalArgumentException) {
                word.error = getString(R.string.capture_export_invalid_label)
            }
        }
    }

    private fun launchCapturePicker() {
        exportPickerLaunched = true
        try {
            exportDocument.launch("kinetica-capture.json")
        } catch (error: RuntimeException) {
            exportPickerLaunched = false
            captures.cancelPending()
            Toast.makeText(this, R.string.capture_export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("capturePickerLaunched", exportPickerLaunched)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (!exportPickerLaunched) captures.cancelPending()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exportPickerLaunched = savedInstanceState?.getBoolean("capturePickerLaunched") == true
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * resources.displayMetrics.density).toInt())
        }
        stats = TextView(this).apply { textSize = 16f; setTextIsSelectable(true) }
        column.addView(SwitchCompat(this).apply {
            text = getString(R.string.trace_recording)
            isChecked = captures.enabled
            setOnCheckedChangeListener { _, on ->
                captures.enabled = on
                refresh()
            }
        })
        column.addView(TextView(this).apply { text = getString(R.string.trace_explain) })
        column.addView(Button(this).apply {
            text = getString(R.string.capture_export_title)
            setOnClickListener { exportLastCapture() }
        })
        column.addView(Button(this).apply {
            text = getString(R.string.trace_clear)
            setOnClickListener {
                captures.clear()
                TraceRecorder.clear(this@TraceActivity)
                crashView.text = null
                refresh()
            }
        })
        column.addView(stats)
        column.addView(TextView(this).apply {
            text = TraceRecorder.lastCrash(this@TraceActivity)
            setTextIsSelectable(true)
            crashView = this
        })
        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val capture = captures.latest
        if (capture == null) {
            stats.text = getString(R.string.trace_empty)
            return
        }
        stats.text = buildString {
            appendLine(getString(R.string.trace_counts, capture.observed.contacts.size, capture.events.size))
            val matches = try {
                CaptureReplay.replay(capture).observedMatches
            } catch (_: IllegalArgumentException) {
                false
            }
            appendLine(getString(if (matches) R.string.trace_match else R.string.trace_difference))
            val report = capture.inspection
            if (report == null) {
                appendLine(getString(R.string.trace_no_result))
                return@buildString
            }
            appendLine(getString(R.string.trace_merge, report.mergeReason, report.tentative ?: "–"))
            report.candidates.forEachIndexed { i, c ->
                appendLine("${i + 1}. ${c.word} [${c.language}] ${c.source}  ${c.score}")
                appendLine(getString(R.string.trace_factors, c.distance, c.frequency, c.geometry,
                    c.bigram, c.personal, c.personalPair, c.contact))
            }
            report.durationsNs.forEach { (stage, ns) -> appendLine("$stage  ${ns / 1000} µs") }
            report.activePassNs.forEach { (pass, ns) -> appendLine("$pass  ${ns / 1000} µs") }
        }
    }
}
