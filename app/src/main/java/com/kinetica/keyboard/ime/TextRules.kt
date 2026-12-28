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

import com.kinetica.keyboard.keys.NOT_HELD
import com.kinetica.keyboard.keys.heldHyphen

/** How far each side of the cursor [wordStepDirection] looks for a letter with a direction. */
internal const val WORD_STEP_LOOK_CHARS = 16

/**
 * The text-order direction of a word step the thumb made in [direction] (+1 right, -1 left).
 *
 * The spacebar's letter step sends DPAD keys, which the editor moves visually; the word step
 * sets the selection, which is text order. In right-to-left text those disagree, so the word step
 * is turned round when the nearest letter with a direction, on either side, is right-to-left.
 * Digits, spaces and punctuation have none and are looked past.
 */
internal fun wordStepDirection(direction: Int, before: CharSequence, after: CharSequence): Int {
    var i = before.length - 1
    var j = 0
    while (i >= 0 || j < after.length) {
        if (i >= 0) {
            rightToLeft(before[i])?.let { return if (it) -direction else direction }
            i--
        }
        if (j < after.length) {
            rightToLeft(after[j])?.let { return if (it) -direction else direction }
            j++
        }
    }
    return direction
}

private fun rightToLeft(c: Char): Boolean? = when (Character.getDirectionality(c)) {
    Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
    Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
    else -> null
}

/**
 * The run of letters (and apostrophes) ending at [end] in [before], or "" when the
 * character there is not one.
 *
 * One walk for the word the cursor ends ([WordReopen.reloadWordUnderCursor]), the word an
 * automatic space would rejoin ([wordBeforeAutospace]) and the word a retype deletes
 * ([retypeSpan]), so they cannot disagree about where a word starts. The apostrophe counts:
 * `l'altro` and `don't` are one word to a reader. So does a hyphen inside a word [held] answers for.
 */
internal fun trailingLetterRun(
    before: CharSequence,
    end: Int = before.length,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): String {
    var start = end.coerceIn(0, before.length)
    val stop = start
    while (start > 0 && isWordCharAt(before, start - 1, curly, held)) start--
    return before.subSequence(start, stop).toString()
}

/** What [trailingLetterRun] and [commitSpan] both count as belonging to a word. */
internal fun isWordChar(c: Char): Boolean = c.isLetter() || c == '\''

/**
 * [isWordChar] at [i] in [text], and with [curly] (the apostrophe in strokes on) a `’` between two
 * letters, as [reloadRun] reads one: `we’re` is one word, the `’` of `‘best’` a quote. A `-` only inside
 * a word [held] answers for ([heldHyphen]).
 */
internal fun isWordCharAt(text: CharSequence, i: Int, curly: Boolean, held: (String) -> Boolean = NOT_HELD): Boolean =
    isWordChar(text[i]) || curly && text[i] == CURLY_APOSTROPHE && i > 0 && i + 1 < text.length &&
        text[i - 1].isLetter() && text[i + 1].isLetter() || heldHyphen(text, i, held)

/**
 * The line the cursor is on, or null when it cannot be seen whole.
 *
 * [before] and [after] are what the editor returned for a read of [read] characters each
 * way, and [selected] is any selection between them. A side with no newline that filled
 * its read may continue past it, so the line is refused, not cut. A selection that crosses a
 * line is not one line.
 */
internal fun lineAroundCursor(
    before: CharSequence,
    selected: CharSequence,
    after: CharSequence,
    read: Int,
): String? {
    if (selected.contains('\n')) return null
    val start = before.lastIndexOf('\n')
    if (start < 0 && before.length >= read) return null
    val end = after.indexOf('\n')
    if (end < 0 && after.length >= read) return null
    val head = before.substring(start + 1)
    val tail = if (end < 0) after.toString() else after.substring(0, end)
    return head + selected + tail
}

/**
 * What a line cut takes: [back] characters before the selection and [ahead] after it, the
 * selection between them, which together read [text].
 */
internal data class LineCut(val back: Int, val ahead: Int, val text: String)

/**
 * The line the cursor is on and one newline, the one after it when [newlineAfter] and the one
 * before it otherwise, so the lines either side close up. A missing newline is taken from the
 * other side: the last line has none after it, the first none before. Null for nothing to cut,
 * and wherever [lineAroundCursor] refuses: a line past the read, a selection across lines.
 * CR LF goes whole.
 */
internal fun lineCut(
    before: CharSequence,
    selected: CharSequence,
    after: CharSequence,
    read: Int,
    newlineAfter: Boolean,
): LineCut? {
    lineAroundCursor(before, selected, after, read) ?: return null
    val start = before.lastIndexOf('\n')
    val end = after.indexOf('\n')
    // A CR before a newline belongs to it, not to the line.
    val lineEnd = if (end > 0 && after[end - 1] == '\r') end - 1 else if (end < 0) after.length else end
    val breakBefore = when {
        start < 0 -> 0
        start > 0 && before[start - 1] == '\r' -> 2
        else -> 1
    }
    val breakAfter = if (end < 0) 0 else end + 1 - lineEnd
    val takeAfter = breakAfter > 0 && (newlineAfter || breakBefore == 0)
    val takeBefore = breakBefore > 0 && !takeAfter
    val back = before.length - (start + 1) + if (takeBefore) breakBefore else 0
    val ahead = lineEnd + if (takeAfter) breakAfter else 0
    if (back + selected.length + ahead == 0) return null
    val text = before.subSequence(before.length - back, before.length).toString() + selected +
        after.subSequence(0, ahead)
    return LineCut(back, ahead, text)
}

/**
 * [cut] with one more newline on the side it took its newline from, or null when the next
 * character there is not a newline.
 *
 * A WebView editor reads a paragraph break as two newlines, and the offset between them is no
 * caret position: a span ending there comes back one short, the line without its break. The
 * second newline ends the span at the next paragraph, so the lines either side close up.
 */
internal fun widenedAcrossBreak(before: CharSequence, selected: CharSequence, after: CharSequence, cut: LineCut): LineCut? {
    var back = cut.back
    var ahead = cut.ahead
    when {
        ahead > 0 && after[ahead - 1] == '\n' -> if (ahead < after.length && after[ahead] == '\n') ahead++ else return null
        back > 0 && before[before.length - back] == '\n' ->
            if (back < before.length && before[before.length - back - 1] == '\n') back++ else return null
        else -> return null
    }
    val text = before.subSequence(before.length - back, before.length).toString() + selected + after.subSequence(0, ahead)
    return LineCut(back, ahead, text)
}

/** True when a word character sits on both sides of the cursor. */
internal fun cursorInsideWord(
    before: CharSequence,
    after: CharSequence,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): Boolean {
    if (before.isEmpty() || after.isEmpty()) return false
    // One text, so a `’` at the cursor sees the letter on its other side.
    val text = before.toString() + after
    return isWordCharAt(text, before.length - 1, curly, held) && isWordCharAt(text, before.length, curly, held)
}

/**
 * The word the cursor is parked inside, split at the cursor, or null.
 *
 * Both halves are walked out of text read from the editor in the same call, so there is no
 * remembered length to drift from. The caller reads [maxLen] + 1
 * characters each side: a word that runs past either read is longer than [maxLen] and is
 * refused, not half re-cased.
 */
internal fun wordAroundCursor(
    before: CharSequence,
    after: CharSequence,
    maxLen: Int,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): WordAround? {
    val text = before.toString() + after
    val head = trailingLetterRun(text, before.length, curly, held)
    var end = before.length
    while (end < text.length && isWordCharAt(text, end, curly, held)) end++
    val tail = text.substring(before.length, end)
    if (head.isEmpty() || tail.isEmpty() || head.length + tail.length > maxLen) return null
    return WordAround(head, tail)
}

/** A word split at the cursor: [head] before it, [tail] after it. */
internal data class WordAround(val head: String, val tail: String)

/** What a shift tap under Shift tap changes a word's case acts on, a selection aside. */
internal enum class ShiftTapAct { SHIFT, INSIDE, AFTER }

/**
 * A word in hand keeps shift's own tap, the next letter's case, unless the word goes on after the
 * cursor: letters typed in front of a word (`x|word`) join it, and the tap re-cases the whole. A mark
 * alone is not the word going on: the editor's closing quote (`'hel|'`) follows every letter typed.
 */
internal fun shiftTapAct(
    inHand: Int,
    before: CharSequence,
    after: CharSequence,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): ShiftTapAct = when {
    cursorInsideWord(before, after, curly, held) && (inHand == 0 || after.take(2).any(Char::isLetter)) -> ShiftTapAct.INSIDE
    inHand != 0 -> ShiftTapAct.SHIFT
    else -> ShiftTapAct.AFTER
}

/**
 * The word the cursor touches from the left, `␣|word`, or null. Before the cursor sits the field's
 * start, whitespace or an opener; the word starts on a letter, so `|'quoted` is no word. The caller
 * reads [maxLen] + 1 characters after the cursor: a word that runs past the read is refused.
 */
internal fun wordAfterCursor(
    before: CharSequence,
    after: CharSequence,
    maxLen: Int,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): String? {
    if (before.isNotEmpty()) {
        val c = before[before.length - 1]
        if (!c.isWhitespace() && c !in WORD_OPENERS) return null
    }
    if (after.isEmpty() || !after[0].isLetter()) return null
    var end = 0
    while (end < after.length && isWordCharAt(after, end, curly, held)) end++
    if (end > maxLen) return null
    return after.subSequence(0, end).toString()
}

/**
 * Whether the text before the cursor ends a sentence, so the next letter is capitalized.
 * [before] is at most `CAPS_LOOKBACK_CHARS` of the editor's text; empty is the start of the
 * field.
 *
 * `InputConnection.getCursorCapsMode` cannot answer this: `TextUtils.getCapsMode` reports
 * CAP_MODE_SENTENCES only once whitespace follows the terminator, and CAP_MODE_WORDS at a
 * paragraph start, which a CAP_SENTENCES field masks away. Those are the moments this
 * keyboard asks, since the space before a word is written with that word's commit.
 *
 * - A newline starts a paragraph and so a sentence.
 * - Closing punctuation is skipped, so 'he said "hi."' still ends one.
 * - A lone period inside its own word is an abbreviation, the platform's rule, so "e.g. "
 *   stays lower-case; a run of marks is a terminator, so "Wait..." is one.
 * - An opening bracket or quote counts as whitespace in both checks above, so "(e." is
 *   an initial too. One last in the text takes the answer before it: "Done. (" starts one.
 * - A closed bracket group ends a sentence only where it opened one: "unsure (?) next" and
 *   "[sic!] next" stay lower-case, "(He left.) Then" does not. An opener past the lookback
 *   leaves the mark's own answer.
 * - Accepted cost: "example.com" typed in a prose field reads "example.Com", as on stock
 *   keyboards; a URL field asks for no sentence caps.
 */
internal fun startsNewSentence(before: CharSequence): Boolean {
    // The platform's caps mode skips an opener too: `Done. (he` writes `(He`.
    var opened = before.length
    while (opened > 0 && before[opened - 1] in WORD_OPENERS) opened--
    if (opened < before.length) return startsNewSentence(before.subSequence(0, opened))
    var i = before.length
    while (i > 0 && (before[i - 1] == ' ' || before[i - 1] == '\t')) i--
    val spaced = i < before.length
    if (i == 0) return true
    if (before[i - 1] == '\n') return true
    var brackets = 0
    while (i > 0 && before[i - 1] in SENTENCE_CLOSERS) {
        if (before[i - 1] in BRACKET_CLOSERS) brackets++
        i--
    }
    if (i == 0) return true
    val last = before[i - 1]
    if (last in SENTENCE_OPENERS) return true
    if (!endsOnTerminator(before, i, spaced)) return false
    if (brackets == 0) return true
    val open = bracketOpener(before, i, brackets)
    return open < 0 || startsNewSentence(before.subSequence(0, open))
}

/** Whether [before] up to [end] ends on a sentence mark, not an initial or an abbreviation. */
private fun endsOnTerminator(before: CharSequence, end: Int, spaced: Boolean): Boolean {
    val last = before[end - 1]
    if (last !in SENTENCE_TERMINATORS) return false
    var run = end
    while (run > 0 && before[run - 1] in SENTENCE_TERMINATORS) run--
    if (end - run > 1 || last != '.') return true
    // One letter and a period with no space yet is an initial, the `e.` of `e.g.`;
    // once a space follows it may end a sentence, as `Plan A. ` does.
    if (!spaced && run >= 1 && before[run - 1].isLetter() &&
        (run == 1 || before[run - 2].isWhitespace() || before[run - 2] in WORD_OPENERS)
    ) return false
    var j = run
    while (j > 0) {
        val c = before[j - 1]
        if (c == ' ' || c == '\t' || c == '\n' || c in WORD_OPENERS) break
        if (c == '.') return false
        j--
    }
    return true
}

/**
 * The index of the bracket that opens the outermost of [depth] groups closing at [end], or -1
 * when it lies before [before]'s start.
 */
private fun bracketOpener(before: CharSequence, end: Int, depth: Int): Int {
    var open = depth
    var j = end
    while (j > 0) {
        val c = before[j - 1]
        if (c in BRACKET_CLOSERS) open++
        if (c in BRACKET_OPENERS && --open == 0) return j - 1
        j--
    }
    return -1
}

private const val SENTENCE_TERMINATORS = ".!?\u2026"

/** Skipped before looking for a terminator: quotes and closing brackets. */
internal const val SENTENCE_CLOSERS = ")]}\"'\u00bb\u201d\u2019"

private const val BRACKET_CLOSERS = ")]}"
private const val BRACKET_OPENERS = "([{"

/** Spanish opens a sentence with these, so the word after one begins it. */
internal const val SENTENCE_OPENERS = "\u00bf\u00a1"

// Punctuation that opens a word instead of joining one, so a space after the word that
// follows it is still right: brackets and the opening quote forms.
// Not the straight apostrophe, although it opens single quotes too: Italian elision is far
// more common than quoted text, and `al` is a word, so `l'altro` would become `l'al tro`.
// The cost is one space typed by hand inside 'quoted text'.
internal const val WORD_OPENERS = "([{\"\u00ab\u201c\u2018"

// Punctuation that binds two word-shaped pieces into one token. Every one of these
// appears mid-token in something a keyboard has to type without spacing it:
// snake_case, e-mail, don't, example.com, a/b, user@host, a\\b, C:name.
internal const val WORD_JOINERS = "_-'\u2019./\\@:"
