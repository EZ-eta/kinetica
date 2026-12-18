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
    private val symbols = EmojiCatalog.Group("Text symbols", "→", listOf(EmojiCatalog.Entry("→", "arrow", 0)))

    private val extra = setOf("(^_^)", "→")

    private val uses = listOf(
        EmojiRecents.Use("😀", 5, 10),
        EmojiRecents.Use("(^_^)", 4, 20),
        EmojiRecents.Use("→", 3, 30),
        EmojiRecents.Use("❤️", 2, 40),
    )

    private fun recents(mode: String, pane: Pane) = ExtraCatalog.recents(uses, mode, pane, { it in extra })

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
        assertTrue(ExtraCatalog.emojiPaneTabs(ExtraCatalog.OFF, kaomoji, symbols).isEmpty())
        assertEquals(Scope.EMOJI, ExtraCatalog.scope(Pane.EMOJI, ExtraCatalog.OFF))
        assertEquals(listOf("😀", "❤️"), recents(ExtraCatalog.OFF, Pane.EMOJI))
    }

    @Test
    fun tabsAddTwoTabsToTheEmojiPane() {
        assertEquals(Opens.EMOJI_PANE_TAB, ExtraCatalog.opens(ExtraCatalog.TABS))
        assertTrue(ExtraCatalog.offered(ExtraCatalog.TABS))
        assertEquals(listOf(kaomoji, symbols), ExtraCatalog.emojiPaneTabs(ExtraCatalog.TABS, kaomoji, symbols))
        // A set the font draws nothing of adds no tab.
        assertEquals(listOf(symbols), ExtraCatalog.emojiPaneTabs(ExtraCatalog.TABS, null, symbols))
        assertEquals(Scope.BOTH, ExtraCatalog.scope(Pane.EMOJI, ExtraCatalog.TABS))
        assertEquals(listOf("😀", "(^_^)", "→", "❤️"), recents(ExtraCatalog.TABS, Pane.EMOJI))
    }

    @Test
    fun ownPaneKeepsTheEmojiPaneAsItWas() {
        assertEquals(Opens.OWN_PANE, ExtraCatalog.opens(ExtraCatalog.PANE))
        assertTrue(ExtraCatalog.offered(ExtraCatalog.PANE))
        assertTrue(ExtraCatalog.emojiPaneTabs(ExtraCatalog.PANE, kaomoji, symbols).isEmpty())
        assertEquals(Scope.EMOJI, ExtraCatalog.scope(Pane.EMOJI, ExtraCatalog.PANE))
        assertEquals(Scope.EXTRA, ExtraCatalog.scope(Pane.OWN, ExtraCatalog.PANE))
        assertEquals(listOf("😀", "❤️"), recents(ExtraCatalog.PANE, Pane.EMOJI))
        assertEquals(listOf("(^_^)", "→"), recents(ExtraCatalog.PANE, Pane.OWN))
    }
}
