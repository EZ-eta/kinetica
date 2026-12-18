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

import com.kinetica.keyboard.keys.WordCase
import kotlin.math.abs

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

    /** What a word's menu offers, opened by a right swipe on it in a list, in the order drawn. */
    enum class Action {
        BLOCK,
        UNLEARN,
        TITLE,
        LOWER,
        UPPER,
        ;

        /** The case a case row writes, or null for the others. */
        val case: WordCase?
            get() = when (this) {
                TITLE -> WordCase.TITLE
                LOWER -> WordCase.LOWER
                UPPER -> WordCase.UPPER
                else -> null
            }
    }

    /** Whether a chip's list ends in a Retype button: a word that is written, not an offer. */
    fun hasRetype(kind: Kind): Boolean = kind != Kind.NEXT

    /**
     * Whether Retype on the chip [back] commits before the newest is the retype action's: the
     * word in progress, or the newest commit when no word is in progress. With a word in
     * progress, the action takes that word, never the commit before it.
     */
    fun retypesAsAction(back: Int, wordInProgress: Boolean): Boolean = back < 0 || (back == 0 && !wordInProgress)

    /**
     * A list's shape below the bar: [rows] item rows showing at once, whether a [footer] row
     * follows them, and how far the items scroll, [maxScroll], 0 when they all show.
     */
    data class Shape(val rows: Int, val footer: Boolean, val maxScroll: Float)

    /**
     * The shape of a list of [items] rows of [rowHeight] in the [room] below the bar. The footer
     * is there for a [button] (Retype, Back) or for the arrows of a list too long to show whole,
     * and takes a row from the items.
     */
    fun shape(items: Int, room: Float, rowHeight: Float, button: Boolean): Shape {
        if (rowHeight <= 0f || items <= 0) return Shape(0, button, 0f)
        val fit = (room / rowHeight).toInt().coerceAtLeast(0)
        if (!button && items <= fit) return Shape(items, false, 0f)
        val rows = minOf(items, fit - 1).coerceAtLeast(1)
        return Shape(rows, true, ((items - rows) * rowHeight).coerceAtLeast(0f))
    }

    /** Which item a touch at [y] lands on, the items' top at [top] and scrolled by [scroll]; -1 off them. */
    fun itemAt(y: Float, top: Float, rowHeight: Float, shape: Shape, scroll: Float, items: Int): Int {
        if (rowHeight <= 0f || y < top || y >= top + shape.rows * rowHeight) return -1
        val i = ((y - top + scroll) / rowHeight).toInt()
        return if (i in 0 until items) i else -1
    }

    /** The footer's three parts: the up arrow at the left, the button, the down arrow at the right. */
    enum class FooterPart { UP, BUTTON, DOWN }

    /**
     * Which footer part [x] is on, on a list from [left] [width] wide. The arrows, each
     * [arrowWidth] wide, are there only when the list scrolls; without them it is all button.
     */
    fun footerPartAt(x: Float, left: Float, width: Float, arrowWidth: Float, scrolls: Boolean): FooterPart = when {
        !scrolls -> FooterPart.BUTTON
        x < left + arrowWidth -> FooterPart.UP
        x >= left + width - arrowWidth -> FooterPart.DOWN
        else -> FooterPart.BUTTON
    }

    /** An arrow tap: a page of the list on, keeping one row of the last page in view. */
    fun pageScroll(scroll: Float, shape: Shape, rowHeight: Float, down: Boolean): Float {
        val step = (shape.rows - 1).coerceAtLeast(1) * rowHeight
        return (if (down) scroll + step else scroll - step).coerceIn(0f, shape.maxScroll)
    }

    /** A drag along a row, rightward, by at least [threshold] and mostly sideways: the word's menu. */
    fun isMenuSwipe(dx: Float, dy: Float, threshold: Float): Boolean = dx >= threshold && dx > abs(dy) * 1.5f

    /**
     * Where a word blocked from [slot]'s list at [index] was held, which decides whether it can
     * leave the text too: the word written on the newest chip or in progress, as on the bar.
     */
    fun blockSource(slot: Slot, index: Int): BarAdjust.BlockSource = when {
        index != slot.selected -> BarAdjust.BlockSource.OTHER
        slot.kind == Kind.TYPING -> BarAdjust.BlockSource.LIVE
        slot.kind == Kind.COMMITTED && slot.back == 0 -> BarAdjust.BlockSource.NEWEST_RECENT
        else -> BarAdjust.BlockSource.OTHER
    }

    /**
     * The list's left edge: under its chip's left edge at [chipLeft], moved in so the [listWidth]
     * stays on a bar [barWidth] wide.
     */
    fun listLeft(chipLeft: Float, listWidth: Float, barWidth: Float): Float =
        chipLeft.coerceAtMost(barWidth - listWidth).coerceAtLeast(0f)

    /** Drawn on the live chip while a word is in progress and its decode has not come back. */
    const val PENDING_LABEL = "…"
}
