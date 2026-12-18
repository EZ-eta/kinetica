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

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.data.Expansion
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.ime.EditorState
import com.kinetica.keyboard.ime.MAX_TRIGGER_CHARS
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The text-expansion list: trigger -> target, with add, edit, delete and a filter.
 *
 * An expansion fires on whatever is written at the cursor, so a trigger is free text of any
 * length, where a chord is one key.
 *
 * Nothing is bound to a gesture by default: the action is offered in the edge-swipe and chord
 * editors, and the note at the top of this screen says so, because a shipped default on a letter
 * key can misfire mid-word.
 *
 * The keyboard reloads this table only when [Prefs.EXPANSION_GENERATION] moves, not at every
 * input start as chords do, since the list can run to hundreds of rows.
 */
class ExpansionSettingsActivity : AppCompatActivity() {

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var listContainer: LinearLayout
    private lateinit var emptyHint: TextView
    private var rows: List<Expansion> = emptyList()
    private var query: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
        }
        root.addView(
            TextView(this).apply {
                text = getString(R.string.expansion_intro)
                textSize = 13f
                setPadding(0, 0, 0, pad)
            },
        )
        root.addView(triggerCaseRow(pad))
        root.addView(quickAddRow(pad))
        root.addView(
            EditText(this).apply {
                hint = getString(R.string.expansion_filter_hint)
                inputType = InputType.TYPE_CLASS_TEXT
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) {
                        query = s?.toString().orEmpty()
                        render()
                    }

                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit

                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                })
            },
        )
        // Under the filter, not below the list, so with hundreds of rows adding one needs no
        // scroll (#19). The filter's text, when it would save as a trigger, starts the new one.
        root.addView(
            Button(this).apply {
                text = getString(R.string.expansion_add)
                setOnClickListener { showEditor(existing = null, prefill = ExpansionRows.addPrefill(query, MAX_TRIGGER_CHARS)) }
            },
        )
        emptyHint = TextView(this).apply {
            text = getString(R.string.expansion_empty)
            setPadding(0, pad, 0, pad)
        }
        root.addView(emptyHint)
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer)
        setContentView(ScrollView(this).apply { addView(root) })
        // Opened from a missed expand: the editor on that trigger once the rows are read, so a
        // save sees every target already stored.
        val adding = intent.getStringExtra(EXTRA_ADD_TRIGGER)?.takeIf { savedInstanceState == null }
        refresh { adding?.let { showEditor(existing = null, prefill = ExpansionRows.addPrefill(it, MAX_TRIGGER_CHARS)) } }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
    }

    /**
     * How a trigger's capitals are read, here beside the triggers it changes. Tapped, it offers
     * the three readings; the row shows the one in use.
     */
    private fun triggerCaseRow(pad: Int): LinearLayout {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val entries = resources.getStringArray(R.array.trigger_case_entries)
        val values = resources.getStringArray(R.array.trigger_case_values)
        fun current() = values.indexOf(prefs.getString(Prefs.TRIGGER_CASE, Prefs.DEFAULT_TRIGGER_CASE))
            .coerceAtLeast(0)
        val chosen = TextView(this).apply {
            text = entries[current()]
            textSize = 13f
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, pad)
            isClickable = true
            isFocusable = true
            addView(TextView(context).apply { setText(R.string.pref_trigger_case_title) })
            addView(chosen)
            setOnClickListener {
                AlertDialog.Builder(this@ExpansionSettingsActivity)
                    .setTitle(R.string.pref_trigger_case_title)
                    .setSingleChoiceItems(entries, current()) { dialog, which ->
                        prefs.edit().putString(Prefs.TRIGGER_CASE, values[which]).apply()
                        chosen.text = entries[which]
                        dialog.dismiss()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    /** A missed expand offers to add its trigger from the bar; off by default. */
    private fun quickAddRow(pad: Int): LinearLayout {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val box = CheckBox(this).apply {
            setText(R.string.pref_expansion_quick_add_title)
            isChecked = prefs.getBoolean(Prefs.EXPANSION_QUICK_ADD, Prefs.DEFAULT_EXPANSION_QUICK_ADD)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(Prefs.EXPANSION_QUICK_ADD, on).apply() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, pad)
            addView(box)
            addView(
                TextView(context).apply {
                    setText(R.string.pref_expansion_quick_add_summary)
                    textSize = 13f
                },
            )
        }
    }

    private fun dao() = KineticaDb.get(this).expansions()

    private fun refresh(then: (() -> Unit)? = null) {
        io.execute {
            val all = ExpansionRows.sortedForDisplay(dao().all())
            main.post {
                if (!isDestroyed) {
                    rows = all
                    render()
                    then?.invoke()
                }
            }
        }
    }

    /**
     * Tells the running keyboard to re-read the table.
     *
     * A counter instead of a re-read at every input start as chords do: that is cheap for a few
     * dozen chords and grows with the table here.
     */
    private fun bumpGeneration() {
        val p = PreferenceManager.getDefaultSharedPreferences(this)
        p.edit()
            .putInt(Prefs.EXPANSION_GENERATION, p.getInt(Prefs.EXPANSION_GENERATION, 0) + 1)
            .apply()
    }

    private fun render() {
        val pad = (8 * resources.displayMetrics.density).toInt()
        listContainer.removeAllViews()
        val shown = ExpansionRows.filtered(rows, query)
        emptyHint.text = when {
            rows.isEmpty() -> getString(R.string.expansion_empty)
            shown.isEmpty() -> getString(R.string.expansion_no_match)
            else -> ""
        }
        emptyHint.visibility = if (shown.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        for (row in shown) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, pad, 0, pad)
            }
            line.addView(
                TextView(this).apply {
                    text = getString(
                        R.string.expansion_row,
                        row.trigger,
                        ExpansionRows.shown(row.target, PREVIEW_CHARS) {
                            getString(ActionLabels.labelRes(it))
                        },
                    )
                    textSize = 16f
                    maxLines = 2
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            line.addView(
                Button(this).apply {
                    text = getString(R.string.chord_edit)
                    setOnClickListener { showEditor(row) }
                },
            )
            line.addView(
                Button(this).apply {
                    text = getString(R.string.chord_delete)
                    setOnClickListener {
                        // This row only: a trigger with several targets keeps the rest.
                        val keep = ExpansionRows.afterDelete(rows, row)
                        io.execute {
                            dao().assign(row.trigger, keep)
                            main.post {
                                if (!isDestroyed) {
                                    bumpGeneration()
                                    refresh()
                                }
                            }
                        }
                    }
                },
            )
            listContainer.addView(line)
        }
    }

    /**
     * The editor for [existing], or a new expansion; [prefill] a new one's trigger, and then the
     * cursor starts in the target, the field left to fill.
     */
    private fun showEditor(existing: Expansion?, prefill: String? = null) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val trigger = EditText(this).apply {
            hint = getString(R.string.expansion_trigger_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            // Tells Kinetica this field holds one token, so it writes no automatic space here.
            privateImeOptions = EditorState.ONE_TOKEN_OPTION
            setText(existing?.trigger ?: prefill.orEmpty())
        }
        // What the expansion does, from ShortcutKinds, shared with the chord and edge-swipe editors
        // (#19: text, Ctrl + a key, or an action), minus the actions an expansion must not fire.
        val kinds = KaomojiOffer.shortcutKinds(ShortcutKinds.expansions, KaomojiOffer.mode(PreferenceManager.getDefaultSharedPreferences(this)), existing?.target)
        val (wasAt, wasField) = ShortcutKinds.decodeIn(kinds, existing?.target)
        val wasKind = kinds[wasAt]
        val target = EditText(this).apply {
            // Multi-line: a target may be a bullet block.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(wasField)
        }
        fun showFieldFor(kind: ShortcutKind) {
            target.visibility = if (ShortcutKinds.usesField(kind)) View.VISIBLE else View.GONE
            target.hint = getString(ShortcutKinds.hintRes(kind, R.string.expansion_target_hint))
        }
        showFieldFor(wasKind)
        val kindSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@ExpansionSettingsActivity,
                android.R.layout.simple_spinner_dropdown_item,
                kinds.map { getString(ShortcutKinds.labelRes(it)) },
            )
            setSelection(wasAt)
        }
        kindSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                showFieldFor(kinds[pos])
                target.error = null
            }
            override fun onNothingSelected(p: AdapterView<*>?) = Unit
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
            addView(TextView(context).apply { text = getString(R.string.expansion_trigger_label) })
            addView(trigger)
            addView(TextView(context).apply { text = getString(R.string.expansion_target_label) })
            addView(kindSpinner)
            addView(target)
            if (existing == null) {
                addView(TextView(context).apply { text = getString(R.string.expansion_more_targets_note) })
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) R.string.expansion_add else R.string.chord_edit)
            .setView(content)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.expansion_remove_spaces, null)
            .create()
        // Wired after show so a refused trigger keeps the dialog and what was typed in it;
        // the builder's own listener always dismisses.
        dialog.setOnShowListener {
            val removeSpaces = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            // Shown under the field as it is typed, not after OK. Blank waits for OK: an empty
            // field is where every new trigger starts.
            fun showProblem(onSave: Boolean) {
                val problem = ExpansionRows.triggerProblem(trigger.text.toString(), MAX_TRIGGER_CHARS)
                trigger.error = when (problem) {
                    ExpansionRows.TriggerProblem.SPACES -> getString(R.string.expansion_trigger_spaces)
                    ExpansionRows.TriggerProblem.TOO_LONG -> getString(R.string.expansion_trigger_too_long)
                    ExpansionRows.TriggerProblem.BLANK ->
                        if (onSave) getString(R.string.expansion_trigger_blank) else null
                    null -> null
                }
                removeSpaces.visibility =
                    if (problem == ExpansionRows.TriggerProblem.SPACES) View.VISIBLE else View.GONE
            }
            showProblem(onSave = false)
            if (existing == null && prefill != null && target.visibility == View.VISIBLE) {
                target.requestFocus()
                target.setSelection(target.text.length)
            }
            trigger.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = showProblem(onSave = false)

                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit

                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            })
            // Fixes the field and leaves the dialog open, so the result is seen before OK.
            removeSpaces.setOnClickListener {
                val cleaned = ExpansionRows.cleanTrigger(trigger.text.toString())
                trigger.setText(cleaned)
                trigger.setSelection(cleaned.length)
                trigger.requestFocus()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val kind = kinds[kindSpinner.selectedItemPosition]
                if (ExpansionRows.triggerProblem(trigger.text.toString(), MAX_TRIGGER_CHARS) != null) {
                    showProblem(onSave = true)
                    trigger.requestFocus()
                    return@setOnClickListener
                }
                val t = ExpansionRows.savedTrigger(trigger.text.toString())
                val v = ShortcutKinds.encode(kind, target.text.toString())
                if (v == null) {
                    if (kind == ShortcutKind.Combo) target.error = getString(R.string.combo_key_unsendable)
                    return@setOnClickListener
                }
                dialog.dismiss()
                // A new row on an existing trigger adds a target (#19); an edit touches its own
                // row; a changed trigger moves that one target.
                val writes = ExpansionRows.afterSave(rows, existing, t, v)
                io.execute {
                    for ((trig, targets) in writes) dao().assign(trig, targets)
                    main.post {
                        if (!isDestroyed) {
                            bumpGeneration()
                            refresh()
                        }
                    }
                }
            }
        }
        // The keyboard up on the target, so a prefilled trigger goes straight to typing.
        if (existing == null && prefill != null) {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
        dialog.show()
    }

    companion object {
        /** Characters of a target shown on a list row before it is elided. */
        private const val PREVIEW_CHARS = 40

        const val EXTRA_ADD_TRIGGER = "com.kinetica.keyboard.extra.ADD_TRIGGER"

        /** The screen with a new expansion's editor open on [trigger]. */
        fun addIntent(context: Context, trigger: String): Intent =
            Intent(context, ExpansionSettingsActivity::class.java).putExtra(EXTRA_ADD_TRIGGER, trigger)
    }
}
