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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A lone tapped letter under Follow: Italian `e` and `o` got no automatic space with English
 * active, while `a` and `i`, in both sets, did.
 */
class FollowLoneLetterTest {

    private fun arms(letter: String, active: String, cue: FollowCue): Boolean = autospacesTappedWord(
        enabled = true,
        hasSwipeToken = false,
        literal = letter,
        literalIsWord = true,
        literalIsStandaloneLetter = typedLoneLetter(letter, active, cue.label(active)),
        addressField = false,
        joinedToWhatPrecedes = false,
        joinedTokenIsWord = false,
        joinedByApostrophe = false,
        carriesNoToken = false,
    )

    @Test
    fun italianLettersSpaceWithEnglishActiveOnceTheTypingLeansItalian() {
        val cue = FollowCue()
        cue.onFront("it", "en")
        for (c in listOf("a", "e", "i", "o")) assertTrue(c, arms(c, "en", cue))
        for (c in listOf("t", "l", "s", "u", "y")) assertFalse(c, arms(c, "en", cue))
    }

    @Test
    fun englishTypingKeepsTheEnglishSet() {
        // Not a union of the loaded languages: with no lean, or a lean back to English, `e` and `o`
        // are word starts.
        val cue = FollowCue()
        for (c in listOf("e", "o")) assertFalse(c, arms(c, "en", cue))
        cue.onFront("it", "en")
        cue.onFront("en", "en")
        for (c in listOf("e", "o")) assertFalse(c, arms(c, "en", cue))
        for (c in listOf("a", "i")) assertTrue(c, arms(c, "en", cue))
    }

    @Test
    fun theActiveSetIsNeverLost() {
        val cue = FollowCue()
        cue.onFront("en", "it")
        for (c in listOf("a", "e", "i", "o")) assertTrue(c, arms(c, "it", cue))
        cue.onFront("de", "it")
        for (c in listOf("a", "e", "i", "o")) assertTrue(c, arms(c, "it", cue))
    }

    @Test
    fun onlyOneLetterIsALoneLetter() {
        assertFalse(typedLoneLetter("", "it", "it"))
        assertFalse(typedLoneLetter("ed", "it", "it"))
    }

    @Test
    fun theArmAndTheWakeBothAskTheNamedLanguage() {
        // The service has no JVM reach: both sites go through the one helper.
        val src = ImeSources.declaring("fun armForTappedWord(").text
        assertTrue(src.contains("typedLoneLetter(literal, ime.config.language, ime.followCue.label(ime.config.language))"))
        assertEquals(2, Regex("literalIsStandaloneLetter = standaloneLetter\\(").findAll(src).count())
    }
}
