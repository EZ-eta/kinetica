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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A list word's capital competes with its lowercase: the tapped commit asks the same bar as
 * the load, and every case vote reads a picked second capital as the user's. The rules are covered
 * by `LearnedCapitalsTest` and `CompetingCapitalTest`; the calls need a live editor, so the guard is
 * a source scan. Read off disk ([ImeSources]), so a fail-first check here needs `--rerun-tasks`.
 */
class CompetingCapitalSourceTest {

    @Test
    fun theTappedCommitAsksTheListBar() {
        val src = ImeSources.declaring("chosen = ime.wordState.caseChosen,").text
        assertTrue(
            "the commit reads the new-word bar for every word",
            src.contains("listWord = ime.predictorFor(capitalLang)?.listHoldsLowercase(finalWord.lowercase()) == true,"),
        )
    }

    @Test
    fun everyCaseVoteReadsTheLearnedFormAsAPick() {
        val src = ImeSources.declaring("private fun learnOne(").text
        assertEquals(2, Regex("heldAsWritten\\(").findAll(src).count())
        assertEquals(0, Regex("val held = ime\\.predictorFor").findAll(src).count())
    }
}
