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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Size and layout summaries name the choices a row needs by the names the lists show. */
class SizeRowTextTest {

    private fun res(path: String): String {
        val direct = Paths.get("src/main/res/$path")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/res/$path")
        assumeTrue("$path not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun string(dir: String, name: String): String =
        Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(res("$dir/strings.xml"))!!.groupValues[1]

    private fun firstEntry(dir: String, array: String): String {
        val body = Regex("""<string-array name="$array"[^>]*>(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL)
            .find(res("$dir/arrays.xml"))!!.groupValues[1]
        return Regex("""<item>([^<]*)</item>""").find(body)!!.groupValues[1]
    }

    /**
     * The gap is read under Layout mode Full width with Keys Split to the edges only; Layout mode
     * Split has a fixed gap. A tablet user read "Split only" as Layout mode Split.
     */
    @Test
    fun splitGapSummaryNamesFullWidthAndSplitToTheEdges() {
        for (dir in listOf("values", "values-it", "values-pt-rBR")) {
            val summary = string(dir, "pref_landscape_split_gap_summary")
            val full = firstEntry(dir, "layout_mode_entries")
            val edges = firstEntry(dir, "landscape_arrangement_entries")
            assertTrue("$dir: $summary", summary.contains(full))
            assertTrue("$dir: $summary", summary.contains(edges))
        }
    }
}
