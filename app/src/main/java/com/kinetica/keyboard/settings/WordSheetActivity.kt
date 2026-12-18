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
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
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
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.engine.AccentFolder
import com.kinetica.keyboard.ime.EditorState
import com.kinetica.keyboard.settings.WordSheetState.Offer
import com.kinetica.keyboard.settings.WordSheetState.Where
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The word sheet: type any word and see where it stands in one language (its list row, the tail,
 * its learned count, its capital, a block), then act on it from here. Opened from the Dictionary
 * screen, a long press on a list row, and the bar's action on the word in hand.
 *
 * Every write goes through [WordWrites], one reload each; the state is read again after it.
 */
class WordSheetActivity : AppCompatActivity() {

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val writes by lazy { WordWrites(this, io) }

    private val langs: List<Pair<String, String>> by lazy {
        val values = resources.getStringArray(R.array.language_values)
        val entries = resources.getStringArray(R.array.language_entries)
        Prefs.ALL_LANGUAGES.map { lang ->
            val i = values.indexOf(lang)
            lang to (if (i >= 0) entries[i] else lang)
        }
    }

    private lateinit var wordField: EditText
    private lateinit var langPick: Spinner
    private lateinit var facts: TextView
    private lateinit var countField: EditText
    private lateinit var problem: TextView
    private lateinit var actions: LinearLayout
    private var lang = Prefs.DEFAULT_LANGUAGE
    private var state: WordSheetState.State? = null

    // The latest lookup asked; an older answer arriving late is dropped.
    private var asked = 0
    private val lookupSoon = Runnable { lookup() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val active = prefs.getString(Prefs.LANGUAGE, Prefs.DEFAULT_LANGUAGE) ?: Prefs.DEFAULT_LANGUAGE
        lang = intent.getStringExtra(EXTRA_LANG)?.takeIf { it in Prefs.ALL_LANGUAGES } ?: active

        wordField = EditText(this).apply {
            setHint(R.string.sheet_word_hint)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // A word looked up here is no word typed: the keyboard learns nothing and adds no space.
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            privateImeOptions = EditorState.ONE_TOKEN_OPTION
            setText(intent.getStringExtra(EXTRA_WORD).orEmpty())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        langPick = Spinner(this).apply {
            contentDescription = getString(R.string.sheet_language)
            adapter = ArrayAdapter(this@WordSheetActivity, android.R.layout.simple_spinner_dropdown_item, langs.map { it.second })
            setSelection(langs.indexOfFirst { it.first == lang }.coerceAtLeast(0), false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                    if (langs[position].first == lang) return
                    lang = langs[position].first
                    lookup()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        facts = TextView(this).apply { setPadding(0, pad, 0, pad / 2); textSize = 16f }
        countField = EditText(this).apply {
            setHint(R.string.dict_words_add_count_hint)
            setText(LearnedWordAdd.DEFAULT_COUNT.toString())
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            minEms = 3
        }
        problem = TextView(this).apply { visibility = View.GONE }
        actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
            addView(
                LinearLayout(this@WordSheetActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(wordField)
                    addView(langPick)
                },
            )
            addView(facts)
            addView(problem)
            addView(actions)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        wordField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                main.removeCallbacks(lookupSoon)
                main.postDelayed(lookupSoon, LOOKUP_DELAY_MS)
            }
        })
        lookup()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        main.removeCallbacks(lookupSoon)
        io.shutdown()
        super.onDestroy()
    }

    /** Reads the typed word's state in [lang] on [io]: one list read, one tail read, two rows. */
    private fun lookup() {
        val typed = wordField.text?.toString().orEmpty()
        val forLang = lang
        val token = ++asked
        io.execute {
            val word = typed.trim().lowercase()
            val input = if (word.isEmpty()) {
                null
            } else {
                try {
                    val db = KineticaDb.get(this)
                    val row = db.userWords().rowFor(word, forLang)
                    val blocked = db.blockedWords().blockedCount(word, forLang) > 0
                    val imported = WordListFiles.importInUse(this, forLang)
                    val key = AccentFolder.fold(word)
                    val list = WordListFiles.listHits(this, forLang, listOf(word), imported)[key]
                    val tail = if (list == null) WordListFiles.tailHits(this, forLang, listOf(word), imported)[key] else null
                    WordSheetState.Input(typed, list, tail, imported, row?.frequency, row?.display, row?.caseVotes ?: 0, blocked)
                } catch (e: RuntimeException) {
                    main.post { if (!isDestroyed) facts.setText(R.string.dict_db_error) }
                    return@execute
                }
            }
            val next = input?.let(WordSheetState::of)
            main.post { if (!isDestroyed && token == asked) show(next) }
        }
    }

    private fun langLabel(): String = langs.firstOrNull { it.first == lang }?.second ?: lang

    private fun show(next: WordSheetState.State?) {
        state = next
        actions.removeAllViews()
        problem.visibility = View.GONE
        if (next == null) {
            facts.setText(R.string.sheet_empty)
            return
        }
        val lines = ArrayList<String>()
        val shown = next.spellings.joinToString(", ")
        lines.add(
            when (next.where) {
                Where.LIST -> getString(if (next.imported) R.string.sheet_in_import else R.string.sheet_in_list, langLabel(), next.rank, shown)
                Where.TAIL -> getString(R.string.sheet_in_tail, langLabel(), next.rank, shown)
                Where.NONE -> getString(R.string.sheet_in_no_list, langLabel())
            },
        )
        lines.add(next.count?.let { WordLabels.countLabel(resources, next.word, it) } ?: getString(R.string.sheet_not_learned))
        val caseLine = when {
            next.written != next.word || next.caseLocked -> getString(R.string.sheet_capital_settled, next.written)
            next.capital != null -> getString(R.string.sheet_capital_unsettled, next.capital)
            else -> null
        }
        caseLine?.let { lines.add(if (next.caseLocked) getString(R.string.dict_word_case_set, it) else it) }
        if (next.blocked) lines.add(getString(R.string.sheet_blocked))
        if (!next.learnable) lines.add(getString(R.string.dict_words_add_not_a_word))
        facts.text = lines.joinToString("\n")

        if (Offer.ADD in next.offers) {
            actions.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    (countField.parent as? LinearLayout)?.removeView(countField)
                    addView(countField)
                    addView(button(getString(R.string.sheet_add)) { add(next) })
                },
            )
        }
        if (Offer.CAPITAL in next.offers) {
            actions.addView(button(getString(R.string.sheet_use_capital)) { useCapital(next) })
        }
        if (Offer.LOWERCASE in next.offers) {
            actions.addView(button(getString(R.string.sheet_lowercase)) { useLowercase(next) })
        }
        if (Offer.FORGET in next.offers) actions.addView(button(getString(R.string.sheet_forget)) { forget(next) })
        if (Offer.BLOCK in next.offers) {
            actions.addView(button(getString(R.string.sheet_block)) { writes.setBlocked(lang, listOf(next.word), true, ::lookup) })
        }
        if (Offer.UNBLOCK in next.offers) {
            actions.addView(button(getString(R.string.sheet_unblock)) { writes.setBlocked(lang, listOf(next.word), false, ::lookup) })
        }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    /** The typed spelling at the count asked: raised, never lowered ([LearnedWordAdd]). */
    private fun add(at: WordSheetState.State) {
        val (add, issue) = LearnedWordAdd.read(wordField.text.toString(), countField.text.toString())
        val message = when (issue) {
            LearnedWordAdd.Problem.NOT_A_WORD -> getString(R.string.dict_words_add_not_a_word)
            LearnedWordAdd.Problem.COUNT -> getString(R.string.dict_words_add_count)
            else -> null
        }
        problem.text = message.orEmpty()
        problem.visibility = if (message == null) View.GONE else View.VISIBLE
        if (add == null || add.word != at.word) return
        writes.add(lang, add, ::lookup)
    }

    /** The capital offered set by hand, locked, the count kept (the floor with no row). */
    private fun useCapital(at: WordSheetState.State) {
        val spelled = at.capitalTarget ?: return
        val add = LearnedWordAdd.read(spelled, WordSheetState.capitalCount(at.count).toString()).first ?: return
        writes.add(lang, add, ::lookup)
    }

    /** The lowercase set by hand, locked; a word with no row (`Paris` from the list) gets one at the floor. */
    private fun useLowercase(at: WordSheetState.State) {
        if (at.count != null) {
            writes.lowercase(lang, listOf(at.word), ::lookup)
        } else {
            writes.add(lang, LearnedWordAdd.Add(at.word, at.word, WordSheetState.capitalCount(null)), ::lookup)
        }
    }

    private fun forget(at: WordSheetState.State) {
        val message = if (at.where == Where.NONE) R.plurals.dict_words_delete_confirm else R.plurals.dict_reweighted_forget_confirm
        AlertDialog.Builder(this)
            .setMessage(resources.getQuantityString(message, 1, 1))
            .setPositiveButton(android.R.string.ok) { _, _ -> writes.forget(lang, listOf(at.word), ::lookup) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        const val EXTRA_WORD = "com.kinetica.keyboard.extra.SHEET_WORD"
        const val EXTRA_LANG = "com.kinetica.keyboard.extra.SHEET_LANG"

        /** Long enough to skip the lookups of a word half typed. */
        private const val LOOKUP_DELAY_MS = 300L

        fun intent(context: Context, word: String?, lang: String?): Intent =
            Intent(context, WordSheetActivity::class.java).apply {
                if (word != null) putExtra(EXTRA_WORD, word)
                if (lang != null) putExtra(EXTRA_LANG, lang)
            }
    }
}
