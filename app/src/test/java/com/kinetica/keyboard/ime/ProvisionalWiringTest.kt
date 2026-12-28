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

import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Words before the lift run on the touch path, the bar and the editor, which have no JVM reach: the gate is
 * tested, the wiring read from the source. The decode is [com.kinetica.keyboard.engine.ProvisionalLeadTest]'s.
 */
class ProvisionalWiringTest {

    @Test
    fun offByDefault() {
        assertFalse(MapPrefs.config().barProvisional)
        assertTrue(MapPrefs.config(mapOf(Prefs.BAR_PROVISIONAL to true)).barProvisional)
    }

    @Test
    fun runsOnlyUnderTheSwitchInAFieldThatShowsStrokeWords() {
        assertTrue(provisionalRuns(on = true, privateField = false, raw = false, peck = false, search = false, calibrating = false, guessOpen = false))
        assertFalse(provisionalRuns(on = false, privateField = false, raw = false, peck = false, search = false, calibrating = false, guessOpen = false))
        assertFalse(provisionalRuns(on = true, privateField = true, raw = false, peck = false, search = false, calibrating = false, guessOpen = false))
        assertFalse(provisionalRuns(on = true, privateField = false, raw = true, peck = false, search = false, calibrating = false, guessOpen = false))
        assertFalse(provisionalRuns(on = true, privateField = false, raw = false, peck = true, search = false, calibrating = false, guessOpen = false))
        assertFalse(provisionalRuns(on = true, privateField = false, raw = false, peck = false, search = true, calibrating = false, guessOpen = false))
        assertFalse(provisionalRuns(on = true, privateField = false, raw = false, peck = false, search = false, calibrating = true, guessOpen = false))
        // The guess goes at the lift: read before it, its strokes joined the new one's.
        assertFalse(provisionalRuns(on = true, privateField = false, raw = false, peck = false, search = false, calibrating = false, guessOpen = true))
    }

    /** The provisional list reaches the bar alone: nothing written, armed, learned or flown. */
    @Test
    fun theListTouchesTheBarOnly() {
        val lead = source("ime/ProvisionalLead.kt")
        val onList = body(lead, "fun onList(")
        assertTrue(onList.contains("ime.barContents.pushSuggestions()"))
        for (never in listOf("replaceTentative", "autospace", "learn", "commit", "flyWord", "lastTentative")) {
            assertFalse(never, onList.contains(never))
        }
        assertTrue(onList.contains("if (!runs() || !ime.engine.strokeDown()) return"))
        val ime = source("ime/KineticaIME.kt")
        assertTrue(body(ime, "override fun onProvisional(").contains("provisional.onList("))
    }

    /** The stroke's lift hands the bar to its own decode; the lift's list ends the provisional one. */
    @Test
    fun theLiftTakesTheBarBack() {
        val ime = source("ime/KineticaIME.kt")
        val finalized = body(ime, "override fun onTokenFinalized(")
        val lift = finalized.indexOf("if (token is SwipeToken) provisional.onLift()")
        assertTrue("before any early return", lift in 0 until finalized.indexOf("emojiSearch.onToken(token)"))
        assertTrue(body(ime, "private fun onCandidatesRanked(").contains("provisional.onLiftShown()"))
        assertTrue(body(ime, "override fun onTailJoined(").contains("if (emojiSearch.active || provisional.shown) return"))
        assertTrue(body(ime, "override fun onKeyTransition(").contains("provisional.onStrokeMoved()"))
        assertTrue(body(ime, "override fun onFinishInput(").contains("provisional.stop()"))
    }

    /** A space tapped with the other thumb's stroke down ends the word its lifts wrote, with that word's list. */
    @Test
    fun aCommitMidStrokeReadsTheLiftsOwnList() {
        val finalize = body(source("ime/CommitPath.kt"), "fun finalizePendingWord(")
        val settled = finalize.indexOf("ime.provisional.settle()")
        assertTrue(settled > finalize.indexOf("if (!comp.hasPendingWord) {"))
        for (reads in listOf("ime.languageOf(", "candidateLanguages", "lastCandidates", "commitWord(")) {
            val at = finalize.indexOf(reads)
            assertTrue(reads, at == -1 || at > settled)
        }
        val settle = body(source("ime/ProvisionalLead.kt"), "fun settle(")
        assertTrue(settle, settle.indexOf("barBefore?.let(::putList)") in 0 until settle.indexOf("onLiftShown()"))
        // A word dropped or taken back leaves no older list for a cancelled stroke to put back.
        assertTrue(body(source("ime/CommitPath.kt"), "fun abandonWord(").contains("ime.provisional.onLiftShown()"))
        assertTrue(body(source("ime/Backspace.kt"), "private fun backToGesture(").contains("ime.provisional.onLiftShown()"))
    }

    /** A pick made with a stroke down lifts it first, so the word picked ends that stroke. */
    @Test
    fun aPickMidStrokeLiftsTheStrokeFirst() {
        val ime = source("ime/KineticaIME.kt")
        val pick = body(ime, "override fun onSuggestionPicked(word: String)")
        val lift = pick.indexOf("provisional.liftForPick(word)")
        assertTrue(lift >= 0 && lift < pick.indexOf("commit.onSuggestionPicked(word)"))
        val lead = body(source("ime/ProvisionalLead.kt"), "fun liftForPick(")
        assertTrue(lead.contains("if (!shown) return"))
        val view = body(source("ui/KeyboardView.kt"), "fun liftStrokesNow(")
        assertTrue(view.contains("if (routeByPointer[pid] != ROUTE_ENGINE || !e.isSwipeCommitted(pid)) continue"))
        assertTrue(view.contains("handleUp(pid, lastXByPointer[pid], lastYByPointer[pid], t)"))
    }

    @Test
    fun theStrokeIsReadEveryTickOnlyWhenItMoved() {
        val tick = body(source("ime/ProvisionalLead.kt"), "private fun onTick(")
        assertTrue(tick.contains("if (samples != lastSamples)"))
        assertTrue(tick.contains("ime.mainHandler.postDelayed(tick, KineticaConstants.PROVISIONAL_TICK_MS)"))
        assertEquals(50L, com.kinetica.keyboard.engine.KineticaConstants.PROVISIONAL_TICK_MS)
    }

    private fun source(rel: String): String {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/$rel")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/$rel")
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun body(text: String, head: String): String {
        val from = text.indexOf(head)
        assertTrue("$head not found", from >= 0)
        return text.substring(from, text.indexOf("\n    }\n", from))
    }
}
