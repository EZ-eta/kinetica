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

import com.kinetica.keyboard.ui.ExtraCatalog.Opens
import com.kinetica.keyboard.ui.ExtraCatalog.Pane
import com.kinetica.keyboard.ui.ExtraCatalog.Scope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keys > Kaomoji and symbols: the three choices' routing, tabs and recents. */
class ExtraCatalogTest {

    private val kaomoji = EmojiCatalog.Group("Kaomoji", "(^_^)", listOf(EmojiCatalog.Entry("(^_^)", "smile", 0)), 3)
    private val own = EmojiCatalog.Group("Yours", "✎", listOf(EmojiCatalog.Entry("uwu", "", 0)))
    private val symbols = EmojiCatalog.Group("Text symbols", "→", listOf(EmojiCatalog.Entry("→", "arrow", 0)))

    /** A set no tab shows: reading it only slows the emoji pane. */
    private fun unread(): EmojiCatalog.Group = error("a set was read that no tab shows")

    private val extra = setOf("(^_^)", "→")

    private val uses = listOf(
        EmojiRecents.Use("😀", 5, 10),
        EmojiRecents.Use("(^_^)", 4, 20),
        EmojiRecents.Use("→", 3, 30),
        EmojiRecents.Use("❤️", 2, 40),
    )

    /** The phone's font check: one character, with or without its selector; a run is no glyph. */
    private fun hasGlyph(text: String): Boolean = text.codePoints().filter { it != 0xFE0F }.count() == 1L

    private fun recents(mode: String, pane: Pane, isExtra: (String) -> Boolean = { it in extra }) =
        ExtraCatalog.recents(uses, mode, pane, { it !in extra }, isExtra, ::hasGlyph)

    @Test
    fun offIsTheDefaultAndAnUnknownValueReadsAsOff() {
        assertEquals(ExtraCatalog.OFF, ExtraCatalog.mode(null))
        assertEquals(ExtraCatalog.OFF, ExtraCatalog.mode("sideways"))
        for (m in ExtraCatalog.MODES) assertEquals(m, ExtraCatalog.mode(m))
    }

    @Test
    fun offOpensNothingAndOffersNothing() {
        assertEquals(Opens.NOTHING, ExtraCatalog.opens(ExtraCatalog.OFF))
        assertFalse(ExtraCatalog.offered(ExtraCatalog.OFF))
        assertTrue(ExtraCatalog.emojiPaneTabs(ExtraCatalog.OFF, listOf(own), ::unread, ::unread).isEmpty())
        assertEquals(Scope.EMOJI, ExtraCatalog.scope(Pane.EMOJI, ExtraCatalog.OFF))
        assertEquals(listOf("😀", "❤️"), recents(ExtraCatalog.OFF, Pane.EMOJI))
    }

    /** Checked as one glyph, every kaomoji picked was dropped from both panes and the search strip. */
    @Test
    fun aPickedKaomojiIsFrequentlyUsedThoughItIsNoSingleGlyph() {
        assertFalse(hasGlyph("(^_^)"))
        assertTrue("(^_^)" in recents(ExtraCatalog.PANE, Pane.OWN))
        assertTrue("(^_^)" in recents(ExtraCatalog.TABS, Pane.EMOJI))
        // An emoji the font has no glyph for is still left out.
        val family = EmojiRecents.Use("👨‍👩‍👧", 9, 1)
        val kept = ExtraCatalog.recents(uses + family, ExtraCatalog.TABS, Pane.EMOJI, { it !in extra }, { it in extra }, ::hasGlyph)
        assertFalse(family.emoji in kept)
    }

    /** A red heart the user added is an emoji too: the own pane dropped it before asking for its entries. */
    @Test
    fun anOwnEntryThatIsAnEmojiIsFrequentlyUsedInTheOwnPane() {
        val heart = listOf(EmojiRecents.Use("❤️", 3, 30))
        fun kept(mode: String, pane: Pane, own: Boolean) = ExtraCatalog.recents(heart, mode, pane, { true }, { own }, ::hasGlyph)
        assertEquals(listOf("❤️"), kept(ExtraCatalog.PANE, Pane.OWN, own = true))
        assertTrue(kept(ExtraCatalog.PANE, Pane.OWN, own = false).isEmpty())
        assertEquals(listOf("❤️"), kept(ExtraCatalog.PANE, Pane.EMOJI, own = true))
        assertEquals(listOf("❤️"), kept(ExtraCatalog.TABS, Pane.EMOJI, own = true))
    }

    /** What is in neither set, an entry since removed, shows nowhere. */
    @Test
    fun aPickNoSetHoldsIsNotOffered() {
        val gone = listOf(EmojiRecents.Use("(o_o)", 9, 50))
        for (mode in ExtraCatalog.MODES) for (pane in Pane.entries) {
            assertTrue("$mode $pane", ExtraCatalog.recents(gone, mode, pane, { false }, { false }, { true }).isEmpty())
        }
    }

    @Test
    fun offNeverReadsTheSecondSet() {
        assertEquals(listOf("😀", "❤️"), recents(ExtraCatalog.OFF, Pane.EMOJI) { error("the second set was read under off") })
    }

    @Test
    fun anEmojiIsKnownInAnyOfItsForms() {
        val c = EmojiAssetFiles.catalog
        for (e in listOf("😀", "❤️", "❤", "👍", "👍🏽", "👨‍👩‍👧")) assertTrue(e, c.holdsEmoji(e))
        for (e in listOf("→", "(^_^)", "↔\uFE0E", "★", "ok 👍🏽")) assertFalse(e, c.holdsEmoji(e))
    }

    @Test
    fun tabsAddTwoTabsToTheEmojiPane() {
        assertEquals(Opens.EMOJI_PANE_TAB, ExtraCatalog.opens(ExtraCatalog.TABS))
        assertTrue(ExtraCatalog.offered(ExtraCatalog.TABS))
        assertEquals(listOf(kaomoji, symbols), ExtraCatalog.emojiPaneTabs(ExtraCatalog.TABS, emptyList(), { kaomoji }, { symbols }))
        // A set the font draws nothing of adds no tab.
        assertEquals(listOf(symbols), ExtraCatalog.emojiPaneTabs(ExtraCatalog.TABS, emptyList(), { null }, { symbols }))
        // The user's own tab comes first, and only when it holds something.
        assertEquals(listOf(own, kaomoji, symbols), ExtraCatalog.emojiPaneTabs(ExtraCatalog.TABS, listOf(own), { kaomoji }, { symbols }))
        assertEquals(Scope.BOTH, ExtraCatalog.scope(Pane.EMOJI, ExtraCatalog.TABS))
        assertEquals(listOf("😀", "(^_^)", "→", "❤️"), recents(ExtraCatalog.TABS, Pane.EMOJI))
    }

    @Test
    fun ownPaneKeepsTheEmojiPaneAsItWas() {
        assertEquals(Opens.OWN_PANE, ExtraCatalog.opens(ExtraCatalog.PANE))
        assertTrue(ExtraCatalog.offered(ExtraCatalog.PANE))
        assertTrue(ExtraCatalog.emojiPaneTabs(ExtraCatalog.PANE, listOf(own), ::unread, ::unread).isEmpty())
        assertEquals(Scope.EMOJI, ExtraCatalog.scope(Pane.EMOJI, ExtraCatalog.PANE))
        assertEquals(Scope.EXTRA, ExtraCatalog.scope(Pane.OWN, ExtraCatalog.PANE))
        assertEquals(listOf("😀", "❤️"), recents(ExtraCatalog.PANE, Pane.EMOJI))
        assertEquals(listOf("(^_^)", "→"), recents(ExtraCatalog.PANE, Pane.OWN))
    }
}
