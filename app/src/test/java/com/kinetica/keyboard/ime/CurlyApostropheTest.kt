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

import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.engine.BigramTable
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.TestData
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.keys.AutoCapitalization
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The typographic apostrophe the symbols page's `'` holds, read as `'` with the apostrophe in strokes on.
 * Off, a `’` is punctuation, as it was.
 */
class CurlyApostropheTest {

    private val none: (String) -> Boolean = { false }

    @Test
    fun aCurlyApostropheBetweenLettersIsPartOfTheRun() {
        assertEquals("we’re", trailingLetterRun("so we’re", curly = true))
        assertEquals("rock’n'roll", trailingLetterRun("rock’n'roll", curly = true))
        // A quote mark, with no letter on one side, still ends the run.
        assertEquals("", trailingLetterRun("the ‘best’", curly = true))
        assertEquals("n", trailingLetterRun("rock ’n", curly = true))
        assertEquals("", trailingLetterRun("so we’", curly = true))
        assertEquals("a", trailingLetterRun("5’a", curly = true))
        assertEquals("we’re", wordBeforeAutospace("so we’re ", curly = true))
        assertEquals("we're", previousWordForPrediction("so we’re ", curly = true))
        assertEquals("we're", wordBefore("we’re go", "go", curly = true))
        assertEquals("we’re", wordAfterCursor(" ", "we’re on", 24, curly = true))
        // The reload already reads one so; the two agree.
        for (t in listOf("so we’re", "the ‘best’", "rock ’n", "so we’")) assertEquals(t, reloadRun(t), trailingLetterRun(t, curly = true))
    }

    @Test
    fun aCursorBesideACurlyApostropheIsInsideTheWord() {
        for ((b, a) in listOf("we’" to "re on", "we" to "’re on", "w" to "e’re on")) {
            assertTrue("$b|$a", cursorInsideWord(b, a, curly = true))
            assertEquals("we’re", wordAroundCursor(b, a, 24, curly = true)!!.let { it.head + it.tail })
            assertEquals(ShiftTapAct.INSIDE, shiftTapAct(0, b, a, curly = true))
        }
        assertFalse(cursorInsideWord("best", "’ of", curly = true))
        assertEquals(WordAround("we", "’re"), wordAroundCursor("we", "’re on", 24, curly = true))
        val word: (String) -> Boolean = { it == "we’re" }
        assertTrue(midWordStillThere("so w", "e’re on", WordAround("w", "e’re"), word, none, curly = true))
    }

    @Test
    fun aCommittedWordWithACurlyApostropheIsFoundAgain() {
        assertEquals(6, commitSpan("so we’re ", "we’re", 8))
        // A joined mark that ends the word is its own letter, not one written after it.
        assertEquals(6, commitSpan("the dogs’ ", "dogs’", 8))
        assertEquals(5, commitSpan("the dogs’", "dogs’", 8))
        assertEquals(-1, commitSpan("the dogs’ ", "dogs'", 8))
        // The word alone, a closing quote after it.
        assertEquals(6, commitSpan("‘best’ ", "best", 8))
        assertEquals(4, backspaceLeft("so we’r", "we’re", 8, curly = true))
    }

    @Test
    fun recentWordsReadACurlyContractionWhole() {
        assertEquals(listOf("so", "we’re", "on"), seedableWords("so we’re on ", 0, 3, curly = true))
        assertEquals(listOf(3, 9, 12), alignRecent("so we’re on ", 0, listOf("so", "we’re", "on"), curly = true))
        assertEquals(listOf(6), alignRecent("the dogs’ ", 0, listOf("dogs’"), curly = true))
        assertEquals(listOf("the", "best"), seedableWords("the ‘best’ ", 0, 3, curly = true))
    }

    @Test
    fun aCurlyApostropheAsksTheJoinOnReload() {
        val joined: (String) -> Boolean = { it.lowercase() in setOf("i", "don", "y") }
        assertEquals("I’v", reloadFragment("I’v", none, joined, curly = true))
        assertEquals("y’al", reloadFragment("y’al", none, joined, curly = true))
        assertEquals("al", reloadFragment("l’al", none, joined, curly = true))
        assertEquals("ve", reloadFragment("I’d’ve", none, joined, curly = true))
    }

    @Test
    fun offEveryRunReadsACurlyApostropheAsPunctuation() {
        assertEquals("re", trailingLetterRun("so we’re"))
        assertEquals("re", wordBeforeAutospace("so we’re "))
        assertNull(previousWordForPrediction("so we’re "))
        assertEquals("re", wordBefore("we’re go", "go"))
        assertEquals("we", wordAfterCursor(" ", "we’re on", 24))
        assertFalse(cursorInsideWord("we’", "re on"))
        assertFalse(cursorInsideWord("we", "’re on"))
        assertEquals(WordAround("w", "e"), wordAroundCursor("w", "e’re on", 24))
        assertEquals(listOf("so", "we", "re"), wordsBefore("so we’re ", 0, 3))
        assertEquals("v", reloadFragment("I’v", none, { true }))
        assertEquals(1, backspaceLeft("so we’r", "re", 8))
    }

    /** No JVM reach: every caller of a run passes the switch, so off is the default everywhere. */
    @Test
    fun everyRunIsReadWithTheSwitch() {
        val calls = Regex(
            "(?<![.\\w`\\[])(trailingLetterRun|wordAroundCursor|cursorInsideWord|wordAfterCursor|shiftTapAct|wordBefore|" +
                "seedableWords|alignRecent|previousWordForPrediction|wordBeforeAutospace|backspaceLeft|reloadFragment|" +
                "midWordPiece|midWordStillThere)\\(",
        )
        var asked = 0
        for (f in ImeSources.all()) for (m in calls.findAll(f.text)) {
            val line = f.text.substring(f.text.lastIndexOf('\n', m.range.first) + 1, m.range.first)
            if ("fun " in line || line.trimStart().startsWith("*")) continue
            var depth = 1
            var i = m.range.last + 1
            while (depth > 0) {
                if (f.text[i] == '(') depth++ else if (f.text[i] == ')') depth--
                i++
            }
            val args = f.text.substring(m.range.last + 1, i - 1)
            // The rules pass their own parameter on; the overloads without a join take the default.
            if (args.endsWith("{ false }")) continue
            assertTrue("${m.value}$args)", args.contains("config.apostropheStrokes") || args.contains("curly"))
            if (args.contains("config.apostropheStrokes")) asked++
        }
        assertTrue("asked $asked", asked >= 20)
    }

    private val g = TestData.qwertyGeometry()

    private fun lexicon(lang: String): WordPredictor {
        val direct = Paths.get("src/main/assets/dictionaries/${lang}_wordlist.txt")
        val p = if (Files.exists(direct)) direct else Paths.get("app/src/main/assets/dictionaries/${lang}_wordlist.txt")
        assumeTrue("${lang}_wordlist asset not found", Files.exists(p))
        val dict = Files.newBufferedReader(p).use { DictionaryLoader.load(it) }
        return WordPredictor(dict.trie, BigramTable.EMPTY, g, dict.forms, language = lang, learnedOnly = dict.learned)
            .also { strokeApostrophes(it, true) }
    }

    /** A tap [s] kw off [c]'s key. */
    private fun tapNear(c: Char, g: KeyboardGeometry, t: Long, s: Float): InputToken {
        val code = g.alphabet.codeOf(c)
        val x = g.centerX(code) + s
        val y = g.centerY(code) - s / 2f
        return TapToken(StreamId.LEFT, g.keyAt(x, y), x, y, false, t, t + 60)
    }

    @Test
    fun aCurlyApostropheIsTakenOnlyWithStrokesOn() {
        assertTrue(takesApostrophe("'", strokes = false))
        assertTrue(takesApostrophe("'", strokes = true))
        assertTrue(takesApostrophe("’", strokes = true))
        assertFalse(takesApostrophe("’", strokes = false))
        for (c in listOf("‘", "`", "", "’’", "a")) assertFalse(c, takesApostrophe(c, strokes = true))
        assertEquals("we're", lexicalForm("we’re", strokes = true))
        assertEquals("we’re", lexicalForm("we’re", strokes = false))
    }

    @Test
    fun theWordKeepsTheApostropheItWasTappedWith() {
        val ws = WordState()
        assertEquals("we're", ws.written("we're"))
        ws.apostrophe = '’'
        assertEquals("we’re", ws.written("we're"))
        // A partial decode with none in it does not lose the choice.
        assertEquals("were", ws.written("were"))
        assertEquals("rock’n’roll", ws.written("rock'n'roll"))
        ws.takeApostropheOf("we")
        assertEquals("we're", ws.written("we're"))
        ws.takeApostropheOf("I’v")
        assertEquals("I’ve", ws.written("I've"))
        ws.takeApostropheOf("I'v")
        assertEquals("I've", ws.written("I've"))
    }

    @Test
    fun aTappedCurlyIdIsWrittenCurlyAndLearnedStraight() {
        val en = lexicon("en")
        val residents = listOf("en" to en)
        assertTrue(apostropheJoins(lexicalForm("I", true), residents, Alphabet.LATIN, elidingOn = false))
        val ws = WordState().apply { apostrophe = '’' }
        for (s in listOf(0f, 0.25f, 0.45f)) {
            val tokens = listOf(tapNear('i', g, 0L, s), TestData.tap('\'', g, 180L, StreamId.RIGHT), tapNear('d', g, 360L, -s))
            assertEquals("at $s kw", "i'd", en.decode(tokens, listOf("said")).first().word)
        }
        // The commit's steps on the text in hand: the capital on U+0027, the text with the user's `’`.
        val cased = AutoCapitalization.forWord(lexicalForm("i’d", true), "en")
        assertEquals("I'd", cased)
        assertEquals("I’d", ws.written(cased))
        val learned = lexicalForm("I’d", true).lowercase()
        assertEquals("i'd", learned)
        assertTrue(learnable(learned))
        assertTrue(en.holdsListSpelling(learned))
        assertFalse(contractionOpen(lexicalForm("I’", true), residents, Alphabet.LATIN))
        assertEquals("hello", openTailDropped(lexicalForm("hello’", true), open = true))
        // Off, as before: no letter of a word, nothing learned.
        assertFalse(learnable(lexicalForm("i’d", false)))
    }

    @Test
    fun aSwipedWordsCurlyContractionIsWrittenCurly() {
        val en = lexicon("en")
        val ws = WordState().apply { apostrophe = '’' }
        for (o in listOf(0f, 0.25f, 0.45f)) {
            val tokens = listOf(
                TestData.sloppySwipe("we", g, 1_000L, 200L, o, StreamId.LEFT),
                TestData.tap('\'', g, 1_350L, StreamId.RIGHT),
                TestData.sloppySwipe("re", g, 1_550L, 150L, o, StreamId.LEFT),
            )
            assertEquals("at $o", "we’re", ws.written(en.decode(tokens, emptyList()).first().word))
        }
    }

    @Test
    fun aCurlyElisionStillEndsTheWord() {
        val residents = listOf("it" to lexicon("it"), "en" to lexicon("en"))
        val heads = elisionHeadsFor(listOf("it", "en"))
        for (h in listOf("l", "dell", "un")) {
            assertFalse(h, apostropheJoins(h, residents, Alphabet.LATIN, elidingOn = true, heads = heads))
            assertFalse(h, opensContraction(h, residents, Alphabet.LATIN, heads))
        }
        assertEquals("altro", reloadFragment("l’altro", none, { w -> apostropheJoins(w, residents, Alphabet.LATIN, true, heads) }, curly = true))
    }

    @Test
    fun aKeptWordsAlternativesFindTheirLanguageAsWritten() {
        val langs = withCurlyKeys(mapOf("we're" to "en", "were" to "en", "c'era" to "it"))
        assertEquals("en", langs["we’re"])
        assertEquals("it", langs["c’era"])
        assertEquals("en", langs["we're"])
        assertEquals(5, langs.size)
        assertEquals("we’ll", withApostropheOf("we’re", "we'll"))
        assertEquals("we'll", withApostropheOf("were", "we'll"))
        assertEquals(listOf("well"), notBlocked(listOf("we’ll", "well"), setOf("we'll")))
    }

    /** The service and its collaborators have no JVM reach: each lookup of a word in the text asks its U+0027 form. */
    @Test
    fun everyLookupReadsTheStraightForm() {
        fun has(declaration: String, vararg steps: String) {
            val src = ImeSources.declaring(declaration).text
            for (s in steps) assertTrue("missing in $declaration: $s", src.contains(s))
        }
        has(
            "private fun joinApostrophe(",
            "if (!takesApostrophe(text, config.apostropheStrokes) || config.peckMode",
            "internal fun lexical(word: String): String = lexicalForm(word, config.apostropheStrokes)",
            "return apostropheJoins(lexical(word), ", "return opensContraction(lexical(word), ", "return contractionOpen(lexical(word), ",
            "val w = lexical(word).lowercase()", "residents.heldBy(lexical(word), ",
            "return wordState.written(AutoCapitalization.forWord(shifted, ",
        )
        val join = ImeSources.declaring("private fun joinApostrophe(").text
        assertEquals(2, Regex("commitTracked\\(text\\)\n\\s+wordState\\.apostrophe = text\\[0]\n").findAll(join).count())
        has(
            "private fun commitWordInternal(",
            "noteLanguageMomentum(spelled)", "it.word.equals(spelled, ignoreCase = true)", "takesBackReopened(it.word, spelled)",
            "keepsReopened(reopened?.word, spelled)", "commitMarks.record(start, spelled, lesson)",
            "correctionLanguages = languages", "finalWord = ime.wordState.written(cased)", "?.let(ime.wordState::written)",
            "replaceLastCommit(spelled.lowercase())", "reopenLastCommit(ime.lexical(current))", "else -> CaseVote(1, spelled)",
            "removeAll { ime.lexical(it).lowercase() in ime.residents.blockedSpellings }",
        )
        // Each place the word in hand is cleared forgets the apostrophe with it.
        val commit = ImeSources.declaring("private fun commitWordInternal(").text
        val cleared = "ime.wordState.tentativeWord = \"\"\n"
        assertEquals(3, Regex(Regex.escape(cleared)).findAll(commit).count())
        assertEquals(3, Regex(Regex.escape(cleared) + "\\s+ime\\.wordState\\.apostrophe = '\\\\''\n").findAll(commit).count())
        val learner = ImeSources.declaring("internal class Learner(").text
        assertTrue(learner.contains("lexicalForm(word, config().apostropheStrokes).lowercase()"))
        assertEquals(6, Regex("val w = stored\\(word\\)").findAll(learner).count())
        assertEquals(2, Regex("val p = stored\\(prev\\)").findAll(learner).count())
        assertFalse(learner.contains("val w = word.lowercase()"))
        has(
            "internal class WordReopen(",
            "if (ime.config.apostropheStrokes) ime.wordState.takeApostropheOf(fragment)",
            "if (ime.config.apostropheStrokes) ime.wordState.takeApostropheOf(whole)",
            "fragment.length, ime.lexical(fragment))", "anchorContext(ime.lexical(word))", "val w = ime.lexical(word)",
        )
        has(
            "internal class Backspace(",
            "if (ime.config.apostropheStrokes) ime.wordState.takeApostropheOf(state.text)",
            "reopenLastCommit(ime.lexical(kept.word))", "ime.lexical(kept.word).lowercase()",
        )
        has("fun retypeCurrentWord(", "committed?.let(ime::lexical)")
        has("private fun openWordSheet(", "ime.lexical(target.word)")
        has("private fun joinedTokenIsWord(", "ime.lexical(joinedTokenForAutospace(before))")
        has(
            "fun barSuggestion(",
            "[ime.lexical(display).lowercase()]", "val spelled = ime.lexical(display)", "blocked = ime.lexical(typed).lowercase() in",
            "ime.lexical(entry.word).lowercase(), ime.lexical(replacement).lowercase()", "word?.let(ime::lexical)",
            "words.map { spelledLike(e.word, it) }", "return spelledLike(alt, shown)", "[ime.lexical(w).lowercase()]",
        )
        val bar = ImeSources.declaring("fun barSuggestion(").text
        assertEquals("block and unlearn", 2, Regex("val lower = ime\\.lexical\\(word\\)\\.lowercase\\(\\)").findAll(bar).count())
    }
}
