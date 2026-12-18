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

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.engine.KineticaConstants
import java.util.concurrent.ExecutorService

/**
 * Every write the word lists and the word sheet make, in one place so both say the same thing to
 * the database. Each runs on [io], then bumps [Prefs.DICT_GENERATION] once on the main thread: one
 * reload per action, however many words it covers. Otherwise a row left Room but its word stayed
 * in the resident trie and the live counts until the next load.
 *
 * The writes are the ones the screen always made: an add through [LearnedWordAdd] (a count raised,
 * never lowered), one commit more, the capital dropped, the row deleted, the block set or lifted.
 */
internal class WordWrites(private val activity: AppCompatActivity, private val io: ExecutorService) {

    private val main = Handler(Looper.getMainLooper())

    /** A word added by hand, or raised to a count: [LearnedWordAdd.write], so `addTyped`. */
    fun add(lang: String, add: LearnedWordAdd.Add, onDone: () -> Unit) = write(onDone, null) { db ->
        LearnedWordAdd.write(db.userWords(), lang, add, System.currentTimeMillis())
    }

    /** One commit more for each of [words], as sliding it up on the bar gives. */
    fun raise(lang: String, words: List<String>, onDone: () -> Unit) =
        write(onDone, activity.resources.getQuantityString(R.plurals.dict_words_raised, words.size, words.size)) { db ->
            val dao = db.userWords()
            val now = System.currentTimeMillis()
            for (w in words) dao.upsertAdd(w.lowercase(), lang, 1, now)
        }

    /**
     * Each of [words] set lowercase by hand, the count kept: the lowercase is stored as its case,
     * locked, so later capitals typed mid-sentence do not bring the capital back.
     */
    fun lowercase(lang: String, words: List<String>, onDone: () -> Unit) =
        write(onDone, activity.resources.getQuantityString(R.plurals.dict_words_lowercased, words.size, words.size)) { db ->
            val dao = db.userWords()
            for (w in words) dao.setCase(w.lowercase(), lang, w.lowercase(), KineticaConstants.CASE_VOTES_LOCKED)
        }

    /** [word]'s case set by hand to [display], locked: the Learned words case button. */
    fun setCase(lang: String, word: String, display: String, onDone: () -> Unit) = write(onDone, null) { db ->
        db.userWords().setCase(word.lowercase(), lang, display, KineticaConstants.CASE_VOTES_LOCKED)
    }

    /** The rows of [words] deleted: a new word is gone, a list word is back at the list's weight. */
    fun forget(lang: String, words: List<String>, onDone: () -> Unit) =
        write(onDone, activity.resources.getQuantityString(R.plurals.dict_words_deleted, words.size, words.size)) { db ->
            val dao = db.userWords()
            for (w in words) dao.delete(w.lowercase(), lang)
        }

    /**
     * Blocks or unblocks [words] in every enabled language, not only [lang]: a word two lists hold
     * would stay on offer from the other one (`kyra` is English rank 27341 and Italian 33065). Only
     * the languages enabled now, so a language added later keeps the word.
     */
    fun setBlocked(lang: String, words: List<String>, blocked: Boolean, onDone: () -> Unit) {
        val now = System.currentTimeMillis()
        val langs = (KeyboardConfig.from(prefs()).enabledLanguages + lang).distinct()
        write(onDone, null) { db ->
            val dao = db.blockedWords()
            for (w in words) {
                val word = w.lowercase()
                for (l in langs) if (blocked) dao.block(word, l, now) else dao.unblock(word, l)
            }
        }
    }

    /** Signals the IME that stored dictionary data changed. */
    fun bumpGeneration() {
        val p = prefs()
        p.edit().putInt(Prefs.DICT_GENERATION, p.getInt(Prefs.DICT_GENERATION, 0) + 1).apply()
    }

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(activity)

    private fun write(onDone: () -> Unit, done: String?, body: (KineticaDb) -> Unit) {
        io.execute {
            try {
                body(KineticaDb.get(activity))
            } catch (e: RuntimeException) {
                main.post {
                    if (!activity.isDestroyed) Toast.makeText(activity, R.string.dict_db_error, Toast.LENGTH_LONG).show()
                }
                return@execute
            }
            main.post {
                if (activity.isDestroyed) return@post
                bumpGeneration()
                if (done != null) Toast.makeText(activity, done, Toast.LENGTH_SHORT).show()
                onDone()
            }
        }
    }
}
