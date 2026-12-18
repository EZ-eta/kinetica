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

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Words read back from a field: seeded only where the chips place them, decoded with no trace block.
 *
 * A seed the chips cannot place is seeded again by its own fill's push, a decode loop. The fill's
 * `decode in` and `decode out` would read as gestures to the labeller and the latency map. Both
 * need a live IME, so the guards are source scans, read off disk ([ImeSources]).
 */
class SeededChipsSourceTest {

    @Test
    fun aDecodeOutsideTheComposerIsMuted() {
        var seen = 0
        for (source in ImeSources.all()) {
            for (match in Regex("""\b(p|predictor\??)\.decode\(""").findAll(source.text)) {
                seen++
                val lineStart = source.text.lastIndexOf('\n', match.range.first) + 1
                assertTrue(
                    "decode at ${source.name}:${source.lineOf(match.range.first)} writes a trace block",
                    source.text.substring(lineStart, match.range.first).contains("DecodeTrace.quiet {"),
                )
            }
        }
        assertTrue("no decode outside the composer found", seen > 0)
    }

    @Test
    fun theBarSeedsOnlyWordsItCanPlace() {
        for (source in ImeSources.all()) {
            if (source.name == "RecentWords.kt") continue
            val at = Regex("""\bwordsBefore\(""").find(source.text) ?: continue
            throw AssertionError("wordsBefore at ${source.name}:${source.lineOf(at.range.first)}: seed through seedableWords")
        }
        assertTrue(ImeSources.all().any { it.name == "BarContents.kt" && it.text.contains("seedableWords(") })
    }
}
