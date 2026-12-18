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
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The latency line's marks sit where the service runs each part: no JVM reach, so the source is read.
 * Every mark is `latency?.`, made only under a trace sink, so a release build marks nothing.
 */
class LatencySourceTest {

    private val ime by lazy { ImeSources.declaring("class KineticaIME :").text }
    private val commit by lazy { ImeSources.declaring("class CommitPath").text }
    private val autospace by lazy { ImeSources.declaring("class Autospace(").text }

    private fun body(text: String, head: String): String {
        val from = text.indexOf(head)
        assertTrue("$head not found", from >= 0)
        val next = Regex("""\n    (private |internal |override )*(fun |val |var )""").find(text, from + head.length)
        return text.substring(from, next?.range?.first ?: text.length)
    }

    @Test
    fun theRecordExistsOnlyUnderASink() {
        assertTrue(ime.contains("if (DecodeTrace.enabled) latency = BufferLatency { line -> DecodeTrace.log { line } }"))
        assertTrue(ime.contains("latency?.let { l -> it.latencySink = l::delivered }"))
        assertTrue(ime.contains("latency?.let { l -> bar.drawProbe = SuggestionBarView.DrawProbe(l::barDrawn) }"))
    }

    @Test
    fun everyTokenTheComposerTakesIsALift() {
        val lifts = body(ime, "override fun onTokenFinalized(")
        assertEquals(
            2,
            Regex("""comp\??\.onToken\(token\)\s*\n\s*(if \(comp != null\) )?latency\?\.lift\(token, handleNs, handleUptime""").findAll(lifts).count(),
        )
        assertEquals(2, Regex("""comp\??\.onToken\(token\)""").findAll(lifts).count())
    }

    @Test
    fun bothWritesOfTheWordInHandAreTimed() {
        val ranked = body(ime, "private fun onCandidatesRanked(")
        assertEquals(2, Regex("""replaceTentative\(displayWord\(\w+(\.word)?\)\)\s*\n\s*latency\?\.written\(writeFrom, System\.nanoTime\(\)\)""").findAll(ranked).count())
    }

    @Test
    fun everyEndOfAWordEndsItsLine() {
        assertTrue(body(commit, "private fun commitWordInternal(").contains("ime.latency?.committed(picked, committedNs)"))
        assertTrue(body(commit, "fun abandonWord()").contains("ime.latency?.dropped(System.nanoTime())"))
        assertTrue(body(commit, "fun closeBufferKeepBar()").contains("ime.latency?.ended(BufferLatency.VIA_STALE, System.nanoTime())"))
    }

    @Test
    fun theTimersNameTheirCommits() {
        val timer = body(autospace, "private val timer = Runnable {")
        assertTrue(timer, timer.contains("it.nextVia = BufferLatency.VIA_AUTO") && timer.contains("ime.latency?.nextVia = null"))
        assertTrue(timer, timer.contains("it.autospaceFired(System.nanoTime())"))
        val stale = body(autospace, "private val staleBufferRunnable = Runnable {")
        assertTrue(stale, stale.contains("it.nextVia = BufferLatency.VIA_STALE") && stale.contains("ime.latency?.nextVia = null"))
        assertTrue(body(autospace, "private fun schedule()").contains("ime.latency?.autospaceArmed(delay, wait, System.nanoTime())"))
        assertTrue(body(autospace, "fun scheduleStaleTimeout()").contains("ime.latency?.staleArmed(System.nanoTime())"))
    }

    @Test
    fun theBarReportsItsFirstDrawAfterNewWords() {
        val rel = "src/main/java/com/kinetica/keyboard/ui/SuggestionBarView.kt"
        val path = Paths.get(rel).takeIf { Files.exists(it) } ?: Paths.get("app/$rel")
        val bar = Files.newBufferedReader(path).use { it.readText() }
        val draw = body(bar, "override fun onDraw(canvas: Canvas) {")
        assertTrue(draw, draw.contains("probe.drawn(wordsSetNs, start, System.nanoTime())") && draw.contains("wordsSetNs = 0L"))
        assertEquals(draw, 2, Regex("""drawBar\(canvas\)""").findAll(draw).count())
        // The last set: a draw shows the words as last set.
        assertTrue(body(bar, "fun setSuggestions(").contains("if (drawProbe != null) wordsSetNs = System.nanoTime()"))
    }
}
