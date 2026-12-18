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

import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.settings.KaomojiOffer
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.ShortcutKind
import com.kinetica.keyboard.settings.ShortcutKinds
import com.kinetica.keyboard.ui.ExtraCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #81: the kaomoji key mode beside the emoji one, and the kaomoji action. Both hidden while Keys >
 * Kaomoji and symbols is off; a choice stored before stays where an editor would lose it.
 */
class KaomojiKeyModeTest {

    private fun board() = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("comma", KeyType.CHAR, ",", ",", 0.15f, 0.75f, 0.1f, 0.25f, alternates = listOf("_", "[")),
            Key("space", KeyType.SPACE, "", " ", 0.25f, 0.75f, 0.5f, 0.25f),
            Key("period", KeyType.CHAR, ".", ".", 0.75f, 0.75f, 0.1f, 0.25f, alternates = listOf("…")),
        ),
    )

    private fun key(id: String, prefs: Map<String, Any>): Key =
        AlphaLayouts.build(board(), MapPrefs.config(prefs), FieldKind.TEXT).keys.first { it.id == id }

    private val action = ShortcutKind.Action(EditorAction.KAOMOJI)

    @Test
    fun theKeyRunsTheActionAndKeepsItsCharacterInItsMenu() {
        val k = key("comma", mapOf(Prefs.COMMA_MODE to "kaomoji", Prefs.KAOMOJI to "pane"))
        assertEquals(LayoutMutations.ACTION_KAOMOJI, k.output)
        assertEquals(ActionRow.KAOMOJI_GLYPH, k.label)
        assertEquals(listOf(",", "_", "["), k.alternates)
        val p = key("period", mapOf(Prefs.PERIOD_MODE to "kaomoji", Prefs.KAOMOJI to "tabs"))
        assertEquals(LayoutMutations.ACTION_KAOMOJI, p.output)
        assertEquals(listOf(".", "…"), p.alternates)
    }

    @Test
    fun underOffTheKeyIsTheCommaAgain() {
        val config = MapPrefs.config(mapOf(Prefs.COMMA_MODE to "kaomoji", Prefs.PERIOD_MODE to "kaomoji"))
        assertEquals("keep", config.commaMode)
        assertEquals("keep", config.periodMode)
        assertEquals(",", key("comma", mapOf(Prefs.COMMA_MODE to "kaomoji")).output)
        assertEquals("kaomoji", MapPrefs.config(mapOf(Prefs.COMMA_MODE to "kaomoji", Prefs.KAOMOJI to "tabs")).commaMode)
    }

    @Test
    fun theActionIsHiddenFromTheBarAndTheMenuUnderOff() {
        val chosen = setOf(EditorAction.SETTINGS.name, EditorAction.KAOMOJI.name)
        assertEquals(listOf(EditorAction.SETTINGS), ActionRow.resolve(chosen, 1, 10))
        assertEquals(listOf(EditorAction.SETTINGS, EditorAction.KAOMOJI), ActionRow.resolve(chosen, 1, 10, kaomoji = true))
        assertFalse(ActionRow.available(EditorAction.KAOMOJI, 1, kaomoji = false))
        assertTrue(ActionRow.available(EditorAction.KAOMOJI, 1, kaomoji = true))
    }

    @Test
    fun theEditorsOfferTheActionOnlyUnderOnOrWhereStored() {
        for (kinds in listOf(ShortcutKinds.chords, ShortcutKinds.edgeSwipes, ShortcutKinds.expansions, ShortcutKinds.editPage)) {
            assertTrue("every list carries it to filter", action in kinds)
            assertFalse(action in KaomojiOffer.shortcutKinds(kinds, ExtraCatalog.OFF, null))
            assertTrue(action in KaomojiOffer.shortcutKinds(kinds, ExtraCatalog.PANE, null))
            // A binding saved before the switch went off opens on itself, not on Text.
            val kept = KaomojiOffer.shortcutKinds(kinds, ExtraCatalog.OFF, EditorAction.KAOMOJI.output)
            assertEquals(action, kept[ShortcutKinds.decodeIn(kept, EditorAction.KAOMOJI.output).first])
        }
        assertFalse(KaomojiOffer.listed(EditorAction.KAOMOJI, ExtraCatalog.OFF, chosen = false))
        assertTrue(KaomojiOffer.listed(EditorAction.KAOMOJI, ExtraCatalog.OFF, chosen = true))
        assertTrue(KaomojiOffer.listed(EditorAction.KAOMOJI, ExtraCatalog.TABS, chosen = false))
        assertTrue(KaomojiOffer.listed(EditorAction.PASTE, ExtraCatalog.OFF, chosen = false))
    }

    @Test
    fun theKeyListsOfferTheModeOnlyUnderOnOrWhereStored() {
        val values = listOf("keep", "remove", "emoji", "kaomoji")
        assertEquals(listOf(0, 1, 2), KaomojiOffer.keyModes(values, ExtraCatalog.OFF, "keep"))
        assertEquals(listOf(0, 1, 2, 3), KaomojiOffer.keyModes(values, ExtraCatalog.OFF, "kaomoji"))
        assertEquals(listOf(0, 1, 2, 3), KaomojiOffer.keyModes(values, ExtraCatalog.PANE, "keep"))
    }
}
