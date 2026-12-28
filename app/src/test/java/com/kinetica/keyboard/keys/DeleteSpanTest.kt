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

package com.kinetica.keyboard.keys

import com.kinetica.keyboard.keys.DeleteSpan.Granularity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteSpanTest {

    /**
     * The span of [units] uniform steps pushed through [StagedSteps]: the old one-count span,
     * kept so every fixture below still holds the step stack to it.
     */
    private fun staged(selectionLength: Int, before: CharSequence, units: Int, granularity: Granularity): Int {
        val s = StagedSteps(before, selectionLength)
        repeat(units.coerceAtLeast(0)) { s.forward(granularity) }
        return s.span
    }

    private fun tailOf(text: String, len: Int) = text.substring(text.length - len)

    private fun headOf(text: String, len: Int) = text.substring(0, len)

    // ---- word granularity ---------------------------------------------------

    @Test
    fun oneWordTakesItsTrailingSpaceWithIt() {
        val t = "hello world "
        assertEquals("world ", tailOf(t, DeleteSpan.words(t, 1)))
        assertEquals("hello world ", tailOf(t, DeleteSpan.words(t, 2)))
    }

    @Test
    fun punctuationBelongsToTheWord() {
        // One step must remove "world," comma included.
        val t = "hello world, again"
        assertEquals("again", tailOf(t, DeleteSpan.words(t, 1)))
        assertEquals("world, again", tailOf(t, DeleteSpan.words(t, 2)))
    }

    @Test
    fun theSpanSaturatesAtTheStartOfTheText() {
        val t = "one two"
        assertEquals(t.length, DeleteSpan.words(t, 5))
        assertEquals(0, DeleteSpan.words(t, 0))
        assertEquals(0, DeleteSpan.words("", 3))
    }

    // ---- char granularity ---------------------------------------------------

    @Test
    fun charactersAreStagedOneAtATime() {
        val t = "hello"
        assertEquals("o", tailOf(t, DeleteSpan.chars(t, 1)))
        assertEquals("lo", tailOf(t, DeleteSpan.chars(t, 2)))
        assertEquals("hello", tailOf(t, DeleteSpan.chars(t, 5)))
    }

    @Test
    fun spacesAreOrdinaryCharactersInCharMode() {
        // Char mode can stop between words, which whole-word staging never does.
        val t = "hi there"
        assertEquals("e", tailOf(t, DeleteSpan.chars(t, 1)))
        assertEquals(" there", tailOf(t, DeleteSpan.chars(t, 6)))
    }

    @Test
    fun aSurrogatePairCountsAsOneCharacter() {
        // Otherwise one step leaves an unpaired surrogate in the editor and the
        // preview chip renders a replacement glyph.
        val t = "hi 😀"          // 5 chars: "hi " plus a 2-char surrogate pair
        assertEquals(5, t.length)
        assertEquals(2, DeleteSpan.chars(t, 1))
        assertEquals("😀", tailOf(t, DeleteSpan.chars(t, 1)))
        assertEquals(" 😀", tailOf(t, DeleteSpan.chars(t, 2)))
        // Four code points, not five chars: the pair spends one unit.
        assertEquals(t.length, DeleteSpan.chars(t, 4))
    }

    @Test
    fun charSpanSaturatesAndHandlesDegenerateInput() {
        assertEquals(4, DeleteSpan.chars("abcd", 99))
        assertEquals(0, DeleteSpan.chars("abcd", 0))
        assertEquals(0, DeleteSpan.chars("abcd", -2))
        assertEquals(0, DeleteSpan.chars("", 1))
        // A lone low surrogate (a truncated buffer) must not walk past the start.
        assertEquals(1, DeleteSpan.chars("\uDE00", 1))
    }

    // ---- one tap, one whole character (#56) ---------------------------------

    private fun lastOf(text: String) = tailOf(text, DeleteSpan.grapheme(text))

    @Test
    fun aTapTakesAWholeEmoji() {
        // Reported: one tap left a lone surrogate, drawn as a replacement diamond.
        assertEquals("\uD83D\uDE00", lastOf("hi \uD83D\uDE00"))
        assertEquals("i", lastOf("hi"))
        assertEquals(0, DeleteSpan.grapheme(""))
    }

    @Test
    fun aJoinedFamilyIsOneTap() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"
        assertEquals(11, family.length)
        assertEquals(family, lastOf("ok $family"))
        // A heart on fire: a selector before the joiner.
        val fire = "\u2764\uFE0F\u200D\uD83D\uDD25"
        assertEquals(fire, lastOf("a$fire"))
    }

    @Test
    fun aFlagIsItsPairAndPairsCountFromTheRunStart() {
        val it = "\uD83C\uDDEE\uD83C\uDDF9"
        assertEquals(it, lastOf("x$it"))
        // Two flags: the second pair goes, the first stays whole.
        assertEquals(it, lastOf("$it$it"))
        // An odd run ends on a lone indicator: it goes alone.
        assertEquals("\uD83C\uDDF9", lastOf("$it\uD83C\uDDF9"))
        // A subdivision flag: the black flag and its tags, cancel tag last.
        val england = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"
        assertEquals(14, england.length)
        assertEquals(england, lastOf("go $england"))
    }

    @Test
    fun aSelectorASkinToneAndAKeycapRideOnTheirBase() {
        assertEquals("\u2764\uFE0F", lastOf("love \u2764\uFE0F"))
        assertEquals("\uD83D\uDC4D\uD83C\uDFFD", lastOf("ok \uD83D\uDC4D\uD83C\uDFFD"))
        assertEquals("1\uFE0F\u20E3", lastOf("step 1\uFE0F\u20E3"))
        // A tone after a letter is no emoji's: it goes alone.
        assertEquals("\uD83C\uDFFD", lastOf("a\uD83C\uDFFD"))
    }

    @Test
    fun aLoneSurrogateGoesAlone() {
        assertEquals(1, DeleteSpan.grapheme("\uDE00"))
        assertEquals(1, DeleteSpan.grapheme("ab\uD83D"))
        assertEquals(1, DeleteSpan.grapheme("a\uDE00"))
    }

    @Test
    fun anAccentMarkAndALetterJoinerStillGoOneAtATime() {
        // As a framework field's own backspace: a decomposed letter loses its mark first.
        assertEquals("\u0301", lastOf("re\u0301"))
        // A joiner between letters, as in a Devanagari conjunct, binds nothing.
        assertEquals("\u0937", lastOf("\u0915\u094D\u200D\u0937"))
        assertEquals("\n", lastOf("a\n"))
        assertEquals("\r\n", lastOf("a\r\n"))
    }

    @Test
    fun aCharSlideStepIsATapsCharacter() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val t = "a$family\u2764\uFE0F"
        assertEquals(2, DeleteSpan.chars(t, 1))
        assertEquals(2 + family.length, DeleteSpan.chars(t, 2))
        assertEquals(t.length, DeleteSpan.chars(t, 3))
    }

    // ---- a selection is the first staged unit -------------------------------

    @Test
    fun aSelectionIsOneUnitWhateverTheGranularity() {
        // "hello |world| again" with "world" selected: before = "hello ",
        // selection = 5. One step takes the selection and nothing else, in either
        // mode, because the user already picked it out as one thing.
        val before = "hello "
        assertEquals(5, staged(5, before, 1, Granularity.WORDS))
        assertEquals(5, staged(5, before, 1, Granularity.CHARS))
    }

    @Test
    fun furtherStepsContinueIntoTheTextBeforeTheSelection() {
        val before = "hello "
        // Word mode: the selection, then "hello " as one word with its space.
        assertEquals(5 + 6, staged(5, before, 2, Granularity.WORDS))
        // Char mode: the selection, then one character of "hello " at a time.
        assertEquals(5 + 1, staged(5, before, 2, Granularity.CHARS))
        assertEquals(5 + 2, staged(5, before, 3, Granularity.CHARS))
    }

    @Test
    fun withNoSelectionTheSpanIsTheShippedWalk() {
        // Without a selection the staging is the plain walk in either mode, degenerate
        // counts included.
        val t = "hello world, again"
        for (units in 0..4) {
            assertEquals(DeleteSpan.words(t, units), staged(0, t, units, Granularity.WORDS))
            assertEquals(DeleteSpan.chars(t, units), staged(0, t, units, Granularity.CHARS))
            assertEquals(DeleteSpan.pieces(t, units), staged(0, t, units, Granularity.PIECES))
        }
        assertEquals(0, staged(0, t, -1, Granularity.WORDS))
    }

    @Test
    fun aSelectionAtTheStartOfTheFieldCannotOverrun() {
        // Nothing before it, so every further step is a no-op, never a walk past offset zero.
        assertEquals(4, staged(4, "", 1, Granularity.WORDS))
        assertEquals(4, staged(4, "", 9, Granularity.WORDS))
        assertEquals(4, staged(4, "", 9, Granularity.CHARS))
        // And a zero-unit slide stages nothing even with a selection up: the
        // slide must stay retractable to a no-op.
        assertEquals(0, staged(4, "abc", 0, Granularity.WORDS))
    }

    @Test
    fun theSpanNeverShrinksAsTheSlideGrows() {
        // The backspace slide's highlight recomputes the staged span from a snapshot at every
        // threshold crossing, so retracting from four units to three must give a smaller span;
        // otherwise the highlight would grow on a retraction.
        val before = "the quick brown fox jumps over"
        for (sel in listOf(0, 5)) {
            for (granularity in Granularity.values()) {
                var last = 0
                for (units in 0..8) {
                    val span = staged(sel, before, units, granularity)
                    assertTrue(
                        "span shrank at units=$units (sel=$sel $granularity)",
                        span >= last,
                    )
                    last = span
                }
            }
        }
    }

    // ---- pieces: the word walk cut at punctuation ---------------------------

    @Test
    fun aLinkGoesOnePieceAtATime() {
        val t = "see https://example.com/path"
        assertEquals("path", tailOf(t, DeleteSpan.pieces(t, 1)))
        assertEquals("com/path", tailOf(t, DeleteSpan.pieces(t, 2)))
        assertEquals("example.com/path", tailOf(t, DeleteSpan.pieces(t, 3)))
        assertEquals("https://example.com/path", tailOf(t, DeleteSpan.pieces(t, 4)))
        assertEquals("see https://example.com/path", tailOf(t, DeleteSpan.pieces(t, 5)))
        // The whole link is one step for the plain word walk: the reason for the option.
        assertEquals("https://example.com/path", tailOf(t, DeleteSpan.words(t, 1)))
    }

    @Test
    fun aSelectionThenPiecesOfTheLinkBeforeIt() {
        // "see example.com/|path|" with "path" selected: the selection, then "com/".
        val before = "see example.com/"
        assertEquals(4, staged(4, before, 1, Granularity.PIECES))
        assertEquals(4 + 4, staged(4, before, 2, Granularity.PIECES))
        assertEquals(4 + 12, staged(4, before, 2, Granularity.WORDS))
    }

    @Test
    fun aQueryStringStopsAtEachMark() {
        val t = "x.com/a?utm_source=feed&id=7"
        assertEquals("7", tailOf(t, DeleteSpan.pieces(t, 1)))
        assertEquals("id=7", tailOf(t, DeleteSpan.pieces(t, 2)))
        assertEquals("feed&id=7", tailOf(t, DeleteSpan.pieces(t, 3)))
        assertEquals("source=feed&id=7", tailOf(t, DeleteSpan.pieces(t, 4)))
    }

    @Test
    fun proseStillGoesAWordWithItsPunctuation() {
        // Trailing marks belong to the piece before them, so plain text steps as the word
        // walk does.
        for (t in listOf("hello world, again ", "Fine. Thanks! ", "wait... ", "said \"no\" ", "(see) x")) {
            for (units in 0..4) {
                assertEquals(t, DeleteSpan.words(t, units), DeleteSpan.pieces(t, units))
            }
        }
    }

    @Test
    fun anElisionIsTwoPieces() {
        val t = "dell'altro"
        assertEquals("altro", tailOf(t, DeleteSpan.pieces(t, 1)))
        assertEquals(t, tailOf(t, DeleteSpan.pieces(t, 2)))
    }

    @Test
    fun accentsAndEmojiStayWhole() {
        // A decomposed accent is a combining mark, part of the piece; an emoji is a mark run,
        // its surrogate pair taken together.
        val decomposed = "re\u0301sume\u0301"
        assertEquals(decomposed.length, DeleteSpan.pieces(decomposed, 1))
        val emoji = "ok \uD83D\uDE00\uD83D\uDE00"
        assertEquals(4, DeleteSpan.pieces(emoji, 1))
        assertEquals(emoji.length, DeleteSpan.pieces(emoji, 2))
        assertEquals(0, DeleteSpan.pieces("", 3))
        assertEquals(0, DeleteSpan.pieces("abc", 0))
        assertEquals(3, DeleteSpan.pieces("abc", 9))
    }

    // ---- the two granularities are the same gesture ------------------------

    @Test
    fun charModeUsesAShorterStepButNotAProportionalOne() {
        val word = DeleteSpan.slideDpPerUnit(false)
        val char = DeleteSpan.slideDpPerUnit(true)
        assertEquals("word staging must keep its shipped threshold", 40f, word, 1e-4f)
        // Shorter, because a character is a smaller edit...
        org.junit.Assert.assertTrue("char step must be shorter: $char vs $word", char < word)
        // ...but well above the 8dp touch slop, or hand tremor would stage one,
        // and not proportional to the edit size or a long word would need a
        // screen and a half of travel.
        org.junit.Assert.assertTrue("char step must clear the touch slop: $char", char >= 16f)
        org.junit.Assert.assertTrue("char step must stay a fraction of a word: $char", char < word / 2f)
    }

    @Test
    fun theStepSettingKeepsBothGranularitiesApartAndAboveTheSlop() {
        // Every value the slider offers: a word step as set, a character step shorter than a
        // word and never under twice the 8dp touch slop.
        for (word in DeleteSpan.MIN_WORD_STEP_DP..DeleteSpan.MAX_WORD_STEP_DP) {
            val w = DeleteSpan.slideDpPerUnit(false, word.toFloat())
            val c = DeleteSpan.slideDpPerUnit(true, word.toFloat())
            assertEquals(word.toFloat(), w, 1e-4f)
            org.junit.Assert.assertTrue("char step under the slop floor at $word: $c", c >= 16f)
            org.junit.Assert.assertTrue("char step not shorter than a word at $word: $c", c < w)
        }
        // The shipped step is the default of both the setting and the function.
        assertEquals(18f, DeleteSpan.slideDpPerUnit(true, DeleteSpan.WORD_STEP_DP.toFloat()), 1e-4f)
        assertEquals(
            com.kinetica.keyboard.settings.Prefs.DEFAULT_BACKSPACE_STEP_DP,
            DeleteSpan.WORD_STEP_DP,
        )
    }

    @Test
    fun aLongerStepIsSlowerInBothGranularities() {
        for (charMode in listOf(false, true)) {
            val fast = DeleteSpan.slideDpPerUnit(charMode, DeleteSpan.MIN_WORD_STEP_DP.toFloat())
            val slow = DeleteSpan.slideDpPerUnit(charMode, DeleteSpan.MAX_WORD_STEP_DP.toFloat())
            org.junit.Assert.assertTrue("char=$charMode: $fast vs $slow", fast < slow)
        }
    }

    // ---- the forward mirror, for the spacebar's word slide -----------------

    @Test
    fun oneWordForwardTakesItsLeadingSpaceWithIt() {
        val t = " world again"
        assertEquals(" world", headOf(t, DeleteSpan.wordsForward(t, 1)))
        assertEquals(" world again", headOf(t, DeleteSpan.wordsForward(t, 2)))
    }

    @Test
    fun punctuationBelongsToTheWordForwardsToo() {
        // The same rule in both directions, or a slide right then left would not land
        // back where it started.
        val t = "world, again"
        assertEquals("world,", headOf(t, DeleteSpan.wordsForward(t, 1)))
    }

    @Test
    fun theForwardSpanSaturatesAtTheEndOfTheText() {
        val t = "one two"
        assertEquals(t.length, DeleteSpan.wordsForward(t, 2))
        assertEquals(t.length, DeleteSpan.wordsForward(t, 9))
    }

    @Test
    fun zeroUnitsAndAnEmptyTextMoveNothingEitherWay() {
        assertEquals(0, DeleteSpan.wordsForward("one two", 0))
        assertEquals(0, DeleteSpan.wordsForward("", 3))
        assertEquals(0, DeleteSpan.words("", 3))
    }

    @Test
    fun rightStopsAtWordEndsAndLeftAtWordStarts() {
        // The two directions are asymmetric. Forward takes the whitespace before a word so it
        // lands after one; backward takes the whitespace after it so it lands before one. That
        // is the ordinary editor convention, and what `words` needs for deletion, where the
        // trailing space goes with the word it followed. The double space checks that a run of
        // whitespace is one boundary, not two.
        val t = "one two, three  four"
        val forward = ArrayList<Int>()
        var i = 0
        while (i < t.length) {
            i += DeleteSpan.wordsForward(t.substring(i), 1)
            forward.add(i)
        }
        val back = ArrayList<Int>()
        var j = t.length
        while (j > 0) {
            j -= DeleteSpan.words(t.substring(0, j), 1)
            back.add(j)
        }
        assertEquals(listOf(3, 8, 14, 20), forward)
        assertEquals(listOf(16, 9, 4, 0), back)
        // Every forward stop is the end of a word and every backward stop the start of
        // one, which is the invariant the offsets above are an instance of.
        for (n in forward) assertTrue("$n ends a word", n == t.length || t[n].isWhitespace())
        for (n in back) assertTrue("$n starts a word", n == 0 || !t[n].isWhitespace())
    }
    // ---- line breaks --------------------------------------------------------

    @Test
    fun aWordStepTakesOneLineBreakAtATime() {
        // Reported: one step took a whole run of empty lines and the word before them.
        val t = "word\n\n\n"
        for (g in listOf(Granularity.WORDS, Granularity.PIECES)) {
            assertEquals("$g", "\n", tailOf(t, staged(0, t, 1, g)))
            assertEquals("$g", "\n\n\n", tailOf(t, staged(0, t, 3, g)))
            assertEquals("$g", t, tailOf(t, staged(0, t, 4, g)))
        }
    }

    @Test
    fun theSpacesBesideALineBreakGoWithIt() {
        // An indent after the break and a space left before it are one step with the break, so
        // the next step is the word itself.
        val indented = "word\n  "
        assertEquals("\n  ", tailOf(indented, DeleteSpan.words(indented, 1)))
        val spaced = "word \n"
        assertEquals("\n", tailOf(spaced, DeleteSpan.words(spaced, 1)))
        assertEquals("word \n", tailOf(spaced, DeleteSpan.words(spaced, 2)))
        assertEquals("\n", tailOf(spaced, DeleteSpan.pieces(spaced, 1)))
    }

    @Test
    fun aWindowsLineBreakIsOneStep() {
        val t = "word\r\n\r\n"
        assertEquals("\r\n", tailOf(t, DeleteSpan.words(t, 1)))
        assertEquals("\r\n\r\n", tailOf(t, DeleteSpan.words(t, 2)))
        assertEquals(t, tailOf(t, DeleteSpan.words(t, 3)))
    }

    @Test
    fun aSelectionThenOneLineBreakPerStep() {
        // The selection is the first unit; the breaks before it go one per step after it.
        val before = "word\n\n"
        assertEquals(3 + 1, staged(3, before, 2, Granularity.WORDS))
        assertEquals(3 + 2, staged(3, before, 3, Granularity.WORDS))
        assertEquals(3 + 6, staged(3, before, 4, Granularity.WORDS))
    }

    @Test
    fun theSpacebarWordStepStopsAtEachLineBreakBothWays() {
        // The spacebar's word step walks the same rule, so a line end is a stop either way.
        val t = "one two\n\nthree"
        val forward = ArrayList<Int>()
        var i = 0
        while (i < t.length) {
            i += DeleteSpan.wordsForward(t.substring(i), 1)
            forward.add(i)
        }
        val back = ArrayList<Int>()
        var j = t.length
        while (j > 0) {
            j -= DeleteSpan.words(t.substring(0, j), 1)
            back.add(j)
        }
        assertEquals(listOf(3, 7, 8, 9, 14), forward)
        assertEquals(listOf(9, 8, 7, 4, 0), back)
    }

    @Test
    fun aContractionIsOnePiece() {
        // An apostrophe between letters is inside the word, as the word step reads it.
        assertEquals("don't", tailOf("I don't", DeleteSpan.pieces("I don't", 1)))
        assertEquals("don't, ", tailOf("I don't, ", DeleteSpan.pieces("I don't, ", 1)))
        assertEquals("it\u2019s", tailOf("so it\u2019s", DeleteSpan.pieces("so it\u2019s", 1)))
        assertEquals("we're", tailOf("so we're", DeleteSpan.pieces("so we're", 1)))
        assertEquals("I'll ", tailOf("and I'll ", DeleteSpan.pieces("and I'll ", 1)))
        // An elision stays two pieces (anElisionIsTwoPieces): its tail is a word.
        assertEquals("altro", tailOf("e l'altro", DeleteSpan.pieces("e l'altro", 1)))
        // Quotes around a word still open and close it; a link still goes a piece at a time.
        assertEquals("'hi' ", tailOf("say 'hi' ", DeleteSpan.pieces("say 'hi' ", 1)))
        assertEquals("dogs' ", tailOf("the dogs' ", DeleteSpan.pieces("the dogs' ", 1)))
        assertEquals("path", tailOf("example.com/path", DeleteSpan.pieces("example.com/path", 1)))
    }

    @Test
    fun theForwardPieceStepLandsWhereTheBackStepDoes() {
        // The spacebar with the punctuation stop: right through a link and a contraction.
        val t = "see example.com/path, don't\nstop"
        val forward = ArrayList<Int>()
        var i = 0
        while (i < t.length) {
            i += DeleteSpan.piecesForward(t.substring(i), 1)
            forward.add(i)
        }
        val back = ArrayList<Int>()
        var j = t.length
        while (j > 0) {
            j -= DeleteSpan.pieces(t.substring(0, j), 1)
            back.add(j)
        }
        // see | example. | com/ | path, | don't | break | stop
        assertEquals(listOf(3, 12, 16, 21, 27, 28, 32), forward)
        assertEquals(listOf(28, 27, 22, 16, 12, 4, 0), back)
        assertEquals("don't", headOf(" don't stop", DeleteSpan.piecesForward(" don't stop", 1)).trim())
    }

    @Test
    fun aWordAtALineStartGoesAlone() {
        // A slide at the end of a line's only word takes the word, never the blank line above;
        // at the start of a line, one step takes one break and never the word above it.
        for (g in listOf(Granularity.WORDS, Granularity.PIECES)) {
            assertEquals("$g", "bravo", tailOf("alpha\n\nbravo", staged(0, "alpha\n\nbravo", 1, g)))
            assertEquals("$g", "\n", tailOf("alpha\n\n", staged(0, "alpha\n\n", 1, g)))
            assertEquals("$g", "\n", tailOf("alpha\n", staged(0, "alpha\n", 1, g)))
            assertEquals("$g", "alpha\n", tailOf("alpha\n", staged(0, "alpha\n", 2, g)))
        }
    }

    // ---- word slide stops: whole words, pieces, every mark -----------------

    /** The steps one choice takes back from the end of [text], in the order they go. */
    private fun backSteps(text: String, g: Granularity, held: (String) -> Boolean = NOT_HELD): List<String> {
        val out = ArrayList<String>()
        var end = text.length
        while (end > 0) {
            val n = DeleteSpan.back(text.substring(0, end), g, held)
            if (n <= 0) break
            out.add(text.substring(end - n, end))
            end -= n
        }
        return out
    }

    /** The steps one choice takes forward from the start of [text]. */
    private fun forwardSteps(text: String, g: Granularity, held: (String) -> Boolean = NOT_HELD): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val n = DeleteSpan.forward(text.substring(i), g, held)
            if (n <= 0) break
            out.add(text.substring(i, i + n))
            i += n
        }
        return out
    }

    @Test
    fun eachWordSlideStopOnQuotesBracketsAContractionAndALink() {
        val w = Granularity.WORDS
        val p = Granularity.PIECES
        val m = Granularity.MARKS
        val back = mapOf(
            "\"word\"" to mapOf(w to listOf("\"word\""), p to listOf("\"word\""), m to listOf("\"", "word", "\"")),
            "(word)" to mapOf(w to listOf("(word)"), p to listOf("(word)"), m to listOf(")", "word", "(")),
            "'word'" to mapOf(w to listOf("'word'"), p to listOf("'word'"), m to listOf("'", "word", "'")),
            "don't" to mapOf(w to listOf("don't"), p to listOf("don't"), m to listOf("don't")),
            "example.com/path" to mapOf(
                w to listOf("example.com/path"),
                p to listOf("path", "com/", "example."),
                m to listOf("path", "/", "com", ".", "example"),
            ),
        )
        for ((text, byChoice) in back) {
            for ((g, steps) in byChoice) {
                assertEquals("$g back $text", steps, backSteps(text, g))
                assertEquals("$g forward $text", steps.reversed(), forwardSteps(text, g))
            }
        }
    }

    @Test
    fun aHeldHyphenatedWordIsOneStep() {
        val held: (String) -> Boolean = { it.lowercase() in setOf("diz-me", "e-mail") }
        for (g in listOf(Granularity.PIECES, Granularity.MARKS)) {
            assertEquals("$g", listOf("diz-me ", "ele "), backSteps("ele diz-me ", g, held))
            assertEquals("$g", listOf("ele", " diz-me"), forwardSteps("ele diz-me", g, held))
            // A word no list holds is cut as before, and so is every word when nothing is held.
            assertEquals("$g", "hearted", backSteps("half-hearted", g, held).first())
            assertEquals("$g", "me", backSteps("ele diz-me", g).first())
            // The article before one stays a stop: `e-mail` is a word, not a contraction's tail.
            assertEquals("$g", "e-mail", backSteps("l'e-mail", g, held).first())
        }
        // The slide and the selecting slide walk the same.
        val s = StagedSteps("ele diz-me", 0, held)
        assertEquals(6, s.forward(Granularity.PIECES))
        assertEquals(4, s.forward(Granularity.PIECES))
        assertEquals(6, SlideSelect.stepLength(-1, true, "ele diz-me", "", Granularity.PIECES, held))
        assertEquals(6, SlideSelect.stepLength(1, true, "", "diz-me", Granularity.MARKS, held))
        // Whole words never cut at a hyphen.
        assertEquals(listOf("half-hearted"), backSteps("half-hearted", Granularity.WORDS))
    }

    @Test
    fun everyMarkTakesEachMarkOfARunAlone() {
        assertEquals(listOf(".", ".", ".", "wow"), backSteps("wow...", Granularity.MARKS))
        assertEquals(listOf("/", "/", ":", "https"), backSteps("https://", Granularity.MARKS))
        // The space after a step goes with it, as in the other walks.
        assertEquals(listOf("\" ", "hi", "\"", "say "), backSteps("say \"hi\" ", Granularity.MARKS))
        assertEquals(listOf("say", " \"", "hi", "\""), forwardSteps("say \"hi\"", Granularity.MARKS))
    }

    @Test
    fun everyMarkKeepsAnEmojiWholeAndAnElisionTwoWords() {
        val heart = "\u2764\uFE0F"
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(listOf(heart, "word"), backSteps("word$heart", Granularity.MARKS))
        assertEquals(listOf("word", heart), backSteps("${heart}word", Granularity.MARKS))
        assertEquals(listOf(heart, "word"), forwardSteps("${heart}word", Granularity.MARKS))
        assertEquals(listOf(family, "ok"), backSteps("ok$family", Granularity.MARKS))
        assertEquals(listOf("ok", family), forwardSteps("ok$family", Granularity.MARKS))
        assertEquals(listOf("altro", "'", "dell"), backSteps("dell'altro", Granularity.MARKS))
        assertEquals(listOf("we're"), backSteps("we're", Granularity.MARKS))
        assertEquals(listOf("caf\u00e9"), backSteps("caf\u00e9", Granularity.MARKS))
    }

    @Test
    fun theForwardMarkStepLandsWhereTheBackStepDoes() {
        val t = "see (example.com/path), don't\n\"stop\" \u2764\uFE0F"
        val forward = ArrayList<Int>()
        var i = 0
        while (i < t.length) {
            i += DeleteSpan.forward(t.substring(i), Granularity.MARKS)
            forward.add(i)
        }
        val back = ArrayList<Int>()
        var j = t.length
        while (j > 0) {
            j -= DeleteSpan.back(t.substring(0, j), Granularity.MARKS)
            back.add(j)
        }
        // Forward lands after each step, back before its trailing spaces: the same stops.
        val backEnds = back.filter { it > 0 }.map { start -> t.substring(0, start).trimEnd(' ').length }
        assertEquals(backEnds.reversed(), forward.dropLast(1))
        assertEquals(t.length, forward.last())
    }

    @Test
    fun theStagedSlideWalksMarksAsItsOwnUnit() {
        assertEquals("\"", tailOf("say \"hi\"", staged(0, "say \"hi\"", 1, Granularity.MARKS)))
        assertEquals("hi\"", tailOf("say \"hi\"", staged(0, "say \"hi\"", 2, Granularity.MARKS)))
        assertEquals("bravo", tailOf("alpha\n\nbravo", staged(0, "alpha\n\nbravo", 1, Granularity.MARKS)))
        assertEquals("\n", tailOf("alpha\n\n", staged(0, "alpha\n\n", 1, Granularity.MARKS)))
    }
}
