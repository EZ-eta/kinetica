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

import com.kinetica.keyboard.engine.KineticaConstants

/*
 * A swipe buffer that decodes nothing writes the keys its thumbs touched as the word in hand, a
 * guess (WordComposer.guessLiteral), so a word the lists lack can still be swiped in. It waits for
 * no space; space keeps and learns it; backspace takes it back whole; after the stale pause a new
 * gesture replaces it.
 */

/**
 * Whether a decode writes [guess]: no candidate at all, no thumb still down and no `'` waiting for
 * its `s`. A bar with words keeps its stale text and its picks; a thumb down or a waiting `'` is a
 * word with a token still to come. No guess past the learn limit.
 */
internal fun writesGuess(candidates: Int, guess: String, pointerDown: Boolean, waitsForS: Boolean): Boolean =
    candidates == 0 && !pointerDown && !waitsForS && guess.isNotEmpty() && guess.length <= KineticaConstants.MAX_WORD_LEN

/**
 * Whether a commit learns its word: always, unless its swipe decoded nothing and left stale text.
 * A guess on screen is the user's own letters, so a commit of it learns as a typed word does.
 */
internal fun learnsAtCommit(swipeDecodeEmpty: Boolean, guess: String?): Boolean = !swipeDecodeEmpty || guess != null

/** What the stale pause does to a buffer that decoded nothing. */
internal enum class StaleStep {
    /** The guess stays in hand, open: the next gesture replaces it. */
    OPEN,

    /** The buffer closes and the bar keeps its words (CommitPath.closeBufferKeepBar). */
    KEEP_BAR,

    /** The buffer closes. */
    ABANDON,
}

internal fun staleStep(guess: Boolean, barHasWords: Boolean): StaleStep = when {
    guess -> StaleStep.OPEN
    barHasWords -> StaleStep.KEEP_BAR
    else -> StaleStep.ABANDON
}

/** Whether backspace takes the guess back whole: one on screen and nothing selected. */
internal fun removesGuess(guess: String?, selection: Int): Boolean = guess != null && selection == 0
