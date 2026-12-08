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
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A raw field (input class 0) takes keys only: every write asks [InputConnectionHelper], which
 * sends key events there, and every path that would read the field back or rewrite it refuses
 * first. Reported from a bank app that took no typing. The paths need a live editor, so the
 * guards scan the source ([ImeSources]): a fail-first check here needs `--rerun-tasks`.
 */
class RawFieldSourceTest {

    private val ime by lazy { ImeSources.declaring("class KineticaIME").text }
    private val helper by lazy { ImeSources.declaring("class InputConnectionHelper(").text }
    private val backspace by lazy { ImeSources.declaring("internal class Backspace(").text }
    private val autospace by lazy { ImeSources.declaring("internal class Autospace(").text }
    private val reopen by lazy { ImeSources.declaring("internal class WordReopen(").text }
    private val bar by lazy { ImeSources.declaring("internal class BarContents(").text }
    private val edits by lazy { ImeSources.declaring("internal class WordEdits(").text }
    private val expansions by lazy { ImeSources.declaring("internal class Expansions(").text }
    private val commands by lazy { ImeSources.declaring("internal class EditorCommands(").text }

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        require(start >= 0) { "$signature not found" }
        val end = src.indexOf("\n    }\n", start)
        require(end > start) { "$signature has no end" }
        return src.substring(start, end)
    }

    /** [guard] comes before every one of [after] in [text]. */
    private fun before(text: String, guard: String, vararg after: String) {
        val g = text.indexOf(guard)
        assertTrue("no `$guard`", g >= 0)
        for (a in after) {
            val i = text.indexOf(a)
            assertTrue("`$a` missing", i >= 0)
            assertTrue("`$guard` must come before `$a`", g < i)
        }
    }

    /** Every Kotlin file of the app's main source, any package. */
    private fun mainSources(): List<Pair<String, String>> {
        val rel = "src/main/java"
        val dir: Path = Paths.get(rel).takeIf { Files.isDirectory(it) } ?: Paths.get("app/$rel")
        return Files.walk(dir).use { files ->
            files.filter { it.toString().endsWith(".kt") }.sorted()
                .map { p -> p.fileName.toString() to Files.newBufferedReader(p).use { it.readText() } }
                .toList()
        }
    }

    @Test
    fun onlyTheHelperTouchesTheConnection() {
        val direct = Regex("""deleteSurroundingText\(|sendKeyEvent\(|\bcurrentInputConnection\b""")
        val commit = Regex("""(\w+)\.commitText\(""")
        var connectionReads = 0
        for ((name, text) in mainSources()) {
            if (name == "InputConnectionHelper.kt") continue
            for (m in direct.findAll(text)) {
                if (m.value == "currentInputConnection") {
                    connectionReads++
                    continue
                }
                throw AssertionError("$name writes to the connection past the helper: ${m.value}")
            }
            for (m in commit.findAll(text)) {
                assertEquals("$name commits text past the helper", "ich", m.groupValues[1])
            }
        }
        // Read once, to build the helper the IME writes through.
        assertEquals(1, connectionReads)
        assertTrue(ime.contains("InputConnectionHelper({ currentInputConnection }, raw = { editorState.raw })"))
    }

    @Test
    fun theHelpersWritesAskRawFirst() {
        before(body(helper, "fun commitText("), "if (raw()) return typeRaw(text)", "connection()")
        before(body(helper, "fun deleteBeforeCursor("), "if (raw()) return deleteRaw(count)", "connection()")
        before(body(helper, "fun replaceBeforeCursor("), "if (raw()) return deleteRaw(deleteCount) && typeRaw(text)", "connection()")
        // Every piece of the plan is sent: fixed keys as keys, the rest mapped or committed.
        val type = body(helper, "private fun typeRaw(")
        assertTrue(type.contains("RawKeys.plan(text)"))
        assertTrue(type.contains("sendKey(piece.keyCode, 0)"))
        assertTrue(type.contains("virtualKeys.getEvents(charArrayOf(piece.char))"))
        assertTrue(body(helper, "private fun deleteRaw(").contains("sendKey(RawKeys.DELETE_KEY, 0)"))
    }

    @Test
    fun aRawFieldTypesAsPeckMode() {
        val token = body(ime, "override fun onTokenFinalized(")
        before(token, "if (config.peckMode || editorState.raw)", "comp?.onToken(token)", "comp.onToken(token)")
        // A held accent or apostrophe never joins a word in hand.
        assertTrue(body(ime, "private fun composeAccentedLetter(").contains("|| editorState.raw) return false"))
        assertTrue(body(ime, "private fun joinApostrophe(").contains("|| editorState.raw) return false"))
    }

    @Test
    fun aBackspaceIsOneDeleteKeyBeforeAnythingIsRead() {
        val onKey = body(backspace, "fun onKey(")
        before(onKey, "if (ime.editorState.raw)", "undoAutocorrect()", "dropGuess(", "deleteLiveSelection()", "textBeforeCursor(")
        assertTrue(onKey.contains("ime.ich.sendKey(RawKeys.DELETE_KEY, 0)"))
        // A slide in a raw field counts its steps on an empty snapshot: nothing read, nothing selected.
        before(body(backspace, "private fun snapshot("), "|| ime.editorState.raw", "if (stepsHidden) return", "textBeforeCursor(")
        before(body(backspace, "fun step("), "if (stepsHidden) {", "show(s)")
    }

    @Test
    fun theSpaceIsTheSpaceKeyBeforeAnythingIsRead() {
        before(body(ime, "private fun onSpace("), "if (editorState.raw)", "textBeforeCursor(", "finalizePendingWord(")
        before(body(ime, "private fun onDoubleSpace("), "if (editorState.raw)", "textBeforeCursor(")
        before(body(ime, "private fun onSpacelessSpace("), "if (editorState.raw) return", "eatSpaceless(")
        before(body(ime, "private fun spaceAfterMark("), "if (editorState.raw) return", "commitTracked(")
    }

    @Test
    fun noAutomaticSpaceAndNoReopen() {
        before(body(autospace, "fun scheduleStaleTimeout("), "ime.editorState.raw ||", "postDelayed(")
        // The condition, not the trace line, which names the flag too.
        before(body(autospace, "private fun schedule("), "ime.editorState.privateMode || ime.editorState.raw ||", "pending = true")
        before(body(reopen, "fun reloadWordUnderCursor("), "ime.editorState.raw) return", "textAfterCursor(")
        assertTrue(body(reopen, "fun offerMidWord(").contains("ime.editorState.raw) return true"))
    }

    @Test
    fun theBarOffersNothingAPickWouldRewrite() {
        assertTrue(body(bar, "fun pushRecent(").contains("ime.editorState.raw"))
        assertTrue(body(bar, "private fun pushWordChips(").contains("ime.editorState.raw"))
        assertTrue(body(bar, "fun refreshPredictions(").contains("!ime.editorState.raw"))
        assertTrue(body(bar, "private fun showBeside(").contains("ime.editorState.raw"))
    }

    @Test
    fun everyRewriteActionRefusesARawField() {
        before(body(edits, "fun retypeCurrentWord("), "ime.refusedRaw(\"retype\")", "autospace.cancel()")
        before(body(edits, "fun recaseWordInHand(want: WordCase)"), "ime.refusedRaw(\"recase\")", "recaseSelection(")
        before(body(edits, "fun recaseOnShiftTap("), "if (ime.editorState.raw) return false", "selectedText(")
        before(body(expansions, "fun expandifyAtCursor("), "ime.refusedRaw(\"expandify\")", "textBeforeCursor(")
        before(body(commands, "private fun cutLine("), "ime.refusedRaw(\"cut line\")", "liveSelection(")
        before(body(commands, "private fun cleanLinks("), "ime.refusedRaw(\"clean links\")", "selectedText(")
        assertTrue(body(ime, "internal fun refusedRaw(").contains("if (!editorState.raw) return false"))
    }

    @Test
    fun theStartLineSaysWhatTheFieldAskedFor() {
        val start = body(ime, "override fun onStartInput(")
        before(start, "editorState = EditorState.from(", "\"  start restarting=")
        assertTrue(start.contains("inputType=0x\${Integer.toHexString(attribute?.inputType ?: 0)}"))
        assertTrue(start.contains("imeOptions=0x\${Integer.toHexString(attribute?.imeOptions ?: 0)}"))
        assertTrue(start.contains("kind=\${editorState.fieldKind}"))
    }
}
