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

package com.kinetica.keyboard.layout

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The symbol pages typed as text (#42): rows replaced, the fixed keys untouched, nothing that
 * would turn on swipe decoding over a symbol page.
 *
 * The bundled pages are read as text into keys, as `SymbolsLayoutTest` reads them: `org.json`
 * is stubbed on the JVM.
 */
class SymbolRowsTest {

    @Test
    fun theBuiltInRowsReadBackAsText() {
        val rows = SymbolRows.defaults(page("symbols"))
        assertEquals("1 2 3 4 5 6 7 8 9 0", rows[0])
        assertEquals("@ # $ % & - + ( ) =", rows[1])
        assertEquals(7, SymbolRows.parse(rows[2]).size)
    }

    @Test
    fun aLetterIsRefusedInEitherCase() {
        assertEquals(SymbolRows.Problem.LETTER, SymbolRows.problem("! a ?", 0)?.problem)
        assertEquals("Q", SymbolRows.problem("! Q ?", 1)?.key)
        assertEquals(SymbolRows.Problem.LETTER, SymbolRows.problem(":-D", 2)?.problem)
    }

    @Test
    fun symbolsThatAreLettersOfNoBoardStayLegal() {
        // The shipped second page carries π; the engine's letters are the board's a-z.
        assertNull(SymbolRows.problem("π € ß µ ° ∞", 0))
    }

    @Test
    fun aRowTooLongOrAKeyTooLongIsRefused() {
        assertEquals(SymbolRows.Problem.TOO_MANY, SymbolRows.problem("1 2 3 4 5 6 7 8", 2)?.problem)
        assertNull(SymbolRows.problem("1 2 3 4 5 6 7", 2))
        assertEquals(SymbolRows.Problem.TOO_LONG, SymbolRows.problem("!!!!!", 0)?.problem)
        assertNull(SymbolRows.problem(":-)", 0))
    }

    @Test
    fun aFourthRowIsRefusedAndBlankRowsAreNoProblem() {
        assertEquals(SymbolRows.Problem.TOO_MANY_ROWS, SymbolRows.firstProblem(listOf("1", "2", "3", "4"))?.second?.problem)
        assertNull(SymbolRows.firstProblem(SymbolRows.lines("\n\n\n")))
        assertNull(SymbolRows.problem("   ", 0))
    }

    @Test
    fun theFixedKeysKeepTheirRects() {
        // Backspace and the bottom row sit where the letters' do (SymbolsLayoutTest); an edit
        // must not move them.
        for (name in listOf("symbols", "symbols2")) {
            val base = page(name)
            val edited = SymbolRows.apply(base, if (name == "symbols2") 2 else 1, listOf("! ?", "* *", "~"))
            for (k in base.keys.filter { it.type != KeyType.CHAR || it.y > 0.7f }) {
                val same = edited.keys.single { it.id == k.id }
                assertEquals("$name ${k.id}", listOf(k.x, k.y, k.w, k.h), listOf(same.x, same.y, same.w, same.h))
            }
        }
    }

    @Test
    fun noEditedPageHoldsALetterKey() {
        val edited = SymbolRows.apply(page("symbols"), 1, listOf("a b c", "Z", "é"))
        assertFalse(edited.keys.any { it.isLetter })
        val fine = SymbolRows.apply(page("symbols"), 1, listOf("! a", "", ""))
        assertEquals("a refused row keeps the built-in keys", SymbolRows.defaults(page("symbols"))[0], SymbolRows.defaults(fine)[0])
    }

    @Test
    fun aShorterRowIsCentredAtKeyWidth() {
        val edited = SymbolRows.apply(page("symbols"), 1, listOf("< >", null, "^"))
        val top = edited.keys.filter { it.type == KeyType.CHAR && it.y == 0f }.sortedBy { it.x }
        assertEquals(listOf("<", ">"), top.map { it.output })
        assertEquals(0.40f, top[0].x, 1e-4f)
        assertEquals(0.10f, top[0].w, 1e-4f)
        // The third row centres between the page key and backspace.
        val third = edited.keys.single { it.type == KeyType.CHAR && abs(it.y - 0.5f) < 1e-3f }
        assertEquals(0.45f, third.x, 1e-4f)
    }

    @Test
    fun aSymbolKeepsItsLongPressListWhereverItGoes() {
        val base = page("symbols")
        val dollar = base.keys.single { it.output == "$" }
        // Moved within its row: the same key, id and all.
        val inRow = SymbolRows.apply(base, 1, listOf(null, "+ $", null)).keys.single { it.output == "$" }
        assertEquals(dollar.id, inRow.id)
        assertEquals(dollar.alternates, inRow.alternates)
        // Moved to another row: the list follows, the id is new, the old row lets it go.
        val moved = SymbolRows.apply(base, 1, listOf("$ 1", "@ #", null)).keys.single { it.output == "$" }
        assertEquals(dollar.alternates, moved.alternates)
        assertEquals(0f, moved.y, 0f)
        assertFalse(moved.id == dollar.id)
    }

    /** A list the user wrote for a symbol (#47) replaces the built-in one, wherever the symbol sits. */
    @Test
    fun aUserListReplacesTheBuiltInOneOnBuiltInAndTypedKeys() {
        val typed = SymbolRows.apply(page("symbols"), 1, listOf(null, null, "! ?"))
        val withLists = SymbolRows.withLists(typed, mapOf("$" to listOf("₿", "€"), "!" to listOf("¡")))
        val dollar = withLists.keys.single { it.output == "$" }
        assertEquals(listOf("₿", "€"), dollar.alternates)
        assertNull("the list's first entry is the plain long press", dollar.hint)
        assertEquals(listOf("¡"), withLists.keys.single { it.output == "!" }.alternates)
    }

    @Test
    fun aSymbolWithNoListKeepsItsBuiltInOne() {
        val base = page("symbols")
        val withLists = SymbolRows.withLists(base, mapOf("¤" to listOf("¢")))
        assertEquals(base.keys.single { it.output == "$" }.alternates, withLists.keys.single { it.output == "$" }.alternates)
    }

    @Test
    fun theBottomRowKeepsItsOwnLists() {
        val base = page("symbols")
        val comma = base.keys.single { it.id == "comma" }
        val withLists = SymbolRows.withLists(base, mapOf(comma.output to listOf("¤")))
        assertEquals(comma.alternates, withLists.keys.single { it.id == "comma" }.alternates)
        assertFalse(SymbolRows.carriesList("symbols", comma))
    }

    @Test
    fun theSettingsListEverySymbolOfThePageOnce() {
        val symbols = SymbolRows.symbolsOf(SymbolRows.apply(page("symbols"), 1, listOf(null, null, "! ! ?")))
        assertEquals(symbols.toString(), symbols.size, symbols.toSet().size)
        assertTrue(symbols.toString(), "1" in symbols && "$" in symbols && "?" in symbols)
        assertFalse("the bottom row has lists of its own", "," in symbols)
    }

    @Test
    fun onlyASymbolPagesUpperKeysCarryAList() {
        val dollar = page("symbols").keys.single { it.output == "$" }
        assertTrue(SymbolRows.carriesList("symbols", dollar))
        assertTrue(SymbolRows.carriesList("symbols2", dollar))
        assertFalse(SymbolRows.carriesList("qwerty", dollar))
        assertFalse(SymbolRows.carriesList(null, dollar))
    }

    @Test
    fun everyKeyIdStaysUnique() {
        val edited = SymbolRows.apply(page("symbols"), 1, listOf("! ! !", "1 2", "# #"))
        val ids = edited.keys.map { it.id }
        assertEquals(ids.toString(), ids.size, ids.toSet().size)
    }

    // ------------------------------------------------------------------ the numbers row

    private fun underNumbersRow(name: String): KeyboardLayout =
        SymbolRows.withNumberRow(page(name), page("symbols2"))

    /** Regression: with the numbers row on, the symbol pages filled the taller board, backspace half a row low. */
    @Test
    fun underTheNumbersRowTheSymbolPagesKeepTheLettersRows() {
        val letters = LayoutMutations.withNumberRow(page("qwerty"))
        fun rect(l: KeyboardLayout, id: String) = l.keys.single { it.id == id }.let { listOf(it.x, it.y, it.w, it.h) }
        val letterH = letters.keys.first { it.isLetter }.h
        for ((name, pageKey) in listOf("symbols" to "page2", "symbols2" to "page1")) {
            val built = underNumbersRow(name)
            val pairs = listOf("shift" to pageKey, "mode" to "abc") +
                listOf("backspace", "comma", "space", "period", "enter").map { it to it }
            for ((a, b) in pairs) {
                val want = rect(letters, a)
                val got = rect(built, b)
                for (i in 0..3) assertEquals("$name $b against $a", want[i], got[i], 1e-5f)
            }
            for (k in built.keys) assertEquals("$name ${k.id} height", letterH, k.h, 1e-5f)
            for (d in letters.keys.filter { LayoutMutations.isNumberRowKey(it) }) {
                assertEquals("$name numbers row ${d.id}", rect(letters, d.id), rect(built, d.id))
            }
        }
    }

    @Test
    fun pageOneHandsItsDigitsToTheNumbersRowAndTakesPageTwosTopRow() {
        val one = underNumbersRow("symbols")
        val digits = one.keys.filter { it.output.length == 1 && it.output[0].isDigit() }
        assertTrue("digits on the numbers row only", digits.size == 10 && digits.all { LayoutMutations.isNumberRowKey(it) })
        val borrowed = SymbolRows.edgeRows(page("symbols2")).first.map { it.output }
        assertEquals(borrowed, SymbolRows.edgeRows(one).first.map { it.output })
        val ids = one.keys.map { it.id }
        assertEquals(ids.toString(), ids.size, ids.toSet().size)
        // Page 2 loses nothing: its four rows under the numbers row.
        val two = underNumbersRow("symbols2")
        assertEquals(page("symbols2").keys.size + 10, two.keys.size)
        assertEquals(SymbolRows.symbolsOf(page("symbols2")), SymbolRows.symbolsOf(two))
    }

    @Test
    fun aPageOneTopRowThatIsNotDigitsStays() {
        val edited = SymbolRows.apply(page("symbols"), 1, listOf("! ? ;", null, null))
        val built = SymbolRows.withNumberRow(edited, page("symbols2"))
        assertEquals(listOf("!", "?", ";"), SymbolRows.edgeRows(built).first.map { it.output })
    }

    @Test
    fun theSymbolRowsAreReadUnderTheNumbersRow() {
        val one = underNumbersRow("symbols")
        val (top, lowest) = SymbolRows.edgeRows(one)
        assertEquals(SymbolRows.edgeRows(page("symbols")).second.map { it.output }, lowest.map { it.output })
        assertTrue("a symbol carries its list", SymbolRows.carriesList("symbols", top.first()))
        assertFalse("a numbers row digit has its own", SymbolRows.carriesList("symbols", one.keys.first { LayoutMutations.isNumberRowKey(it) }))
        assertFalse("the bottom row too", SymbolRows.carriesList("symbols", one.keys.single { it.id == "comma" }))
    }

    // ------------------------------------------------------------------ fixture

    private fun layoutPath(name: String): Path {
        val rel = "src/main/assets/layouts/$name.json"
        return listOf(Paths.get(rel), Paths.get("app/$rel")).first { Files.exists(it) }
    }

    /** The bundled page as keys, read as text one key object per line. */
    private fun page(name: String): KeyboardLayout {
        val keys = Files.readAllLines(layoutPath(name)).mapNotNull { line ->
            if (!line.trimStart().startsWith("{ \"id\"")) return@mapNotNull null
            fun str(f: String) = Regex(""""$f": "((?:[^"\\]|\\.)*)"""").find(line)?.groupValues?.get(1)?.replace("\\\\", "\\")
            fun num(f: String) = Regex(""""$f": ([0-9.]+)""").find(line)!!.groupValues[1].toFloat()
            val alts = Regex(""""alternates": \[([^\]]*)]""").find(line)?.groupValues?.get(1)
                ?.let { a -> Regex(""""((?:[^"\\]|\\.)*)"""").findAll(a).map { it.groupValues[1] }.toList() }
                .orEmpty()
            val type = KeyType.fromJson(str("type")!!)
            Key(
                id = str("id")!!,
                type = type,
                label = str("label").orEmpty(),
                output = str("output").orEmpty(),
                x = num("x"), y = num("y"), w = num("w"), h = num("h"),
                hint = str("hint"),
                alternates = alts,
            )
        }
        assertTrue("$name read no keys", keys.size > 30)
        return KeyboardLayout(name, "en_US", keys)
    }
}
