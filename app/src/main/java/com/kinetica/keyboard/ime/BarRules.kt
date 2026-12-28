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

import com.kinetica.keyboard.engine.AccentFolder
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.engine.models.WordCandidate
import com.kinetica.keyboard.keys.NOT_HELD
import com.kinetica.keyboard.ui.BarMark

/**
 * Which dictionary each candidate came from, keyed the way `languageOf` looks a word up:
 * lowercased, so a capitalized German noun such as `Haus` is filed under German, not the
 * active language.
 */
internal fun provenanceOf(candidates: List<WordCandidate>): Map<String, String> {
    if (candidates.isEmpty()) return emptyMap()
    val out = HashMap<String, String>(candidates.size * 2)
    for (c in candidates) if (c.language.isNotEmpty()) out.putIfAbsent(c.word.lowercase(), c.language)
    return out
}

/**
 * Whether the word [written] in the editor is the [literal] its taps spell, up to folding: the
 * bar's literal zone then offers it as written, `grüße` for the taps `grusse`.
 */
internal fun writtenAsTyped(written: String, literal: String): Boolean =
    AccentFolder.fold(written.lowercase()) == literal

/**
 * Whether a commit puts the correction strip up. [offersCorrections] is the field's own
 * answer, which is where the privateMode / noLearning split is decided and documented.
 *
 * An [optionCount] of one is suppressed: its only zone is the selected one, and a tap on the
 * selected zone is a no-op, so the strip would offer nothing.
 */
internal fun showsCorrectionStrip(
    word: String,
    offersCorrections: Boolean,
    optionCount: Int,
): Boolean = word.isNotEmpty() && offersCorrections && optionCount > 1

/**
 * Whether the bar offers emoji for a word: the switch on, and never in a private field (the word
 * would show its emoji on screen), a raw one (a pick rewrites, and it takes no rewrite) or while
 * the emoji search owns the keys.
 */
internal fun emojiOffered(on: Boolean, privateMode: Boolean, raw: Boolean, searching: Boolean): Boolean =
    on && !privateMode && !raw && !searching

/**
 * Whether the bar offers a sum's result: the switch on, never in a private or a raw field, and with nothing
 * [selected]: the pick replaces the text before the cursor, and the selection would go with it.
 */
internal fun calcOffered(on: Boolean, privateMode: Boolean, raw: Boolean, selected: Int): Boolean =
    on && !privateMode && !raw && selected == 0

/**
 * The word the bar's emoji are for while a word is in hand: the bar's first, unless an offer of
 * another kind holds the bar (a mid-word pick, expansions, a kept stale bar).
 */
internal fun emojiWordInHand(first: String?, otherOffer: Boolean): String? = if (otherOffer) null else first

/**
 * The word the idle bar's emoji are for: the last commit, while no word is in hand and [before]
 * (the text before the cursor) holds it with nothing after but spaces and marks. Under autospace a
 * swiped word is committed 300 ms after its lift, and the cells went with it before the user could
 * reach them. An emoji written after it ends the offer.
 */
internal fun keptEmojiWord(lastCommit: String?, wordInHand: Boolean, before: CharSequence?): String? {
    if (wordInHand || lastCommit == null || before == null) return null
    val span = commitSpan(before, lastCommit, KineticaIME.COMMIT_TAIL_CHARS)
    if (span < 0) return null
    val tail = before.subSequence(before.length - span + lastCommit.length, before.length)
    return if (tail.all { it.isWhitespace() || isPunctuationChar(it) }) lastCommit else null
}

private fun isPunctuationChar(c: Char): Boolean = when (Character.getType(c).toByte()) {
    Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
    Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
    Character.OTHER_PUNCTUATION -> true
    else -> false
}

/**
 * The commit an emoji cell replaces once no word is in hand: the strip's word, else the last
 * commit, the word the kept cells are for.
 */
internal fun emojiCommitTarget(stripWord: String?, lastCommit: String?): String? = stripWord ?: lastCommit

/**
 * Whether the bar after a commit shows the strip's first [corrections] beside the next words
 * instead of the whole strip. Recent words on already give the bar to the next words, and with
 * none found (after a period) the strip stays, so a correction is never lost.
 */
internal fun showsBeside(
    stripUp: Boolean,
    nextWordOn: Boolean,
    besideOn: Boolean,
    recentWords: Boolean,
    corrections: Int,
    nextFound: Boolean,
): Boolean = stripUp && nextWordOn && besideOn && !recentWords && corrections > 0 && nextFound

/**
 * The typed letters' zone on the bar, or "" for none. Letters that leave the accents off a word
 * (`pojsc` for `pójść`) are not offered while autocorrect is on: the word is on the bar, and the
 * correction strip still holds the letters after a commit. With autocorrect off the user asked
 * for what they type.
 */
internal fun literalZone(literal: String, autocorrects: Boolean, leavesAccentsOff: Boolean, blocked: Boolean = false): String =
    if (blocked || (autocorrects && leavesAccentsOff)) "" else literal

/**
 * Composition-mode zone list: the ranked candidates, then the all-tap literal as the last zone
 * when it is not already among them, so an out-of-dictionary word commits verbatim with one
 * tap. Pure so the JVM suite can pin it; callers pass an empty literal for swipe buffers.
 */
internal fun suggestionZoneWords(candidates: List<String>, literal: String, literalSecond: Boolean = false): List<String> {
    if (literal.isEmpty()) return candidates
    if (!literalSecond) return if (candidates.contains(literal)) candidates else candidates + literal
    // Second, after the lead, so it is on the first page whatever the list holds.
    if (candidates.indexOf(literal) in 0..1) return candidates
    val rest = candidates - literal
    return rest.take(1) + literal + rest.drop(1)
}

/**
 * Whether a held suggestion's weight slide may learn: anywhere learning is on, and with [allowed]
 * (the switch) in a field that only asks for no learning. Never in a password field ([privateMode]):
 * the slide is deliberate, but the bar there offers nothing to slide.
 */
internal fun weightSlideLearns(teachesNothing: Boolean, privateMode: Boolean, allowed: Boolean): Boolean =
    !teachesNothing || (allowed && !privateMode)

/**
 * A bar word's mark: none for a bundled spelling ([inList], any resident list), `C` for one the
 * user learned or added ([personal]), else `+` when committing it learns it and `?` when it does
 * not (a field that keeps nothing, letters no word is made of, a blocked word).
 */
internal fun wordMark(inList: Boolean, personal: Boolean, learnable: Boolean, teachesNothing: Boolean, blocked: Boolean): BarMark =
    when {
        inList -> BarMark.NONE
        personal -> BarMark.PERSONAL
        learnable && !teachesNothing && !blocked -> BarMark.LEARN
        else -> BarMark.UNKNOWN
    }

/**
 * The bar word to draw bold: the one [spaceWord] matches, case aside (the commit capitalizes after
 * it), or -1 when space writes a word the bar does not show, or nothing.
 */
internal fun boldIndex(words: List<String>, spaceWord: String?): Int =
    if (spaceWord.isNullOrEmpty()) -1 else words.indexOfFirst { it.equals(spaceWord, ignoreCase = true) }

/**
 * The word a next-word prediction follows, from the text before the cursor, or null.
 *
 * Only after a finished word and its space: nothing mid-word, nothing after a sentence end or
 * other punctuation (there is no pair across it to read), and nothing inside a token such as
 * `name@mail.com`, whose last piece is not a word the user wrote.
 */
internal fun previousWordForPrediction(
    before: CharSequence?,
    curly: Boolean = false,
    held: (String) -> Boolean = NOT_HELD,
): String? {
    if (before.isNullOrEmpty() || before.last() != ' ') return null
    var end = before.length
    while (end > 0 && before[end - 1] == ' ') end--
    var start = end
    while (start > 0 && isWordCharAt(before, start - 1, curly, held)) start--
    if (start == end) return null
    if (start > 0 && !before[start - 1].isWhitespace() && before[start - 1] !in PREDICT_OPENERS) return null
    val word = before.substring(start, end).trim('\'')
    return straightApostrophes(word).ifEmpty { null }
}

private const val PREDICT_OPENERS = "\"(«“‘"

/**
 * Whether the text [before] a committed word joins it to [prev] as a phrase, as the bar reads one
 * ([previousWordForPrediction]): [prev] then spaces, or an elision's apostrophe. A line break or
 * punctuation between them is no pair. Text that could not be read ([before] null) keeps the pair.
 */
internal fun pairJoins(before: CharSequence?, prev: String): Boolean {
    if (before == null) return true
    if (prev.isEmpty()) return false
    var end = before.length
    if (end > 0 && (before[end - 1] == '\'' || before[end - 1] == '’')) {
        end--
    } else {
        var spaces = 0
        while (end > 0 && before[end - 1] == ' ') {
            end--
            spaces++
        }
        if (spaces == 0) return false
    }
    val start = end - prev.length
    if (start < 0) return false
    if (start > 0 && before[start - 1].isLetter()) return false
    for (i in prev.indices) {
        val c = before[start + i].let { if (it == '’') '\'' else it }
        if (!c.equals(prev[i], ignoreCase = true)) return false
    }
    return true
}

/** Two languages' predictions in one list: strongest first, one entry per word. */
internal fun mergeNextWords(
    active: List<WordPredictor.NextWord>,
    other: List<WordPredictor.NextWord>,
    limit: Int,
): List<WordPredictor.NextWord> {
    val seen = HashSet<String>()
    return (active + other).sortedByDescending { it.score }.filter { seen.add(it.word.lowercase()) }.take(limit)
}

/** The idle bar's first next word, as offered after [prev]: both folded, the word's language. */
internal data class NextOffer(val prev: String, val word: String, val lang: String)

/** What a commit does to the passes: [passed] gains one in [lang], [taken] loses its own. */
internal data class PassStep(val passed: Pair<String, String>?, val lang: String, val taken: Pair<String, String>)

/**
 * The passes a commit of [word] after [prev] makes of [offer]. Null when the offer was made after
 * another word: the cursor moved, or a new field. The word written is always taken, offered or not,
 * so a pair the user types holds its place; the offer is passed only when another word followed.
 */
internal fun passStep(offer: NextOffer?, prev: String?, word: String): PassStep? {
    if (offer == null || prev == null) return null
    val p = AccentFolder.fold(prev.lowercase())
    if (p != offer.prev) return null
    val w = AccentFolder.fold(word.lowercase())
    return PassStep(if (w == offer.word) null else p to offer.word, offer.lang, p to w)
}
