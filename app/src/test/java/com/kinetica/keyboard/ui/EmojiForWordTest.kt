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

package com.kinetica.keyboard.ui

import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The bar's emoji for a word, on the real assets: whole keywords only, no function words. */
class EmojiForWordTest {

    private fun list(lang: String): Sequence<String> {
        val direct = Paths.get("src/main/assets/dictionaries/${lang}_wordlist.txt")
        val p = if (Files.exists(direct)) direct else Paths.get("app/src/main/assets/dictionaries/${lang}_wordlist.txt")
        assumeTrue(Files.exists(p))
        return Files.readAllLines(p).asSequence()
    }

    private fun index(vararg langs: String): Map<String, List<EmojiCatalog.Entry>> {
        val words = langs.map { EmojiCatalog.parseWords(EmojiAssetFiles.lines("kw_$it.tsv").asSequence()) }
        val stop = langs.flatMapTo(HashSet()) { EmojiForWord.stopWords(list(it)) }
        return EmojiForWord.build(EmojiAssetFiles.catalog.entries, words, stop)
    }

    private val en by lazy { index("en") }
    private val enIt by lazy { index("en", "it") }

    private fun chars(index: Map<String, List<EmojiCatalog.Entry>>, word: String) =
        EmojiForWord.lookup(index, word).map { it.ch.replace("️", "") }

    @Test
    fun aWordNamingOneEmojiOffersItFirst() {
        assertEquals("🍕", chars(en, "pizza").first())
        assertEquals("🍕", chars(enIt, "Pizza").first())
    }

    @Test
    fun keywordsOfferTheirEmoji() {
        assertTrue(chars(en, "haha").isNotEmpty())
        assertTrue(chars(en, "lol").isNotEmpty())
        assertTrue(chars(en, "sad").isNotEmpty())
    }

    @Test
    fun functionWordsOfferNothing() {
        for (w in listOf("a", "the", "you", "i", "what", "this")) assertTrue(w, chars(en, w).isEmpty())
        // Italian's own: `a` is a CLDR keyword on the walkers facing right, `the` on the hot drink.
        for (w in listOf("a", "the", "di", "che", "la", "e")) assertTrue(w, chars(enIt, w).isEmpty())
    }

    @Test
    fun aPieceOfAPhraseOffersNothing() {
        // Words of names and phrases ("flag: United States", "face without mouth"), never one alone.
        for (w in listOf("united", "islands", "without", "with")) assertTrue(w, chars(en, w).isEmpty())
    }

    @Test
    fun commonEmojiWordsSurviveTheCut() {
        for (w in listOf("good", "yes", "ok", "love")) assertTrue(w, chars(en, w).isNotEmpty())
        assertTrue(chars(enIt, "grazie").isNotEmpty())
    }

    @Test
    fun accentsFoldAndTwoAtMost() {
        assertEquals("☕", chars(index("it"), "caffè").first())
        assertTrue(chars(en, "love").size <= EmojiForWord.MAX)
    }

    @Test
    fun onlyTheEnabledLanguagesAreRead() {
        assertTrue(chars(en, "grazie").isEmpty())
    }

    @Test
    fun twoWordsOfferNothing() {
        assertTrue(chars(en, "pizza pizza").isEmpty())
    }
}
