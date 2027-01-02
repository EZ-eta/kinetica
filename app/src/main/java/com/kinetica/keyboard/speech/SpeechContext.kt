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

package com.kinetica.keyboard.speech

import kotlin.math.log10
import kotlin.math.sqrt

/** Pure helpers around one recording: the words it is biased towards, and how loud it is. */
object SpeechContext {

    /** How many learned words go to tinyasr; it keeps the rarest 32 of them (context.rs). */
    const val MAX_WORDS = 300

    /**
     * The user's learned words, most used first, as tinyasr's context text: each as the user
     * writes it ([display], else the word), letters only, no repeats. tinyasr drops the ones its
     * model knows as one piece, so common words cost nothing.
     */
    fun words(rows: List<Pair<String, String?>>): String {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for ((word, display) in rows) {
            val w = (display ?: word).trim()
            if (w.length < 2 || w.any { !it.isLetter() && it != '\'' && it != '-' }) continue
            if (!seen.add(w.lowercase())) continue
            out += w
            if (out.size == MAX_WORDS) break
        }
        return out.joinToString(" ")
    }

    /** Below this loudness the pulse rests; above [LOUD_DB] it is at its widest. dBFS. */
    const val QUIET_DB = -55.0
    const val LOUD_DB = -15.0

    /** The loudness of [n] samples, 0 (silence) to 1 (speaking up), for the listening pulse. */
    fun level(pcm: FloatArray, n: Int): Float {
        if (n <= 0) return 0f
        var sum = 0.0
        for (i in 0 until minOf(n, pcm.size)) sum += pcm[i].toDouble() * pcm[i]
        val rms = sqrt(sum / minOf(n, pcm.size))
        if (rms <= 0.0) return 0f
        val db = 20 * log10(rms)
        return ((db - QUIET_DB) / (LOUD_DB - QUIET_DB)).coerceIn(0.0, 1.0).toFloat()
    }
}
