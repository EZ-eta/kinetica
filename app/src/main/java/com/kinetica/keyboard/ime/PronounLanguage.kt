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
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.settings.LanguageMode

/**
 * The language English's lone `i` asks ([com.kinetica.keyboard.keys.AutoCapitalization]). `i` is a
 * word in both English and Italian, so its own filing cannot decide.
 *
 * Under Follow, the language the previous word was filed in, else the language Follow names, else
 * the active one. Read on 73 lone `i` commits in 95 traces: the previous filing wrote 65 as meant,
 * the active language 55, Follow's lean alone 59; the lean trails a switch to English by a word or
 * two, and that switch often opens on `I`. With one language or Mix the active language decides.
 *
 * Where another resident list holds `i` as a word of its own ([iShared]), the filing asked is
 * [lastAnchor]'s, the last word that is no short shared word ([anchorsPronoun]): Polish `on i ona`
 * filed `on` English and wrote `I`.
 */
internal fun pronounLanguage(
    mode: LanguageMode,
    active: String,
    followShown: String?,
    lastFiled: String?,
    lastAnchor: String? = lastFiled,
    iShared: Boolean = false,
): String =
    if (mode == LanguageMode.FOLLOW) (if (iShared) lastAnchor else lastFiled) ?: followShown ?: active else active

/** Whether [p]'s list holds lowercase `i` as a word of its own, not a letter name. */
internal fun holdsLoneI(p: WordPredictor): Boolean =
    p.holdsExactSpelling("i") && p.frequencyByte("i") >= KineticaConstants.LONE_I_WORD_MIN_FREQ_BYTE

/**
 * Whether a committed word can name the language of a lone `i` after it: not when it has at most
 * [KineticaConstants.PRONOUN_SKIP_MAX_LETTERS] letters and [holders] lists hold it, two or more.
 */
internal fun anchorsPronoun(word: String, holders: Int): Boolean =
    word.length > KineticaConstants.PRONOUN_SKIP_MAX_LETTERS || holders < 2
