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
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The autofill pills' Android-only wiring, which no JVM test can run: each guard is a source scan
 * of the line that carries the behaviour. Read off disk, so a fail-first check needs `--rerun-tasks`.
 */
class AutofillSourceTest {

    private fun read(rel: String): String {
        val p: Path? = listOf(Paths.get(rel), Paths.get("app/$rel")).firstOrNull { Files.exists(it) }
        assumeTrue("$rel not found", p != null)
        return String(Files.readAllBytes(p!!))
    }

    private fun source(file: String): String = read("src/main/java/com/kinetica/keyboard/$file")

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        require(start >= 0) { "$signature not found" }
        return src.substring(start, src.indexOf("\n    }\n", start))
    }

    /** Each `DecodeTrace.log { ... }` block's text, braces balanced. */
    private fun traceBlocks(src: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (true) {
            val at = src.indexOf("DecodeTrace.log {", from)
            if (at < 0) return out
            var i = at + "DecodeTrace.log {".length
            var depth = 1
            while (depth > 0) {
                when (src[i]) {
                    '{' -> depth++
                    '}' -> depth--
                }
                i++
            }
            out.add(src.substring(at, i))
            from = i
        }
    }

    /** Each `$name` and `${...}` a string interpolates, braces balanced. */
    private fun interpolations(block: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < block.length) {
            if (block[i] == '$' && i + 1 < block.length) {
                if (block[i + 1] == '{') {
                    var j = i + 2
                    var depth = 1
                    while (depth > 0) {
                        when (block[j]) {
                            '{' -> depth++
                            '}' -> depth--
                        }
                        j++
                    }
                    out.add(block.substring(i + 2, j - 1))
                    i = j
                    continue
                }
                val m = Regex("""^[A-Za-z_][A-Za-z0-9_]*""").find(block.substring(i + 1))
                if (m != null) out.add(m.value)
            }
            i++
        }
        return out
    }

    @Test
    fun theKeyboardDeclaresInlineSuggestions() {
        val xml = read("src/main/res/xml/method.xml")
        assertTrue(xml.contains("android:supportsInlineSuggestions=\"true\""))
        // Lint reads the attribute as unused below 30 without it.
        assertTrue(xml.contains("tools:targetApi=\"30\""))
    }

    /**
     * Both framework calls hand straight to [AutofillPills]: the service's code holds no other
     * Android 11 type, so a class verifier on 8.0 to 10 never meets one in the typing path.
     */
    @Test
    fun theServiceOnlyCallsIntoThePills() {
        val ime = source("ime/KineticaIME.kt")
        assertTrue(ime.contains(
            "    @RequiresApi(Build.VERSION_CODES.R)\n" +
                "    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? =\n" +
                "        autofill?.request(uiExtras)\n",
        ))
        assertTrue(ime.contains(
            "    @RequiresApi(Build.VERSION_CODES.R)\n" +
                "    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean =\n" +
                "        autofill?.onResponse(response) ?: false\n",
        ))
        // Two imports and two signatures, nothing else.
        assertEquals(4, Regex("""\bInlineSuggestions(Request|Response)\b""").findAll(ime).count())
        assertTrue(ime.contains(
            "internal val autofill = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) AutofillPills(this) else null",
        ))
    }

    /** A rebuild (a turn of the phone) drops the old strip and puts pills still offered in the new one. */
    @Test
    fun aRebuiltKeyboardKeepsThePills() {
        val create = body(source("ime/KineticaIME.kt"), "override fun onCreateInputView(")
        val set = create.indexOf("containerView = container")
        assertTrue(create.indexOf("autofill?.reset()") in 0 until set)
        assertTrue(create.indexOf("autofill?.reattach()") > set)
        assertTrue(source("ime/KineticaIME.kt").contains("if (config.autofillPills != previous.autofillPills) autofill?.configure()"))
        assertTrue(body(source("ime/KeyboardViews.kt"), "private fun applyBackdrop(").contains("ime.autofill?.restyle()"))
    }

    /**
     * The switch alone decides the request: pills show in password and private fields too, since
     * the manager draws and fills them and the keyboard never sees their text.
     */
    @Test
    fun theSwitchAloneDecidesAndPrivateFieldsGetPills() {
        val pills = source("ime/AutofillPills.kt")
        val request = body(pills, "fun request(uiExtras: Bundle)")
        assertTrue(request.contains("if (!ime.config.autofillPills) {"))
        assertTrue(!pills.contains("teachesNothing"))
        for (line in pills.lines().filter { it.contains("privateMode") }) {
            assertTrue(line, line.contains("private=\${ime.editorState.privateMode}"))
        }
        val response = body(pills, "fun onResponse(response: InlineSuggestionsResponse)")
        assertTrue(response.contains("if (!ime.config.autofillPills) {"))
    }

    /**
     * A pill keeps the size the framework set from the manager's rendering. Its view measures by
     * its layout size alone: at wrap size the scrolling pills drew 0 wide and the pinned pill took
     * the bar (vc133 gate: 15 pills offered, one seen).
     */
    @Test
    fun aPillKeepsTheSizeTheFrameworkGaveIt() {
        val add = body(source("ui/AutofillStripView.kt"), "private fun add(")
        assertTrue(add.contains("val size = pill.layoutParams"))
        assertTrue(add.contains("LayoutParams(size?.width ?: wrap, size?.height ?: wrap)"))
        assertTrue(add.indexOf("removeView(pill)") < add.indexOf("val size = pill.layoutParams"))
    }

    /** A scrolling pill is cut to the scroll at every draw, so a long list never covers the pinned pills. */
    @Test
    fun aScrollingPillIsCutToTheScroll() {
        val strip = source("ui/AutofillStripView.kt")
        assertTrue(body(strip, "override fun onAttachedToWindow(").contains("viewTreeObserver.addOnDrawListener(clipToScroll)"))
        assertTrue(body(strip, "override fun onDetachedFromWindow(").contains("viewTreeObserver.removeOnDrawListener(clipToScroll)"))
        val cut = body(strip, "private fun clipScrolling(")
        assertTrue(cut.contains("for (i in 0 until row.childCount) {"))
        assertTrue(cut.contains("scroll.offsetRectIntoDescendantCoords(pill, clip)"))
        assertTrue(cut.contains("pill.clipBounds = clip"))
    }

    /**
     * The cut follows the scroll. `offsetRectIntoDescendantCoords` leaves out the caller's own
     * scroll, so a window set at 0 kept every pill cut as unscrolled: a scroll moved the first pill
     * and showed no more of the second (vc134 gate).
     */
    @Test
    fun aScrollingPillsCutFollowsTheScroll() {
        val cut = body(source("ui/AutofillStripView.kt"), "private fun clipScrolling(")
        val window = "clip.set(scroll.scrollX, scroll.scrollY, scroll.scrollX + scroll.width, scroll.scrollY + scroll.height)"
        assertTrue(cut.contains(window))
        assertTrue(cut.indexOf(window) < cut.indexOf("scroll.offsetRectIntoDescendantCoords(pill, clip)"))
    }

    /** The trace gets counts and flags, never a pill's text or hints: every value it prints is named here. */
    @Test
    fun theTraceCarriesCountsAndFlagsOnly() {
        val allowed = setOf(
            "versions", "why",
            "list.size", "infos.count { it.isPinned }", "infos.count { it.type == InlineSuggestionInfo.TYPE_ACTION }",
            "ime.editorState.privateMode", "scrolling.size + pinned.size", "pinned.size", "batch.failed",
        )
        val blocks = traceBlocks(source("ime/AutofillPills.kt"))
        assertTrue(blocks.size >= 6)
        for (block in blocks) {
            assertTrue(block, block.contains("\"  autofill "))
            for (value in interpolations(block)) assertTrue("$value in $block", value in allowed)
        }
    }
}
