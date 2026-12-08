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

import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A user's ask: an emoji key in place of the comma or the period, beside the other choices
 * for those keys. The key opens the picker and keeps its character in its long-press menu.
 */
class EmojiKeyModeTest {

    private val emoji = LayoutMutations.EMOJI_ALTERNATE

    private fun board() = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("comma", KeyType.CHAR, ",", ",", 0.15f, 0.75f, 0.1f, 0.25f, alternates = listOf("_", "[")),
            Key("space", KeyType.SPACE, "", " ", 0.25f, 0.75f, 0.5f, 0.25f),
            Key("period", KeyType.CHAR, ".", ".", 0.75f, 0.75f, 0.1f, 0.25f, alternates = listOf("…")),
        ),
    )

    private fun key(id: String, prefs: Map<String, Any>, field: FieldKind = FieldKind.TEXT): Key =
        AlphaLayouts.build(board(), MapPrefs.config(prefs), field).keys.first { it.id == id }

    @Test
    fun theSettingKeepsTheEmojiModeForBothKeys() {
        val config = MapPrefs.config(mapOf(Prefs.COMMA_MODE to "emoji", Prefs.PERIOD_MODE to "emoji"))
        assertEquals("emoji", config.commaMode)
        assertEquals("emoji", config.periodMode)
    }

    @Test
    fun theCommaOpensThePickerAndKeepsTheCommaInItsMenu() {
        // With the emoji long-press on too: the key is the picker, so its menu does not list it again.
        val k = key("comma", mapOf(Prefs.COMMA_MODE to "emoji", Prefs.EMOJI_KEY to true))
        assertEquals(KeyType.CHAR, k.type)
        assertEquals(emoji, k.output)
        assertEquals(emoji, k.label)
        assertEquals(listOf(",", "_", "["), k.alternates)
    }

    @Test
    fun thePeriodOpensThePickerAndKeepsThePeriodInItsMenu() {
        val k = key("period", mapOf(Prefs.PERIOD_MODE to "emoji"))
        assertEquals(emoji, k.output)
        assertEquals(listOf(".", "…"), k.alternates)
        // The comma it sits beside is untouched.
        assertEquals(",", key("comma", mapOf(Prefs.PERIOD_MODE to "emoji")).output)
    }

    @Test
    fun anAddressFieldLeavesTheChosenKeyAsSet() {
        assertEquals(emoji, key("comma", mapOf(Prefs.COMMA_MODE to "emoji"), FieldKind.EMAIL).output)
        val period = key("period", mapOf(Prefs.PERIOD_MODE to "emoji"), FieldKind.URL)
        assertEquals(emoji, period.output)
        assertTrue(".com" !in period.alternates)
    }

    @Test
    fun aTapOpensThePickerBeforeCtrlOrTextAndTheSearchToo() {
        // The output is one character, so Ctrl would take it and the commit path would type it.
        val punct = ImeSources.declaring("private fun onPunctuation(").text
            .substringAfter("private fun onPunctuation(").substringBefore("\n    }\n")
        val open = punct.indexOf("if (text == LayoutMutations.EMOJI_ALTERNATE)")
        assertTrue("the tap must open the picker", open >= 0 && punct.indexOf("views.openEmojiPicker()", open) > open)
        assertTrue("before Ctrl", open < punct.indexOf("consumeCtrl("))
        val search = ImeSources.declaring("fun onKeyTap(key: Key): Boolean").text
            .substringAfter("fun onKeyTap(key: Key): Boolean").substringBefore("\n    }\n")
        assertTrue("the search opens the pane too", search.contains("key.output == LayoutMutations.EMOJI_ALTERNATE"))
    }
}
