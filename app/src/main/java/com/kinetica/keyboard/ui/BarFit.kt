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
 * How a word too wide for its place in the suggestion bar is shortened: its end cut, or its
 * middle, keeping the start and the end. In some languages several candidates share a long start
 * and differ only at the end (`organizzare`, `organizzazione`), which an end cut hides.
 *
 * Pure, so the rule is testable without a view, like [BarZones]; widths come from [measure].
 */
object BarFit {

    const val ELLIPSIS = "…"

    /** Letters an end cut keeps however narrow the place. */
    const val END_MIN = 3

    /** Letters a middle cut keeps on each side however narrow the place. */
    const val SIDE_MIN = 2

    /** [word] as it fits in [maxW]: whole when it fits, otherwise cut at its end or its middle. */
    fun fit(word: String, maxW: Float, middle: Boolean, measure: (String) -> Float): String {
        if (measure(word) <= maxW) return word
        return if (middle) middleCut(word, maxW, measure) else endCut(word, maxW, measure)
    }

    /**
     * [words] as they fit side by side, each in its own width and measure. Words whose cuts read
     * alike (`Recommending`, `Reconnecting`, `Recognising` all `Reco…ing`) move the cut to keep
     * the first letter that tells them apart, at the start or the end; a group with no such clash
     * is shown as [fit] shows each word.
     */
    fun fitGroup(
        words: List<String>,
        widths: List<Float>,
        middle: Boolean,
        measure: (Int, String) -> Float,
    ): List<String> {
        val shown = MutableList(words.size) { i -> fit(words[i], widths[i], middle) { measure(i, it) } }
        val cut = words.indices.filter { shown[it] != words[it] }
        if (cut.size < 2) return shown
        for (group in cut.groupBy { shown[it].lowercase() }.values) {
            if (group.size < 2) continue
            for (i in group) {
                // The same word in two cases is one word: nothing to tell apart.
                val others = group.filter { !words[it].equals(words[i], ignoreCase = true) }
                if (others.isEmpty()) continue
                val points = words[i].codePoints().toArray()
                val folded = fold(words[i])
                var head = 0
                var tail = 0
                for (o in others) {
                    val other = fold(words[o])
                    head = maxOf(head, sharedStart(folded, other))
                    tail = maxOf(tail, sharedEnd(folded, other))
                }
                val pick = candidates(points, head + 1, tail + 1, middle, words[i], widths[i]) { measure(i, it) }
                    .firstOrNull { c -> words.indices.none { it != i && shown[it].equals(c, ignoreCase = true) } }
                if (pick != null) shown[i] = pick
            }
        }
        return shown
    }

    /**
     * Cuts that keep [needHead] letters of the start or [needTail] of the end, in that order, each
     * filling the rest of [maxW] from the other side; under the end cut, the middle cut last.
     */
    private fun candidates(
        points: IntArray,
        needHead: Int,
        needTail: Int,
        middle: Boolean,
        word: String,
        maxW: Float,
        measure: (String) -> Float,
    ): Sequence<String> = sequence {
        val n = points.size
        fun cut(head: Int, tail: Int) = String(points, 0, head) + ELLIPSIS + String(points, n - tail, tail)
        if (needHead < n) {
            // The end cut keeps no end; the middle cut fills the end, as long as it fits.
            val tails = if (middle) (n - needHead - 1 downTo 0) else (0..0)
            val heads = if (middle) (needHead..needHead) else (n - 1 downTo needHead)
            heads.flatMap { h -> tails.map { t -> cut(h, t) } }.firstOrNull { measure(it) <= maxW }?.let { yield(it) }
        }
        if (needTail < n) {
            (n - needTail - 1 downTo 1).map { h -> cut(h, needTail) }.firstOrNull { measure(it) <= maxW }?.let { yield(it) }
        }
        if (!middle) middleCut(word, maxW, measure).takeIf { measure(it) <= maxW }?.let { yield(it) }
    }

    /** Lowercase a code point at a time, so indices stay those of the word as written. */
    private fun fold(word: String): IntArray = word.codePoints().map { Character.toLowerCase(it) }.toArray()

    private fun sharedStart(a: IntArray, b: IntArray): Int {
        var k = 0
        while (k < a.size && k < b.size && a[k] == b[k]) k++
        return k
    }

    private fun sharedEnd(a: IntArray, b: IntArray): Int {
        var k = 0
        while (k < a.size && k < b.size && a[a.size - 1 - k] == b[b.size - 1 - k]) k++
        return k
    }

    private fun endCut(word: String, maxW: Float, measure: (String) -> Float): String {
        var s = word
        while (s.length > END_MIN && measure("$s$ELLIPSIS") > maxW) {
            s = s.dropLast(1)
        }
        return "$s$ELLIPSIS"
    }

    /**
     * The most letters that fit, the start taking the odd one. Counted in code points, so a
     * letter outside the BMP is never split.
     */
    private fun middleCut(word: String, maxW: Float, measure: (String) -> Float): String {
        val points = word.codePoints().toArray()
        val n = points.size
        var keep = n - 1
        while (true) {
            val head = (keep + 1) / 2
            val tail = keep / 2
            val s = String(points, 0, head) + ELLIPSIS + String(points, n - tail, tail)
            if (keep <= 2 * SIDE_MIN || measure(s) <= maxW) return s
            keep--
        }
    }
}
