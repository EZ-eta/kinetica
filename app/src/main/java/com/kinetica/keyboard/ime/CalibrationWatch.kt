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

import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.TapToken
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The live check on a calibration in use. A word of taps the fit read is held at its commit and
 * counted once kept: the next word commits, or its field ends, with no take-back, unlearn or
 * correction of it in between. A word the fit misread and the user retyped is lost to it; a
 * correction pick of the same length is the one such case it reads. Pure: read on the JVM.
 */
internal class CalibrationWatch {

    /** A committed word's taps, on the board they were made on, waiting to be kept. */
    class Pending(word: String, val tokens: List<InputToken>, val g: KeyboardGeometry) {
        var word: String = word
            internal set
    }

    /** A kept word read against its letters: taps, raw hits, fitted hits. */
    class Score(val taps: Int, val raw: Int, val fit: Int)

    // The taps the engine made under a fit, by identity: a popup accent or a reload's anchor is a
    // TapToken too, but no fit placed it.
    private val noted: MutableSet<InputToken> = Collections.newSetFromMap(IdentityHashMap())

    var pending: Pending? = null
        private set

    fun note(token: TapToken) {
        if (noted.size >= NOTED_CAP) noted.clear()
        noted += token
    }

    /**
     * [word] committed with [tokens]: the word held before it is kept and returned. This one is held
     * when it [learned] and every token is a tap the fit read.
     */
    fun committed(word: String, tokens: List<InputToken>, learned: Boolean, g: KeyboardGeometry?): Pending? {
        val kept = pending
        pending = if (learned && g != null && tokens.isNotEmpty() && tokens.all { it in noted }) Pending(word, tokens, g) else null
        noted.clear()
        return kept
    }

    /** Taken back or unlearned: the word was not kept. */
    fun cancel(word: String) {
        if (pending?.word.equals(word, ignoreCase = true)) pending = null
    }

    /** A correction pick: the taps meant [to], read against it when it spells one letter per tap. */
    fun retarget(from: String, to: String) {
        val p = pending ?: return
        if (p.word.equals(from, ignoreCase = true) && to.length == from.length) p.word = to
    }

    /** The field ends: its last word is kept. */
    fun end(): Pending? {
        val p = pending
        pending = null
        noted.clear()
        return p
    }

    companion object {
        // One word's taps at a time; a bound only so a field never kept grows nothing.
        private const val NOTED_CAP = 256

        /** [p]'s taps read raw and through [fit] against its letters, added to [tally]; null when they do not pair. */
        fun score(p: Pending, fit: TapCalibration.Fit, tally: TapCalibration.Tally): Score? {
            val taps = TapCalibration.label(p.word, p.tokens, p.g, 0).taps ?: return null
            tally.addAll(taps, fit, p.g)
            return Score(
                taps.size,
                taps.count { p.g.letterNear(it.xKw, it.yKw) == it.code },
                taps.count { TapCalibration.letterAt(fit, it.stream, it.xKw, it.yKw, p.g) == it.code },
            )
        }
    }
}
