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

import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.DictionaryLoader.LearnedCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A reload rebuilds only the residents whose load inputs changed: the rest stay the same
 * instances, and the reload's peak drops by their lists. A builder that counts its calls stands in
 * for the list load.
 */
class ResidentReuseTest {

    private class Built(val lang: String)

    private val reuse = ResidentReuse<Built>()
    private val builds = ArrayList<String>()

    private val scope = ResidentReuse.Scope(
        language = "de", mode = "FOLLOW", enabled = listOf("de", "nl", "pl"),
        phrases = false, strokes = false, british = false,
        lists = mapOf("de" to "bundled", "nl" to "bundled", "pl" to "bundled"),
    )

    private fun inputs(
        lang: String,
        extra: List<Pair<String, Int>> = listOf("wirkungsgrad" to 3000),
        blocked: Set<String> = emptySet(),
        cases: Map<String, LearnedCase> = emptyMap(),
        opened: Boolean = false,
    ) = ResidentReuse.Inputs(lang, opened, extra, blocked, emptyMap(), cases)

    private val base = listOf("de", "nl", "pl").associateWith { inputs(it) }

    /** One reload: each resident through [ResidentReuse.take], then installed. */
    private fun reload(s: ResidentReuse.Scope, all: Map<String, ResidentReuse.Inputs>): Map<String, Built> {
        val taken = all.values.map { i ->
            reuse.take(s, i) { builds += i.lang; Built(i.lang) }!!
        }
        reuse.installed(s, taken)
        return taken.associate { it.inputs.lang to it.built }
    }

    @Test
    fun aLearnInOneLanguageKeepsTheOtherResidentsAsBuilt() {
        val first = reload(scope, base)
        builds.clear()
        // A word learned twice in nl crosses the merge floor: nl's rows to merge change.
        val learned = base + ("nl" to inputs("nl", extra = listOf("wirkungsgrad" to 3000, "fietsenstalling" to 2000)))
        val second = reload(scope, learned)
        assertEquals(listOf("nl"), builds)
        assertSame(first["de"], second["de"])
        assertSame(first["pl"], second["pl"])
        assertNotSame(first["nl"], second["nl"])
    }

    @Test
    fun aReloadWithNothingChangedBuildsNothing() {
        val first = reload(scope, base)
        builds.clear()
        val second = reload(scope, base)
        assertTrue(builds.isEmpty())
        for (l in base.keys) assertSame(first[l], second[l])
    }

    @Test
    fun everySettingChangeRebuildsAll() {
        val changes = listOf(
            scope.copy(language = "nl"),
            scope.copy(mode = "MIX"),
            scope.copy(enabled = listOf("de", "nl", "pl", "en")),
            scope.copy(phrases = true),
            scope.copy(strokes = true),
            scope.copy(british = true),
        )
        for (changed in changes) {
            reload(scope, base)
            builds.clear()
            reload(changed, base)
            assertEquals("$changed", listOf("de", "nl", "pl"), builds)
        }
    }

    @Test
    fun anImportChangeRebuildsAll() {
        reload(scope, base)
        builds.clear()
        val imported = scope.copy(lists = scope.lists + ("pl" to "import:1234:5678"))
        reload(imported, base + ("pl" to inputs("pl", opened = true)))
        assertEquals(listOf("de", "nl", "pl"), builds)
    }

    @Test
    fun anImportFallingBackToTheBundledListRebuildsIt() {
        val imported = scope.copy(lists = scope.lists + ("pl" to "import:1234:5678"))
        val opened = base + ("pl" to inputs("pl", opened = true))
        reload(imported, opened)
        builds.clear()
        // The same scope: the retry after running out of memory opens no import.
        reload(imported, base)
        assertEquals(listOf("pl"), builds)
    }

    @Test
    fun anAddedWordRebuildsOnlyItsLanguage() {
        val first = reload(scope, base)
        builds.clear()
        // Learned words > add: `Steuerreform` at the merge floor, its capital stored. The add bumps
        // the dictionary generation, which is not in the scope.
        val added = base + (
            "de" to inputs(
                "de",
                extra = listOf("wirkungsgrad" to 3000, "steuerreform" to 2000),
                cases = DictionaryLoader.learnedCases(listOf(Triple("steuerreform", "Steuerreform", 1))),
            )
        )
        val second = reload(scope, added)
        assertEquals(listOf("de"), builds)
        assertSame(first["nl"], second["nl"])
        assertSame(first["pl"], second["pl"])
    }

    @Test
    fun aCapitalVoteOrABlockRebuildsOnlyItsLanguage() {
        reload(scope, base)
        builds.clear()
        reload(scope, base + ("pl" to inputs("pl", cases = mapOf("kraków" to LearnedCase("Kraków", 2)))))
        assertEquals(listOf("pl"), builds)
        builds.clear()
        reload(scope, base + ("nl" to inputs("nl", blocked = setOf("fiets"))))
        // pl back to its old inputs is a change too: the installed pl had the capital.
        assertEquals(listOf("nl", "pl"), builds.sorted())
    }

    @Test
    fun aLanguageThatLeftIsNotKept() {
        reload(scope, base)
        val two = scope.copy(enabled = listOf("de", "nl"), lists = scope.lists - "pl")
        reload(two, base - "pl")
        assertEquals(setOf("de", "nl"), reuse.languages())
        builds.clear()
        reload(scope, base)
        assertTrue("pl" in builds)
    }

    @Test
    fun aLoadNeverInstalledLeavesTheInstalledSet() {
        val first = reload(scope, base)
        builds.clear()
        // Taken but superseded: no install call.
        val changed = inputs("de", extra = emptyList())
        reuse.take(scope, changed) { builds += "de"; Built("de") }
        val again = reload(scope, base)
        assertEquals(listOf("de"), builds)
        assertSame(first["de"], again["de"])
    }

    @Test
    fun aTailIsKeptThroughALearnACapitalAndEverySettingAndRebuiltByABlock() {
        val tails = ResidentReuse<Built>()
        val tailBuilds = ArrayList<String>()
        fun reloadTails(all: Map<String, ResidentReuse.Inputs>): Map<String, Built> {
            val taken = all.values.map { i ->
                val t = ResidentReuse.tailInputs(i)
                tails.take(ResidentReuse.TAIL_SCOPE, t) { tailBuilds += t.lang; Built(t.lang) }!!
            }
            tails.installed(ResidentReuse.TAIL_SCOPE, taken)
            return taken.associate { it.inputs.lang to it.built }
        }
        val first = reloadTails(base)
        tailBuilds.clear()
        // A learn crossing the merge floor, a capital vote: the lists change, the tails do not.
        reloadTails(base + ("nl" to inputs("nl", extra = listOf("fietsenstalling" to 2000))))
        val kept = reloadTails(base + ("pl" to inputs("pl", cases = mapOf("kraków" to LearnedCase("Kraków", 2)))))
        assertTrue(tailBuilds.isEmpty())
        for (l in base.keys) assertSame(first[l], kept[l])
        // A block in de: de's tail alone.
        val blocked = reloadTails(base + ("de" to inputs("de", blocked = setOf("steuerreform"))))
        assertEquals(listOf("de"), tailBuilds)
        assertNotSame(first["de"], blocked["de"])
        assertSame(first["nl"], blocked["nl"])
    }
}
