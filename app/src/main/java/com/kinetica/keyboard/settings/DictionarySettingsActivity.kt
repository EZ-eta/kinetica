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

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.data.DictionaryStore
import com.kinetica.keyboard.data.ImportGuard
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.DictionaryMerger
import com.kinetica.keyboard.engine.KineticaConstants
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Dictionary management per language: shows the active base dictionary (bundled or imported AOSP
 * merge) and the personal overlay, imports an AOSP-format wordlist.combined via the system file
 * picker (merged on-device, no network), and exports, imports and resets the personal dictionary.
 * Any change bumps [Prefs.DICT_GENERATION] so the IME reloads.
 */
class DictionarySettingsActivity : AppCompatActivity() {

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** The learned-words list's order, kept while this screen is open: a review reopens it often. */
    private var personalOrder = PersonalWordRows.Order.MOST_USED

    /** The block list's order, kept the same way. */
    private var blockedOrder = WordListRows.BlockedOrder.A_TO_Z

    private val writes by lazy { WordWrites(this, io) }
    private lateinit var container: LinearLayout
    private var pendingLang = "en"

    // Language rows follow the canonical registry (Prefs.ALL_LANGUAGES) with display names from
    // the language_entries/values arrays, so a language registered per ADDING_A_LANGUAGE.md §4
    // appears here automatically. Lazy: resources are not attached at field-init time.
    private val langs: List<Pair<String, String>> by lazy {
        val values = resources.getStringArray(R.array.language_values)
        val entries = resources.getStringArray(R.array.language_entries)
        Prefs.ALL_LANGUAGES.map { lang ->
            val i = values.indexOf(lang)
            lang to (if (i >= 0) entries[i] else lang)
        }
    }

    private val pickWordlist =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importBase(pendingLang, uri)
        }
    private val createPersonalExport =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportPersonal(pendingLang, uri)
        }
    private val pickPersonalImport =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importPersonal(pendingLang, uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val pad = (16 * resources.displayMetrics.density).toInt()
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
        }
        setContentView(ScrollView(this).apply { addView(container) })
        refresh()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    /** The run end this screen last drew: a restore on the Backup screen changes these counts. */
    private var seenEnd = BackupRun.progress.ended

    /** The dictionary generation this screen last drew: the word sheet writes behind it. */
    private var seenGeneration = -1

    override fun onStart() {
        super.onStart()
        val generation = prefs().getInt(Prefs.DICT_GENERATION, 0)
        if (seenEnd != BackupRun.progress.ended || (seenGeneration >= 0 && seenGeneration != generation)) {
            seenEnd = BackupRun.progress.ended
            refresh()
        }
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(this)

    private fun activeLanguage(): String =
        prefs().getString(Prefs.LANGUAGE, Prefs.DEFAULT_LANGUAGE) ?: Prefs.DEFAULT_LANGUAGE

    /** Signals the IME that stored dictionary data changed. */
    private fun bumpGeneration() = writes.bumpGeneration()

    /** The same, for the expansion table, which reloads on its own counter. */
    private fun bumpExpansionGeneration() {
        val p = prefs()
        p.edit()
            .putInt(Prefs.EXPANSION_GENERATION, p.getInt(Prefs.EXPANSION_GENERATION, 0) + 1)
            .apply()
    }

    private data class LangState(
        val lang: String,
        val label: String,
        val baseSource: String,
        val baseWords: Int,
        val updatedAt: Long?,
        val hasOverride: Boolean,
        val personalWords: Int,
        /** [personalWords] split: in no list or tail, and list words reweighted. */
        val newWords: Int,
        val reweightedWords: Int,
        val blockedWords: Int,
        /** Why the import is not in use; the base line then reads the bundled list. */
        val importFailure: ImportGuard.Failure? = null,
    )

    private fun refresh() {
        seenGeneration = prefs().getInt(Prefs.DICT_GENERATION, 0)
        io.execute {
            val states = langs.map { (lang, label) ->
                val info = DictionaryStore.readInfo(this, lang)
                val override = DictionaryStore.wordlistOverride(this, lang)
                val failure = if (override.exists()) DictionaryStore.failure(this, lang) else null
                val baseWords: Int
                val source: String
                val updatedAt: Long?
                if (override.exists() && info != null && failure == null) {
                    baseWords = info.words
                    source = info.source
                    updatedAt = info.updatedAt
                } else {
                    baseWords = countAssetWords(lang)
                    source = getString(R.string.dict_source_bundled)
                    updatedAt = null
                }
                val personal = try {
                    KineticaDb.get(this).userWords().countForLanguage(lang)
                } catch (e: RuntimeException) {
                    0
                }
                val blocked = try {
                    KineticaDb.get(this).blockedWords().countForLanguage(lang)
                } catch (e: RuntimeException) {
                    0
                }
                // The split reads the list, so only where there is something to split.
                val split = if (personal > 0) learnedSplit(lang, quiet = true) else null
                LangState(
                    lang, label, source, baseWords, updatedAt, override.exists(),
                    personal, split?.newWords?.size ?: 0, split?.reweighted?.size ?: 0, blocked, failure,
                )
            }
            main.post { if (!isDestroyed) render(states) }
        }
    }

    private fun countAssetWords(lang: String): Int = try {
        assets.open("dictionaries/${lang}_wordlist.txt").bufferedReader().useLines { seq ->
            seq.count()
        }
    } catch (e: IOException) {
        0
    }

    /** Languages open on this screen; all start closed. */
    private val expanded = HashSet<String>()
    private var lastStates: List<LangState> = emptyList()

    private fun render(states: List<LangState>) {
        lastStates = states
        container.removeAllViews()
        val pad = (8 * resources.displayMetrics.density).toInt()
        val active = activeLanguage()

        // By name, as a reader looks for one; the registry order is the cycle order.
        for (s in DictionaryRows.byName(states, { it.label }, Locale.getDefault())) {
            val open = s.lang in expanded
            container.addView(
                TextView(this).apply {
                    val label = if (s.lang == active) getString(R.string.dict_lang_header_active, s.label) else s.label
                    text = getString(if (open) R.string.dict_lang_open else R.string.dict_lang_closed, label)
                    textSize = 20f
                    setPadding(0, pad * 2, 0, pad / 2)
                    setOnClickListener {
                        if (!expanded.remove(s.lang)) expanded.add(s.lang)
                        render(lastStates)
                    }
                },
            )
            if (!open) continue
            val updated = s.updatedAt?.let {
                DateFormat.getDateTimeInstance().format(Date(it))
            } ?: getString(R.string.dict_updated_bundled)
            container.addView(
                TextView(this).apply {
                    text = getString(R.string.dict_base_line, s.baseSource, s.baseWords, updated)
                },
            )
            s.importFailure?.let { failure ->
                container.addView(
                    TextView(this).apply {
                        text = getString(
                            when (failure) {
                                ImportGuard.Failure.MEMORY -> R.string.dict_import_failed_memory
                                ImportGuard.Failure.SIZE -> R.string.dict_import_failed_size
                            },
                        )
                        setPadding(0, pad / 2, 0, pad / 2)
                    },
                )
            }
            container.addView(
                TextView(this).apply {
                    text = getString(R.string.dict_personal_line, s.personalWords)
                    setPadding(0, 0, 0, pad / 2)
                },
            )
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_import_base)
                    setOnClickListener {
                        pendingLang = s.lang
                        pickWordlist.launch(arrayOf("*/*"))
                    }
                },
            )
            if (s.hasOverride) {
                container.addView(
                    Button(this).apply {
                        text = getString(R.string.dict_remove_base)
                        setOnClickListener {
                            AlertDialog.Builder(this@DictionarySettingsActivity)
                                .setMessage(getString(R.string.dict_remove_base_confirm, s.label))
                                .setPositiveButton(android.R.string.ok) { _, _ ->
                                    DictionaryStore.removeOverride(this@DictionarySettingsActivity, s.lang)
                                    bumpGeneration()
                                    refresh()
                                }
                                .setNegativeButton(android.R.string.cancel, null)
                                .show()
                        }
                    },
                )
            }
            // Shown with no word learned too: the list is where a word is added by hand.
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_manage_personal, s.newWords)
                    setOnClickListener { showPersonalWords(s.lang, s.label, reweighted = false) }
                },
            )
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_lookup_word)
                    setOnClickListener { startActivity(WordSheetActivity.intent(this@DictionarySettingsActivity, null, s.lang)) }
                },
            )
            if (s.reweightedWords > 0) {
                container.addView(
                    Button(this).apply {
                        text = getString(R.string.dict_manage_reweighted, s.reweightedWords)
                        setOnClickListener { showPersonalWords(s.lang, s.label, reweighted = true) }
                    },
                )
            }
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_manage_blocked, s.blockedWords)
                    setOnClickListener { showBlockedWords(s.lang, s.label) }
                },
            )
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_export_personal)
                    setOnClickListener {
                        pendingLang = s.lang
                        createPersonalExport.launch("kinetica_personal_${s.lang}.json")
                    }
                },
            )
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_import_personal)
                    setOnClickListener {
                        pendingLang = s.lang
                        pickPersonalImport.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                },
            )
            // Learned phrases are a separate store and a separate consent, so they get their own
            // reset: turning phrase learning off can discard what it recorded and keep the words.
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_clear_phrases)
                    setOnClickListener {
                        AlertDialog.Builder(this@DictionarySettingsActivity)
                            .setMessage(getString(R.string.dict_clear_phrases_confirm, s.label))
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                io.execute {
                                    try {
                                        val db = KineticaDb.get(this@DictionarySettingsActivity)
                                        db.userBigrams().clearLanguage(s.lang)
                                        db.nextPasses().clearLanguage(s.lang)
                                    } catch (e: RuntimeException) {
                                        toastLater(R.string.dict_db_error)
                                    }
                                    main.post {
                                        if (!isDestroyed) {
                                            bumpGeneration()
                                            refresh()
                                        }
                                    }
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                },
            )
            container.addView(
                Button(this).apply {
                    text = getString(R.string.dict_reset_personal)
                    setOnClickListener {
                        AlertDialog.Builder(this@DictionarySettingsActivity)
                            .setMessage(getString(R.string.dict_reset_confirm, s.label))
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                io.execute {
                                    try {
                                        KineticaDb.get(this@DictionarySettingsActivity)
                                            .userWords().clearLanguage(s.lang)
                                    } catch (e: RuntimeException) {
                                        toastLater(R.string.dict_db_error)
                                    }
                                    main.post {
                                        if (!isDestroyed) {
                                            bumpGeneration()
                                            refresh()
                                        }
                                    }
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                },
            )
        }
        container.addView(
            TextView(this).apply {
                text = getString(R.string.dict_import_note)
                setPadding(0, pad * 2, 0, 0)
                textSize = 13f
            },
        )

    }

    // ------------------------------------------------- per-word lists

    /**
     * The learned words of one language, in [WordListDialog]: a misfire that got committed, learned
     * and then won the same gesture again ("cuñado" at 6, "quinndi", "qd") is removed without
     * resetting the language. Opens count-ordered; one personal dictionary held 4,266 learned
     * Italian words, so a named word needs the search.
     *
     * A settled capital is how the word is written, so the list shows it; delete and raise go back
     * to the lowercase key.
     */
    private fun showPersonalWords(lang: String, label: String, reweighted: Boolean) {
        reloadInto(lang, reweighted) { rows -> showPersonalWordsDialog(lang, label, rows, reweighted) }
    }

    /**
     * [lang]'s learned rows split by the lists the load reads ([LearnedSplit]), or null when Room
     * fails (a toast unless [quiet]). On [io]: the list is read once for the learned words alone.
     */
    private fun learnedSplit(lang: String, quiet: Boolean = false): LearnedSplit.Split? {
        val rows = learnedRows(lang, quiet) ?: return null
        val imported = WordListFiles.importInUse(this, lang)
        val words = rows.map { it.word }
        val list = WordListFiles.listHits(this, lang, words, imported)
        val tail = WordListFiles.tailHits(this, lang, words, imported)
        // Shown after the split: whether a capital leads depends on the list holding the word lowercase.
        val split = LearnedSplit.split(rows, list, tail)
        return LearnedSplit.Split(split.newWords.map(PersonalWordRows::shown), split.reweighted.map(PersonalWordRows::shown))
    }

    /** [lang]'s learned rows by their lowercase keys, or null with a toast when Room fails. On [io]. */
    private fun learnedRows(lang: String, quiet: Boolean = false): List<PersonalWordRows.Row>? = try {
        KineticaDb.get(this).userWords().allForLanguage(lang).map { row ->
            PersonalWordRows.Row(
                row.word, row.frequency, row.addedAt, row.updatedAt,
                capital = row.display,
                caseVotes = row.caseVotes,
            )
        }
    } catch (e: RuntimeException) {
        if (!quiet) toastLater(R.string.dict_db_error)
        null
    }

    /** A row's count label, for a list word the list or tail row its key is on, and a case set by hand. */
    private fun rowLabel(row: PersonalWordRows.Row): String {
        val label = when {
            row.rank > 0 -> getString(R.string.dict_word_row_in_list, labelFor(row), row.rank)
            row.tailRank > 0 -> getString(R.string.dict_word_row_in_tail, labelFor(row), row.tailRank)
            else -> labelFor(row)
        }
        return if (PersonalWordRows.caseLocked(row)) getString(R.string.dict_word_case_set, label) else label
    }

    private fun labelFor(row: PersonalWordRows.Row): String = WordLabels.countLabel(resources, row.word, row.count)

    /**
     * Learned words: an add row, then Delete ticked and Raise ticked; with Capitals only the
     * second lowercases instead. The order is kept while this screen is open.
     */
    private fun showPersonalWordsDialog(lang: String, label: String, rows: List<PersonalWordRows.Row>, reweighted: Boolean) {
        lateinit var dialog: WordListDialog
        dialog = WordListDialog(
            this,
            WordListDialog.Spec(
                title = getString(if (reweighted) R.string.dict_reweighted_title else R.string.dict_manage_personal_title, label),
                help = if (reweighted) {
                    getString(R.string.dict_reweighted_help)
                } else {
                    getString(R.string.dict_words_help, KineticaConstants.PERSONAL_MERGE_MIN_COUNT)
                },
                orders = resources.getStringArray(R.array.dict_words_order_entries),
                order = personalOrder.ordinal,
                onOrder = { personalOrder = PersonalWordRows.Order.values()[it] },
                sort = { list, i -> PersonalWordRows.ordered(list, PersonalWordRows.Order.values()[i]) },
                dateOf = { row, i -> PersonalWordRows.shownDate(row, PersonalWordRows.Order.values()[i]) },
                label = ::rowLabel,
                searchHint = getString(R.string.dict_word_search_hint),
                noneText = getString(R.string.dict_words_none),
                noMatchText = getString(R.string.dict_word_search_empty),
                primary = WordListDialog.Action({
                    getString(if (reweighted) R.string.dict_word_forget_checked else R.string.dict_word_delete_checked)
                }) { words, _, close ->
                    confirmForget(lang, words, reweighted, close)
                },
                secondary = WordListDialog.Action({ on ->
                    getString(if (on) R.string.dict_word_lowercase_checked else R.string.dict_word_raise_checked)
                }) { words, capitalsOnly, close ->
                    if (capitalsOnly) writes.lowercase(lang, words, ::refresh) else writes.raise(lang, words, ::refresh)
                    close()
                },
                toggle = WordListDialog.Toggle(getString(R.string.dict_words_capitals_only), PersonalWordRows::capitalsOnly),
                // New words only: a word added here that a list holds moves to the other list.
                onLongPress = { word -> startActivity(WordSheetActivity.intent(this, word, lang)) },
                caseMark = PersonalWordRows::caseMark,
                onCase = { row ->
                    writes.setCase(lang, row.word, PersonalWordRows.caseToggle(row)) {
                        reloadInto(lang, reweighted) { dialog.setRows(it) }
                    }
                },
                add = if (reweighted) {
                    null
                } else {
                    WordListDialog.AddRow(getString(R.string.dict_words_add_hint), true, getString(R.string.dict_words_add)) { typed, count ->
                        addProblem(lang, typed, count) { reloadInto(lang, false) { dialog.setRows(it) } }
                    }
                },
            ),
        )
        dialog.show(rows)
    }

    /**
     * Reads the add row ([LearnedWordAdd.read]) and writes it, then [then]. The problem to show
     * under the field, "" for a blank field, null once the write is under way.
     */
    private fun addProblem(lang: String, typed: String, count: String, then: () -> Unit): String? {
        val (add, problem) = LearnedWordAdd.read(typed, count)
        when (problem) {
            LearnedWordAdd.Problem.BLANK -> return ""
            LearnedWordAdd.Problem.NOT_A_WORD -> return getString(R.string.dict_words_add_not_a_word)
            LearnedWordAdd.Problem.COUNT -> return getString(R.string.dict_words_add_count)
            null -> Unit
        }
        writes.add(lang, add!!) {
            Toast.makeText(this, getString(R.string.dict_words_added, add.display ?: add.word, add.count), Toast.LENGTH_SHORT).show()
            then()
            refresh()
        }
        return null
    }

    /** [lang]'s new words, or its [reweighted] list words, read and handed to [into] on the main thread. */
    private fun reloadInto(lang: String, reweighted: Boolean, into: (List<PersonalWordRows.Row>) -> Unit) {
        io.execute {
            val split = learnedSplit(lang) ?: return@execute
            val rows = if (reweighted) split.reweighted else split.newWords
            main.post { if (!isDestroyed) into(rows) }
        }
    }

    /** One confirmation for a whole batch, then one write and one reload. */
    private fun confirmForget(lang: String, words: List<String>, reweighted: Boolean, close: () -> Unit) {
        val message = if (reweighted) R.plurals.dict_reweighted_forget_confirm else R.plurals.dict_words_delete_confirm
        AlertDialog.Builder(this)
            .setMessage(resources.getQuantityString(message, words.size, words.size))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                writes.forget(lang, words) {
                    close()
                    refresh()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * The block list for one language: an add row, A to Z or the newest block first, a search, and
     * Unblock ticked. Each change reloads the keyboard once: a blocked word stays decodable until the
     * next dictionary load otherwise.
     */
    private fun showBlockedWords(lang: String, label: String) {
        io.execute {
            val rows = blockedRows(lang) ?: return@execute
            main.post { if (!isDestroyed) showBlockedWordsDialog(lang, label, rows) }
        }
    }

    private fun blockedRows(lang: String): List<PersonalWordRows.Row>? = try {
        KineticaDb.get(this).blockedWords().allForLanguage(lang).map { PersonalWordRows.Row(it.word, 0, it.addedAt, 0L) }
    } catch (e: RuntimeException) {
        toastLater(R.string.dict_db_error)
        null
    }

    private fun showBlockedWordsDialog(lang: String, label: String, rows: List<PersonalWordRows.Row>) {
        lateinit var dialog: WordListDialog
        dialog = WordListDialog(
            this,
            WordListDialog.Spec(
                title = getString(R.string.dict_blocked_title, label),
                help = null,
                orders = resources.getStringArray(R.array.dict_blocked_order_entries),
                order = blockedOrder.ordinal,
                onOrder = { blockedOrder = WordListRows.BlockedOrder.values()[it] },
                sort = { list, i -> WordListRows.orderedBlocked(list, WordListRows.BlockedOrder.values()[i]) },
                dateOf = { row, i -> WordListRows.shownBlockedDate(row, WordListRows.BlockedOrder.values()[i]) },
                label = { it.word },
                onLongPress = { word -> startActivity(WordSheetActivity.intent(this, word, lang)) },
                searchHint = getString(R.string.dict_blocked_search_hint),
                noneText = getString(R.string.dict_blocked_empty),
                noMatchText = getString(R.string.dict_blocked_search_empty),
                primary = WordListDialog.Action({ getString(R.string.dict_blocked_unblock_checked) }) { words, _, close ->
                    writes.setBlocked(lang, words, blocked = false, onDone = ::refresh)
                    close()
                },
                add = WordListDialog.AddRow(getString(R.string.dict_blocked_add_hint), false, getString(R.string.dict_blocked_add)) { typed, _ ->
                    val word = typed.trim().lowercase()
                    if (word.isEmpty()) return@AddRow ""
                    writes.setBlocked(lang, listOf(word), blocked = true) {
                        refresh()
                        io.execute {
                            val fresh = blockedRows(lang) ?: return@execute
                            main.post { if (!isDestroyed) dialog.setRows(fresh) }
                        }
                    }
                    null
                },
            ),
        )
        dialog.show(rows)
    }

    // -------------------------------------------------------- base import

    private fun importBase(lang: String, uri: Uri) {
        io.execute {
            try {
                // Merge against the bundled primary, never a previous import, so re-importing
                // replaces and never compounds.
                val primary = assets.open("dictionaries/${lang}_wordlist.txt")
                    .bufferedReader().use { DictionaryMerger.readPrimary(it) }
                val result = contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    DictionaryMerger.merge(primary, it, lang)
                } ?: throw IOException("cannot open $uri")
                if (result.aospParsed == 0) {
                    toastLater(R.string.dict_import_not_wordlist)
                    return@execute
                }
                // Row by row to a file of its own, renamed once whole: no copy of the list in memory,
                // and a failure leaves the import in use as it was.
                val pending = DictionaryStore.pendingOverride(this, lang)
                pending.bufferedWriter().use { out ->
                    for ((w, c) in result.rows) out.append(w).append('\t').append(c.toString()).append('\n')
                }
                if (!pending.renameTo(DictionaryStore.wordlistOverride(this, lang))) {
                    pending.delete()
                    throw IOException("cannot replace the imported list for $lang")
                }
                DictionaryStore.writeInfo(
                    this, lang,
                    DictionaryStore.Info(
                        source = getString(R.string.dict_source_aosp),
                        words = result.rows.size,
                        added = result.added,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                DictionaryStore.clearFailure(this, lang)
                main.post {
                    if (!isDestroyed) {
                        bumpGeneration()
                        val done = if (result.dropped > 0) {
                            getString(R.string.dict_import_done_capped, result.added, result.dropped)
                        } else {
                            getString(R.string.dict_import_done, result.added)
                        }
                        Toast.makeText(this, done, Toast.LENGTH_LONG).show()
                        refresh()
                    }
                }
            } catch (e: IOException) {
                toastLater(R.string.dict_import_failed)
            } catch (e: OutOfMemoryError) {
                // The merge is capped, but the phone's heap may still be short: nothing is written.
                DictionaryStore.pendingOverride(this, lang).delete()
                toastLater(R.string.dict_import_too_large)
            }
        }
    }

    // ---------------------------------------------------- personal im/export

    private fun exportPersonal(lang: String, uri: Uri) {
        io.execute {
            try {
                val rows = KineticaDb.get(this).userWords().allForLanguage(lang)
                val arr = JSONArray()
                for (r in rows) {
                    val o = JSONObject().put("word", r.word).put("count", r.frequency)
                    r.display?.let { o.put("display", it).put("caseVotes", r.caseVotes) }
                    arr.put(o)
                }
                val doc = JSONObject()
                    .put("format", "kinetica-personal-1")
                    .put("lang", lang)
                    .put("words", arr)
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(doc.toString(2))
                } ?: throw IOException("cannot open $uri")
                toastLater(R.string.dict_export_done, rows.size)
            } catch (e: IOException) {
                toastLater(R.string.dict_export_failed)
            } catch (e: RuntimeException) {
                toastLater(R.string.dict_export_failed)
            }
        }
    }

    private fun importPersonal(lang: String, uri: Uri) {
        // Merge or replace, asked at import time: merging is the safe default for topping up from
        // a backup, but restoring a curated export onto a polluted dictionary needs a clean slate.
        AlertDialog.Builder(this)
            .setTitle(R.string.dict_personal_import_mode_title)
            .setMessage(R.string.dict_personal_import_mode_message)
            .setPositiveButton(R.string.dict_personal_import_merge) { _, _ ->
                runPersonalImport(lang, uri, replace = false)
            }
            .setNegativeButton(R.string.dict_personal_import_replace) { _, _ ->
                runPersonalImport(lang, uri, replace = true)
            }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    private fun runPersonalImport(lang: String, uri: Uri, replace: Boolean) {
        io.execute {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    it.readText()
                } ?: throw IOException("cannot open $uri")
                val doc = JSONObject(text)
                val words = doc.getJSONArray("words")
                val dao = KineticaDb.get(this).userWords()
                val now = System.currentTimeMillis()
                // Clear only after the file parsed as a personal export, so a wrong file picked in
                // replace mode cannot wipe the language.
                if (replace) dao.clearLanguage(lang)
                var imported = 0
                for (i in 0 until words.length()) {
                    val o = words.getJSONObject(i)
                    val written = o.getString("word")
                    val word = written.lowercase()
                    val count = o.getInt("count")
                    // A capital from an export, or a word written with one.
                    val display = o.optString("display", "").ifEmpty { written.takeIf { it != word } }
                        ?.takeIf { it.lowercase() == word }
                    if (word.isEmpty() || word.length > KineticaConstants.MAX_WORD_LEN || count < 1) continue
                    if (!WORD_RE.matches(word)) continue
                    // An import is deliberate: clamp up to the merge floor so every imported word
                    // decodes at once instead of waiting out the anti-accident gate
                    // (KineticaConstants.PERSONAL_MERGE_MIN_COUNT).
                    dao.upsertAdd(
                        word, lang,
                        count.coerceIn(
                            KineticaConstants.PERSONAL_MERGE_MIN_COUNT,
                            MAX_IMPORT_COUNT,
                        ),
                        now,
                    )
                    if (display != null) {
                        // The file's own votes when it carries them, an unsettled or voted-down
                        // capital included; a capital written in the word is settled.
                        val votes = if (o.has("caseVotes")) o.getInt("caseVotes") else KineticaConstants.LEARNED_CAPITAL_MIN_VOTES
                        dao.setCase(word, lang, display, DictionaryLoader.storedCaseVotes(votes))
                    }
                    imported++
                }
                main.post {
                    if (!isDestroyed) {
                        bumpGeneration()
                        Toast.makeText(
                            this,
                            getString(R.string.dict_personal_import_done, imported),
                            Toast.LENGTH_LONG,
                        ).show()
                        refresh()
                    }
                }
            } catch (e: IOException) {
                toastLater(R.string.dict_import_failed)
            } catch (e: JSONException) {
                toastLater(R.string.dict_import_not_personal)
            } catch (e: RuntimeException) {
                toastLater(R.string.dict_import_failed)
            }
        }
    }

    private fun toastLater(resId: Int, vararg args: Any) {
        main.post {
            if (!isDestroyed) {
                Toast.makeText(this, getString(resId, *args), Toast.LENGTH_LONG).show()
            }
        }
    }

    private companion object {
        // Same shape the IME accepts when learning; keeps imports sane.
        val WORD_RE = Regex("^\\p{L}+(?:'\\p{L}+)*$")
        const val MAX_IMPORT_COUNT = BackupRun.MAX_IMPORT_COUNT
    }
}
