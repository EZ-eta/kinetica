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

import com.kinetica.keyboard.engine.KineticaConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalWordRowsTest {

    @Test
    fun theMergeFloorDecidesWhatIsInDecode() {
        // The screen exists to tell a harmful row from an inert one.
        assertFalse("a de-reinforced row is inert", PersonalWordRows.isInDecode(0))
        assertFalse("one stray commit never reaches the trie", PersonalWordRows.isInDecode(1))
        assertTrue(PersonalWordRows.isInDecode(KineticaConstants.PERSONAL_MERGE_MIN_COUNT))
        assertTrue(PersonalWordRows.isInDecode(6))
        // Tied to the constant, not to a literal: if the floor ever moves, the
        // label moves with it.
        assertEquals(
            "the boundary must be the merge floor itself",
            KineticaConstants.PERSONAL_MERGE_MIN_COUNT,
            (0..20).first { PersonalWordRows.isInDecode(it) },
        )
    }

    @Test
    fun theMostInfluentialRowsComeFirst() {
        // "cuñado" at 6 stands for a self-reinforced misfire that outranked the intended word;
        // alphabetical order would bury it between "casa" and "dormir".
        val rows = listOf("dormir" to 2, "casa" to 1, "cuñado" to 6, "abeja" to 6, "zorro" to 3)
        assertEquals(
            listOf("abeja" to 6, "cuñado" to 6, "zorro" to 3, "dormir" to 2, "casa" to 1),
            PersonalWordRows.sortedForDisplay(rows),
        )
    }

    @Test
    fun sortingIsStableAndTotalOnDegenerateInput() {
        assertEquals(emptyList<Pair<String, Int>>(), PersonalWordRows.sortedForDisplay(emptyList()))
        // Equal counts fall back to the word, so the list never reorders between
        // two openings of the screen.
        val same = listOf("b" to 3, "a" to 3, "c" to 3)
        assertEquals(listOf("a" to 3, "b" to 3, "c" to 3), PersonalWordRows.sortedForDisplay(same))
        assertEquals(
            PersonalWordRows.sortedForDisplay(same),
            PersonalWordRows.sortedForDisplay(same.reversed()),
        )
    }

    // ---- the search filter --------------------------------------------------

    /**
     * The list the dialog is built from, count-ordered as the screen shows it. Alphabetical and
     * count order disagree here, so a filter that re-sorted would be caught.
     */
    private val dictionary = PersonalWordRows.sortedForDisplay(
        listOf(
            "che" to 314, "me" to 69, "sempre" to 45, "mo" to 8,
            "perché" to 30, "meno" to 12, "qd" to 3, "come" to 77,
        ),
    )

    @Test
    fun tappingAFilteredRowResolvesToTheWordUnderTheFinger() {
        // The filter's main risk: an index resolved against the unfiltered list deletes
        // whatever sits at that visual position, so the screen meant to remove one harmful word
        // would remove a different one.
        val shown = PersonalWordRows.filtered(dictionary, "me")
        // "me" itself is not first: count ordering puts "come" (77) above it.
        assertEquals(listOf("come", "me", "meno"), shown.map { it.first })
        // Position 1 in the filtered list is "me"; in the unfiltered list it is "come". A
        // handler using the raw index would delete the wrong one.
        assertEquals("me", shown[1].first)
        assertEquals("come", dictionary[1].first)
        // The row must carry its own count too, or the confirm dialog would
        // quote the wrong number.
        assertEquals(69, shown[1].second)
    }

    @Test
    fun theFilterPreservesCountOrdering() {
        // Influence first (see sortedForDisplay), because that is what a poisoning word has; a
        // filter returning matches in dictionary order would silently undo it.
        val shown = PersonalWordRows.filtered(dictionary, "e")
        assertEquals(
            listOf("che", "come", "me", "sempre", "perché", "meno"),
            shown.map { it.first },
        )
        assertEquals(shown, shown.sortedByDescending { it.second })
    }

    @Test
    fun aBlankQueryIsTheWholeList() {
        // Clearing the box restores everything, including the empty and
        // whitespace-only cases the EditText can produce mid-edit.
        for (q in listOf("", " ", "   ", "\t")) {
            assertEquals("query '$q' must not filter", dictionary, PersonalWordRows.filtered(dictionary, q))
        }
    }

    @Test
    fun theFilterIgnoresCaseAndAccents() {
        // Otherwise "perché" cannot be found by typing "perche". Folding is AccentFolder's, as in
        // the decoder, so the two agree about what a letter is.
        assertEquals(listOf("perché"), PersonalWordRows.filtered(dictionary, "perche").map { it.first })
        assertEquals(listOf("perché"), PersonalWordRows.filtered(dictionary, "PERCHÉ").map { it.first })
        assertEquals(listOf("che", "perché"), PersonalWordRows.filtered(dictionary, "CHE").map { it.first })
    }

    @Test
    fun aLowCountMatchIsStillReportedAsBelowTheFloor() {
        // Filtering must not change what a row means: "qd", a junk word, found by name still
        // shows as inert, not as a decode participant.
        val shown = PersonalWordRows.filtered(dictionary, "qd")
        assertEquals(listOf("qd" to 3), shown)
        assertTrue("qd at 3 is above the floor", PersonalWordRows.isInDecode(shown[0].second))
        val inert = PersonalWordRows.filtered(listOf("qd" to 1), "q")
        assertFalse("a count-1 row stays inert under a filter", PersonalWordRows.isInDecode(inert[0].second))
    }

    @Test
    fun noMatchIsAnEmptyListAndNotTheWholeDictionary() {
        // A careless filter falls through to everything on no match, putting thousands of rows
        // back on screen.
        assertEquals(emptyList<Pair<String, Int>>(), PersonalWordRows.filtered(dictionary, "zzz"))
    }

    // ------------------------------------------------- batch selection
    //
    // Multi-select, because deleting one word at a time closed and moved the dialog on every
    // press. It inherits the screen's hazard: a tick is a position in the filtered list.

    @Test
    fun aCheckedWordSurvivesAFilterChange() {
        // "meno" sits at a different index in the full list and in the "me" view, and the
        // tick has to follow the word through both.
        val checked = setOf("meno")
        val narrowed = PersonalWordRows.filtered(dictionary, "me")
        assertEquals(
            listOf("meno"),
            PersonalWordRows.checkedPositions(dictionary, checked).map { dictionary[it].first },
        )
        assertEquals(
            listOf("meno"),
            PersonalWordRows.checkedPositions(narrowed, checked).map { narrowed[it].first },
        )
        assertNotEquals(
            PersonalWordRows.checkedPositions(dictionary, checked),
            PersonalWordRows.checkedPositions(narrowed, checked),
        )
    }

    @Test
    fun checkedRowsResolveToWordsNotPositions() {
        // The defect this pins: index 0 of the "me" view is "come", index 0 of the full
        // list is "che", so a position-keyed selection deletes the wrong word.
        val narrowed = PersonalWordRows.filtered(dictionary, "me")
        val firstShown = narrowed.first().first
        val positions = PersonalWordRows.checkedPositions(narrowed, setOf(firstShown))
        assertEquals(listOf(firstShown), positions.map { narrowed[it].first })
        assertNotEquals(firstShown, dictionary[positions.first()].first)
    }

    @Test
    fun aBatchDeleteRemovesEveryCheckedWordAndNothingElse() {
        val checked = setOf(dictionary[0].first, dictionary[2].first)
        assertEquals(
            listOf(dictionary[0].first, dictionary[2].first),
            PersonalWordRows.wordsToDelete(dictionary, checked),
        )
    }

    @Test
    fun aCheckedWordThatIsNoLongerARowIsNotDeleted() {
        // A tick outlives its row: the list is rebuilt after each batch, so the set can
        // still name something already gone.
        assertEquals(
            emptyList<String>(),
            PersonalWordRows.wordsToDelete(dictionary, setOf("notinthelist")),
        )
    }

    @Test
    fun nothingCheckedDeletesNothing() {
        assertEquals(emptyList<String>(), PersonalWordRows.wordsToDelete(dictionary, emptySet()))
        assertEquals(emptyList<Int>(), PersonalWordRows.checkedPositions(dictionary, emptySet()))
    }

    @Test
    fun aRowSaysWhetherItIsSuggestedAndWhenItWillBe() {
        // The label says what the merge floor means for the word, not "below the merge floor".
        val floor = com.kinetica.keyboard.engine.KineticaConstants.PERSONAL_MERGE_MIN_COUNT
        assertEquals(PersonalWordRows.RowState.SUGGESTED, PersonalWordRows.rowState(floor))
        assertEquals(PersonalWordRows.RowState.SUGGESTED, PersonalWordRows.rowState(40))
        assertEquals(PersonalWordRows.RowState.BELOW_FLOOR, PersonalWordRows.rowState(floor - 1))
        assertEquals(PersonalWordRows.RowState.TAKEN_BACK, PersonalWordRows.rowState(0))
    }

    @Test
    fun capitalsOnlyListsEveryStoredCapitalByItsSpelling() {
        // Settled `Dennis` and unsettled `Ma` (one sentence start too many) both list, by
        // their capital; `casa` has none and drops out. Counts and dates ride along.
        val all = listOf(
            PersonalWordRows.Row("Dennis", 7, 10L, 20L, capital = "Dennis"),
            PersonalWordRows.Row("ma", 40, 11L, 21L, capital = "Ma"),
            PersonalWordRows.Row("casa", 3, 12L, 22L),
        )
        val caps = PersonalWordRows.capitalsOnly(all)
        assertEquals(listOf("Dennis", "Ma"), caps.map { it.word })
        assertEquals(listOf(7, 40), caps.map { it.count })
        assertEquals(
            listOf("Ma", "Dennis"),
            PersonalWordRows.ordered(caps, PersonalWordRows.Order.MOST_USED).map { it.word },
        )
        // A lowercase set by hand is stored as the case, and is no capital.
        val lock = PersonalWordRows.Row("will", 9, 1L, 2L, capital = "will", caseVotes = KineticaConstants.CASE_VOTES_LOCKED)
        assertEquals(emptyList<PersonalWordRows.Row>(), PersonalWordRows.capitalsOnly(listOf(lock)))
    }

    private fun learned(word: String, capital: String?, votes: Int, list: Boolean = false) =
        PersonalWordRows.Row(word, 5, 1L, 2L, capital = capital, caseVotes = votes, listLowercase = list)

    @Test
    fun aRowShowsTheSpellingItIsWrittenWith() {
        val two = KineticaConstants.LEARNED_CAPITAL_MIN_VOTES
        // A new word leads with its capital at two; a list word's capital is second there.
        assertEquals("Pippo", PersonalWordRows.shown(learned("pippo", "Pippo", two)).word)
        assertEquals("done", PersonalWordRows.shown(learned("done", "Done", two, list = true)).word)
        assertEquals("Done", PersonalWordRows.shown(learned("done", "Done", KineticaConstants.LEARNED_CAPITAL_LIST_MIN_VOTES, list = true)).word)
        assertEquals("will", PersonalWordRows.shown(learned("will", "will", KineticaConstants.CASE_VOTES_LOCKED, list = true)).word)
    }

    @Test
    fun theCaseButtonMarksAndFlipsTheWord() {
        val locked = KineticaConstants.CASE_VOTES_LOCKED
        // Lowercase to its capital: the stored one kept (`GitHub`), else the first letter.
        assertEquals("aa", PersonalWordRows.caseMark(learned("john", null, 0, list = true)))
        assertEquals("John", PersonalWordRows.caseToggle(learned("john", null, 0, list = true)))
        assertEquals("GitHub", PersonalWordRows.caseToggle(learned("github", "GitHub", 1)))
        // A capital that leads goes lowercase, a locked one too.
        val john = PersonalWordRows.shown(learned("john", "John", locked, list = true))
        assertEquals("Aa", PersonalWordRows.caseMark(john))
        assertEquals("john", PersonalWordRows.caseToggle(john))
        // A capital second, short of its bar, is not how the word is written yet: the tap locks it in.
        assertEquals("aa", PersonalWordRows.caseMark(learned("done", "Done", 2, list = true)))
        assertEquals("Done", PersonalWordRows.caseToggle(learned("done", "Done", 2, list = true)))
        assertTrue(PersonalWordRows.caseLocked(john))
        assertFalse(PersonalWordRows.caseLocked(learned("done", "Done", 2)))
        // A script with no case shows no button.
        assertEquals(null, PersonalWordRows.caseMark(learned("שלום", null, 0)))
    }

    @Test
    fun aRowShownCapitalizedFlipsToLowercaseOnTheFirstTap() {
        // Capitals only shows a capital short of its bar by its spelling: the mark follows the
        // row, so the first tap writes lowercase, not the capital locked in (the vc161 gate).
        val done = PersonalWordRows.capitalsOnly(listOf(learned("done", "Done", 2, list = true))).single()
        assertEquals("Done", done.word)
        assertEquals("Aa", PersonalWordRows.caseMark(done))
        assertEquals("done", PersonalWordRows.caseToggle(done))
        // A word the list holds only capitalized is written so with no learned capital: shown
        // `Paris`, marked `Aa`, a tap locks `paris`; locked lowercase, a tap brings the list's back.
        val paris = PersonalWordRows.Row("paris", 5, 1L, 2L, listCapital = "Paris")
        assertEquals("Paris", PersonalWordRows.shown(paris).word)
        assertEquals("Aa", PersonalWordRows.caseMark(PersonalWordRows.shown(paris)))
        assertEquals("paris", PersonalWordRows.caseToggle(PersonalWordRows.shown(paris)))
        val iphone = PersonalWordRows.shown(
            PersonalWordRows.Row("iphone", 5, 1L, 2L, capital = "iphone", caseVotes = KineticaConstants.CASE_VOTES_LOCKED, listCapital = "iPhone"),
        )
        assertEquals("iphone", iphone.word)
        assertEquals("aa", PersonalWordRows.caseMark(iphone))
        assertEquals("iPhone", PersonalWordRows.caseToggle(iphone))
    }

    @Test
    fun theListsOnlyCapitalIsReadWhereItLacksTheLowercase() {
        assertEquals("Paris", PersonalWordRows.listCapital("paris", listOf("Paris")))
        assertEquals(null, PersonalWordRows.listCapital("will", listOf("will", "Will")))
        // An accented spelling folded onto the key is another word, no capital of this one.
        assertEquals(null, PersonalWordRows.listCapital("perche", listOf("perché")))
    }
}
