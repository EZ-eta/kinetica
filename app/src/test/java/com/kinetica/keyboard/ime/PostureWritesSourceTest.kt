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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every write of a posture's height or layout goes to the posture shown, and the settings search
 * and Changed settings skip the other screen's rows. Android-only paths, read off the source.
 */
class PostureWritesSourceTest {

    @Test
    fun theHeightDragWritesThePostureShown() {
        val views = read("ime/KeyboardViews.kt")
        val persist = body(views, "fun persistHeightPct(")
        assertTrue(persist.contains("Prefs.postureKey(Prefs.KEYBOARD_HEIGHT_PCT, ime.posture)"))
    }

    @Test
    fun theOneHandedToggleReadsAndWritesThePostureShown() {
        val commands = read("ime/EditorCommands.kt")
        val toggle = body(commands, "private fun toggleOneHanded(")
        assertTrue(toggle.contains("PosturePrefs.stringOf(prefs, Prefs.LAYOUT_MODE, ime.posture)"))
        assertTrue(toggle.contains("putString(Prefs.postureKey(Prefs.LAYOUT_MODE, ime.posture), next.mode)"))
        // Its notice is decided from the same value.
        assertTrue(body(commands, "private fun shortcutState(").contains("PosturePrefs.stringOf(prefs, Prefs.LAYOUT_MODE, ime.posture)"))
    }

    @Test
    fun noPathWritesTheOuterHeightOrLayoutDirectly() {
        // Only the settings rows (XML keys) and Prefs name them; code goes through postureKey.
        val offenders = sources().filter { (rel, src) ->
            !rel.endsWith("settings/Prefs.kt") && (
                "putString(Prefs.LAYOUT_MODE," in src || "putInt(Prefs.KEYBOARD_HEIGHT_PCT," in src ||
                    "putInt(Prefs.KEYBOARD_HEIGHT_PCT_LANDSCAPE," in src
                )
        }.map { it.first }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun theSearchAndChangedSettingsSkipTheOtherScreen() {
        val fragment = read("settings/KeyboardPrefsFragment.kt")
        val collect = body(fragment, "private fun collectEntries(")
        assertTrue(collect.contains("if (key in hiddenKeys) continue"))
        assertTrue(fragment.contains("SizeGroups.hiddenOn(inHand)"))
        // Hidden before any group is wired or opened.
        val create = body(fragment, "override fun onCreatePreferences(")
        assertTrue(create.indexOf("hideOtherScreen()") in 0 until create.indexOf("wireSizeGroups()"))
    }

    private fun body(src: String, head: String): String {
        val at = src.indexOf(head)
        assertTrue("$head not found", at >= 0)
        val rest = src.substring(at)
        return rest.substring(0, rest.indexOf("\n    }\n"))
    }

    private fun root(): Path =
        listOf(Paths.get("src/main/java/com/kinetica/keyboard"), Paths.get("app/src/main/java/com/kinetica/keyboard"))
            .first { Files.exists(it) }

    private fun read(rel: String): String = String(Files.readAllBytes(root().resolve(rel)))

    private fun sources(): List<Pair<String, String>> = Files.walk(root()).use { s ->
        s.iterator().asSequence().filter { it.toString().endsWith(".kt") }
            .map { root().relativize(it).toString() to String(Files.readAllBytes(it)) }.toList()
    }
}
