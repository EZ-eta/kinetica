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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The second set: the hand-written kaomoji, the generated text symbols, the parse they share
 * with the emoji and their search on their own lines' words (#81).
 */
class KaomojiSymbolsTest {

    @Test
    fun aGroupLineMayNameItsColumns() {
        val c = EmojiCatalog.parse(sequenceOf("@Wide\t(^_^)\t3", "(^_^)\tsmile", "@Plain\t→", "→\trightwards arrow"))
        assertEquals(listOf(3, EmojiCatalog.COLUMNS), c.groups.map { it.columns })
        assertEquals(listOf("(^_^)", "→"), c.groups.map { it.icon })
        // The emoji file names none: its grid stays eight wide.
        assertTrue(EmojiAssetFiles.catalog.groups.all { it.columns == EmojiCatalog.COLUMNS })
    }

    @Test
    fun ownWordsAreTheNameThenTheGroup() {
        val c = EmojiCatalog.parse(sequenceOf("@Happy\t(^_^)\t3", "(^_^)\tsmile content", "(^o^)\tcheer"))
        val w = c.ownWords()
        assertEquals(listOf("smile", "content", "happy"), w[0].other)
        assertTrue("the hand and name tiers stay the emoji's own", w.all { it.hand.isEmpty() && it.name.isEmpty() })
        // A line the font cannot draw keeps its slot, so the next line's words stay its own.
        val skipped = EmojiCatalog.parse(sequenceOf("@G\ta\t3", "a\tfirst", "b\tsecond", "c\tthird")) { it != "b" }
        assertEquals(listOf("third", "g"), skipped.ownWords()[skipped.entries.last().index].other)
    }

    @Test
    fun theKaomojiAreAboutTwoHundredInSevenGroups() {
        val k = EmojiAssetFiles.kaomoji
        assertEquals(
            listOf("Happy", "Love", "Sad", "Angry", "Surprise", "Animals", "Actions"),
            k.groups.map { it.name },
        )
        assertTrue("about 200, found ${k.entries.size}", k.entries.size in 180..240)
        val dupes = k.entries.groupBy { it.ch }.filterValues { it.size > 1 }.keys
        assertTrue("duplicated kaomoji: $dupes", dupes.isEmpty())
        assertTrue("three to a row", k.groups.all { it.columns == 3 })
        val bare = k.entries.filter { e -> k.ownWords()[e.index].other.size < 2 }
        assertTrue("kaomoji without search words: ${bare.map { it.ch }}", bare.isEmpty())
        val strange = k.groups.filter { g -> g.entries.none { it.ch == g.icon } }
        assertTrue("tab icons not in their own tab: ${strange.map { it.name }}", strange.isEmpty())
    }

    /**
     * The phone's font check as it answers: one character, or one with its variation selector,
     * true; a run of characters that is no ligature, false.
     */
    private fun hasGlyph(text: String): Boolean {
        val cps = text.codePoints().toArray().filter { it !in 0xFE00..0xFE0F }
        return cps.size == 1
    }

    @Test
    fun everyKaomojiAndItsTabPassTheFontCheckAsText() {
        val raw = EmojiAssetFiles.lines("kaomoji.tsv")
        val checked = EmojiCatalog.parse(raw.asSequence()) { EmojiCatalog.drawsAsText(it, ::hasGlyph) }
        assertEquals(EmojiAssetFiles.kaomoji.entries.size, checked.entries.size)
        assertEquals(EmojiAssetFiles.kaomoji.groups.map { it.name }, checked.groups.map { it.name })
        val symbols = EmojiCatalog.parse(EmojiAssetFiles.lines("symbols.tsv").asSequence()) { EmojiCatalog.drawsAsText(it, ::hasGlyph) }
        assertEquals(EmojiAssetFiles.symbols.entries.size, symbols.entries.size)
        // A character the font lacks still drops its line, and a text of nothing draws nothing.
        assertEquals(false, EmojiCatalog.drawsAsText("(^\u2028^)") { it != "\u2028" })
        assertEquals(false, EmojiCatalog.drawsAsText("\u200D\uFE0F ") { true })
    }

    @Test
    fun theSymbolsAreTenBlocksOfTextNotEmoji() {
        val s = EmojiAssetFiles.symbols
        assertEquals(
            listOf("Arrows", "Math", "Checks", "Stars", "Currency", "Shapes", "Letterlike", "Scripts", "Fractions", "Typographic"),
            s.groups.map { it.name },
        )
        assertTrue("about 800, found ${s.entries.size}", s.entries.size in 600..1000)
        val dupes = s.entries.groupBy { it.ch }.filterValues { it.size > 1 }.keys
        assertTrue("duplicated symbols: $dupes", dupes.isEmpty())
        // A symbol is drawn as text: never the emoji selector, and never an emoji on its own.
        val emojiSingles = EmojiAssetFiles.catalog.entries.map { it.ch }.filter { it.codePointCount(0, it.length) == 1 }.toSet()
        val asEmoji = s.entries.filter { it.ch.contains('️') || it.ch in emojiSingles }
        assertTrue("symbols drawn as emoji: ${asEmoji.map { it.ch }}", asEmoji.isEmpty())
        val chars = s.entries.map { it.ch }.toSet()
        for (ch in listOf("→", "⇒", "∞", "≠", "✓", "✗", "★", "€", "₹", "°", "½", "²", "₂", "™︎", "§", "…")) {
            assertTrue("$ch is missing", ch in chars)
        }
        assertTrue("every symbol has its name", s.entries.all { it.name.isNotBlank() })
    }

    @Test
    fun theSecondSetIsFoundByItsWords() {
        assertEquals("¯\\_(ツ)_/¯", EmojiAssetFiles.extraTop("shrug").first())
        assertEquals("(╯°□°)╯︵ ┻━┻", EmojiAssetFiles.extraTop("table flip").first())
        assertTrue("arrow finds the arrows", EmojiAssetFiles.extraTop("arrow").take(5).all { it in EmojiAssetFiles.symbols.texts })
        // Unicode's names: the half circles share the word, so ½ is on the first page, not first.
        val half = EmojiAssetFiles.extraTop("half", n = 5)
        assertTrue("½ in $half", "½" in half)
        // ₠, the euro-currency sign, ties on its words and comes first in Unicode order.
        assertTrue("€" in EmojiAssetFiles.extraTop("euro", n = 2))
        // A group's name finds its tab.
        val happy = EmojiAssetFiles.kaomoji.groups.first { it.name == "Happy" }.entries.map { it.ch }.toSet()
        val found = EmojiAssetFiles.extraTop("happy", n = 500)
        assertTrue("happy finds its whole tab", found.containsAll(happy))
    }

    @Test
    fun besideTheEmojiTheEmojiLeadsStay() {
        val emoji = EmojiSearch.Source(EmojiAssetFiles.catalog.entries, listOf(EmojiAssetFiles.words("en")))
        for (q in listOf("heart", "cat", "star", "smile")) {
            val alone = EmojiSearch.rank(q, listOf(emoji)).map { it.ch }
            val both = EmojiSearch.rank(q, listOf(emoji) + EmojiAssetFiles.extraSources).map { it.ch }
            assertEquals("$q: the emoji's first three", alone.take(3), both.take(3))
        }
        val top = EmojiSearch.rank("heart", listOf(emoji) + EmojiAssetFiles.extraSources, limit = 100).map { it.ch }
        assertTrue("a kaomoji with the word is offered too", top.any { it in EmojiAssetFiles.kaomoji.texts })
    }

    @Test
    fun aFoldedSetIsOneTabInItsOrder() {
        val k = EmojiAssetFiles.kaomoji
        val tab = k.folded("Kaomoji", "(^_^)")!!
        assertEquals(k.entries.map { it.ch }, tab.entries.map { it.ch })
        assertEquals(3, tab.columns)
        assertNull(EmojiCatalog(emptyList()).folded("Kaomoji", "x"))
    }
}
