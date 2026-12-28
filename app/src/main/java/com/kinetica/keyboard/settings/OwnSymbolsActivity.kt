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
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.ui.ExtraCatalog

/**
 * The user's own kaomoji and symbols ([OwnSymbols]): add, edit, delete. The keyboard reads the
 * list when its pane opens.
 */
class OwnSymbolsActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var emptyHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
        }
        val off = !ExtraCatalog.offered(KaomojiOffer.mode(prefs()))
        for (note in listOfNotNull(R.string.own_symbols_intro, R.string.own_symbols_off.takeIf { off })) {
            root.addView(
                TextView(this).apply {
                    setText(note)
                    textSize = 13f
                    setPadding(0, 0, 0, pad)
                },
            )
        }
        root.addView(
            Button(this).apply {
                text = getString(R.string.own_symbols_add)
                setOnClickListener { showEditor(null) }
            },
        )
        emptyHint = TextView(this).apply {
            text = getString(R.string.own_symbols_empty)
            setPadding(0, pad, 0, pad)
        }
        root.addView(emptyHint)
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer)
        setContentView(ScrollView(this).apply { addView(root) })
        render()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(this)

    /** Read at each use, not kept: a restore may replace the list while this screen is open. */
    private fun entries(): List<OwnSymbols.Entry> = OwnSymbols.parse(prefs().getString(Prefs.OWN_SYMBOLS, null))

    private fun save(entries: List<OwnSymbols.Entry>) {
        prefs().edit().putString(Prefs.OWN_SYMBOLS, OwnSymbols.serialize(entries)).apply()
        render()
    }

    private fun render() {
        val entries = entries()
        emptyHint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        listContainer.removeAllViews()
        for (entry in entries) {
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(line(entry.text, 18f))
                if (entry.words.isNotEmpty()) addView(line(entry.words, 13f))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(button(R.string.chord_edit) { showEditor(entry) })
                addView(button(R.string.chord_delete) { save(OwnSymbols.without(entries(), entry)) })
            }
            listContainer.addView(row)
        }
    }

    private fun line(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun button(label: Int, onTap: () -> Unit) = Button(this).apply {
        setText(label)
        setOnClickListener { onTap() }
    }

    private fun field(value: String, hintRes: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        hint = getString(hintRes)
        setText(value)
    }

    /** The editor for [editing], or a new entry. A refused save keeps the dialog and what was typed. */
    private fun showEditor(editing: OwnSymbols.Entry?) {
        val symbol = field(editing?.text.orEmpty(), R.string.own_symbols_text_hint)
        val words = field(editing?.words.orEmpty(), R.string.own_symbols_words_hint)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16))
            addView(TextView(context).apply { setText(R.string.own_symbols_text_label) })
            addView(symbol)
            addView(TextView(context).apply { setText(R.string.own_symbols_words_label) })
            addView(words)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (editing == null) R.string.own_symbols_add else R.string.chord_edit)
            .setView(content)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        // Wired after show: the builder's own listener always dismisses.
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val now = entries()
                val problem = OwnSymbols.problem(now, symbol.text.toString(), editing)
                if (problem == null) {
                    save(OwnSymbols.saved(now, editing, symbol.text.toString(), words.text.toString()))
                    dialog.dismiss()
                } else {
                    symbol.error = when (problem) {
                        OwnSymbols.Problem.BLANK -> getString(R.string.own_symbols_blank)
                        OwnSymbols.Problem.TAKEN -> getString(R.string.own_symbols_taken)
                        OwnSymbols.Problem.TOO_LONG -> getString(R.string.own_symbols_too_long)
                    }
                    symbol.requestFocus()
                }
            }
        }
        dialog.show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
