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
 * Every place the IME shows or writes a word asks the pronoun rule with Capitalize English I, so
 * the switch off leaves `i` as typed, whatever Capitalize sentences says, and with the language
 * from `pronounLanguage()`, so the bar and the commit never disagree on `i`. The case vote is the one caller without it: a pronoun
 * capital is never the user's own, whatever the switch.
 */
class PronounCapitalSourceTest {

    private val call = Regex("""AutoCapitalization\.forWord\(""")

    @Test
    fun everyShownWordAsksWithTheSwitch() {
        var calls = 0
        for (src in ImeSources.all()) {
            for (m in call.findAll(src.text)) {
                val line = src.text.substring(m.range.first).substringBefore('\n')
                if (src.name == "LearnedCapitals.kt") {
                    assertTrue("${src.name}:${src.lineOf(m.range.first)} asks with the switch", "capitalizeI" !in line)
                    continue
                }
                calls++
                assertTrue(
                    "${src.name}:${src.lineOf(m.range.first)} must pass config.capitalizeI",
                    line.contains("config.capitalizeI)"),
                )
                // One language source for the pronoun: under Follow the language typed, never
                // the active one read again at a single site.
                assertTrue(
                    "${src.name}:${src.lineOf(m.range.first)} must ask pronounLanguage()",
                    line.contains("pronounLanguage(), "),
                )
            }
        }
        // CommitPath, displayWord, the recent alternates and both prediction rows.
        assertEquals(5, calls)
    }

    // A lone `i`'s anchor is recorded wherever the previous filing is, or a pick leaves it stale.
    @Test
    fun everyFilingRecordsThePronounAnchor() {
        val filing = Regex("""learner\.lastLearnedWordLang = (\w+)""")
        var sites = 0
        for (src in ImeSources.all()) {
            for (m in filing.findAll(src.text)) {
                sites++
                val next = src.text.substring(m.range.last + 1).lineSequence().drop(1).first().trim()
                assertTrue(
                    "${src.name}:${src.lineOf(m.range.first)} must record the anchor",
                    next.startsWith("ime.notePronounAnchor(") && next.endsWith(", ${m.groupValues[1]})"),
                )
            }
        }
        assertEquals(2, sites)
    }
}
