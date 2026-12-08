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

import com.kinetica.keyboard.keys.AutoCapitalization
import com.kinetica.keyboard.settings.LanguageMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A user report: writing Italian with Follow on, English `i` stayed lowercase until English was
 * made the active language by hand. Under Follow the language typed decides, read from the word
 * before; Italian `i` after an Italian word stays the article.
 */
class PronounLanguageTest {

    private val follow = LanguageMode.FOLLOW

    private fun written(word: String, mode: LanguageMode, active: String, shown: String?, filed: String?, wordLang: String = active) =
        AutoCapitalization.forWord(word, pronounLanguage(mode, active, shown, filed), wordLang)

    @Test
    fun englishUnderFollowWithItalianActiveWritesI() {
        // "so i cannot do it", Italian active, `so` filed in English.
        assertEquals("I", written("i", follow, "it", shown = "en", filed = "en"))
        // The lean still Italian a word after the switch: the word before decides.
        assertEquals("I", written("i", follow, "it", shown = "it", filed = "en"))
    }

    @Test
    fun italianArticleAfterAnItalianWordStaysLowercase() {
        // "Come sono stato i vostri risultati".
        assertEquals("i", written("i", follow, "it", shown = "it", filed = "it"))
        // With English active too: the language typed, not the active one.
        assertEquals("i", written("i", follow, "en", shown = "it", filed = "it"))
        assertEquals("i", written("i", follow, "en", shown = "en", filed = "it"))
    }

    @Test
    fun withNoWordFiledFollowsLeanThenActive() {
        assertEquals("I", written("i", follow, "it", shown = "en", filed = null))
        assertEquals("i", written("i", follow, "en", shown = "it", filed = null))
        assertEquals("I", written("i", follow, "en", shown = null, filed = null))
        assertEquals("i", written("i", follow, "it", shown = null, filed = null))
    }

    @Test
    fun mixAndOneLanguageAskTheActiveLanguage() {
        for (mode in listOf(LanguageMode.MIX, LanguageMode.ONE)) {
            assertEquals("I", written("i", mode, "en", shown = "it", filed = "it"))
            assertEquals("i", written("i", mode, "it", shown = "en", filed = "en"))
        }
    }

    // A user on v3.2.0: Polish `on i ona` filed `on` English by the margin and wrote `I`.
    private fun polish(shown: String?, filed: String?, anchor: String?, iShared: Boolean = true, active: String = "en") =
        AutoCapitalization.forWord("i", pronounLanguage(follow, active, shown, filed, anchor, iShared), "pl")

    @Test
    fun aShortSharedWordBeforeIDoesNotNameItsLanguage() {
        // `... wczoraj on i`: `on` filed English, the anchor the Polish word before it.
        assertEquals("i", polish(shown = "pl", filed = "en", anchor = "pl"))
        // `On i ona` first in the text: no anchor, the lean decides.
        assertEquals("i", polish(shown = "pl", filed = "en", anchor = null))
        assertEquals("i", polish(shown = null, filed = "en", anchor = null, active = "pl"))
        // English around it still writes the pronoun: `and so i`, `so` skipped, `and` English.
        assertEquals("I", polish(shown = "en", filed = "en", anchor = "en"))
        assertEquals("I", polish(shown = "pl", filed = "pl", anchor = "en"))
    }

    @Test
    fun withNoListHoldingLoneIThePreviousFilingStands() {
        // English beside Spanish: `i` is a letter name there, the filing rule unchanged.
        assertEquals("I", polish(shown = "es", filed = "en", anchor = "es", iShared = false))
        assertEquals("i", polish(shown = "en", filed = "es", anchor = "en", iShared = false))
    }

    @Test
    fun onlyAShortWordTwoListsHoldIsSkipped() {
        assertFalse(anchorsPronoun("on", 2))
        assertFalse(anchorsPronoun("my", 3))
        assertFalse(anchorsPronoun("i", 2))
        assertTrue(anchorsPronoun("on", 1))
        assertTrue(anchorsPronoun("ona", 2))
        assertTrue(anchorsPronoun("zz", 0))
    }

    @Test
    fun contractionsStillFollowTheirOwnFiling() {
        assertEquals("I'm", written("i'm", follow, "it", shown = "it", filed = "it", wordLang = "en"))
    }
}
