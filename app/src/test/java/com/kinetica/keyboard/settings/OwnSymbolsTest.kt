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

import com.kinetica.keyboard.settings.OwnSymbols.Entry
import com.kinetica.keyboard.settings.OwnSymbols.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The user's own kaomoji and symbols (#81): what is saved, and that a backup brings all of it back. */
class OwnSymbolsTest {

    private val list = listOf(Entry("¯\\_(ツ)_/¯", "shrug whatever"), Entry("⋆.˚ 𓆉 𓆝 𓆡⋆.˚ 𓇼"), Entry("a\\nb\\tc", "not breaks"))

    @Test
    fun theListComesBackAsItWasSaved() {
        assertEquals(list, OwnSymbols.parse(OwnSymbols.serialize(list)))
        assertTrue(OwnSymbols.parse(null).isEmpty())
        assertTrue(OwnSymbols.parse(OwnSymbols.serialize(emptyList())).isEmpty())
    }

    /** A value with a tab or a newline is dropped from a backup without a word. */
    @Test
    fun aBackupCarriesTheList() {
        val stored = OwnSymbols.serialize(list)
        assertTrue(Backup.encodable(stored))
        assertTrue(Backup.carried(Prefs.OWN_SYMBOLS))
        val out = Backup.encode(Backup.Data(prefs = listOf(Backup.Pref(Prefs.OWN_SYMBOLS, Backup.PrefType.STRING, stored))))
        val back = Backup.decode(out.toList().asSequence()) as Backup.Result.Ok
        assertEquals(0, back.skipped)
        assertEquals(list, OwnSymbols.parse(back.data.prefs.single().value))
    }

    @Test
    fun aPasteOfSeveralLinesIsSavedAsOne() {
        assertEquals("( ^_^) o", OwnSymbols.clean(" ( ^_^)\n\to \r\n"))
        val saved = OwnSymbols.saved(emptyList(), null, "x\ty\nz", "one\ntwo")
        assertEquals(listOf(Entry("x y z", "one two")), saved)
        assertEquals(saved, OwnSymbols.parse(OwnSymbols.serialize(saved)))
    }

    @Test
    fun aBlankARepeatAndALongTextAreRefused() {
        assertEquals(Problem.BLANK, OwnSymbols.problem(list, " \n "))
        assertEquals(Problem.TAKEN, OwnSymbols.problem(list, " ¯\\_(ツ)_/¯ "))
        assertEquals(Problem.TOO_LONG, OwnSymbols.problem(list, "x".repeat(OwnSymbols.MAX_LENGTH + 1)))
        assertNull(OwnSymbols.problem(list, "x".repeat(OwnSymbols.MAX_LENGTH)))
        // An entry's own text is no repeat of itself; another's is.
        assertNull(OwnSymbols.problem(list, list[0].text, editing = list[0]))
        assertEquals(Problem.TAKEN, OwnSymbols.problem(list, list[1].text, editing = list[0]))
    }

    /** The refusal names the limit in words. */
    @Test
    fun theMessageSaysTheLimitInUse() {
        for (dir in listOf("values", "values-it", "values-pt-rBR")) {
            val xml = java.nio.file.Files.readAllBytes(PrefsXml.resource("$dir/strings.xml")).toString(Charsets.UTF_8)
            assertTrue(dir, xml.substringAfter("\"own_symbols_too_long\">").substringBefore("<").contains(" ${OwnSymbols.MAX_LENGTH} "))
        }
    }

    @Test
    fun anEditKeepsItsPlaceAndADeleteTakesOneEntry() {
        assertEquals(listOf("(^_^)", list[1].text, list[2].text), OwnSymbols.saved(list, list[0], "(^_^)", "").map { it.text })
        assertEquals(list.map { it.text } + "→", OwnSymbols.saved(list, null, "→", "arrow").map { it.text })
        assertEquals(listOf(list[0], list[2]), OwnSymbols.without(list, list[1]))
    }

    /** Its row has a key of its own: under the stored one Reset all would delete what the user wrote. */
    @Test
    fun resettingTheSettingsKeepsTheEntries() {
        val keys = PrefsXml.keysIn(PrefsXml.read())
        assertFalse(Prefs.OWN_SYMBOLS in keys)
        assertTrue(SettingsSynonyms.OWN_SYMBOLS_ROW in keys)
        assertEquals(PrefsXml.screenOf(PrefsXml.read())[Prefs.KAOMOJI], PrefsXml.screenOf(PrefsXml.read())[SettingsSynonyms.OWN_SYMBOLS_ROW])
        assertTrue(SettingsSynonyms.termsFor(SettingsSynonyms.OWN_SYMBOLS_ROW).isNotEmpty())
    }

    @Test
    fun theKeyboardReadsTheStoredList() {
        assertTrue(MapPrefs.config().ownSymbols.isEmpty())
        assertEquals(list, MapPrefs.config(mapOf(Prefs.OWN_SYMBOLS to OwnSymbols.serialize(list))).ownSymbols)
    }
}
