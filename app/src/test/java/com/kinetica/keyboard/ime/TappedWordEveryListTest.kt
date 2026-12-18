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
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.WordPredictor
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Card L run E (zzlc): under Follow with Italian active, the 8 tapped words only the English list
 * holds never armed the autospace, since the test read the active list. On the real lists, Italian
 * first as the residents load them.
 */
class TappedWordEveryListTest {

    private val followItalianActive by lazy { listOf(predictor("it"), predictor("en")) }

    @Test
    fun anEnglishTappedWordArmsWithItalianActive() {
        val englishOnly = listOf(
            "quiet", "between", "request", "opportunity", "understanding", "particularly", "independently", "photographer",
        )
        for (w in englishOnly) {
            assertFalse("$w is not Italian", typedWordInAnyList(listOf(predictor("it")), w))
            assertTrue(w, typedWordInAnyList(followItalianActive, w))
            assertTrue(
                w,
                autospacesTappedWord(
                    enabled = true,
                    hasSwipeToken = false,
                    literal = w,
                    literalIsWord = typedWordInAnyList(followItalianActive, w),
                    literalIsStandaloneLetter = false,
                    addressField = false,
                    joinedToWhatPrecedes = false,
                    joinedTokenIsWord = false,
                    joinedByApostrophe = false,
                    carriesNoToken = false,
                ),
            )
        }
        // `because`: the Italian list holds it capitalized only; the English list as typed.
        assertTrue(typedWordInAnyList(followItalianActive, "because"))
    }

    @Test
    fun noListStillMeansNoWordAndTheCaseRuleHolds() {
        assertFalse(typedWordInAnyList(followItalianActive, "betwen"))
        assertFalse(typedWordInAnyList(followItalianActive, "perche"))
        assertTrue(typedWordInAnyList(followItalianActive, "perché"))
        assertFalse(typedWordInAnyList(emptyList(), "between"))
    }

    @Test
    fun theArmAndTheWakeBothAskEveryList() {
        // The service has no JVM reach: both sites of the test read the resident lists.
        val src = ImeSources.declaring("fun armForTappedWord(").text
        assertTrue(src.contains("literalIsWord = typedWordInAnyList(ime.residents.lists(), literal),"))
        assertTrue(src.contains("literalIsWord = typedWordInAnyList(ime.residents.lists(), ime.wordState.lastLiteral),"))
        assertTrue(src.contains("return token.isNotEmpty() && lists.any { it.isWord(token) }"))
        assertFalse(src.contains("ime.residents.predictor?.let { p -> isTypedWord"))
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
