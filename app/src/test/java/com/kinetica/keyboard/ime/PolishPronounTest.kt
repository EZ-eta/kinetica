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

import com.kinetica.keyboard.engine.BigramTable
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.LanguageMomentum
import com.kinetica.keyboard.engine.SharedWordFiling
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.keys.AutoCapitalization
import com.kinetica.keyboard.settings.LanguageMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * A user on v3.2.0: Polish `on i ona` and `my i wy` under Follow wrote `I`, since the bundled lists
 * file `on` and `my` English by the margin. Replayed on the real lists, filing and momentum as the
 * IME runs them, English active.
 */
class PolishPronounTest {

    @Test
    fun aListHoldsLoneIOnlyAsACommonWord() {
        for (lang in listOf("pl", "it", "no", "cs")) assertTrue(lang, holdsLoneI(predictor(lang)))
        for (lang in listOf("ro", "pt", "pt_pt", "es", "fr", "nl", "de")) assertFalse(lang, holdsLoneI(predictor(lang)))
    }

    @Test
    fun polishIAfterAShortSharedWordStaysLowercase() {
        val written = replay("en", "pl", "wczoraj on i ona poszli do kina a my i wy zostaliśmy w domu")
        assertEquals(listOf("i", "i"), written)
    }

    @Test
    fun polishPhrasesFirstInTheTextFollowTheLean() {
        // After Polish typed earlier in the session, a new message opening on `on i ona`.
        assertEquals(listOf("i"), replay("en", "pl", "on i ona", before = "nie wiem czy to prawda"))
        assertEquals(listOf("i"), replay("en", "pl", "my i wy", before = "nie wiem czy to prawda"))
    }

    @Test
    fun theRuleBeforeWroteThePronounThere() {
        // The same text with the previous word's filing alone: the filing of `on` and `my` is English.
        assertEquals(listOf("I", "I"), replay("en", "pl", "wczoraj on i ona poszli do kina a my i wy", anchored = false))
    }

    @Test
    fun englishAndItalianAroundIKeepTheirCase() {
        assertEquals(listOf("I"), replay("it", "en", "the time but i can also switch"))
        assertEquals(listOf("I"), replay("it", "en", "it was fine and so i think"))
        assertEquals(listOf("I", "I"), replay("it", "en", "like i i was her brother"))
        assertEquals(listOf("i"), replay("en", "it", "queste sono i ragazzi"))
        assertEquals(listOf("i"), replay("en", "it", "come sono stato i vostri risultati"))
    }

    /**
     * Each word filed and observed as the IME does, the case `i` is written in collected. [before]
     * is typed first, its `i` not collected.
     */
    private fun replay(active: String, other: String, text: String, before: String = "", anchored: Boolean = true): List<String> {
        val residents = listOf(predictor(active) to active, predictor(other) to other)
        val langs = listOf(active, other)
        val filing = SharedWordFiling()
        val momentum = LanguageMomentum()
        val cue = FollowCue()
        val iShared = residents.any { (p, l) -> l != "en" && holdsLoneI(p) }
        var filed: String? = null
        var anchor: String? = null
        val out = ArrayList<String>()
        val words = before.split(' ').filter { it.isNotEmpty() }.map { it to false } + text.split(' ').map { it to true }
        for ((word, collect) in words) {
            if (word == "i" && collect) {
                val lang = pronounLanguage(LanguageMode.FOLLOW, active, cue.shown, filed, anchor, anchored && iShared)
                out.add(AutoCapitalization.forWord(word, lang, other))
            }
            val held = heldByResidents(word, residents, listsOnly = true)
            val f = filing.languageFor(held, other, langs)
            filed = f
            if (anchorsPronoun(word, held.size)) anchor = f
            momentum.observe(residents.associate { (p, l) -> l to p.momentumScore(word) })
            cue.onFront(momentum.front(langs), active)
        }
        return out
    }

    private companion object {
        private val g = TestData.qwertyGeometry()
        private val cache = HashMap<String, WordPredictor>()

        private fun assetPath(name: String): Path {
            val direct = Paths.get("src/main/assets/dictionaries/$name")
            if (Files.exists(direct)) return direct
            return Paths.get("app/src/main/assets/dictionaries/$name")
        }

        fun predictor(lang: String): WordPredictor = cache.getOrPut(lang) {
            val w = assetPath("${lang}_wordlist.txt")
            assumeTrue("$lang assets not found", Files.exists(w))
            val dict = Files.newBufferedReader(w).use { DictionaryLoader.load(it) }
            WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, language = lang)
        }
    }
}
