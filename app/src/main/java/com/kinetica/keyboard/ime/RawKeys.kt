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

import android.view.KeyEvent

/**
 * How a raw field (input class 0) is typed into: a key event where the virtual keyboard has a key,
 * committed text only where it has none. Digits, space, enter and tab are fixed key codes, as AOSP's
 * keyboard sends digits; other printable ASCII is left to the character map, which adds shift for
 * a capital. Pure, so the choice is tested without a framework.
 */
internal object RawKeys {

    sealed interface Piece

    /** A key with a fixed code. */
    data class Press(val keyCode: Int) : Piece

    /** Printable ASCII: the character map gives its events, or it is committed. */
    data class Mappable(val char: Char) : Piece

    /** No key types it: committed as text, a cluster in one run so an emoji is never cut. */
    data class Text(val run: String) : Piece

    /** A backspace in a raw field: the delete key, as AOSP's keyboard sends it there. */
    const val DELETE_KEY = KeyEvent.KEYCODE_DEL

    fun plan(text: CharSequence): List<Piece> {
        val out = ArrayList<Piece>()
        val run = StringBuilder()
        fun flush() {
            if (run.isNotEmpty()) out.add(Text(run.toString()))
            run.setLength(0)
        }
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val piece = pieceFor(cp)
            if (piece == null) {
                run.appendCodePoint(cp)
            } else {
                flush()
                out.add(piece)
            }
            i += Character.charCount(cp)
        }
        flush()
        return out
    }

    /** The key piece for [cp], or null when it goes into a text run. */
    private fun pieceFor(cp: Int): Piece? = when (cp) {
        in '0'.code..'9'.code -> Press(KeyEvent.KEYCODE_0 + (cp - '0'.code))
        ' '.code -> Press(KeyEvent.KEYCODE_SPACE)
        '\n'.code -> Press(KeyEvent.KEYCODE_ENTER)
        '\t'.code -> Press(KeyEvent.KEYCODE_TAB)
        in 0x21..0x7E -> Mappable(cp.toChar())
        else -> null
    }
}
