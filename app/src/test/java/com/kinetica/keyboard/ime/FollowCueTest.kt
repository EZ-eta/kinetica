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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths

/** Under Follow the spacebar names the language the typing leans to, flashing a change. */
class FollowCueTest {

    @Test
    fun aLeanAwayFromTheActiveLanguageFlashesOnce() {
        val cue = FollowCue()
        assertEquals("en", cue.label("en"))
        assertNull("leaning to the active language changes nothing", cue.onFront("en", "en"))
        assertEquals("it", cue.onFront("it", "en"))
        assertEquals("it", cue.label("en"))
        assertNull("a second Italian word does not flash again", cue.onFront("it", "en"))
        assertEquals("en", cue.onFront("en", "en"))
        assertEquals("en", cue.label("en"))
    }

    @Test
    fun noFrontKeepsTheLabel() {
        val cue = FollowCue()
        cue.onFront("it", "en")
        assertNull(cue.onFront(null, "en"))
        assertEquals("it", cue.label("en"))
    }

    @Test
    fun aReloadKeepsAResidentLeanAndASwitchClearsIt() {
        val cue = FollowCue()
        cue.onFront("it", "en")
        cue.retain(listOf("en", "it"))
        assertEquals("it", cue.label("en"))
        cue.retain(listOf("en", "pl"))
        assertEquals("a language that left is not named", "en", cue.label("en"))
        cue.onFront("pl", "en")
        cue.reset()
        assertEquals("a switch by hand names the new language", "it", cue.label("it"))
    }

    @Test
    fun theCommitAndTheLabelReadTheCue() {
        val root = listOf(Paths.get("src/main/java/com/kinetica/keyboard/ime"), Paths.get("app/src/main/java/com/kinetica/keyboard/ime"))
            .firstOrNull { Files.exists(it) } ?: return
        val commit = String(Files.readAllBytes(root.resolve("CommitPath.kt")))
        assertTrue(commit.contains("val flash = ime.followCue.onFront(front, ime.config.language)"))
        assertTrue(commit.contains("ime.commands.showLanguageNotice(flash)"))
        assertTrue(commit.contains("shown=\${ime.followCue.label(ime.config.language)}"))
        val views = String(Files.readAllBytes(root.resolve("KeyboardViews.kt")))
        assertTrue(views.contains("ime.followCue.label(ime.config.language)"))
        val ime = String(Files.readAllBytes(root.resolve("KineticaIME.kt")))
        assertTrue(ime.contains("followCue.retain(residentLanguages())"))
        assertTrue(ime.contains("config.languageMode != previous.languageMode) {\n                // A switch by hand names its language"))
    }

    /** The switch and its notice step from the language shown; on the active one it drops the lean. */
    @Test
    fun theSwitchReadsTheCue() {
        val root = listOf(Paths.get("src/main/java/com/kinetica/keyboard/ime"), Paths.get("app/src/main/java/com/kinetica/keyboard/ime"))
            .firstOrNull { Files.exists(it) } ?: return
        val commands = String(Files.readAllBytes(root.resolve("EditorCommands.kt")))
        assertTrue(commands.contains("ActionRow.languageSwitch(ime.config.enabledLanguages, ime.config.language, followShown())"))
        assertTrue(commands.contains("shown = followShown(),"))
        assertTrue(commands.contains("if (next == ime.config.language) {"))
        assertTrue(commands.contains("ime.followCue.reset()\n            ime.views.refreshSpacebarLabel()\n            return"))
        assertTrue(commands.contains("if (ime.config.languageMode == LanguageMode.FOLLOW) ime.followCue.shown else null"))
    }
}
