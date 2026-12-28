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
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.layout.Key

/** The typographic apostrophe the symbols page's `'` holds; the lexicons spell it U+0027. */
internal const val CURLY_APOSTROPHE = '\u2019'

/** [word] as the lexicons, the learner and the decode context spell it: every `’` as `'`. */
internal fun straightApostrophes(word: String): String = word.replace(CURLY_APOSTROPHE, '\'')

/** Whether the key output [text] is an apostrophe a word may take: `'`, and `’` with [strokes] on. */
internal fun takesApostrophe(text: String, strokes: Boolean): Boolean =
    text == "'" || strokes && text.length == 1 && text[0] == CURLY_APOSTROPHE

/**
 * [word] for a lookup: with [strokes] on, [straightApostrophes], since the text may hold the `’` the
 * user chose. Off, a `’` is no letter of any word, and [word] comes back as it is.
 */
internal fun lexicalForm(word: String, strokes: Boolean): String = if (strokes) straightApostrophes(word) else word

/** [word] with the apostrophe [written] has: a `’` there is the user's choice for the word that replaces it. */
internal fun withApostropheOf(written: CharSequence, word: String): String =
    if (CURLY_APOSTROPHE in written) word.replace('\'', CURLY_APOSTROPHE) else word

/**
 * [languages], keyed by spelling, with a `’` key beside each `'` one: a kept word's alternatives are
 * looked up as written.
 */
internal fun withCurlyKeys(languages: Map<String, String>): Map<String, String> =
    languages + languages.filterKeys { '\'' in it }.mapKeys { (w, _) -> w.replace('\'', CURLY_APOSTROPHE) }

/**
 * Languages whose apostrophe elides: `l'altro` is two words, so a tapped one never joins there. Their
 * lists' apostrophe rows are elisions or junk (`l'ai`, `n'roll`), and a learned elision (`l'ora`) would
 * leave a swipe after `l'` only itself to decode against.
 */
internal val ELIDING_LANGUAGES = setOf("it", "fr")

/**
 * Whether a tapped apostrophe joins [word], the word in hand as written: when [word] + `'` can still
 * become a word of a resident that writes contractions as one word, list and learned rows alike
 * (`i'd`, `don't`, a learned `y'all`), or [word] is a list word that takes `'s` there (`marco's`).
 * Otherwise the apostrophe ends the word, as it always did.
 *
 * [residents] are the resident languages with their lexicons; one in another script than [alphabet],
 * the board's, has no say.
 *
 * [elidingOn]: Italian or French is enabled. Then only the bundled lists decide: learned rows of
 * theirs filed to English (`l'ora`) would make `l'altro` one English word. [heads], their elision
 * heads, never take `'s`: `all'` and `l'` stay elisions.
 */
internal fun apostropheJoins(
    word: String,
    residents: List<Pair<String, WordPredictor>>,
    alphabet: Alphabet,
    elidingOn: Boolean,
    heads: Set<String> = emptySet(),
): Boolean {
    if (word.isEmpty() || alphabet.apostrophe < 0) return false
    val prefix = "$word'"
    return residents.any { (lang, p) ->
        lang !in ELIDING_LANGUAGES && p.alphabet === alphabet &&
            (
                (if (elidingOn) p.holdsListPrefix(prefix) else p.isLivePrefix(prefix)) ||
                    lang in POSSESSIVE_LANGUAGES && word.lowercase() !in heads && p.takesPossessive(word)
                )
    }
}

/**
 * Whether a tapped apostrophe joins [word], a tapped word in hand, as the start of a contraction no
 * lexicon holds yet (`y'all`, `o'`): its next key decides ([contractionOpen]). Refused for an elision head
 * of an enabled eliding language ([heads]: `l'altro`, `qu'il` stay two words), and on a board no
 * language in its script writes contractions on: one outside [ELIDING_LANGUAGES] has to be resident.
 */
internal fun opensContraction(
    word: String,
    residents: List<Pair<String, WordPredictor>>,
    alphabet: Alphabet,
    heads: Set<String>,
): Boolean {
    if (word.isEmpty() || alphabet.apostrophe < 0 || !learnable(word.lowercase())) return false
    if (word.lowercase() in heads) return false
    return residents.any { (lang, p) -> lang !in ELIDING_LANGUAGES && p.alphabet === alphabet }
}

/**
 * Whether [word], the word in hand, holds a tapped apostrophe that only [opensContraction] took: no
 * lexicon outside [ELIDING_LANGUAGES] of the board's script goes on from it, so a stroke after it would
 * decode nothing and the word ends before the stroke, and a word ending on it learns its letters alone.
 * A `'` with nothing before it opened none: it waits for the stroke still down ([apostropheRides]).
 */
internal fun contractionOpen(word: String, residents: List<Pair<String, WordPredictor>>, alphabet: Alphabet): Boolean =
    word.indexOf('\'') > 0 && residents.none { (lang, p) -> lang !in ELIDING_LANGUAGES && p.alphabet === alphabet && p.isLivePrefix(word) }

/**
 * What a committed [word] is learned and remembered as when [open] ([contractionOpen]): without a
 * trailing apostrophe no letter followed (`hello'`, a closing quote, is `hello`, as the break gave).
 */
internal fun openTailDropped(word: String, open: Boolean): String =
    if (open && word.length > 1 && word.endsWith('\'')) word.dropLast(1) else word

/** Whether [languages], the enabled ones, include one whose apostrophe elides. */
internal fun elidingEnabled(languages: Collection<String>): Boolean = languages.any { it in ELIDING_LANGUAGES }

/**
 * The words an apostrophe elides in [ELIDING_LANGUAGES]: what may stand before `'` in `nell'altro`,
 * `qu'il`. The lists split elisions, so they hold these as plain words and cannot say which ones
 * elide. A swipe cannot show a double letter, so `nel` outranks `nell` and only this set tells them
 * apart. `po` and `mo` are truncations (`un po'`).
 */
internal val ELISION_HEADS: Map<String, Set<String>> = mapOf(
    "it" to setOf(
        "l", "un", "c", "d", "m", "t", "s", "v", "n", "gl",
        "dell", "nell", "all", "dall", "sull", "coll", "pell", "quell", "quest", "bell", "sant", "grand",
        "tutt", "senz", "com", "dov", "anch", "po", "mo",
    ),
    "fr" to setOf(
        "l", "d", "j", "m", "t", "s", "n", "c", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu",
    ),
)

/**
 * What a committed [word] is learned as: itself, or, when the decode joined an elision over the
 * apostrophe key at [joinAt], the head and the word after it (`nell'altro` is `nell` and `altro`), as a
 * tapped `'` would have written them.
 */
internal fun learnedParts(word: String, joinAt: Int): List<String> =
    if (joinAt in 1 until word.length - 1 && word[joinAt] == '\'') {
        listOf(word.substring(0, joinAt), word.substring(joinAt + 1))
    } else {
        listOf(word)
    }

/** Languages whose words take `'s` beyond the list's own spellings, swiped through the apostrophe key. */
internal val POSSESSIVE_LANGUAGES: Set<String> = setOf("en")

/** The elision heads of the eliding languages among [languages]; empty when none is enabled. */
internal fun elisionHeadsFor(languages: Collection<String>): Set<String> =
    languages.flatMap { ELISION_HEADS[it].orEmpty() }.toSet()

/**
 * Whether a `'` tapped with no word in hand while the other thumb, down before it, still draws starts that
 * stroke's word ([strokes], the apostrophe in strokes, on). Off, it is text, as a tap always was.
 */
internal fun apostropheRides(strokes: Boolean, wordPending: Boolean, otherThumbDown: Boolean): Boolean =
    strokes && !wordPending && otherThumbDown

/**
 * A `'` ([text], the [key]'s) typed while the other thumb was down with no word in hand, [token] in the buffer.
 * [after]: that thumb's stroke read nothing with it, so it goes in after the stroke's own word.
 */
internal class RidingApostrophe(val text: String, val key: Key, val token: TapToken) {
    var after = false
}

/**
 * Whether [ride] still stands alone in hand ([word]) and the thumb's token, down at [tStart], came before it:
 * the letter's `'` (`I'd` with `i` lifted last), not one written ahead of it.
 */
internal fun typedBeforeRide(ride: RidingApostrophe?, word: String, tStart: Long): Boolean =
    ride != null && !ride.after && word == ride.text && tStart < ride.token.tStart

/**
 * Whether a word fitting its stroke at [fit] may keep the `'` that rode it: as well as the stroke's best word without
 * it, in any language ([alone]). True with nothing to measure against.
 */
internal fun rideFits(fit: Float, alone: List<Float>): Boolean =
    alone.minOrNull()?.let { fit <= it + KineticaConstants.APOSTROPHE_RIDE_EXCESS } ?: true

/** Whether a word with a swipe in it may join a tapped `'`: only with the apostrophe in strokes on. */
internal fun swipedWordMayJoin(strokes: Boolean, hasSwipe: Boolean): Boolean = strokes || !hasSwipe

/**
 * Whether an undecodable word ending on a joined `'` holds the stale timeout off until its `s` comes:
 * only with the apostrophe in strokes on, the one way such a word is made.
 */
internal fun waitsForApostropheS(strokes: Boolean, endsOnTappedApostrophe: Boolean): Boolean =
    strokes && endsOnTappedApostrophe

/**
 * The apostrophe in strokes on [p], as the keyboard sets it at load: its language's elision heads, `'s`, a
 * `'` riding a stroke. [on] false leaves all three off, so `'` is read as a tap only.
 */
internal fun strokeApostrophes(p: WordPredictor, on: Boolean) {
    p.elisionHeads = if (on) elisionHeadsFor(listOf(p.language)) else emptySet()
    p.possessive = on && p.language in POSSESSIVE_LANGUAGES
    p.ridesApostrophes = on
}
