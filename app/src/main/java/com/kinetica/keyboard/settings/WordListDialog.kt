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
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.Checkable
import android.widget.CheckedTextView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import com.kinetica.keyboard.R
import com.kinetica.keyboard.settings.PersonalWordRows.Row
import java.text.DateFormat
import java.util.Date

/**
 * The one dialog every word list opens: an order picker, a search, ticks held as words, a count
 * line, dates in the date orders, and up to two actions over the ticked words. A long press on a
 * row opens the word sheet on it. The rules are [WordListRows]'; this class only draws them.
 *
 * A dialog, not a screen of its own: nothing here needs to survive a rotation.
 */
internal class WordListDialog(private val activity: AppCompatActivity, private val spec: Spec) {

    /** An action over the ticked words; [label] and [run] see whether [Spec.toggle] is on. */
    class Action(val label: (Boolean) -> String, val run: (words: List<String>, toggled: Boolean, close: () -> Unit) -> Unit)

    /** A check box that narrows the list ([rows]), as Capitals only does. */
    class Toggle(val label: String, val rows: (List<Row>) -> List<Row>)

    /**
     * The add row: a word and, with [withCount], a count. [add] answers with the problem to show
     * under the field, or null once the write is under way.
     */
    class AddRow(val hint: String, val withCount: Boolean, val button: String, val add: (word: String, count: String) -> String?)

    class Spec(
        val title: String,
        val help: String?,
        val orders: Array<String>,
        val order: Int,
        val onOrder: (Int) -> Unit,
        val sort: (List<Row>, Int) -> List<Row>,
        val dateOf: (Row, Int) -> Long?,
        val label: (Row) -> String,
        val searchHint: String,
        val noneText: String,
        val noMatchText: String,
        val primary: Action,
        val secondary: Action? = null,
        val toggle: Toggle? = null,
        val add: AddRow? = null,
        val onLongPress: ((String) -> Unit)? = null,
        /** A row's case button, its mark (`Aa`, `aa`) or null for none; [onCase] runs on a tap. */
        val caseMark: ((Row) -> String?)? = null,
        val onCase: ((Row) -> Unit)? = null,
    )

    /**
     * A row with a case button beside its label: checkable, so the list's ticks paint its label as
     * they paint a plain row. The button takes no focus, so a tap beside it still ticks the row.
     */
    private class CaseRow(context: Context, val label: CheckedTextView, val button: TextView) : LinearLayout(context), Checkable {
        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }

        override fun isChecked(): Boolean = label.isChecked
        override fun setChecked(checked: Boolean) { label.isChecked = checked }
        override fun toggle() = label.toggle()
    }

    private var all: List<Row> = emptyList()
    private var order = spec.order
    private var toggled = false
    private var rows: List<Row> = emptyList()
    private val shown = ArrayList<Row>()
    private val checked = LinkedHashSet<String>()
    private val dateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private lateinit var dialog: AlertDialog
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var empty: TextView
    private lateinit var countLine: TextView

    /** Rows taken again after an add, the order, search and ticks kept. */
    fun setRows(fresh: List<Row>) {
        all = fresh
        reorder()
        refill()
    }

    fun show(initial: List<Row>) {
        all = initial
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        spec.help?.let { help ->
            view.addView(TextView(activity).apply { text = help; setPadding(pad, pad / 2, pad, 0) })
        }
        val addProblem = TextView(activity).apply { setPadding(pad, 0, pad, 0); visibility = View.GONE }
        spec.add?.let { add ->
            val word = EditText(activity).apply {
                hint = add.hint
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val count = EditText(activity).apply {
                setHint(R.string.dict_words_add_count_hint)
                setText(LearnedWordAdd.DEFAULT_COUNT.toString())
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_NUMBER
                minEms = 3
            }
            val button = Button(activity).apply { text = add.button }
            view.addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(pad, pad / 2, pad, 0)
                    addView(word)
                    if (add.withCount) addView(count)
                    addView(button)
                },
            )
            view.addView(addProblem)
            button.setOnClickListener {
                val problem = add.add(word.text.toString(), if (add.withCount) count.text.toString() else "")
                addProblem.text = problem.orEmpty()
                addProblem.visibility = if (problem.isNullOrEmpty()) View.GONE else View.VISIBLE
                if (problem == null) word.setText("")
            }
        }
        if (spec.orders.size > 1) {
            view.addView(
                Spinner(activity).apply {
                    contentDescription = activity.getString(R.string.dict_words_order_hint)
                    adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, spec.orders)
                    setSelection(order, false)
                    setPadding(pad, pad / 2, pad, 0)
                    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                            if (position == order) return
                            order = position
                            spec.onOrder(position)
                            reorder()
                            refill()
                        }
                        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                    }
                },
            )
        }
        search = EditText(activity).apply {
            hint = spec.searchHint
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        view.addView(search)
        spec.toggle?.let { toggle ->
            view.addView(
                CheckBox(activity).apply {
                    text = toggle.label
                    setPadding(pad / 2, 0, pad, 0)
                    setOnCheckedChangeListener { _, on ->
                        toggled = on
                        // The narrowed list shows the rows under other spellings: ticks do not carry over.
                        checked.clear()
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.text = spec.primary.label(on)
                        spec.secondary?.let { dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.text = it.label(on) }
                        reorder()
                        refill()
                    }
                },
            )
        }
        countLine = TextView(activity).apply { setPadding(pad, 0, pad, 0); textSize = 13f }
        view.addView(countLine)
        empty = TextView(activity).apply { setPadding(pad); visibility = View.GONE }
        view.addView(empty)
        list = ListView(activity).apply {
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
            // Half the screen, fixed: a list sized to its content re-centres the dialog after every
            // delete and keystroke, moving the buttons each time.
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.resources.displayMetrics.heightPixels / 2,
            )
        }
        adapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_multiple_choice, ArrayList()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val markOf = spec.caseMark ?: return super.getView(position, convertView, parent)
                val row = convertView as? CaseRow ?: CaseRow(
                    activity,
                    super.getView(position, null, parent) as CheckedTextView,
                    caseButton(),
                )
                super.getView(position, row.label, parent)
                val at = shown[position]
                val mark = markOf(at)
                row.button.text = mark.orEmpty()
                row.button.visibility = if (mark == null) View.INVISIBLE else View.VISIBLE
                row.button.contentDescription = activity.getString(R.string.dict_word_case_button, at.word)
                row.button.setOnClickListener { spec.onCase?.invoke(at) }
                return row
            }
        }
        list.adapter = adapter
        view.addView(list)

        val builder = AlertDialog.Builder(activity)
            .setTitle(spec.title)
            .setView(view)
            .setPositiveButton(spec.primary.label(false), null)
            .setNegativeButton(android.R.string.cancel, null)
        spec.secondary?.let { builder.setNeutralButton(it.label(false), null) }
        dialog = builder.create()

        // `shown` is what the finger can hit; the adapter and both handlers read it.
        list.setOnItemClickListener { _, _, which, _ ->
            val word = shown[which].word
            if (!checked.remove(word)) checked.add(word)
            repaintChecks()
        }
        spec.onLongPress?.let { open ->
            list.setOnItemLongClickListener { _, _, which, _ ->
                open(shown[which].word)
                true
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refill()
        })
        reorder()
        dialog.show()
        refill()
        // Set after show, so an action does not dismiss the dialog before its confirmation.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { runAction(spec.primary) }
        spec.secondary?.let { a -> dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { runAction(a) } }
        repaintChecks()
    }

    /** The case button: a text mark, wide enough for a thumb, no focus so the row keeps its taps. */
    private fun caseButton(): TextView = TextView(activity).apply {
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        gravity = Gravity.CENTER
        minWidth = pad * 3
        setPadding(pad, 0, pad, 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isFocusable = false
        val ripple = TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        setBackgroundResource(ripple.resourceId)
    }

    private fun runAction(action: Action) {
        val words = WordListRows.ticked(rows, checked) { it.word }
        if (words.isEmpty()) return
        action.run(words, toggled) {
            checked.clear()
            dialog.dismiss()
        }
    }

    private fun reorder() {
        val base = spec.toggle?.takeIf { toggled }?.rows?.invoke(all) ?: all
        rows = spec.sort(base, order)
    }

    private fun rowLabel(row: Row): String =
        spec.dateOf(row, order)?.let { spec.label(row) + "\n" + dateFormat.format(Date(it)) } ?: spec.label(row)

    private fun refill() {
        shown.clear()
        shown.addAll(WordListRows.filtered(rows, search.text?.toString() ?: "") { it.word })
        adapter.clear()
        adapter.addAll(shown.map(::rowLabel))
        adapter.notifyDataSetChanged()
        val none = shown.isEmpty()
        empty.text = if (rows.isEmpty()) spec.noneText else spec.noMatchText
        empty.visibility = if (none) View.VISIBLE else View.GONE
        list.visibility = if (none) View.GONE else View.VISIBLE
        // Ticks on rows the query hides are kept: filter, tick, filter again, act on the lot.
        repaintChecks()
    }

    private fun repaintChecks() {
        val positions = WordListRows.checkedPositions(shown, checked) { it.word }.toHashSet()
        for (i in shown.indices) list.setItemChecked(i, i in positions)
        val ticked = WordListRows.ticked(rows, checked) { it.word }.size
        countLine.text = activity.getString(R.string.dict_list_count, shown.size, rows.size, ticked)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = ticked > 0
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = ticked > 0
    }
}
