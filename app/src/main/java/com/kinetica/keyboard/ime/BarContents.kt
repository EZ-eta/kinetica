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

import android.os.SystemClock
import android.util.Log
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.engine.AccentFolder
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.keys.AutoCapitalization
import com.kinetica.keyboard.keys.WordCase
import com.kinetica.keyboard.ui.BarAdjust
import com.kinetica.keyboard.ui.BarMark
import com.kinetica.keyboard.ui.SuggestionBarView
import com.kinetica.keyboard.ui.WordChips

/**
 * What the suggestion bar shows when it is not the decode's own list: next words, the recent words'
 * columns, the correction strip and its alternatives beside the next words, and a retype's offer.
 * The bar's own gestures land here too: the weight slide, the block, a recent word's swap.
 */
internal class BarContents(private val ime: KineticaIME) {

    /**
     * Tells the bar whether a word is in progress, which suppresses the shortcut row. Called
     * from the paths that move word state, not inferred from which setter ran last: a state
     * machine built from setter side effects breaks when the setters reorder.
     */
    fun updateBarWordPending() {
        ime.suggestionBar?.wordPending =
            ime.wordState.tentativeLength > 0 || ime.composer?.hasPendingWord == true
        refreshPredictions()
    }

    /** The calculator's result on the bar, or null; a pick asks it first ([CommitPath.onSuggestionPicked]). */
    var calcOffer: CalcOffer? = null

    /** What the idle bar is offering as next-word predictions; empty when it offers none. */
    var barPredictions: List<WordPredictor.NextWord> = emptyList()

    /**
     * The first next word the bar last offered, kept past the gesture that clears [barPredictions]:
     * the commit after it says whether it was taken ([passStep]). One commit reads it, then it goes.
     */
    private var nextOffer: NextOffer? = null

    /** [nextOffer] for the commit being learned; cleared, so one offer is judged once. */
    fun takeOffer(): NextOffer? = nextOffer.also { nextOffer = null }

    /** The offer behind [found], and its DEV line's first scores. */
    private fun offered(prev: String, found: List<WordPredictor.NextWord>): String {
        val first = found.first()
        nextOffer = NextOffer(AccentFolder.fold(prev.lowercase()), AccentFolder.fold(first.word.lowercase()), first.language)
        return found.take(3).joinToString(",") { "${it.word}:${"%.2f".format(java.util.Locale.ROOT, it.score)}" }
    }

    /** The last few commits and what each beat, for the recent-words bar. */
    val recentWords = RecentWords(RECENT_WORDS_KEPT)

    // The strip's words as the commit showed them, and whether the bar shows its one alternative
    // beside the next words instead; see showBeside.
    var stripOptions: List<String> = emptyList()
    var besideShown = false

    /**
     * Puts the recent words the editor still holds on the bar, oldest first, or takes them
     * down. The correction strip already shows the newest commit, so that one is left out
     * while it is up.
     */
    fun pushRecent() {
        val bar = ime.suggestionBar ?: return
        pushWordChips(bar)
        val entries = recentWords.entries()
        // With a selection up, the text before the cursor is not what the columns name, and a
        // rewrite would replace the selection too (the reason the strip clears there).
        if (!ime.config.recentColumns || ime.editorState.privateMode || ime.editorState.raw || entries.isEmpty() ||
            ime.selectionLength() != 0
        ) {
            bar.recent = emptyList()
            return
        }
        val before = ime.ich.textBeforeCursor(RECENT_TAIL_CHARS) ?: ""
        val aligned = alignRecent(before, ime.wordState.tentativeLength, entries.map { it.word }, curly = ime.config.apostropheStrokes)
        val skip = if (ime.lastCommit.stripWord != null) 1 else 0
        val cols = ArrayList<SuggestionBarView.RecentColumn>(RECENT_BAR_COLUMNS)
        for (back in skip until minOf(aligned.size, skip + RECENT_BAR_COLUMNS)) {
            val e = entries[entries.size - 1 - back]
            val shown = before.subSequence(before.length - aligned[back], before.length - aligned[back] + e.word.length)
            val alts = notBlocked(sameLanguage(e.alternatives, e.languages, e.word, ime.config.language), ime.residents.blockedSpellings)
            cols.add(
                0,
                SuggestionBarView.RecentColumn(
                    shown.toString(),
                    alts.getOrNull(0)?.let { recentAlternate(shown, it, e.languages) },
                    alts.getOrNull(1)?.let { recentAlternate(shown, it, e.languages) },
                    back,
                    // The counts behind the badges and the slide, each in its own language.
                    listOf(alts.getOrNull(0), e.word, alts.getOrNull(1)).map { w ->
                        if (w == null) 0 else ime.countsFor(e.languages[w.lowercase()] ?: ime.languageOf(w))[ime.lexical(w).lowercase()] ?: 0
                    },
                ),
            )
        }
        bar.recent = cols
    }

    /**
     * The committed words the editor still holds, oldest first, as chips for the word dropdowns,
     * each listing every word it beat, its own language's first. Taken down on the same terms as
     * the columns: a selection, private mode, or nothing committed yet.
     */
    private fun pushWordChips(bar: SuggestionBarView) {
        if (!ime.config.wordDropdowns || ime.editorState.privateMode || ime.editorState.raw ||
            ime.selectionLength() != 0
        ) {
            bar.committedChips = emptyList()
            return
        }
        val before = ime.ich.textBeforeCursor(RECENT_TAIL_CHARS) ?: ""
        var entries = recentWords.entries()
        var aligned = alignRecent(before, ime.wordState.tentativeLength, entries.map { it.word }, curly = ime.config.apostropheStrokes)
        // None of the words kept is where the cursor is: a field opened on text already written,
        // or a cursor moved elsewhere. The words before it are the ones to offer.
        if (aligned.isEmpty()) {
            val after = ime.ich.textAfterCursor(1)
            val found = seedableWords(
                before,
                ime.wordState.tentativeLength,
                RECENT_WORDS_KEPT,
                letterAfter = after != null && after.isNotEmpty() && after[0].isLetter(),
                cut = before.length >= RECENT_TAIL_CHARS,
                curly = ime.config.apostropheStrokes,
                held = ime.reopen::holdsHyphenated,
            )
            if (found.isNotEmpty()) {
                DecodeTrace.log { "  recent seeded n=${found.size}" }
                recentWords.seedFromText(found)
                entries = recentWords.entries()
                fillSeededAlternatives(entries)
                aligned = alignRecent(before, ime.wordState.tentativeLength, entries.map { it.word }, curly = ime.config.apostropheStrokes)
            }
        }
        if (entries.isEmpty()) {
            bar.committedChips = emptyList()
            return
        }
        val chips = ArrayList<WordChips.Slot>(aligned.size)
        for (back in 0 until minOf(aligned.size, WordChips.MAX)) {
            val e = entries[entries.size - 1 - back]
            val start = before.length - aligned[back]
            val shown = before.subSequence(start, start + e.word.length)
            val alts = notBlocked(ownLanguageFirst(e.alternatives, e.languages, e.word, ime.config.language), ime.residents.blockedSpellings)
            chips.add(0, WordChips.committed(shown.toString(), alts.map { recentAlternate(shown, it, e.languages) }, back))
        }
        bar.committedChips = chips
    }

    /**
     * Words found already in the field carry no record of what else they could have been, so
     * each is decoded as taps on its own keys, as a word tapped inside is, and the words that
     * spelling also reads as become its alternatives. The chips come back up once they are in,
     * for the entries still kept.
     */
    private fun fillSeededAlternatives(seeded: List<RecentWords.Entry>) {
        if (ime.config.peckMode) return
        val p = ime.residents.predictor ?: return
        val g = ime.currentGeometry ?: return
        val now = SystemClock.uptimeMillis()
        val jobs = seeded.mapIndexedNotNull { i, e ->
            val taps = tapAnchors(e.word, g, now) ?: return@mapIndexedNotNull null
            Triple(e, taps, seeded.subList(maxOf(0, i - 2), i).map { ime.lexical(it.word) })
        }
        if (jobs.isEmpty()) return
        ime.onDecodeThread({
            // Muted: these are no gesture's decode, and the corpus tools read every block as one.
            DecodeTrace.quiet { jobs.map { (e, taps, context) -> e to p.decode(taps, context).map { it.word } } }
        }) { results ->
            var filled = false
            for ((e, words) in results) if (recentWords.fillAlternatives(e, words.map { spelledLike(e.word, it) })) filled = true
            DecodeTrace.log { "  recent seeded alternatives filled=$filled" }
            if (filled) pushRecent()
        }
    }

    /** A recent word's alternative as its column shows it: cased like the word, then the pronoun rule. */
    private fun recentAlternate(written: CharSequence, alt: String, languages: Map<String, String>): String {
        val cased = ime.lexical(matchCase(written, alt))
        val shown = AutoCapitalization.forWord(cased, ime.pronounLanguage(), languages[alt.lowercase()] ?: ime.config.language, ime.config.capitalizeI)
        return spelledLike(alt, shown)
    }

    /** [word] with the apostrophe [written] has ([withApostropheOf]), with the apostrophe in strokes on. */
    private fun spelledLike(written: CharSequence, word: String): String =
        if (ime.config.apostropheStrokes) withApostropheOf(written, word) else word

    /**
     * Swaps a recent word for one it beat, where the editor still holds it: the text from the
     * word to the cursor is rewritten with the word replaced, as a correction pick rewrites the
     * last one. The word in progress, if any, is part of that tail and comes back unchanged.
     */
    fun onRecentPicked(back: Int, word: String) {
        if (ime.selectionLength() != 0) {
            pushRecent()
            return
        }
        val entries = recentWords.entries()
        val before = ime.ich.textBeforeCursor(RECENT_TAIL_CHARS) ?: ""
        val aligned = alignRecent(before, ime.wordState.tentativeLength, entries.map { it.word }, curly = ime.config.apostropheStrokes)
        if (back !in aligned.indices) {
            DecodeTrace.log { "  recent refused back=$back" }
            pushRecent()
            return
        }
        val entry = entries[entries.size - 1 - back]
        val span = aligned[back]
        val start = before.length - span
        val replacement = matchCase(before.subSequence(start, start + entry.word.length), word)
        val rewritten = recentRewrite(before, span, entry.word.length, replacement)
        ime.commitHistory.replaced(ime.cursorExpected() - span, entry.word, replacement)
        ime.forgetCommitMarks()
        ime.ich.replaceBeforeCursor(span, rewritten)
        ime.expectAfter(span, rewritten.length, rewritesWord = true)
        // The swap is the user's correction, so the weight moves as a correction pick's does,
        // and the pairs with its neighbours move with it. The old word goes back where it was
        // filed, at any depth; the entry keeps the new word's filing for the next swap.
        val lang = ime.filedLanguage(replacement, entry.languages[word.lowercase()] ?: ime.languageOf(replacement))
        val oldLang = swapTakeBackLanguage(entry, ime.languageOf(entry.word))
        recentWords.onReplaced(back, replacement, lang)
        if (back == 0) ime.lastCommit.onReplaced(replacement)
        ime.composer?.replaceCommit(back, ime.lexical(entry.word).lowercase(), ime.lexical(replacement).lowercase())
        DecodeTrace.log { "  recent pick back=$back old=${entry.word} new=$replacement from=$oldLang to=$lang" }
        ime.learner.learnWord(replacement, lang = lang)
        if (!entry.word.equals(replacement, ignoreCase = true)) ime.learner.unlearnWord(entry.word, filed = oldLang)
        // A neighbour counts only across whitespace: `end. Next` is no pair, as learnPair agrees.
        val prev = if (back + 1 < aligned.size) {
            val p = entries[entries.size - 2 - back].word
            val gap = before.subSequence(before.length - aligned[back + 1] + p.length, start)
            p.takeIf { gap.isNotEmpty() && gap.all { it == ' ' } }
        } else {
            null
        }
        val next = if (back >= 1) {
            val nextStart = before.length - aligned[back - 1]
            val gap = before.subSequence(start + entry.word.length, nextStart)
            entries[entries.size - back].word.takeIf { gap.isNotEmpty() && gap.all { it == ' ' } }
        } else {
            null
        }
        // The pairs taken back were learned with the old word, in its language.
        for (m in recentPairMoves(prev, entry.word, replacement, next)) {
            ime.learner.adjustPair(m.prev, m.word, pairMoveLanguage(m, oldLang, lang), m.delta)
        }
        pushRecent()
    }

    /**
     * A chip menu's case row: [word], one of the chip's list, written in [want] in place of the
     * word [back] commits before the newest. Another word is swapped in first, as a pick from the
     * list would be, and then re-cased.
     */
    fun onRecentCased(back: Int, word: String, want: WordCase) {
        val entries = recentWords.entries()
        val entry = entries.getOrNull(entries.size - 1 - back) ?: return pushRecent()
        if (!entry.word.equals(word, ignoreCase = true)) onRecentPicked(back, word)
        if (ime.selectionLength() != 0) return pushRecent()
        val now = recentWords.entries()
        val e = now.getOrNull(now.size - 1 - back) ?: return pushRecent()
        val before = ime.ich.textBeforeCursor(RECENT_TAIL_CHARS) ?: ""
        val aligned = alignRecent(before, ime.wordState.tentativeLength, now.map { it.word }, curly = ime.config.apostropheStrokes)
        if (back !in aligned.indices) return pushRecent()
        val span = aligned[back]
        // The word as the editor holds it, which a capital at a sentence start can differ from.
        val start = before.length - span
        val written = before.subSequence(start, start + e.word.length).toString()
        recaseRecent(back, e, span, written, want.applyTo(written), before)
    }

    /**
     * The same word in another case: a cosmetic edit, so nothing is learned, as with shift's
     * re-case. Lowercase says a learned capital is wrong and forgets it.
     */
    private fun recaseRecent(back: Int, entry: RecentWords.Entry, span: Int, written: String, recased: String, before: CharSequence) {
        if (recased != written) {
            val rewritten = recentRewrite(before, span, written.length, recased)
            ime.commitHistory.replaced(ime.cursorExpected() - span, written, recased)
            ime.forgetCommitMarks()
            ime.ich.replaceBeforeCursor(span, rewritten)
            ime.expectAfter(span, rewritten.length, rewritesWord = true)
            recentWords.onReplaced(back, recased, entry.filed)
            if (back == 0) ime.lastCommit.onReplaced(recased)
        }
        if (recased == recased.lowercase()) ime.learner.forgetCase(recased)
        DecodeTrace.log { "  recent recase back=$back old=$written new=$recased" }
        pushRecent()
    }

    /**
     * Takes the word [back] commits before the newest out of the text and parks the cursor where
     * it was, so the next gesture writes it again in its place. The spaces either side stay, so
     * the new word lands between them. The word in progress, and the newest word when none is,
     * go through the retype action instead, which needs no cursor move.
     */
    fun retypeRecent(back: Int) {
        if (ime.selectionLength() != 0) {
            pushRecent()
            return
        }
        val chosen = recentWords.entries().let { it.getOrNull(it.size - 1 - back) }
        // A word in progress is part of the text after the one taken out: settled first, so
        // its letters stay where they are when the cursor leaves them. Settling it commits it,
        // which moves the chosen word one further back.
        ime.commit.finalizePendingWord()
        val now = if (chosen == null) -1 else recentWords.backOf(chosen)
        val entries = recentWords.entries()
        val before = ime.ich.textBeforeCursor(RECENT_TAIL_CHARS) ?: ""
        val aligned = alignRecent(before, ime.wordState.tentativeLength, entries.map { it.word }, curly = ime.config.apostropheStrokes)
        if (now !in aligned.indices) {
            DecodeTrace.log { "  recent retype refused back=$back now=$now" }
            pushRecent()
            return
        }
        val entry = entries[entries.size - 1 - now]
        val span = aligned[now]
        val tail = before.subSequence(before.length - span + entry.word.length, before.length).toString()
        DecodeTrace.log { "  recent retype back=$back now=$now word=${entry.word}" }
        // Taken back as the retype button takes back the word it removes.
        ime.learner.unlearnWord(entry.word, filed = entry.filed)
        ime.forgetCommitMarks()
        ime.ich.replaceBeforeCursor(span, tail)
        ime.expectAfter(span, tail.length)
        val at = (ime.cursorExpected() - tail.length).coerceAtLeast(0)
        // The words before the cursor are no longer the ones recorded.
        recentWords.clear()
        ime.autospace.forget()
        // Not announced to the ledger: the editor reports it as a move, as a tap in the text
        // would be, and the usual handling of a user's move settles the bar and the shift.
        ime.ich.setSelection(at, at)
        pushRecent()
    }

    /**
     * Forgets what the user taught the keyboard about [word], in every language on, without
     * blocking it: a dictionary word stays, at its dictionary weight.
     */
    fun onWordUnlearned(word: String) {
        if (ime.editorState.teachesNothing || word.isEmpty()) return
        val lower = ime.lexical(word).lowercase()
        val langs = (ime.config.enabledLanguages + ime.config.language).distinct()
        for (lang in langs) ime.countsFor(lang).remove(lower)
        ime.learner.forgetCase(word)
        DecodeTrace.log { "  unlearn word=$lower langs=${langs.joinToString(",")}" }
        ime.views.vibrateForKeyPress()
        ime.dbExecutor.execute {
            try {
                val db = KineticaDb.get(ime)
                for (lang in langs) db.userWords().delete(lower, lang)
            } catch (e: RuntimeException) {
                Log.w(KineticaIME.TAG, "could not unlearn $lower", e)
                return@execute
            }
            // Behind the write on the same executor, as for a block.
            ime.mainHandler.post { ime.loadDictionaryAsync() }
        }
        pushSuggestions()
    }

    /**
     * Fills the idle bar with what usually follows the word before the cursor, or takes the
     * predictions down once the bar is not idle. A word in progress, its candidates, the
     * correction strip and a kept bar all come first, in that order.
     */
    fun refreshPredictions() {
        // An offer of expansion targets lasts while the bar shows it, not until a pick.
        ime.expansions.choice?.let { if (ime.suggestionBar?.showsWords(it.shown) != true) ime.expansions.choice = null }
        pushRecent()
        val bar = ime.suggestionBar ?: return
        val quiet = ime.wordState.lastCandidates.isEmpty() && ime.lastCommit.stripWord == null && ime.wordState.keptBar == null &&
            ime.expansions.choice == null
        // A raw field is offered nothing: a pick rewrites, and such a field takes no rewrite.
        val idle = quiet && ime.config.nextWord && !ime.editorState.privateMode && !ime.editorState.raw &&
            ime.wordState.tentativeLength == 0 &&
            ime.composer?.hasPendingWord != true
        if (offerCalc(bar, quiet)) return
        if (!idle) {
            if (showBeside(bar)) return
            if (barPredictions.isNotEmpty()) {
                barPredictions = emptyList()
                if (quiet) bar.clearSuggestions()
            }
            if (quiet) offerKeptEmoji()
            return
        }
        val prev = previousWordForPrediction(ime.ich.textBeforeCursor(PREDICT_TAIL_CHARS), ime.config.apostropheStrokes, ime.reopen::holdsHyphenated)
        val found = if (prev == null) emptyList() else predictNext(prev).filter { it.word.lowercase() !in ime.residents.blockedSpellings }
        // The pronoun's own capital, which a prediction never went through displayWord for.
        val shown = found.map { AutoCapitalization.forWord(it.word, ime.pronounLanguage(), it.language.ifEmpty { ime.config.language }, ime.config.capitalizeI) }
        // Against what the bar shows now: it can be cleared behind these predictions' back.
        if (found.isNotEmpty() && bar.showsWords(shown)) {
            barPredictions = found
            // Still on screen: the offer stands for the next commit, a refresh or not.
            if (prev != null) offered(prev, found)
            offerKeptEmoji()
            return
        }
        barPredictions = found
        if (found.isEmpty()) {
            bar.clearSuggestions()
            offerKeptEmoji()
            return
        }
        ime.wordState.candidateLanguages = found.filter { it.language.isNotEmpty() }
            .associate { it.word.lowercase() to it.language }
        bar.setSuggestions(shown.map { barSuggestion(it) })
        offerKeptEmoji()
        val top = offered(prev ?: return, found)
        DecodeTrace.log { "  predict next prev=$prev n=${found.size} first=${found.first().word} top=$top" }
    }

    /**
     * A sum before the cursor puts its result up alone, ahead of the next words, which follow no
     * word there. True when it did. An offer that ends takes its zone down and leaves the bar to
     * the rest of the refresh. The next-word switch does not gate it.
     */
    private fun offerCalc(bar: SuggestionBarView, quiet: Boolean): Boolean {
        val can = quiet && ime.wordState.tentativeLength == 0 && ime.composer?.hasPendingWord != true
        val offer = if (can) readCalc() else null
        val shown = calcOffer
        if (offer == null) {
            if (shown != null) {
                calcOffer = null
                if (bar.showsWords(listOf(shown.text))) bar.clearSuggestions()
            }
            return false
        }
        barPredictions = emptyList()
        if (offer != shown || !bar.showsWords(listOf(offer.text))) {
            bar.setSuggestions(listOf(calcSuggestion(offer)))
            DecodeTrace.log { "  bar calc span=${offer.span} result=${offer.text} approx=${!offer.exact}" }
        }
        calcOffer = offer
        return true
    }

    /**
     * The calculator's offer for the text before the cursor now, in the chosen number format; none where
     * [calcOffered] refuses. The pick reads it again, so a selection made under an offer refuses it too.
     */
    fun readCalc(): CalcOffer? {
        if (!calcOffered(ime.config.barCalculator, ime.editorState.privateMode, ime.editorState.raw, ime.selectionLength())) return null
        val before = ime.ich.textBeforeCursor(CALC_TAIL_CHARS) ?: return null
        return Calculator.offer(before, ime.config.calcFormat)
    }

    private fun calcSuggestion(offer: CalcOffer) =
        SuggestionBarView.Suggestion(offer.text, tier = 0, mark = if (offer.exact) BarMark.RESULT else BarMark.ROUNDED)

    /**
     * The strip's first alternatives beside the next words, after a commit: up after every commit
     * with an alternative, the strip kept the next words off the bar. False, and the bar left as
     * it is, when [showsBeside] refuses, so the strip stays.
     */
    private fun showBeside(bar: SuggestionBarView): Boolean {
        val stripWord = ime.lastCommit.stripWord ?: return false
        if (ime.wordState.lastCandidates.isNotEmpty() || ime.wordState.keptBar != null || ime.expansions.choice != null) return false
        if (ime.editorState.privateMode || ime.editorState.raw || ime.wordState.tentativeLength > 0 ||
            ime.composer?.hasPendingWord == true
        ) {
            return false
        }
        val zones = ime.lastCommit.besideWords(ime.config.nextWordBesideCount)
        val prev = previousWordForPrediction(ime.ich.textBeforeCursor(PREDICT_TAIL_CHARS), ime.config.apostropheStrokes, ime.reopen::holdsHyphenated)
        val found = if (prev == null || zones.isEmpty()) {
            emptyList()
        } else {
            predictNext(prev).filter { p ->
                p.word.lowercase() !in ime.residents.blockedSpellings && zones.none { it.equals(p.word, ignoreCase = true) }
            }
        }
        if (!showsBeside(true, ime.config.nextWord, ime.config.nextWordBeside, ime.config.recentWords, zones.size, found.isNotEmpty())) {
            // A swap can leave a word nothing follows: the strip comes back, picked word chosen.
            if (besideShown) {
                besideShown = false
                barPredictions = emptyList()
                bar.showCorrection(stripOptions.map { barSuggestion(it) }, stripOptions.indexOf(stripWord).coerceAtLeast(0))
                offerStripEmoji()
            }
            return false
        }
        val shown = found.map { AutoCapitalization.forWord(it.word, ime.pronounLanguage(), it.language.ifEmpty { ime.config.language }, ime.config.capitalizeI) }
        barPredictions = found
        besideShown = true
        ime.wordState.candidateLanguages = found.filter { it.language.isNotEmpty() }
            .associate { it.word.lowercase() to it.language }
        bar.showCorrectionBeside(zones.map { barSuggestion(it) }, shown.map { barSuggestion(it) })
        offerStripEmoji()
        val top = prev?.let { offered(it, found) }
        DecodeTrace.log {
            "  predict next beside=${zones.joinToString("|")} prev=$prev n=${found.size} first=${found.first().word} top=$top"
        }
        return true
    }

    /**
     * Both resident languages, strongest first. A learned pair only counts where the field
     * allows learning at all, so an app that asks not to be learned from never sees one.
     */
    private fun predictNext(prev: String): List<WordPredictor.NextWord> {
        val personal = !ime.editorState.teachesNothing
        val two = mergeNextWords(
            ime.residents.predictor?.nextWords(prev, KineticaConstants.TOP_K, personal).orEmpty(),
            ime.residents.secondaryPredictor?.nextWords(prev, KineticaConstants.TOP_K, personal).orEmpty(),
            KineticaConstants.TOP_K,
        )
        val third = ime.residents.extraPredictor ?: return two
        return mergeNextWords(two, third.nextWords(prev, KineticaConstants.TOP_K, personal), KineticaConstants.TOP_K)
    }

    /** Current candidates -> suggestion bar, with personal-weight badges. */
    fun pushSuggestions() {
        // The all-tap literal rides along as a last zone, the one-tap way to commit an
        // out-of-dictionary word verbatim (as commitWordInternal does in correction mode). A
        // pick goes through onSuggestionPicked, which bypasses finalizePendingWord, so
        // autocorrect never touches it.
        // The literal is rebuilt from folded key codes, so it would offer "matador" for a
        // typed "matadór". When the two agree up to folding, what the user typed wins.
        val typed = when {
            ime.composer?.hasSwipeToken() == true -> ""
            ime.wordState.tentativeLength > 0 &&
                writtenAsTyped(ime.wordState.tentativeWord, ime.wordState.lastLiteral) -> ime.wordState.tentativeWord
            else -> ime.displayWord(ime.wordState.lastLiteral)
        }
        val literal = literalZone(
            typed,
            autocorrects = ime.config.autocorrectConfidence != null,
            leavesAccentsOff = ime.residents.predictor?.leavesAccentsOff(ime.lexical(typed)) == true,
            blocked = ime.lexical(typed).lowercase() in ime.residents.blockedSpellings,
        )
        val decoded = ime.wordState.lastCandidates.map { ime.displayWord(it.word) }
        val spaceBold = ime.config.barSpaceBold
        val words = suggestionZoneWords(
            notBlocked(midWordWords(decoded, ime.wordState.midWordHistory, ime.wordState.midWordOffer), ime.residents.blockedSpellings),
            literal,
            literalSecond = spaceBold,
        )
        val bold = if (spaceBold) boldIndex(words, spaceWord()) else 0
        ime.suggestionBar?.setSuggestions(words.map { barSuggestion(it) }, bold)
        updateBarWordPending()
        // After the words are up, so the lift-to-bar time does not count it.
        val ws = ime.wordState
        offerEmoji(emojiWordInHand(words.firstOrNull(), ws.midWordOffer != null || ime.expansions.choice != null || ws.keptBar != null))
    }

    /** The strip's emoji: for the word the last commit wrote, while the strip is up. */
    fun offerStripEmoji() = offerEmoji(ime.lastCommit.stripWord)

    /**
     * The last commit's emoji on the idle bar, under Emoji for the word ([offerEmoji] asks it).
     * Autospace and a swipe commit the word before its cells are read, so they are kept after it.
     * Called after the next words are up; with nothing to keep the bar is left as it is. Where no
     * emoji are offered it ends before the editor is read: every refresh of the bar passes here.
     */
    private fun offerKeptEmoji() {
        if (!emojiOffers() && ime.suggestionBar?.emoji.isNullOrEmpty()) return
        val inHand = ime.wordState.tentativeLength > 0 || ime.composer?.hasPendingWord == true
        if (inHand) return
        val word = ime.lastCommit.retypeWord
        val before = word?.let { ime.ich.textBeforeCursor(it.length + KineticaIME.COMMIT_TAIL_CHARS) }
        // Null clears the cells: a kept word no longer last before the cursor offers nothing.
        offerEmoji(keptEmojiWord(word, false, before), kept = true)
    }

    private fun emojiOffers(): Boolean =
        emojiOffered(ime.config.barEmoji, ime.editorState.privateMode, ime.editorState.raw, ime.emojiSearch.active)

    /** Emoji cells for [word] after the bar's words ([BarEmoji]); none clears them. */
    private fun offerEmoji(word: String?, kept: Boolean = false) {
        val bar = ime.suggestionBar ?: return
        val cells = ime.barEmoji.offer(word?.let(ime::lexical), emojiOffers())
        // A refresh offers the kept cells again: the line marks cells going up, not every refresh.
        val changed = cells != bar.emoji
        bar.emoji = cells
        if (changed && cells.isNotEmpty()) DecodeTrace.log { "  bar emoji word=$word n=${cells.size}${if (kept) " kept" else ""}" }
    }

    /**
     * What a space would write now, or null for nothing: [CommitPath.finalizePendingWord]'s choice,
     * read before it. A swipe's lead is not on screen yet when the bar is filled.
     */
    private fun spaceWord(): String? {
        val ws = ime.wordState
        if (ws.midWordOffer != null || ime.composer?.hasPendingWord != true) return null
        val p = ime.residents.predictor
        val threshold = ime.config.autocorrectConfidence
        return spaceCommitWord(
            tentative = ws.tentativeWord,
            swipeLead = ws.lastTentative?.let { ime.displayWord(it.word) },
            hasSwipe = ime.composer?.hasSwipeToken() == true,
            literal = ws.lastLiteral,
            privateMode = ime.editorState.privateMode,
            addressField = ime.editorState.addressField,
            selection = ime.selectionLength(),
            asWritten = keepsAsWritten(ws.reloadedWord, ws.tentativeWord),
        ) {
            if (p == null || threshold == null) null
            else p.tapAutocorrect(ws.lastLiteral, ws.lastTentative, threshold, ws.lastLiteralScore)?.let { ime.displayWord(it.word) }
        }
    }

    fun barSuggestion(display: String): SuggestionBarView.Suggestion {
        val count = ime.countsFor(ime.languageOf(display))[ime.lexical(display).lowercase()] ?: 0
        return SuggestionBarView.Suggestion(
            display,
            tier = KineticaConstants.personalTier(count),
            count = count,
            mark = if (ime.config.barWordMarks) markOf(display) else BarMark.NONE,
        )
    }

    /** [display]'s mark, read across every resident list; none before any list is loaded. */
    private fun markOf(display: String): BarMark {
        val langs = ime.residentLanguages()
        val lexicons = langs.mapNotNull { ime.predictorFor(it) }
        if (lexicons.isEmpty()) return BarMark.NONE
        val spelled = ime.lexical(display)
        val w = spelled.lowercase()
        return wordMark(
            inList = lexicons.any { it.holdsListSpelling(spelled) },
            // A learned-only spelling is in the trie but not the list; a count below the merge floor
            // is in the counts only.
            personal = langs.any { (ime.countsFor(it)[w] ?: 0) > 0 } || lexicons.any { it.holdsSpelling(spelled) },
            learnable = learnable(w),
            teachesNothing = ime.editorState.teachesNothing,
            blocked = w in ime.residents.blockedSpellings,
        )
    }

    /**
     * True while the bar shows expansion targets: they are not dictionary words, so the weight
     * slide and the block have nothing to act on there.
     */
    fun expansionsOnBar(): Boolean =
        ime.expansions.choice?.let { ime.suggestionBar?.showsWords(it.shown) == true } == true

    /**
     * The weight slide travelled past the bottom of its scale: block [word].
     *
     * - One row per enabled language: a word held by two dictionaries otherwise came back
     *   from the other. The table stays per language so blocking a
     *   junk English name keeps a real Italian word spelled the same.
     * - The user_words row goes too, or it would restore the weight on an unblock.
     * - Gated on [EditorState.teachesNothing] like every learning path: a word written to the
     *   database from a password field is a disclosure.
     */
    fun onSuggestionBlocked(word: String, source: BarAdjust.BlockSource) {
        if (ime.editorState.teachesNothing || word.isEmpty()) return
        if (expansionsOnBar()) {
            DecodeTrace.log { "  weight refused word=$word src=expansion" }
            return
        }
        val lower = ime.lexical(word).lowercase()
        val langs = (ime.config.enabledLanguages + ime.config.language).distinct()
        val now = System.currentTimeMillis()
        // Drop it from the live count maps now, so the badge and any personal boost stop
        // before the trie is rebuilt. Only resident languages have a live map.
        for (lang in langs) ime.countsFor(lang).remove(lower)
        ime.residents.blockedSpellings = ime.residents.blockedSpellings + lower
        ime.wordState.lastCandidates = ime.wordState.lastCandidates.filterNot { it.word.lowercase() == lower }
        DecodeTrace.log { "  block word=$lower langs=${langs.joinToString(",")}" }
        ime.views.vibrateForKeyPress()
        ime.dbExecutor.execute {
            try {
                val db = KineticaDb.get(ime)
                for (lang in langs) {
                    db.blockedWords().block(lower, lang, now)
                    db.userWords().delete(lower, lang)
                }
            } catch (e: RuntimeException) {
                Log.w(KineticaIME.TAG, "could not block $lower", e)
                return@execute
            }
            // Queued behind the write on the same executor: a reload that overtakes
            // its write rebuilds the trie from stale rows and the word comes back.
            ime.mainHandler.post { ime.loadDictionaryAsync() }
        }
        if (ime.config.deleteOnBlock && deleteBlockedWord(word, source)) return
        pushSuggestions()
    }

    /**
     * Takes a just-blocked [word] out of the text when it is the word at the cursor: the word
     * just committed, held on its chip or the newest recent column, or the word in progress,
     * held on a live zone. The bar then offers the gesture's other readings. Anything else is
     * blocked and left where it is. True when the text was changed.
     */
    private fun deleteBlockedWord(word: String, source: BarAdjust.BlockSource): Boolean {
        val after = ime.ich.textAfterCursor(1)
        val committed = ime.lastCommit.retypeWord
        val read = if (committed == null) "" else ime.ich.textBeforeCursor(committed.length + KineticaIME.COMMIT_TAIL_CHARS) ?: ""
        val committedSpan = if (committed == null) -1 else commitSpan(read, committed, KineticaIME.COMMIT_TAIL_CHARS)
        val tailIsSpace = committed != null && committedSpan >= committed.length &&
            read.takeLast(committedSpan - committed.length).all { it == ' ' }
        val what = blockDelete(
            source = source,
            word = word,
            tentativeWord = ime.wordState.tentativeWord.takeIf { ime.wordState.tentativeLength > 0 },
            otherPending = (ime.wordState.tentativeLength == 0 && ime.composer?.hasPendingWord == true) ||
                ime.wordState.midWordOffer != null || ime.wordState.keptBar != null,
            selected = ime.selectionLength() > 0,
            letterAfter = after != null && after.isNotEmpty() && after[0].isLetter(),
            committed = committed,
            committedSpan = committedSpan,
            tailIsSpace = tailIsSpace,
        )
        DecodeTrace.log { "  block delete word=$word src=${source.name.lowercase()} -> ${what.name.lowercase()}" }
        when (what) {
            BlockDelete.NONE -> return false
            BlockDelete.COMMIT -> {
                ime.autospace.cancel()
                val offer = notBlocked(ime.lastCommit.offerAfterRetype(committed!!, KineticaConstants.TOP_K), ime.residents.blockedSpellings)
                val languages = ime.lastCommit.languages
                ime.learner.unlearnLastPair()
                ime.forgetCommitMarks()
                ime.ich.deleteBeforeCursor(committedSpan)
                ime.expectAfter(committedSpan, 0)
                recentWords.dropNewest()
                ime.commit.abandonWord()
                ime.autospace.forget()
                ime.updateAutoShift()
                if (offer.isNotEmpty() && !ime.editorState.privateMode) showRetypeOffer(offer, languages) else refreshPredictions()
            }
            BlockDelete.TENTATIVE -> {
                // Cancelled first: a stale timeout left armed would clear the offer below.
                ime.autospace.cancel()
                val offer = notBlocked(ime.wordState.lastCandidates.map { ime.displayWord(it.word) }, ime.residents.blockedSpellings).distinct()
                val languages = ime.wordState.candidateLanguages
                val span = ime.wordState.tentativeLength
                ime.ich.deleteBeforeCursor(span)
                ime.expectAfter(span, 0)
                ime.commit.abandonWord()
                ime.autospace.forget()
                ime.updateAutoShift()
                if (offer.isNotEmpty() && !ime.editorState.privateMode) showRetypeOffer(offer, languages) else refreshPredictions()
            }
        }
        return true
    }

    /** Long-press weight adjustment from the bar: signed, scaled by config. */
    fun onSuggestionReinforced(word: String, delta: Int) {
        val field = ime.editorState
        if (delta == 0 || !weightSlideLearns(field.teachesNothing, field.privateMode, ime.config.privateWeightSlide)) return
        if (expansionsOnBar()) {
            DecodeTrace.log { "  weight refused word=$word src=expansion" }
            return
        }
        // A recent word learns in the language it was decoded in, as its swap does.
        val lang = recentWords.languageOf(word) ?: ime.languageOf(word)
        DecodeTrace.log { "  weight slide word=$word delta=$delta lang=$lang private=${field.teachesNothing}" }
        ime.learner.learnWord(word, delta, lang, slide = true)
        ime.views.vibrateForKeyPress()
        // Redraw so the adjusted badge appears under the finger, on the columns too.
        pushSuggestions()
        pushRecent()
    }

    /**
     * The rejected gesture's other candidates, left on the bar as a kept bar: a pick
     * inserts at the cursor once the editor is proved unchanged, and is learned into the
     * language it came from. Any gesture or tap replaces it, as a kept bar always has.
     */
    fun showRetypeOffer(words: List<String>, languages: Map<String, String>) {
        val tail = ime.ich.textBeforeCursor(CommitPath.KEPT_BAR_TAIL_CHARS)?.toString() ?: return
        ime.wordState.keptBar = KeptBar("", tail)
        ime.wordState.candidateLanguages = languages
        ime.suggestionBar?.setSuggestions(words.map { barSuggestion(it) })
        updateBarWordPending()
        DecodeTrace.log { "  retype offer n=${words.size} first=${words.first()}" }
    }

    fun clearCorrection() {
        val stripUp = ime.lastCommit.stripWord != null
        ime.lastCommit.clear()
        besideShown = false
        if (stripUp) ime.suggestionBar?.clearCorrection()
    }

    companion object {
        /** Commits the recent-words bar remembers: one more than it shows, for the strip's. */
        const val RECENT_WORDS_KEPT = 3

        /** Recent-word columns on the bar; two leave three fifths of it to the live words. */
        const val RECENT_BAR_COLUMNS = 2

        /** Editor text read to find the recent words again: three long words and their gaps. */
        const val RECENT_TAIL_CHARS = 96

        /** Editor text read to find the word a prediction follows: one long word and its space. */
        const val PREDICT_TAIL_CHARS = 48

        /** More than a sum can hold, so a longer run is seen whole and refused, never cut to fit. */
        const val CALC_TAIL_CHARS = Calculator.MAX_CHARS + 8
    }
}
