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

import com.kinetica.keyboard.keys.WordCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mutations applied over a loaded board. Hand-builds [KeyboardLayout] and [Key], because
 * the JVM test runtime stubs org.json and LayoutLoader cannot parse here.
 */
class LayoutMutationsTest {

    private companion object {
        val ALTERNATES = Regex("\"alternates\"\\s*:\\s*\\[([^]]*)]")
    }

    private fun layout(): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("q", KeyType.CHAR, "q", "q", 0f, 0.0f, 0.1f, 0.25f, alternates = listOf("1")),
            Key("comma", KeyType.CHAR, ",", ",", 0.15f, 0.75f, 0.1f, 0.25f),
            Key("enter", KeyType.ENTER, "⏎", "", 0.85f, 0.75f, 0.15f, 0.25f),
            Key("shift", KeyType.SHIFT, "⇧", "", 0f, 0.5f, 0.15f, 0.25f),
        ),
    )

    @Test
    fun withEnterAlternatesSetsThePopupCells() {
        val out = LayoutMutations.withEnterAlternates(layout())
        val enter = out.keys.first { it.type == KeyType.ENTER }
        assertEquals(listOf("?", "!", ","), enter.alternates)
        assertEquals(LayoutMutations.ENTER_ALTERNATES, enter.alternates)
    }

    @Test
    fun withEnterAlternatesLeavesOtherKeysUntouched() {
        val out = LayoutMutations.withEnterAlternates(layout())
        val q = out.keys.first { it.id == "q" }
        val comma = out.keys.first { it.id == "comma" }
        assertEquals(listOf("1"), q.alternates)
        assertTrue(comma.alternates.isEmpty())
        // Structure preserved (same key count, name, locale).
        assertEquals(4, out.keys.size)
        assertEquals("qwerty", out.name)
    }

    @Test
    fun withShiftCaseCellsSetsThePopupCells() {
        val out = LayoutMutations.withShiftCaseCells(layout())
        val shift = out.keys.first { it.type == KeyType.SHIFT }
        assertEquals(listOf("abc", "Abc", "ABC"), shift.alternates)
        assertEquals(LayoutMutations.SHIFT_CASE_CELLS, shift.alternates)
    }

    @Test
    fun withShiftCaseCellsPaintsNoHintOnTheKey() {
        // hintChar falls back to the first alternate, so without an explicit empty hint
        // every keyboard grows a permanent "abc" in the corner of its shift key.
        val out = LayoutMutations.withShiftCaseCells(layout())
        val shift = out.keys.first { it.type == KeyType.SHIFT }
        assertEquals("", shift.hintChar)
    }

    @Test
    fun withShiftCaseCellsLeavesOtherKeysUntouched() {
        val out = LayoutMutations.withShiftCaseCells(layout())
        assertEquals(listOf("1"), out.keys.first { it.id == "q" }.alternates)
        assertTrue(out.keys.first { it.type == KeyType.ENTER }.alternates.isEmpty())
        assertEquals(4, out.keys.size)
        assertEquals("qwerty", out.name)
    }

    @Test
    fun eachShiftCellIsWrittenInTheCaseItSelects() {
        // The caps popup's coupling: the popup hands back a cell string and the service maps it to
        // WordCase by index, so the two lists must agree and nothing else would notice if
        // they stopped.
        val cells = LayoutMutations.SHIFT_CASE_CELLS
        assertEquals(WordCase.entries.size, cells.size)
        for ((i, cell) in cells.withIndex()) {
            assertEquals("cell $cell is not written in ${WordCase.entries[i]}", cell, WordCase.entries[i].applyTo(cell))
            assertEquals("cell $cell does not read as ${WordCase.entries[i]}", WordCase.entries[i], WordCase.of(cell))
        }
    }

    @Test
    fun withShiftCaseCellsIsANoopWhenThereIsNoShiftKey() {
        val bare = layout().let { it.copy(keys = it.keys.filter { k -> k.type != KeyType.SHIFT }) }
        assertEquals(bare, LayoutMutations.withShiftCaseCells(bare))
    }

    @Test
    fun anEmptyCellListLeavesShiftUnchanged() {
        val out = LayoutMutations.withShiftCaseCells(layout(), emptyList())
        assertTrue(out.keys.first { it.type == KeyType.SHIFT }.alternates.isEmpty())
    }

    @Test
    fun withEnterAlternatesAcceptsACustomList() {
        val out = LayoutMutations.withEnterAlternates(layout(), listOf(";", ".", "?"))
        val enter = out.keys.first { it.type == KeyType.ENTER }
        assertEquals(listOf(";", ".", "?"), enter.alternates)
    }

    @Test
    fun withEnterAlternatesEmptyListLeavesEnterUnchanged() {
        val out = LayoutMutations.withEnterAlternates(layout(), emptyList())
        val enter = out.keys.first { it.type == KeyType.ENTER }
        assertTrue(enter.alternates.isEmpty())
    }

    @Test
    fun withEnterAlternatesIsANoopWhenThereIsNoEnterKey() {
        val noEnter = KeyboardLayout(
            "x", "x",
            listOf(Key("q", KeyType.CHAR, "q", "q", 0f, 0f, 0.1f, 0.25f)),
        )
        val out = LayoutMutations.withEnterAlternates(noEnter)
        assertTrue(out.keys.none { it.type == KeyType.ENTER })
        assertEquals(1, out.keys.size)
    }

    /** The bundled English alternates for the four keys that carry the most. */
    private fun accentLayout(nativeAccents: Boolean = false): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("a", KeyType.CHAR, "a", "a", 0.05f, 0.25f, 0.10f, 0.25f,
                alternates = listOf("à", "á", "â", "ä", "ã", "å", "æ", "ā", "@")),
            Key("s", KeyType.CHAR, "s", "s", 0.15f, 0.25f, 0.10f, 0.25f,
                alternates = listOf("ß", "ś", "š", "#")),
            Key("q", KeyType.CHAR, "q", "q", 0f, 0f, 0.10f, 0.25f, alternates = listOf("1")),
            Key("comma", KeyType.CHAR, ",", ",", 0.15f, 0.75f, 0.1f, 0.25f),
        ),
        nativeAccents = nativeAccents,
    )

    @Test
    fun withoutForeignAlternatesKeepsOnlyDigitsAndSymbols() {
        val out = LayoutMutations.withoutForeignAlternates(accentLayout())
        assertEquals(listOf("@"), out.keys.first { it.id == "a" }.alternates)
        assertEquals(listOf("#"), out.keys.first { it.id == "s" }.alternates)
        // A key with no accent to lose is untouched, popup and hint intact.
        assertEquals(listOf("1"), out.keys.first { it.id == "q" }.alternates)
        assertTrue(out.keys.first { it.id == "comma" }.alternates.isEmpty())
        assertEquals(4, out.keys.size)
    }

    @Test
    fun withoutForeignAlternatesIsANoopForALayoutWhoseAccentsAreItsOwn() {
        // Why native accents are declared: Italian, Spanish, Polish and Czech writers keep
        // "è", "ñ", "ą" and "ř" even with the setting on.
        val before = accentLayout(nativeAccents = true)
        val out = LayoutMutations.withoutForeignAlternates(before)
        assertEquals(before, out)
        assertEquals(9, out.keys.first { it.id == "a" }.alternates.size)
    }

    @Test
    fun withoutForeignAlternatesNeverEmptiesAPopup() {
        // A key whose alternates are all accents would lose its popup and its corner hint, so
        // it is left alone. No bundled key is like this (see the asset guard below), so the
        // rule can stay this simple.
        val allAccents = KeyboardLayout(
            "x", "x",
            listOf(Key("e", KeyType.CHAR, "e", "e", 0f, 0f, 0.1f, 0.25f,
                alternates = listOf("è", "é"))),
        )
        val out = LayoutMutations.withoutForeignAlternates(allAccents)
        assertEquals(listOf("è", "é"), out.keys.first().alternates)
    }

    @Test
    fun withNumberPriorityFindsNothingLeftToReorderAfterTheTrim() {
        // The two settings compose: the trim must run first, which KeyboardViews.alphaLayout does.
        val trimmed = LayoutMutations.withoutForeignAlternates(accentLayout())
        assertEquals(trimmed, LayoutMutations.withNumberPriority(trimmed))
    }

    @Test
    fun aFixedArrangementLayoutIsNotPermuted() {
        // AZERTY already places its letters, so applying the QWERTZ or QZERTY
        // swap on top would move keys the arrangement chose and leave a board
        // that is neither. The flag declines the swap.
        val azerty = KeyboardLayout(
            name = "azerty_fr",
            locale = "fr_FR",
            keys = listOf(
                Key("a", KeyType.CHAR, "a", "a", 0.0f, 0.0f, 0.1f, 0.25f),
                Key("z", KeyType.CHAR, "z", "z", 0.1f, 0.0f, 0.1f, 0.25f),
                Key("y", KeyType.CHAR, "y", "y", 0.5f, 0.0f, 0.1f, 0.25f),
                Key("w", KeyType.CHAR, "w", "w", 0.2f, 0.5f, 0.1f, 0.25f),
                Key("m", KeyType.CHAR, "m", "m", 0.9f, 0.25f, 0.1f, 0.25f),
            ),
            nativeAccents = true,
            fixedArrangement = true,
        )
        for (arrangement in listOf(
            LayoutMutations.ARRANGEMENT_QWERTZ,
            LayoutMutations.ARRANGEMENT_QZERTY,
            LayoutMutations.ARRANGEMENT_AZERTY,
        )) {
            val out = LayoutMutations.withLetterArrangement(azerty, arrangement)
            assertSame("$arrangement permuted a fixed layout", azerty, out)
        }
        // The same swap still applies to an ordinary layout, so the guard is the flag, not a
        // disabled mutation.
        val plain = azerty.copy(fixedArrangement = false)
        val swapped = LayoutMutations.withLetterArrangement(
            plain, LayoutMutations.ARRANGEMENT_QWERTZ,
        )
        assertNotSame(plain, swapped)
    }

    @Test
    fun azertyIsNotExpressibleAsASwapOnAPlainLayout() {
        // AZERTY on a QWERTY-derived layout is a no-op, not a partial rearrangement:
        // AlphaLayouts.name serves azerty_fr.json instead, and a language with no such file
        // keeps its own board.
        val plain = KeyboardLayout(
            name = "qwerty_en",
            locale = "en_US",
            keys = listOf(
                Key("q", KeyType.CHAR, "q", "q", 0.0f, 0.0f, 0.1f, 0.25f),
                Key("y", KeyType.CHAR, "y", "y", 0.5f, 0.0f, 0.1f, 0.25f),
            ),
        )
        assertSame(
            plain,
            LayoutMutations.withLetterArrangement(plain, LayoutMutations.ARRANGEMENT_AZERTY),
        )
    }

    @Test
    fun everyBundledAccentKeyKeepsANonLetterAlternate() {
        // The precondition withoutForeignAlternates rests on, guarded against a
        // future layout edit. Read as text because the JVM test runtime stubs org.json, so
        // LayoutLoader cannot be used here.
        for (name in listOf(
            "qwerty", "qwerty_it", "qwerty_es", "qwerty_pl", "qwerty_cs",
            "qwerty_nl", "qwerty_de", "qwerty_fr", "qwerty_no", "qwerty_ro", "qwerty_pt", "qwerty_pt_pt", "azerty_fr",
            "native_ru", "native_he", "native_ar",
        )) {
            val p = listOf(
                java.nio.file.Paths.get("src/main/assets/layouts/$name.json"),
                java.nio.file.Paths.get("app/src/main/assets/layouts/$name.json"),
            ).firstOrNull { java.nio.file.Files.exists(it) }
            org.junit.Assume.assumeTrue("layout asset $name not found", p != null)
            for (line in java.nio.file.Files.readAllLines(p!!)) {
                val arr = ALTERNATES.find(line)?.groupValues?.get(1) ?: continue
                val entries = arr.split(',').map { it.trim().trim('"') }.filter { it.isNotEmpty() }
                if (entries.none { it.first().isLetter() }) continue
                assertTrue(
                    "$name: ${line.trim()} would be left with an empty popup",
                    entries.any { !it.first().isLetter() },
                )
            }
        }
    }

    // ---- letter arrangements (QWERTZ / QZERTY) -----------------------------

    /** The three keys the two swaps touch, with the bundled English alternates. */
    private fun arrangementLayout(): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("w", KeyType.CHAR, "w", "w", 0.10f, 0.0f, 0.1f, 0.25f,
                alternates = listOf("2")),
            Key("y", KeyType.CHAR, "y", "y", 0.50f, 0.0f, 0.1f, 0.25f,
                alternates = listOf("\u00fd", "\u00ff", "6")),
            Key("z", KeyType.CHAR, "z", "z", 0.15f, 0.5f, 0.1f, 0.25f,
                alternates = listOf("\u017e", "\u017a", "\u017c", "'")),
            Key("a", KeyType.CHAR, "a", "a", 0.05f, 0.25f, 0.1f, 0.25f,
                alternates = listOf("\u00e0", "@")),
        ),
    )

    private fun keyAt(l: KeyboardLayout, x: Float, y: Float): Key =
        l.keys.first { it.x == x && it.y == y }

    @Test
    fun qwertyIsTheIdentityAndSoIsAnUnknownValue() {
        val before = arrangementLayout()
        assertEquals(before, LayoutMutations.withLetterArrangement(before, "qwerty"))
        // A stale or misspelt preference must not silently rearrange the board.
        assertEquals(before, LayoutMutations.withLetterArrangement(before, "dvorak"))
        assertEquals(before, LayoutMutations.withLetterArrangement(before, ""))
    }

    @Test
    fun qwertzPutsZInTheTopRowAndYInTheBottom() {
        val out = LayoutMutations.withLetterArrangement(arrangementLayout(), "qwertz")
        val top = keyAt(out, 0.50f, 0.0f)
        val bottom = keyAt(out, 0.15f, 0.5f)
        assertEquals("z", top.output)
        assertEquals("z", top.label)
        assertEquals("z", top.id)
        assertEquals("y", bottom.output)
        // Untouched keys stay as they were.
        assertEquals("w", keyAt(out, 0.10f, 0.0f).output)
        assertEquals("a", keyAt(out, 0.05f, 0.25f).output)
        assertEquals(4, out.keys.size)
    }

    @Test
    fun qzertySwapsZAndWInstead() {
        val out = LayoutMutations.withLetterArrangement(arrangementLayout(), "qzerty")
        assertEquals("z", keyAt(out, 0.10f, 0.0f).output)
        assertEquals("w", keyAt(out, 0.15f, 0.5f).output)
        // Y is not involved in this one.
        assertEquals("y", keyAt(out, 0.50f, 0.0f).output)
    }

    @Test
    fun accentsFollowTheLetterAndDigitsStayWithThePosition() {
        // The rule the mutation rests on: digits are positional (the top row is 1-0), while an
        // accent belongs to its letter.
        val out = LayoutMutations.withLetterArrangement(arrangementLayout(), "qwertz")
        val top = keyAt(out, 0.50f, 0.0f)
        val bottom = keyAt(out, 0.15f, 0.5f)
        assertEquals(listOf("\u017e", "\u017a", "\u017c", "6"), top.alternates)
        assertEquals(listOf("\u00fd", "\u00ff", "'"), bottom.alternates)
    }

    @Test
    fun theImplicitDigitSwipesSurviveTheSwap() {
        // The digit stays with the position: the top row's first non-letter alternate is still
        // 6, not the apostrophe a whole-key swap would bring.
        val out = LayoutMutations.withLetterArrangement(arrangementLayout(), "qwertz")
        val top = keyAt(out, 0.50f, 0.0f)
        assertEquals("6", top.alternates.first { it.firstOrNull()?.isLetter() != true })
        val bottom = keyAt(out, 0.15f, 0.5f)
        assertEquals("'", bottom.alternates.first { it.firstOrNull()?.isLetter() != true })
    }

    @Test
    fun theCornerHintStaysAnAccentJustAsItIsAuthored() {
        // hintChar is the first alternate, so accents-first ordering has to
        // survive the rebuild or every hint on the board changes.
        val out = LayoutMutations.withLetterArrangement(arrangementLayout(), "qwertz")
        assertEquals("\u017e", keyAt(out, 0.50f, 0.0f).hintChar)
        assertEquals("\u00fd", keyAt(out, 0.15f, 0.5f).hintChar)
    }

    @Test
    fun aLetterWithNoAccentsSwapsCleanly() {
        // The it/es case: their w and z carry only a symbol, so the letter half
        // of the swap is empty and must not drop the position's digit.
        val plain = KeyboardLayout(
            "qwerty_it", "it_IT",
            listOf(
                Key("w", KeyType.CHAR, "w", "w", 0.10f, 0.0f, 0.1f, 0.25f,
                    alternates = listOf("2")),
                Key("z", KeyType.CHAR, "z", "z", 0.15f, 0.5f, 0.1f, 0.25f,
                    alternates = listOf("'")),
            ),
        )
        val out = LayoutMutations.withLetterArrangement(plain, "qzerty")
        assertEquals("z", keyAt(out, 0.10f, 0.0f).output)
        assertEquals(listOf("2"), keyAt(out, 0.10f, 0.0f).alternates)
        assertEquals("w", keyAt(out, 0.15f, 0.5f).output)
        assertEquals(listOf("'"), keyAt(out, 0.15f, 0.5f).alternates)
    }

    @Test
    fun aLayoutMissingOneOfThePairIsLeftAlone() {
        val noZ = KeyboardLayout(
            "x", "x",
            listOf(Key("y", KeyType.CHAR, "y", "y", 0.5f, 0f, 0.1f, 0.25f)),
        )
        assertEquals(noZ, LayoutMutations.withLetterArrangement(noZ, "qwertz"))
    }

    @Test
    fun polishLayoutExposesEveryNativeLetter() {
        val lines = assertExposes("qwerty_pl", POLISH_LETTERS)
        assertTrue(lines.any { it.contains("\"nativeAccents\": true") })
    }

    @Test
    fun romanianLayoutExposesEveryNativeLetter() {
        val lines = assertExposes("qwerty_ro", ROMANIAN_LETTERS)
        assertTrue(lines.any { it.contains("\"nativeAccents\": true") })
    }

    @Test
    fun portugueseLayoutExposesEveryNativeLetter() {
        val lines = assertExposes("qwerty_pt", PORTUGUESE_LETTERS)
        assertTrue(lines.any { it.contains("\"nativeAccents\": true") })
    }

    @Test
    fun europeanPortugueseLayoutExposesEveryNativeLetter() {
        val lines = assertExposes("qwerty_pt_pt", PORTUGUESE_LETTERS)
        assertTrue(lines.any { it.contains("\"nativeAccents\": true") })
        assertTrue(lines.any { it.contains("\"locale\": \"pt_PT\"") })
    }

    private val PORTUGUESE_LETTERS = mapOf(
        "a" to listOf("á", "â", "ã", "à"),
        "e" to listOf("é", "ê"),
        "i" to listOf("í"),
        "o" to listOf("ó", "ô", "õ"),
        "u" to listOf("ú"),
        "c" to listOf("ç"),
    )

    private val ROMANIAN_LETTERS = mapOf(
        "a" to listOf("ă", "â"),
        "i" to listOf("î"),
        "s" to listOf("ș"),
        "t" to listOf("ț"),
    )

    @Test
    fun englishLayoutExposesEveryPolishLetter() {
        // A Polish writer often keeps English active and reaches Polish by long-press. English
        // carried seven of the nine; a and e lacked their ogonek.
        assertExposes("qwerty", POLISH_LETTERS)
    }

    private val POLISH_LETTERS = mapOf(
        "a" to listOf("ą"),
        "c" to listOf("ć"),
        "e" to listOf("ę"),
        "l" to listOf("ł"),
        "n" to listOf("ń"),
        "o" to listOf("ó"),
        "s" to listOf("ś"),
        "z" to listOf("ź", "ż"),
    )

    /** Asserts each key of layout [name] lists [expected]'s letters; returns the file's lines. */
    private fun assertExposes(name: String, expected: Map<String, List<String>>): List<String> {
        val p = listOf(
            java.nio.file.Paths.get("src/main/assets/layouts/$name.json"),
            java.nio.file.Paths.get("app/src/main/assets/layouts/$name.json"),
        ).firstOrNull { java.nio.file.Files.exists(it) }
        org.junit.Assume.assumeTrue("$name layout asset not found", p != null)
        val lines = java.nio.file.Files.readAllLines(p!!)
        for ((key, letters) in expected) {
            val line = lines.firstOrNull { it.contains("\"id\": \"$key\"") }
            assertTrue("$name is missing key $key", line != null)
            for (letter in letters) {
                assertTrue(
                    "$name key $key is missing $letter: $line",
                    line!!.contains("\"$letter\""),
                )
            }
        }
        return lines
    }

    @Test
    fun czechLayoutExposesEveryNativeLetter() {
        val p = listOf(
            java.nio.file.Paths.get("src/main/assets/layouts/qwerty_cs.json"),
            java.nio.file.Paths.get("app/src/main/assets/layouts/qwerty_cs.json"),
        ).firstOrNull { java.nio.file.Files.exists(it) }
        org.junit.Assume.assumeTrue("Czech layout asset not found", p != null)
        val lines = java.nio.file.Files.readAllLines(p!!)
        val expected = mapOf(
            "a" to listOf("á"),
            "c" to listOf("č"),
            "d" to listOf("ď"),
            "e" to listOf("é", "ě"),
            "i" to listOf("í"),
            "n" to listOf("ň"),
            "o" to listOf("ó"),
            "r" to listOf("ř"),
            "s" to listOf("š"),
            "t" to listOf("ť"),
            "u" to listOf("ú", "ů"),
            "y" to listOf("ý"),
            "z" to listOf("ž"),
        )
        for ((key, letters) in expected) {
            val line = lines.firstOrNull { it.contains("\"id\": \"$key\"") }
            assertTrue("qwerty_cs is missing key $key", line != null)
            for (letter in letters) {
                assertTrue(
                    "qwerty_cs key $key is missing $letter: $line",
                    line!!.contains("\"$letter\""),
                )
            }
        }
        assertTrue(lines.any { it.contains("\"nativeAccents\": true") })
    }

    // ---- user-editable punctuation flyouts ---------------------------------

    /** Period and comma with the alternates the bundled layouts author. */
    private fun punctuationLayout(): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("comma", KeyType.CHAR, ",", ",", 0.15f, 0.75f, 0.1f, 0.25f,
                alternates = listOf("_", "[", "]", "\u2013", "\u2014")),
            Key("period", KeyType.CHAR, ".", ".", 0.75f, 0.75f, 0.1f, 0.25f,
                alternates = listOf("\u2026", "\u00ab", "\u00bb")),
            Key("q", KeyType.CHAR, "q", "q", 0f, 0f, 0.1f, 0.25f, alternates = listOf("1")),
        ),
    )

    @Test
    fun aBlankListLeavesTheLayoutsOwnPunctuation() {
        // The preference defaults to blank so the layout JSON stays the source of truth, and a
        // future layout with different punctuation is not overridden by a global default.
        val before = punctuationLayout()
        assertEquals(before, LayoutMutations.withPunctuationAlternates(before, emptyList(), emptyList()))
    }

    @Test
    fun eachKeyIsReplacedIndependently() {
        val out = LayoutMutations.withPunctuationAlternates(
            punctuationLayout(), listOf("!", "?"), emptyList(),
        )
        assertEquals(listOf("!", "?"), out.keys.first { it.id == "period" }.alternates)
        // Comma untouched, because its list was empty.
        assertEquals(5, out.keys.first { it.id == "comma" }.alternates.size)
        // And no other key is disturbed.
        assertEquals(listOf("1"), out.keys.first { it.id == "q" }.alternates)
    }

    @Test
    fun bothKeysTakeTheirOwnList() {
        val out = LayoutMutations.withPunctuationAlternates(
            punctuationLayout(), listOf(";"), listOf(":", "-"),
        )
        assertEquals(listOf(";"), out.keys.first { it.id == "period" }.alternates)
        assertEquals(listOf(":", "-"), out.keys.first { it.id == "comma" }.alternates)
    }

    @Test
    fun theEmojiEntryStillLandsFirstOnAUserCommaList() {
        // Order matters in KeyboardViews.alphaLayout: the punctuation mutation runs before
        // withEmojiOnComma, so the emoji cell still leads.
        val custom = LayoutMutations.withPunctuationAlternates(
            punctuationLayout(), emptyList(), listOf(":", "-"),
        )
        val out = LayoutMutations.withEmojiOnComma(custom)
        assertEquals(
            listOf(LayoutMutations.EMOJI_ALTERNATE, ":", "-"),
            out.keys.first { it.id == "comma" }.alternates,
        )
    }

    @Test
    fun aRepurposedCommaKeepsTheUserListBehindTheComma() {
        // withCommaKey runs last and pushes "," to the front so the character
        // stays reachable; the user's own symbols must survive after it.
        val custom = LayoutMutations.withPunctuationAlternates(
            punctuationLayout(), emptyList(), listOf(":", "-"),
        )
        val out = LayoutMutations.withCommaKey(custom, "paste", "")
        val comma = out.keys.first { it.id == "comma" }
        assertEquals(LayoutMutations.ACTION_PASTE, comma.output)
        assertEquals(listOf(",", ":", "-"), comma.alternates)
    }

    /** Bottom row with a spacebar between the two punctuation keys, as the boards have. */
    private fun bottomRowLayout(): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("comma", KeyType.CHAR, ",", ",", 0.15f, 0.75f, 0.1f, 0.25f),
            Key("space", KeyType.SPACE, "", " ", 0.25f, 0.75f, 0.5f, 0.25f),
            Key("period", KeyType.CHAR, ".", ".", 0.75f, 0.75f, 0.1f, 0.25f,
                alternates = listOf("\u2026")),
        ),
    )

    @Test
    fun aRemovedPeriodGivesItsWidthToTheSpacebar() {
        // The period has the comma's six modes, through the same function. The spacebar
        // absorbs the freed width, so no gap is left.
        val out = LayoutMutations.withPeriodKey(bottomRowLayout(), "remove", "")
        assertEquals(null, out.keys.firstOrNull { it.output == "." })
        val space = out.keys.first { it.type == KeyType.SPACE }
        assertEquals(0.25f, space.x, 1e-6f)
        assertEquals(0.6f, space.w, 1e-6f)
    }

    @Test
    fun aRepurposedPeriodKeepsTheDotBehindIt() {
        // Same rule the comma has: the character stays reachable from the key that used
        // to be it, as the first entry of its long-press popup.
        val out = LayoutMutations.withPeriodKey(bottomRowLayout(), "paste", "")
        val period = out.keys.first { it.id == "period" }
        assertEquals(LayoutMutations.ACTION_PASTE, period.output)
        assertEquals(listOf(".", "\u2026"), period.alternates)
    }

    @Test
    fun anEmojiKeyIsThePickersCellWithItsCharacterBehind() {
        // The picker's own cell as the output, which the IME opens the pane for; the emoji
        // cell leaves the menu, the character leads it.
        val comma = LayoutMutations.withCommaKey(LayoutMutations.withEmojiOnComma(bottomRowLayout()), "emoji", "")
            .keys.first { it.id == "comma" }
        assertEquals(LayoutMutations.EMOJI_ALTERNATE, comma.output)
        assertEquals(listOf(","), comma.alternates)
        val period = LayoutMutations.withPeriodKey(bottomRowLayout(), "emoji", "").keys.first { it.id == "period" }
        assertEquals(LayoutMutations.EMOJI_ALTERNATE, period.output)
        assertEquals(listOf(".", "…"), period.alternates)
    }

    @Test
    fun removingTheCommaHandsItsEmojiToThePeriod() {
        // The handover rule, and why the two functions cannot be applied in either order.
        val withEmoji = LayoutMutations.withEmojiOnComma(bottomRowLayout())
        val out = LayoutMutations.withCommaKey(withEmoji, "remove", "")
        assertEquals(null, out.keys.firstOrNull { it.output == "," })
        assertEquals(
            LayoutMutations.EMOJI_ALTERNATE,
            out.keys.first { it.id == "period" }.alternates.first(),
        )
    }

    @Test
    fun removingBothKeysDropsTheSharedEmojiAlternate() {
        // The accepted cost: the comma hands the emoji to the period, and the period has
        // nowhere to hand it on, so removing both keys costs the long-press they shared. The
        // emoji key setting is the way back.
        val withEmoji = LayoutMutations.withEmojiOnComma(bottomRowLayout())
        val noComma = LayoutMutations.withCommaKey(withEmoji, "remove", "")
        val out = LayoutMutations.withPeriodKey(noComma, "remove", "")
        assertEquals(1, out.keys.size)
        assertEquals(KeyType.SPACE, out.keys.first().type)
        assertTrue(
            "the emoji alternate should be gone with both keys",
            out.keys.none { it.alternates.contains(LayoutMutations.EMOJI_ALTERNATE) },
        )
    }

    @Test
    fun aCommaThatTypesADotKeepsThePeriodSettingOffIt() {
        // The comma made a custom "." outputs what the period does and sits before it, so a
        // lookup by output handed the period's setting to the comma key.
        val comma = LayoutMutations.withCommaKey(bottomRowLayout(), "char", ".")
        val out = LayoutMutations.withPeriodKey(comma, "paste", "")
        assertEquals(".", out.keys.first { it.id == "comma" }.output)
        assertEquals(LayoutMutations.ACTION_PASTE, out.keys.first { it.id == "period" }.output)
    }

    @Test
    fun keepLeavesBothPunctuationKeysExactlyAsTheyWere() {
        val before = bottomRowLayout()
        assertSame(before, LayoutMutations.withPeriodKey(before, "keep", ""))
        assertSame(before, LayoutMutations.withCommaKey(before, "keep", ""))
    }

    /** Home row mirroring the bundled layouts: "l" ends at 0.95, right pad free. */
    private fun homeRowLayout(): KeyboardLayout = KeyboardLayout(
        name = "qwerty", locale = "en_US",
        keys = listOf(
            Key("a", KeyType.CHAR, "a", "a", 0.05f, 0.25f, 0.10f, 0.25f),
            Key("l", KeyType.CHAR, "l", "l", 0.85f, 0.25f, 0.10f, 0.25f),
        ),
    )

    @Test
    fun withApostropheKeyAppendsAChromelessKeyAndNudgesTheHomeRow() {
        val before = homeRowLayout()
        val out = LayoutMutations.withApostropheKey(before)
        val apos = out.keys.singleOrNull { it.output == "'" }
        assertTrue("apostrophe key not appended", apos != null)
        apos!!
        assertEquals(KeyType.CHAR, apos.type)
        assertEquals("'", apos.label)
        assertEquals(false, apos.isLetter)
        assertTrue("apostrophe should be chromeless", apos.chromeless)
        assertEquals(0.25f, apos.y)
        // Sits at the right edge, right of the nudged home row.
        assertTrue("x=${apos.x} w=${apos.w}", apos.x >= 0.95f && apos.x + apos.w <= 1.0f)
        // Home-row letters nudge left by the shift; relative order preserved.
        val lBefore = before.keys.first { it.id == "l" }.x
        val lAfter = out.keys.first { it.id == "l" }.x
        assertTrue("l should shift left: $lBefore -> $lAfter", lAfter < lBefore)
        assertEquals(LayoutMutations.APOSTROPHE_HOME_ROW_SHIFT, lBefore - lAfter, 1e-6f)
        assertEquals("l", out.keys.first { it.id == "l" }.output)
    }

    @Test
    fun withApostropheKeyIsIdempotent() {
        val once = LayoutMutations.withApostropheKey(homeRowLayout())
        val twice = LayoutMutations.withApostropheKey(once)
        assertEquals(1, twice.keys.count { it.output == "'" })
        assertEquals(once.keys.size, twice.keys.size)
        // The nudge is applied once, never doubled.
        assertEquals(
            once.keys.first { it.id == "l" }.x,
            twice.keys.first { it.id == "l" }.x,
            1e-6f,
        )
    }

    // ---- The digit is what the corner swipe types ------------------------------
    //
    // Number priority moves the digit onto the corner hint, which the swipe reads, so it also
    // decides what the corner swipe types. On by default.

    @Test
    fun numberPriorityPutsTheDigitOnTheCornerHint() {
        // e has five accents ahead of the digit, so without the setting the corner draws è and
        // swiping up types è.
        val before = Key(
            "e", KeyType.CHAR, "e", "e", 0.2f, 0f, 0.1f, 0.25f,
            alternates = listOf("è", "é", "ê", "ë", "ē", "3"),
        )
        assertEquals("è", before.hintChar)
        val out = LayoutMutations.withNumberPriority(
            KeyboardLayout("qwerty", "en_US", listOf(before)),
        )
        val after = out.keys.first { it.id == "e" }
        assertEquals("3", after.hintChar)
        // The accents are reordered, never dropped: the long-press popup still holds all
        // five and is the route that keeps them reachable.
        assertEquals(listOf("3", "è", "é", "ê", "ë", "ē"), after.alternates)
    }

    @Test
    fun aKeyWithOnlyADigitIsUntouched() {
        // q already drew 1, so the mutation has nothing to do and must not copy the key.
        val layout = KeyboardLayout(
            "qwerty", "en_US",
            listOf(Key("q", KeyType.CHAR, "q", "q", 0f, 0f, 0.1f, 0.25f, alternates = listOf("1"))),
        )
        assertSame(layout, LayoutMutations.withNumberPriority(layout))
    }

}
