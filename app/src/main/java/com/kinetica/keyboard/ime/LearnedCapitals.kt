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

import com.kinetica.keyboard.engine.DictionaryLoader.CapitalTier
import com.kinetica.keyboard.engine.DictionaryLoader.LearnedCase
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.keys.AutoCapitalization
import com.kinetica.keyboard.keys.WordCase

/** One commit's say on how a learned word is capitalized: up, down, or nothing. */
internal data class CaseVote(val vote: Int, val display: String?) {
    /** Which rule kept a capital from voting, for the trace; outside equality, so every NONE matches. */
    var why: String = ""
        private set

    companion object {
        val NONE = CaseVote(0, null)

        /** The user took the capital off by hand: down to the floor, not one step. */
        val FORGET = CaseVote(KineticaConstants.CASE_VOTES_LOW - KineticaConstants.CASE_VOTES_HIGH, null)

        fun none(why: String): CaseVote = CaseVote(0, null).also { it.why = why }
    }
}

/**
 * Whether [committed] says the user writes it with a capital (#28): `Dennis`, `GitHub`.
 *
 * Only a choice against the keyboard counts. Committing what it proposed, [proposal], says
 * nothing, or a learned capital would vote for itself on every commit and could never be
 * talked out of. So: up, with the capital to store, for a capital the user wrote over a
 * lowercase proposal; down for a lowercase word written while a [learned] capital exists,
 * settled or not. Each use of the word is evidence of its case, so two stray capitals among a
 * common word's lowercase uses never settle (`ma`, `la`).
 *
 * At a sentence start, or the start of a field, the first capital is the shift's; one past it
 * is the user's, so `FakeCompanyName` votes there too. [before] is the text before the word,
 * null when it could not be read. Neither a word written in capitals, nor English `I`, nor a
 * spelling the dictionary holds as written ([held]: German `Haus`, `Sie` beside `sie`) is the
 * user's capital.
 */
internal fun caseVote(
    committed: String,
    proposal: String?,
    held: Boolean,
    before: CharSequence?,
    learned: String?,
    lang: String,
): CaseVote {
    if (before == null) return CaseVote.none("unread")
    if (committed.length < 2) return CaseVote.none("short")
    if (startsNewSentence(before) && !hasInnerCapital(committed)) return CaseVote.none("sentence")
    val lower = committed.lowercase()
    if (committed == lower) {
        return if (learned != null) CaseVote(-1, null) else CaseVote.none("lower")
    }
    if (committed.count { it.isLetter() } > 1 && committed.none { it.isLowerCase() }) return CaseVote.none("caps")
    if (AutoCapitalization.forWord(lower, lang) == committed) return CaseVote.none("auto")
    if (held) return CaseVote.none("held")
    if (committed == proposal) return CaseVote.none("proposed")
    return CaseVote(1, committed)
}

/**
 * Whether [word] is a spelling the dictionary holds as written, for [caseVote]: [holdsExactly]
 * asks the trie, which also holds the word's [learned] capital as a form. That one is the user's,
 * so picking it from behind its lowercase is a vote.
 */
internal fun heldAsWritten(word: String, holdsExactly: Boolean, learned: String?): Boolean =
    holdsExactly && word != learned

/** A capital past the first letter, beside a lowercase one: `GitHub`, not `Hello` or `NASA`. */
internal fun hasInnerCapital(word: String): Boolean =
    word.drop(1).any { it.isUpperCase() } && word.any { it.isLowerCase() }

/**
 * A learned capital after [case], or null when nothing changes. A new spelling contests a
 * settled one instead of replacing it, one vote down per commit: one shift slip, `MArk`, must
 * not take the lead from `Mark`. An unsettled one is replaced. A down vote is a step, so
 * [CaseVote.FORGET] drops it to the floor and keeps the spelling.
 *
 * A case set by hand ([LearnedCase.locked]) takes no vote. Only a shift-down, itself by hand,
 * unlocks a locked capital, to the floor; a locked lowercase has nothing to drop.
 */
internal fun nextCase(old: LearnedCase?, case: CaseVote): LearnedCase? {
    val low = KineticaConstants.CASE_VOTES_LOW
    val high = KineticaConstants.CASE_VOTES_HIGH
    if (old != null && old.locked) {
        val capital = old.display != old.display.lowercase()
        return if (case == CaseVote.FORGET && capital) old.copy(votes = low) else null
    }
    return when {
        case.vote == 0 -> null
        case.vote < 0 -> old?.copy(votes = (old.votes + case.vote).coerceIn(low, high))
        case.display == null -> old?.copy(votes = (old.votes + 1).coerceIn(low, high))
        old == null -> LearnedCase(case.display, 1)
        old.display == case.display -> old.copy(votes = (old.votes + 1).coerceIn(low, high))
        settled(old) -> old.copy(votes = (old.votes - 1).coerceIn(low, high))
        else -> LearnedCase(case.display, 1)
    }?.takeIf { it != old }
}

/** Whether a learned capital has standing: it leads a new word, or is offered behind a list word. */
internal fun settled(case: LearnedCase?): Boolean =
    case != null && case.votes >= KineticaConstants.LEARNED_CAPITAL_MIN_VOTES

/** [case]'s tier; none for no capital. */
internal fun tierOf(case: LearnedCase?, listWord: Boolean): CapitalTier = case?.tier(listWord) ?: CapitalTier.NONE

/**
 * Whether the load would place [old] and [new] differently, for a list word or a new one alike:
 * the vote does not know which the word is, and a reload too many is cheap.
 */
internal fun leadChanged(old: LearnedCase?, new: LearnedCase?): Boolean =
    tierOf(old, false) != tierOf(new, false) || tierOf(old, true) != tierOf(new, true) ||
        (tierOf(new, true) != CapitalTier.NONE && new?.display != old?.display)

/**
 * The learned capital a tapped [word] takes, or null: written all lowercase, and its capital
 * leading ([listWord]: the bundled list holds the word lowercase, so its bar is higher). A word
 * typed with its own capital, a capital that does not lead, or a word whose case the user set by
 * hand in the text ([chosen]) keeps the letters.
 */
internal fun learnedCapital(word: String, learned: LearnedCase?, chosen: Boolean = false, listWord: Boolean = false): String? {
    if (chosen || learned == null || learned.tier(listWord) != CapitalTier.LEADS) return null
    if (word != word.lowercase() || learned.display.lowercase() != word || learned.display == word) return null
    return learned.display
}
