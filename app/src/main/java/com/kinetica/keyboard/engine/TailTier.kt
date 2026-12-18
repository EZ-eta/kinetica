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


package com.kinetica.keyboard.engine

import com.kinetica.keyboard.engine.models.WordCandidate

/**
 * A language's tail, the rows past its list, joined behind the list. Merged into the list, the same
 * rows lost Italian labelled leads at every size; decoded beside it, none. The list's lead and its next
 * words stay, and the tail's words join behind them, so a German compound the list lacks reaches the bar.
 */
internal object TailTier {

    /**
     * [list]'s lead, then the rest of [list] and [tail] ([window], [held] places for [list] first); [tail]
     * words a [list] candidate spells are dropped. With nothing from [list], a [literal] tapped letter by
     * letter that the tail spells and no list holds ([listHolds]) leads: a word typed out key by key is the
     * word meant.
     */
    fun join(
        list: List<WordCandidate>,
        tail: List<WordCandidate>,
        literal: String,
        listHolds: (String) -> Boolean,
        held: Int = KineticaConstants.TAIL_BAR_LIST_SLOTS,
    ): List<WordCandidate> {
        if (tail.isEmpty()) return list
        val listed = list.mapTo(HashSet()) { it.word.lowercase() }
        val extra = tail.filter { it.word.lowercase() !in listed }
        val lead = tappedTailWord(extra, literal, listHolds, list.firstOrNull()) ?: list.firstOrNull() ?: extra.firstOrNull() ?: return list
        return window(lead, list + extra, held, holdsIfFit(literal, lead), trace = true) { it.score }
    }

    /**
     * Whether a list word keeps a held place: always, unless a stroke's [lead] fits worse than
     * [KineticaConstants.TAIL_HOLD_FIT_KW]; then only a list word that fits. A tapped word's distance is a slip
     * charge, not a fit, and a lead that fits says the list read the stroke.
     */
    private fun holdsIfFit(literal: String, lead: WordCandidate?): (WordCandidate) -> Boolean =
        if (literal.isEmpty() && lead != null && !STROKE_FIT(lead)) STROKE_FIT else KEEP

    private val STROKE_FIT: (WordCandidate) -> Boolean = { it.dtwDistance <= KineticaConstants.TAIL_HOLD_FIT_KW }
    private val KEEP: (WordCandidate) -> Boolean = { true }

    /** A tail word that may take a released place: one that fits far better than the list ([KineticaConstants.TAIL_PASS_FIT_KW]). */
    private val PASSES: (WordCandidate) -> Boolean = { it.dtwDistance <= KineticaConstants.TAIL_PASS_FIT_KW }

    /**
     * True when no tail joined behind [m] can change the bar's first page, its lead and next [held] words,
     * or what may commit: the page is the list's own words whatever the tail holds. That needs [held]
     * list words past the lead, a lead no tapped tail word can take (the caller checks the literal is empty),
     * and the list already in the order [window] gives it, since a tail with any word re-orders by [weight].
     */
    fun pageFixed(m: WordComposer.Merged, weight: (WordCandidate) -> Float, held: Int): Boolean {
        val list = m.candidates
        if (held < 1 || list.size < held + 1 || list.any { it.tail }) return false
        val windowed = window(list.first(), list, held) { it.score * weight(it) }
        for (i in 0..held) if (windowed[i] !== list[i]) return false
        // Under a lead that does not fit, the last held word keeps every place only if it fits.
        return STROKE_FIT(list.first()) || STROKE_FIT(list[held])
    }

    /**
     * [lead], then the list's next [held] words, then the rest by [key]: a tail word only within the
     * first TOP_K, a list word wherever it falls. A tail word moves a list word down the bar, never off it:
     * the list's tenth word stays pickable (`sarei` under three tail words), so a pick can still teach it.
     * The held places reach only to the last held word that [fits]: past it, a tail word that fits far better
     * takes a place by [key] (`Vollständigkeit` 0.55 behind a lead at 1.50 and four list words at 1.23 to 1.94).
     */
    private fun window(
        lead: WordCandidate,
        all: List<WordCandidate>,
        held: Int,
        fits: (WordCandidate) -> Boolean = KEEP,
        trace: Boolean = false,
        key: (WordCandidate) -> Float,
    ): List<WordCandidate> {
        val sorted = all.filter { it !== lead }.sortedByDescending(key)
        val holding = sorted.filter { !it.tail }.take(held)
        val first = holding.take(holding.indexOfLast(fits) + 1)
        // A released place goes to a tail word that fits far better, never to one that fits about as badly.
        val released = holding.drop(first.size)
        val front = if (released.isEmpty()) {
            first
        } else {
            val mixed = (released + sorted.filter { it.tail && PASSES(it) }).sortedByDescending(key)
            first + mixed.take(mixed.indexOfLast { !it.tail } + 1)
        }
        val rest = if (front.isEmpty()) sorted else front + sorted.filter { c -> front.none { it === c } }
        val out = ArrayList<WordCandidate>(rest.size + 1)
        out.add(lead)
        for ((i, c) in rest.withIndex()) if (i < KineticaConstants.TOP_K - 1 || !c.tail) out.add(c)
        if (trace && first.size < holding.size) {
            val page = out.take(held + 1).filter { it.tail }
            if (page.isNotEmpty()) {
                DecodeTrace.log { "tail hold cut held=${holding.size} kept=${first.size} tail=${page.joinToString(",") { it.word }}" }
            }
        }
        return out
    }

    /**
     * The composer's [join]: [m] is the lists' merge, its lead and what may commit decided as before.
     * Tails join its rest ([window], [held] places for the lists first) by score times [weight] (the flow
     * weights under equal footing). With no
     * list word to commit, a word typed out that only a tail holds leads, and a delimiter writes it in the
     * tail's spelling. With nothing from any list the tails rank alone: a stroke's head may commit, a tapped
     * buffer keeps its letters, a rescue-only head is pick-only as a list's.
     */
    fun joinMerged(
        m: WordComposer.Merged,
        tails: List<WordCandidate>,
        literal: String,
        listHolds: (String) -> Boolean,
        weight: (WordCandidate) -> Float,
        held: Int,
    ): WordComposer.Merged {
        val listed = m.candidates.mapTo(HashSet()) { it.word.lowercase() }
        val seen = HashSet<String>()
        val extra = tails.filter { it.word.lowercase() !in listed }
            .sortedByDescending { it.score * weight(it) }
            .filter { seen.add(it.word.lowercase()) }
        if (extra.isEmpty()) return m
        val tapped = tappedTailWord(extra, literal, listHolds, m.tentative)
        if (m.candidates.isEmpty()) {
            val ranked = (listOfNotNull(tapped) + extra.filter { it !== tapped }).take(KineticaConstants.TOP_K)
            if (tapped != null) return WordComposer.Merged(ranked, tapped, m.foreignKept, "tail-typed")
            val tentative = if (literal.isEmpty()) ranked.first() else null
            return rescueHeld(WordComposer.Merged(ranked, tentative, m.foreignKept, "tail-only"))
        }
        val lead = tapped ?: m.candidates.first()
        return m.copy(
            candidates = window(lead, m.candidates + extra, held, holdsIfFit(literal, lead), trace = true) { it.score * weight(it) },
            tentative = tapped ?: m.tentative,
            reason = if (tapped != null) "tail-typed" else m.reason,
        )
    }

    /**
     * The tail's reading of [literal] itself, when there is no [listLead] and no list holds its key; null
     * otherwise. Over a list lead it kept 160 of 5 660 captured tapped buffers from their correction, each
     * a slip spelling a junk tail row (`rer` for `ter`, `hl` for `hk`); the lists' 1.5x yield gave back none.
     */
    fun tappedTailWord(
        tail: List<WordCandidate>,
        literal: String,
        listHolds: (String) -> Boolean,
        listLead: WordCandidate?,
    ): WordCandidate? {
        if (literal.isEmpty() || listLead != null || listHolds(literal)) return null
        val key = AccentFolder.fold(literal.lowercase())
        return tail.filter { AccentFolder.fold(it.word.lowercase()) == key }.maxByOrNull { it.score }
    }
}
