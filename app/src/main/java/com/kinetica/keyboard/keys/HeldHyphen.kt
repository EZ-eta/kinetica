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

import com.kinetica.keyboard.engine.KineticaConstants

/** No word is held: every hyphen ends one. */
internal val NOT_HELD: (String) -> Boolean = { false }

/**
 * Whether the `-` at [at] in [text] is inside a word a list or the user's words hold ([held]):
 * `diz-me` is one word, `half-hearted` two where no list writes it. A hyphen joins too much in
 * ordinary text to count by its letters alone. Asked of every stretch around it that starts and
 * ends at a hyphen or an apostrophe, so `l'e-mail` finds `e-mail`.
 */
internal fun heldHyphen(text: CharSequence, at: Int, held: (String) -> Boolean): Boolean {
    if (!hyphenBetweenLetters(text, at)) return false
    var lo = at
    while (lo > 0 && at - lo < KineticaConstants.MAX_WORD_LEN && joinsStretch(text, lo - 1)) lo--
    var hi = at + 1
    while (hi < text.length && hi - at < KineticaConstants.MAX_WORD_LEN && joinsStretch(text, hi)) hi++
    val starts = listOf(lo) + (lo until at).filter { !text[it].isLetter() }.map { it + 1 }
    val ends = listOf(hi) + (hi - 1 downTo at + 1).filter { !text[it].isLetter() }
    return starts.any { s -> ends.any { e -> held(text.subSequence(s, e).toString()) } }
}

private fun hyphenBetweenLetters(text: CharSequence, at: Int): Boolean =
    text[at] == '-' && at > 0 && at + 1 < text.length && text[at - 1].isLetter() && text[at + 1].isLetter()

private fun joinsStretch(text: CharSequence, i: Int): Boolean =
    text[i].isLetter() || text[i] == '\'' || text[i] == '\u2019' || hyphenBetweenLetters(text, i)
