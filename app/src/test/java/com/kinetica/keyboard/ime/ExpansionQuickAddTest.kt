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

import com.kinetica.keyboard.settings.ExpansionRows
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A missed expand offers to add its trigger, off by default; the Add button starts from the
 * filter's text. The rules are pure; the wiring is read off the source, so a fail-first check
 * there needs `--rerun-tasks`.
 */
class ExpansionQuickAddTest {

    @Test
    fun theFilterOrTheMissStartsTheTriggerWhenItWouldSave() {
        assertEquals("brb", ExpansionRows.addPrefill("brb", MAX_TRIGGER_CHARS))
        assertEquals("brb", ExpansionRows.addPrefill(" brb ", MAX_TRIGGER_CHARS))
        // A search for target text, a blank filter, or a token past the bound: a blank field.
        assertNull(ExpansionRows.addPrefill("on my way", MAX_TRIGGER_CHARS))
        assertNull(ExpansionRows.addPrefill("", MAX_TRIGGER_CHARS))
        assertNull(ExpansionRows.addPrefill("x".repeat(MAX_TRIGGER_CHARS + 1), MAX_TRIGGER_CHARS))
    }

    @Test
    fun aMissOffersTheAddOnlyWithTheSwitchAndNeverInAPrivateField() {
        assertEquals("brb", quickAddTrigger("brb", enabled = true, privateField = false))
        assertNull(quickAddTrigger("brb", enabled = false, privateField = false))
        assertNull(quickAddTrigger("brb", enabled = true, privateField = true))
        assertNull(quickAddTrigger("", enabled = true, privateField = false))
    }

    private fun source(rel: String): String {
        val path = "src/main/java/com/kinetica/keyboard/$rel"
        val direct = Paths.get(path)
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/$path")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    @Test
    fun theMissOffersTheCellAndItsPickOpensTheEditor() {
        val src = source("ime/Expansions.kt")
        val miss = src.indexOf("expandify miss trigger=")
        val offer = src.indexOf("quickAddTrigger(found.trigger, ime.config.expansionQuickAdd, ime.editorState.privateMode)?.let(::offerAdd)")
        assertTrue("the miss offers the add", miss >= 0 && offer > miss)
        assertTrue("an add pick opens the editor", src.contains("if (choice.adds) {\n            openAdd(choice.trigger)"))
        assertTrue(src.contains("ExpansionSettingsActivity.addIntent(ime, trigger)"))
    }

    @Test
    fun theScreenPrefillsTheTriggerAndStartsInTheTarget() {
        val src = source("settings/ExpansionSettingsActivity.kt")
        assertTrue("Add starts from the filter", src.contains("showEditor(existing = null, prefill = ExpansionRows.addPrefill(query, MAX_TRIGGER_CHARS))"))
        assertTrue("opened from the keyboard", src.contains("intent.getStringExtra(EXTRA_ADD_TRIGGER)"))
        assertTrue("focus in the target", src.contains("if (existing == null && prefill != null && target.visibility == View.VISIBLE) {\n                target.requestFocus()"))
    }
}
