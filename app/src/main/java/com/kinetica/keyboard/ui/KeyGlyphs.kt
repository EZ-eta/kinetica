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

package com.kinetica.keyboard.ui

/**
 * The sizes a key's drawing takes from its rect: the gap around it and its glyphs. Pure, so the
 * screen matrix test reads the sizes the view draws.
 */
object KeyGlyphs {

    /** The widest gap a key leaves on every side, in dp: 5 dp between two keys. */
    const val GAP_DP = 2.5f

    /**
     * The gap's share of a letter key's width: [GAP_DP] of a Pixel 7's 41 dp upright key, so that
     * key keeps its gap and smaller keys keep the same share of theirs.
     */
    const val GAP_OVER_KEY = 0.061f

    /** A one-character label's text size over the key's drawn height. */
    const val CHAR_OVER_KEY = 0.45f

    /** A longer label (`?123`, `ABC`, an app's enter label) over the key's drawn height. */
    const val WORD_OVER_KEY = 0.32f

    /** The corner hint over the key's drawn height. */
    const val HINT_OVER_KEY = 0.24f

    /**
     * The gap each key leaves on every side, in pixels, for a letter key [unitPx] wide: narrowing
     * with the keys, never wider than [GAP_DP]. Small keys (one-handed, a centred landscape block)
     * otherwise lost a larger share of their face to it.
     */
    fun gapPx(density: Float, unitPx: Float): Float =
        minOf(GAP_DP * density, GAP_OVER_KEY * unitPx.coerceAtLeast(0f))

    /** [label]'s text size on a key drawn [keyH] px tall. */
    fun labelPx(label: String, keyH: Float): Float =
        keyH * if (label.length > 1) WORD_OVER_KEY else CHAR_OVER_KEY

    /** An action icon's side on a key drawn [keyH] px tall: a one-character label's size, enlarged. */
    fun iconPx(keyH: Float): Float = keyH * CHAR_OVER_KEY * GlyphIcons.SIZE_OVER_TEXT

    /** The corner hint's text size on a key drawn [keyH] px tall. */
    fun hintPx(keyH: Float): Float = keyH * HINT_OVER_KEY
}
