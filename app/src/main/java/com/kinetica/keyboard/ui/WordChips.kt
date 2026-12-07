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
 * The word-dropdown bar: the last few words as chips, each opening a list of what could replace
 * it. Pure, so which chips show, which word each list marks and where the list sits are testable
 * without a view, like [BarShortcuts].
 */
object WordChips {

    /** Chips on the bar at once: the word in progress and the two before it. */
    const val MAX = 3

    /** [Slot.back] of the chip for the word in progress, or the next word when none is. */
    const val CURRENT = -1

    /** What a chip stands for, which decides how it is drawn and what a pick does. */
    enum class Kind {
        /** A committed word the editor still holds: a pick rewrites it in place. */
        COMMITTED,

        /** The word being typed: a pick commits the chosen candidate. */
        TYPING,

        /** No word in progress: the next-word predictions, a pick writes one. */
        NEXT,
    }

    /**
     * One chip: the [label] drawn on it, the [options] its list offers, [selected] the option the
     * list marks as written now (-1 for none), and [back], how many commits before the newest it
     * is, or [CURRENT].
     */
    data class Slot(
        val label: String,
        val options: List<String>,
        val selected: Int,
        val back: Int,
        val kind: Kind,
    )

    /**
     * The chip for a committed [word] and the [alternatives] it beat: the word itself first and
     * marked, so the list shows what is written, then each alternative once, case aside.
     */
    fun committed(word: String, alternatives: List<String>, back: Int): Slot {
        val options = ArrayList<String>(alternatives.size + 1)
        options.add(word)
        for (a in alternatives) {
            if (a.isEmpty() || options.any { it.equals(a, ignoreCase = true) }) continue
            options.add(a)
        }
        return Slot(word, options, 0, back, Kind.COMMITTED)
    }

    /**
     * The chip for the bar's live words, or null when there is none. [pending] is a word in
     * progress, whose chip shows the word [bold] marks (the first when it marks none) and holds
     * its place while a decode is still out. Without one, [words] are next-word predictions.
     */
    fun current(words: List<String>, bold: Int, pending: Boolean): Slot? {
        if (pending) {
            val at = if (bold in words.indices) bold else if (words.isEmpty()) -1 else 0
            return Slot(words.getOrElse(at) { PENDING_LABEL }, words, at, CURRENT, Kind.TYPING)
        }
        if (words.isEmpty()) return null
        return Slot(words[0], words, -1, CURRENT, Kind.NEXT)
    }

    /**
     * What the bar shows, oldest first: the live chip last, and before it as many of the newest
     * [committed] (oldest first) as leave room for it within [max].
     */
    fun shown(committed: List<Slot>, current: Slot?, max: Int = MAX): List<Slot> {
        val room = (max - if (current == null) 0 else 1).coerceAtLeast(0)
        val older = committed.takeLast(room)
        return if (current == null) older else older + current
    }

    /** Which chip, of [count] equal chips across [width] from [left], [x] is on; -1 for none. */
    fun chipAt(x: Float, left: Float, width: Float, count: Int): Int {
        if (count <= 0 || width <= 0f) return -1
        val rel = x - left
        if (rel < 0f || rel >= width) return -1
        return (rel / (width / MAX)).toInt().takeIf { it < count } ?: -1
    }

    /** How many rows of [rowHeight] the list shows of [options] in the [room] below the bar. */
    fun rows(options: Int, room: Float, rowHeight: Float): Int {
        if (rowHeight <= 0f) return 0
        return minOf(options, (room / rowHeight).toInt()).coerceAtLeast(0)
    }

    /**
     * The list's left edge: under its chip's left edge at [chipLeft], moved in so the [listWidth]
     * stays on a bar [barWidth] wide.
     */
    fun listLeft(chipLeft: Float, listWidth: Float, barWidth: Float): Float =
        chipLeft.coerceAtMost(barWidth - listWidth).coerceAtLeast(0f)

    /** Which row of [rows] a touch at [y] below the list's top [top] is on; -1 off the list. */
    fun rowAt(y: Float, top: Float, rowHeight: Float, rows: Int): Int {
        if (rowHeight <= 0f || y < top) return -1
        val r = ((y - top) / rowHeight).toInt()
        return if (r < rows) r else -1
    }

    /** Drawn on the live chip while a word is in progress and its decode has not come back. */
    const val PENDING_LABEL = "…"
}
