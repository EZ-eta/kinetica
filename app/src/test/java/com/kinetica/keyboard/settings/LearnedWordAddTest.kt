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

import com.kinetica.keyboard.data.UserWord
import com.kinetica.keyboard.data.UserWordDao
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.ime.learnedCapital
import com.kinetica.keyboard.ime.loadedUserRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/**
 * A user report: Learned words had no way to add a word, with its capitals and a count. An add
 * is suggested at once, keeps the capital typed, and never lowers a count already learned. The
 * screen has no JVM reach; the rules and the write are here, the merge as a load reads it.
 */
class LearnedWordAddTest {

    /** The queries an add and a load use, in memory; the defaults (`addTyped`) run as Room's would. */
    private class MemoryDao : UserWordDao {
        val rows = LinkedHashMap<Pair<String, String>, UserWord>()
        override fun insertIfAbsent(word: String, lang: String, now: Long) {
            rows.getOrPut(word to lang) { UserWord(word, lang, 0, now, addedAt = now) }
        }
        override fun addWeight(word: String, lang: String, amount: Int, now: Long) {
            rows[word to lang]?.let { rows[word to lang] = it.copy(frequency = maxOf(0, it.frequency + amount), updatedAt = now) }
        }
        override fun storedCount(word: String, lang: String): Int? = rows[word to lang]?.frequency
        override fun rowFor(word: String, lang: String): UserWord? = rows[word to lang]
        override fun setCase(word: String, lang: String, display: String?, votes: Int) {
            rows[word to lang]?.let { rows[word to lang] = it.copy(display = display, caseVotes = votes) }
        }
        private fun of(lang: String) = rows.values.filter { it.lang == lang }.sortedByDescending { it.frequency }
        override fun topN(lang: String, limit: Int) = of(lang).take(limit)
        override fun withCapitals(lang: String, limit: Int) = of(lang).filter { it.display != null }.take(limit)
        override fun mergeable(lang: String, floor: Int, limit: Int) = of(lang).filter { it.frequency >= floor }.take(limit)
        override fun allForLanguage(lang: String) = of(lang).filter { it.frequency > 0 }.sortedBy { it.word }
        override fun delete(word: String, lang: String) { rows.remove(word to lang) }
        override fun clearLanguage(lang: String) { rows.keys.removeAll { it.second == lang } }
        override fun countForLanguage(lang: String) = allForLanguage(lang).size
        override fun count() = rows.size
    }

    private fun add(typed: String, count: String = "") = LearnedWordAdd.read(typed, count).first!!

    @Test
    fun aTypedCapitalIsKeptAndTheKeyIsLowercase() {
        assertEquals(LearnedWordAdd.Add("pippo", "Pippo", KineticaConstants.PERSONAL_MERGE_MIN_COUNT), add(" Pippo "))
        assertEquals(LearnedWordAdd.Add("nasa", "NASA", 2), add("NASA"))
        assertEquals(LearnedWordAdd.Add("l'altro", null, 2), add("l'altro"))
        assertNull(add("pippo").display)
    }

    @Test
    fun theCountDefaultsToTheMergeFloorAndIsBounded() {
        assertEquals(KineticaConstants.PERSONAL_MERGE_MIN_COUNT, LearnedWordAdd.DEFAULT_COUNT)
        assertEquals(7, add("pippo", " 7 ").count)
        assertEquals(1, add("pippo", "1").count)
        assertEquals(BackupRun.MAX_IMPORT_COUNT, add("pippo", "999999").count)
    }

    @Test
    fun whatIsNoWordOrNoCountIsRefused() {
        assertEquals(LearnedWordAdd.Problem.BLANK, LearnedWordAdd.read("  ", "2").second)
        assertEquals(LearnedWordAdd.Problem.NOT_A_WORD, LearnedWordAdd.read("a1", "2").second)
        assertEquals(LearnedWordAdd.Problem.NOT_A_WORD, LearnedWordAdd.read("two words", "2").second)
        assertEquals(LearnedWordAdd.Problem.NOT_A_WORD, LearnedWordAdd.read("a".repeat(KineticaConstants.MAX_WORD_LEN + 1), "2").second)
        assertEquals(LearnedWordAdd.Problem.COUNT, LearnedWordAdd.read("pippo", "0").second)
        assertEquals(LearnedWordAdd.Problem.COUNT, LearnedWordAdd.read("pippo", "two").second)
    }

    @Test
    fun anAddIsSuggestedAtOnceWithItsCapital() {
        val dao = MemoryDao()
        LearnedWordAdd.write(dao, "it", add("Pippo"), now = 10L)
        // As the next load reads the rows.
        val rows = loadedUserRows(
            dao.topN("it", 5000),
            dao.withCapitals("it", 5000),
            dao.mergeable("it", KineticaConstants.PERSONAL_MERGE_MIN_COUNT, 20000),
        )
        val extra = DictionaryLoader.userWordsForMerge(rows.map { it.word to it.frequency })
        val dict = DictionaryLoader.load(BufferedReader(StringReader("ciao\t900000\n")), extra)
        assertTrue("an added word must merge into the trie", dict.trie.contains("pippo"))
        val cases = DictionaryLoader.learnedCases(rows.map { Triple(it.word, it.display, it.caseVotes) })
        assertEquals("Pippo", learnedCapital("pippo", cases["pippo"]))
        assertEquals(10L, dao.rows.getValue("pippo" to "it").addedAt)
    }

    @Test
    fun anAddNeverLowersALearnedCountAndRaisesALowerOne() {
        val dao = MemoryDao()
        dao.upsertAdd("pippo", "it", 9, 1L)
        LearnedWordAdd.write(dao, "it", add("pippo", "2"), now = 2L)
        assertEquals(9, dao.storedCount("pippo", "it"))
        LearnedWordAdd.write(dao, "it", add("pippo", "12"), now = 3L)
        assertEquals(12, dao.storedCount("pippo", "it"))
        // Filed in its own language only.
        assertNull(dao.storedCount("pippo", "en"))
    }

    @Test
    fun aLowercaseAddKeepsAStoredCapital() {
        val dao = MemoryDao()
        LearnedWordAdd.write(dao, "it", add("Pippo"), now = 1L)
        LearnedWordAdd.write(dao, "it", add("pippo", "5"), now = 2L)
        val row = dao.rows.getValue("pippo" to "it")
        assertEquals("Pippo", row.display)
        // Typed with its capital here: set by hand, so locked against votes.
        assertEquals(KineticaConstants.CASE_VOTES_LOCKED, row.caseVotes)
        assertEquals(5, row.frequency)
    }
}
