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

import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.keys.AutoCapitalization
import com.kinetica.keyboard.settings.LanguageMode
import kotlin.math.roundToInt

/**
 * How a word ends: finalized at a delimiter with the tap autocorrect, committed with its correction
 * strip, recent column and lesson, picked from the bar, or abandoned. Each commit also feeds the
 * spacebar's speed and, with no primary language, the language momentum.
 */
internal class CommitPath(private val ime: KineticaIME) {

    /** The spacebar's words per minute (TypingSpeed), and the touch span of the word in hand. */
    private val typingSpeed = TypingSpeed()
    private var wordStartMs = -1L
    private var wordEndMs = -1L
    private val speedHideRunnable = Runnable { ime.keyboardView?.speedLabel = null }

    /** A gesture of the word in hand: its touch span counts toward the word's speed. */
    fun noteTouch(token: InputToken) {
        if (wordStartMs < 0) wordStartMs = token.tStart
        wordEndMs = token.tEnd
    }

    /**
     * Called before any delimiter. Applies tap autocorrect when the literal
     * word is unknown and the best candidate is geometrically confident.
     * [enter] names the Enter that ends the word, if any, for the setting ([enterMayCorrect]).
     * Returns true when a pending word was committed.
     */
    fun finalizePendingWord(enter: EnterKind = EnterKind.NONE): Boolean {
        // The offer's seeded word is not a word in progress and must never be committed.
        if (ime.wordState.midWordOffer != null) {
            abandonWord()
            return false
        }
        val comp = ime.composer ?: run {
            abandonWord()
            return false
        }
        if (!comp.hasPendingWord) {
            // A delimiter says the user has moved on from a kept bar's words.
            if (ime.wordState.keptBar != null) abandonWord()
            return false
        }
        ime.provisional.settle()

        var finalWord = ime.wordState.tentativeWord
        val p = ime.residents.predictor
        val threshold = ime.config.autocorrectConfidence
        val asWritten = keepsAsWritten(ime.wordState.reloadedWord, ime.wordState.tentativeWord)
        if (asWritten) DecodeTrace.log { "  reloaded word kept as written" }
        val selection = ime.selectionLength()
        val rewrites = commitMayRewrite(ime.editorState.addressField, selection)
        if (!rewrites) DecodeTrace.log { "  commit as written address=${ime.editorState.addressField} sel=$selection" }
        val enterAllows = enterMayCorrect(ime.config.enterCorrects, enter)
        if (!enterAllows && !comp.hasSwipeToken()) {
            DecodeTrace.log { "  commit as written reason=enter-${enter.name.lowercase()} choice=${ime.config.enterCorrects.value}" }
        }
        if (p != null && !asWritten &&
            tapCommitMayCorrect(
                comp.hasSwipeToken(), ime.wordState.lastLiteral, ime.editorState.privateMode,
                ime.editorState.addressField, selection, enterAllows,
            )
        ) {
            val target = if (threshold != null) {
                p.tapAutocorrect(
                    ime.wordState.lastLiteral, ime.wordState.lastTentative, threshold, ime.wordState.lastLiteralScore,
                )
            } else {
                null
            }
            if (target != null) {
                val display = ime.displayWord(target.word)
                val typed = ime.wordState.tentativeWord
                ime.replaceTentative(display)
                finalWord = display
                ime.backspace.autocorrectUndo = AutocorrectUndo(typed, display, ime.cursorExpected())
            } else if (threshold != null && !ime.editorState.addressField) {
                // A learned capital, as autocorrect gives a German noun its own: the letters
                // spell a word, so autocorrect leaves them, and the capital is the user's.
                val capitalLang = ime.languageOf(finalWord)
                val spelled = ime.lexical(finalWord)
                learnedCapital(
                    spelled,
                    ime.casesFor(capitalLang)[spelled.lowercase()],
                    chosen = ime.wordState.caseChosen,
                    listWord = ime.predictorFor(capitalLang)?.listHoldsLowercase(spelled.lowercase()) == true,
                )?.let(ime.wordState::written)?.let { capital ->
                    val typed = ime.wordState.tentativeWord
                    ime.replaceTentative(capital)
                    finalWord = capital
                    ime.backspace.autocorrectUndo = AutocorrectUndo(typed, capital, ime.cursorExpected())
                    DecodeTrace.log { "  learned capital typed=$typed -> $capital" }
                }
            }
        }
        // English's lone "i". Nothing upstream can reach it: letters are
        // committed one at a time before there is a word to look at, so the
        // shift state is positional only, and autocorrect never rewrites a word
        // the dictionary already has. Applies to the tap path here and to
        // decoded words through displayWord. A word the user re-cased keeps its
        // case, `i` too, and so does one in an address or beside a selection.
        val spelled = ime.lexical(finalWord)
        val cased = if (ime.wordState.caseChosen || !rewrites) {
            spelled
        } else {
            AutoCapitalization.forWord(spelled, ime.pronounLanguage(), ime.languageOf(finalWord), ime.config.capitalizeI)
        }
        if (cased != spelled) {
            finalWord = ime.wordState.written(cased)
            ime.replaceTentative(finalWord)
        }
        commitWordInternal(finalWord)
        return true
    }

    /** [picked]: the bar gave the word, so it learns even where letters typed as a slip row would not. */
    private fun commitWordInternal(word: String, picked: Boolean = false) {
        // The buffer's end, for the latency line written once the commit is done.
        val committedNs = if (ime.latency != null) System.nanoTime() else 0L
        // The letters as tapped, read before the commit clears them.
        val literal = ime.wordState.lastLiteral
        // As the lexicons spell it; the editor and the records of what it holds keep [word].
        val spelled = ime.lexical(word)
        recordTypingSpeed(word)
        noteLanguageMomentum(spelled)
        // Correction options, each a tappable zone: the committed word, the other ranked
        // candidates, then the literal tap string (the way back from a wrong autocorrect).
        val options = ArrayList<String>(KineticaConstants.TOP_K + 1)
        options.add(word)
        for (c in ime.wordState.lastCandidates) {
            val d = ime.displayWord(c.word)
            if (!options.contains(d)) options.add(d)
        }
        var typed: String? = null
        if (ime.wordState.lastLiteral.isNotEmpty()) {
            val d = ime.displayWord(ime.wordState.lastLiteral)
            if (!options.contains(d)) options.add(d)
            if (!d.equals(word, ignoreCase = true)) typed = d
        }
        // The word itself stays first; a blocked one among the others is never offered back.
        if (ime.residents.blockedSpellings.isNotEmpty()) {
            options.subList(1, options.size).removeAll { ime.lexical(it).lowercase() in ime.residents.blockedSpellings }
            if (typed?.let(ime::lexical)?.lowercase() in ime.residents.blockedSpellings) typed = null
        }
        val lang = ime.languageOf(word)
        val languages = ime.wordState.candidateLanguages.let { if (ime.config.apostropheStrokes) withCurlyKeys(it) else it }
        val start = ime.cursorExpected() - word.length
        if (word.isNotEmpty()) {
            val alts = options.drop(1).let { o -> if (typed == null) o else listOf(typed) + (o - typed) }
            val langs = languages + (typed?.let { mapOf(it.lowercase() to lang) } ?: emptyMap())
            ime.commitHistory.record(start, word, alts, langs)
        }
        // Read before the candidates go: what the keyboard proposed for these letters, and the
        // text before the word (the editor holds the word, so it is cut off the read).
        val proposed = ime.wordState.lastCandidates.firstOrNull { it.word.equals(spelled, ignoreCase = true) }
        val proposal = proposed?.word
        // A new contraction no letter followed (`hello'`, a closing quote) is its letters alone, as the
        // break before it gave. An elision the decode joined over the apostrophe key is its two words.
        val spoken = openTailDropped(spelled, ime.contractionOpenInHand(word))
        val parts = learnedParts(spoken, proposed?.joinAt ?: -1)
        val textBefore = if (ime.editorState.addressField || ime.editorState.teachesNothing) {
            null
        } else {
            ime.ich.textBeforeCursor(word.length + KineticaIME.CAPS_LOOKBACK_CHARS)?.toString()
                ?.takeIf { it.endsWith(word) }?.dropLast(word.length)
        }
        // Read before the commit clears the buffer: a reloaded word does not lead Follow's filing.
        val seeded = ime.composer?.bufferSeeded == true
        // The taps, for the calibration's check, read before the commit clears them.
        val tapped = if (ime.tapCalibrator.watching) ime.composer?.tokensSnapshot() else null
        ime.composer?.commitWord(spoken.lowercase())
        // The head's pair is read before the context holds the two words.
        val headContext = if (parts.size == 2) ime.composer?.contextSnapshot()?.dropLast(1)?.plus(parts[0].lowercase()) else null
        if (parts.size == 2) {
            ime.composer?.replaceLastContext(parts.map { it.lowercase() })
            DecodeTrace.log { "  apostrophe elision word=$word head=${parts[0]} lang=${ime.languageOf(word)}" }
        }
        ime.wordState.reopenedContext = null
        ime.wordState.tentativeLength = 0
        ime.wordState.tentativeWord = ""
        ime.wordState.apostrophe = '\''
        ime.wordState.riding = null
        ime.wordState.caseChosen = false
        ime.wordState.lastCandidates = emptyList()
        ime.wordState.lastTentative = null
        ime.wordState.keptBar = null
        // The strip outlives the candidate list, so provenance is snapshotted, not cleared:
        // a correction pick is a real commit.
        ime.wordState.correctionLanguages = languages
        ime.wordState.candidateLanguages = emptyMap()
        ime.wordState.lastLiteral = ""
        ime.suggestionBar?.clearSuggestions()
        var lesson: CommitLesson? = null
        if (word.isNotEmpty() && !ime.editorState.teachesNothing) {
            val reopened = ime.wordState.reopenedLesson
            reopened?.let { if (takesBackReopened(it.word, spelled)) ime.learner.takeBack(it) }
            // Every commit (top prediction, tapped correction or manual typing) is one unit of
            // personal evidence, filed to the dictionary the word came from by its per-word
            // provenance. The one commit that learns nothing is a swipe whose full-buffer
            // decode gave no auto-committable word and no guess: the screen then shows a stale
            // partial decode.
            // A reopened commit committed again unchanged stays learned once: backspaced into and
            // retyped, the reload's letters are not the word, so learnsOnCommit alone counts it twice.
            val learns = learnsAtCommit(ime.wordState.swipeDecodeEmpty, ime.wordState.literalGuess) &&
                learnsOnCommit(word, ime.wordState.reloadedWord) && !keepsReopened(reopened?.word, spelled)
            val typedSlip = learns && !learnsTyped(spelled, literal, picked, ime.residents::spellsSlipRow)
            if (typedSlip) DecodeTrace.log { "  learn refused word=$word slip" }
            if (learns && !typedSlip) {
                // An elision's head first, with no lesson of its own: a reload reopens the word after
                // the apostrophe, whose lesson the commit keeps.
                if (parts.size == 2) {
                    val head = parts[0]
                    learnOne(head, proposal?.take(head.length), textBefore, lang, seeded, headContext)
                }
                val last = parts.last()
                val before = if (parts.size == 2) textBefore?.let { it + parts[0] + "'" } else textBefore
                val tailProposal = if (parts.size == 2) proposal?.drop(parts[0].length + 1) else proposal
                lesson = learnOne(last, tailProposal, before, lang, seeded, ime.composer?.contextSnapshot())
            }
        }
        if (word.isNotEmpty()) ime.commitMarks.record(start, spelled, lesson)
        if (word.isNotEmpty()) ime.tapCalibrator.committed(spelled, tapped, lesson != null)
        // Not under the learning guard above, and not the same condition: see
        // showsCorrectionStrip. With recent words or the word dropdowns on, the alternatives are
        // already in the word's column or list, so the strip gives the bar back to next-word
        // predictions.
        val strip = showsCorrectionStrip(word, ime.editorState.offersCorrections, options.size) &&
            !ime.config.recentWords && !ime.config.wordDropdowns
        if (word.isNotEmpty()) ime.lastCommit.onCommit(word, strip, options.drop(1), ime.wordState.correctionLanguages, typed)
        // The letters as typed lead a corrected word's column: the strip's way back from a wrong
        // autocorrect, which the recent column replaces when it is on.
        if (word.isNotEmpty()) {
            val alts = options.drop(1).let { o -> if (typed == null) o else listOf(typed) + (o - typed) }
            ime.barContents.recentWords.onCommit(
                word,
                alts,
                ime.wordState.correctionLanguages + (typed?.let { mapOf(it.lowercase() to lang) } ?: emptyMap()),
                lesson?.lang,
            )
        }
        ime.backspace.target = null
        ime.barContents.besideShown = false
        if (strip) {
            ime.barContents.stripOptions = options.take(KineticaConstants.TOP_K)
            ime.suggestionBar?.showCorrection(ime.barContents.stripOptions.map { ime.barContents.barSuggestion(it) }, selected = 0)
            ime.barContents.offerStripEmoji()
        }
        ime.wordState.swipeDecodeEmpty = false
        ime.wordState.literalGuess = null
        ime.wordState.guessOpen = false
        ime.wordState.reloadedWord = null
        ime.wordState.reopenedLesson = null
        ime.gestureUndo.clear()
        ime.barContents.updateBarWordPending()
        ime.wordEnded(written = word)
        ime.latency?.committed(picked, committedNs)
    }

    /**
     * One word learned and filed from a commit: its count, its case vote and the pair ending in it.
     * [context] is the composer's, the word last: the predecessor is the entry before it.
     */
    private fun learnOne(
        word: String,
        proposal: String?,
        textBefore: String?,
        lang: String,
        seeded: Boolean,
        context: List<String>?,
    ): CommitLesson {
        val filed = ime.filedLanguage(word, lang, seeded)
        val counted = ime.learner.learnWord(word, lang = filed)
        val caseBefore = ime.casesFor(filed)[word.lowercase()]
        val held = heldAsWritten(word, ime.predictorFor(filed)?.holdsExactSpelling(word) == true, caseBefore?.display)
        val vote = caseVote(word, proposal, held, textBefore, caseBefore?.display, filed)
        if (vote.vote == 0 && word.any { it.isUpperCase() }) {
            DecodeTrace.log { "  learn capital none word=$word why=${vote.why} lang=$filed" }
        }
        val voted = ime.learner.voteCase(word, filed, vote)
        ime.learner.lastLearnedWord = word.lowercase()
        ime.learner.lastLearnedWordLang = filed
        ime.notePronounAnchor(word, filed)
        // The pair is learned from the same evidence as the word, under the same guards; lastCommit
        // is emptied on every field change. The context runs on through a line break or a full stop,
        // the text does not: a pair (and a pass) only where the text joins the two words.
        val prev = context?.getOrNull(context.size - 2)
        val joined = prev == null || pairJoins(textBefore, prev)
        if (!joined) DecodeTrace.log { "  learn pair refused prev=$prev word=${word.lowercase()} why=gap" }
        val phrase = if (joined) context else null
        val pair = ime.learner.learnPair(phrase, word, filed)
        // The bar's offer before this word: taken, or passed over for it.
        ime.learner.notePass(phrase, word, ime.barContents.takeOffer())
        return CommitLesson(word.lowercase(), filed, counted, voted, caseBefore, pair)
    }

    fun abandonWord() {
        ime.wordState.keptBar = null
        ime.wordState.midWordOffer = null
        ime.wordState.midWordHistory = null
        wordStartMs = -1L
        ime.expansions.choice = null
        ime.composer?.clear()
        ime.wordState.reloadedWord = null
        ime.wordState.reopenedLesson = null
        ime.gestureUndo.clear()
        ime.wordState.seededWithoutTokens = false
        ime.wordState.tentativeLength = 0
        ime.wordState.tentativeWord = ""
        ime.wordState.apostrophe = '\''
        ime.wordState.riding = null
        ime.wordState.caseChosen = false
        ime.provisional.onLiftShown()
        ime.wordState.lastCandidates = emptyList()
        ime.wordState.lastTentative = null
        ime.wordState.candidateLanguages = emptyMap()
        ime.wordState.lastLiteral = ""
        ime.wordState.swipeDecodeEmpty = false
        ime.wordState.literalGuess = null
        ime.wordState.guessOpen = false
        ime.suggestionBar?.clearSuggestions()
        ime.barContents.clearCorrection()
        ime.barContents.updateBarWordPending()
        ime.wordEnded(beat = false)
        ime.latency?.dropped(System.nanoTime())
    }

    /**
     * Ends the buffer as the stale timeout always has, but leaves its candidates up.
     *
     * A populated bar with nothing auto-committed is merge's `no-native` return: the active
     * language decoded nothing and another did. Those are the words the user is reading, so
     * they stay pickable. The buffer still closes, so the next gesture starts a word,
     * and provenance stays, so a pick is learned into the language it came from.
     */
    fun closeBufferKeepBar() {
        val tail = ime.ich.textBeforeCursor(KEPT_BAR_TAIL_CHARS)?.toString()
        if (tail == null) {
            abandonWord()
            return
        }
        ime.wordState.keptBar = KeptBar(ime.wordState.tentativeWord, tail)
        ime.composer?.clear()
        ime.wordState.reloadedWord = null
        ime.wordState.reopenedLesson = null
        ime.gestureUndo.clear()
        ime.wordState.seededWithoutTokens = false
        ime.wordState.tentativeLength = 0
        ime.wordState.tentativeWord = ""
        ime.wordState.apostrophe = '\''
        ime.wordState.riding = null
        ime.wordState.caseChosen = false
        ime.wordState.lastTentative = null
        ime.wordState.lastLiteral = ""
        ime.wordState.swipeDecodeEmpty = false
        ime.wordState.literalGuess = null
        ime.wordState.guessOpen = false
        ime.barContents.clearCorrection()
        ime.barContents.updateBarWordPending()
        ime.wordEnded()
        DecodeTrace.log { "  stale keep n=${ime.wordState.lastCandidates.size} staleLen=${ime.wordState.keptBar?.staleWord?.length}" }
        ime.latency?.ended(BufferLatency.VIA_STALE, System.nanoTime())
    }

    fun onSuggestionPicked(word: String) {
        ime.autospace.cancel()
        ime.wordState.midWordOffer?.let {
            ime.reopen.pickMidWord(it, word)
            return
        }
        ime.barContents.calcOffer?.let { offer ->
            ime.barContents.calcOffer = null
            if (offer.text == word && ime.suggestionBar?.showsWords(listOf(word)) == true) {
                pickCalc(offer)
                return
            }
        }
        val choice = ime.expansions.choice
        if (choice != null) {
            ime.expansions.choice = null
            val i = choice.shown.indexOf(word)
            if (i >= 0 && ime.suggestionBar?.showsWords(choice.shown) == true) {
                ime.expansions.pickExpansion(choice, i)
                return
            }
        }
        if (ime.barContents.barPredictions.isNotEmpty() && ime.wordState.keptBar == null && ime.wordState.tentativeLength == 0) {
            // The pair is learned from the word on screen, not from whatever the composer last
            // committed: a cursor move can put a prediction after any word.
            previousWordForPrediction(ime.ich.textBeforeCursor(BarContents.PREDICT_TAIL_CHARS), ime.config.apostropheStrokes, ime.reopen::holdsHyphenated)
                ?.let { ime.composer?.anchorContext(it) }
            ime.barContents.barPredictions = emptyList()
            DecodeTrace.log { "  predict pick word=$word" }
        }
        val kept = ime.wordState.keptBar
        if (kept != null) {
            ime.wordState.keptBar = null
            val now = ime.ich.textBeforeCursor(KEPT_BAR_TAIL_CHARS)?.toString() ?: ""
            val span = keptBarPickSpan(now, kept.tailAtClose, kept.staleWord)
            DecodeTrace.log { "  stale pick word=$word span=${if (span < 0) "refused" else span}" }
            if (span < 0) {
                abandonWord()
                return
            }
            // What replaceTentative replaces: the earlier decode the closed buffer left on
            // screen, re-proved against the editor, not remembered.
            ime.wordState.tentativeLength = span
            ime.wordState.tentativeWord = kept.staleWord
        }
        ime.replaceTentative(word)
        commitWordInternal(word, picked = true)
        // Tidy spaces holds a pick's space as it holds the autospace: a word picked in front of
        // `!` gains no space before it.
        val after = if (ime.config.tidySpaces) ime.ich.textAfterCursor(2) else null
        if (spacesAfterPick(ime.editorState.addressField) && autospaceWanted(ime.config.tidySpaces, after, ime.config.noSpaceBefore)) {
            ime.commitMarks.spaceAt(ime.cursorExpected())
            ime.commitTracked(" ")
            // A picked word's space is the keyboard's own, like the autospace, so punctuation
            // takes it back. commitTracked clears the flag, so this comes after it.
            ime.autospace.inserted = true
        } else if (spacesAfterPick(ime.editorState.addressField)) {
            // Held against a closing quote: the next word may still want it.
            ime.autospace.noteHeld(after, fromTaps = false)
        }
        ime.updateAutoShift()
        // After the space, so the next word's predictions have a word to follow.
        ime.barContents.refreshPredictions()
    }

    fun onCorrectionPicked(replacement: String) {
        val current = ime.lastCommit.stripWord ?: return
        // The strip outlives the commit it names, and commitWordInternal records the
        // commit inside its own learning guard, so the editor can have moved on
        // from the word this is about. A refusal costs one tap; counting back a remembered
        // length ate real text.
        val before = ime.ich.textBeforeCursor(current.length + KineticaIME.COMMIT_TAIL_CHARS) ?: ""
        val span = commitSpan(before, current, KineticaIME.COMMIT_TAIL_CHARS)
        if (span < 0) {
            DecodeTrace.log { "  correction refused word=$current" }
            return
        }
        ime.autospace.cancel()
        val tail = before.subSequence(before.length - span + current.length, before.length)
        ime.commitHistory.replaced(ime.cursorExpected() - span, current, replacement)
        ime.ich.replaceBeforeCursor(span, replacement + tail)
        ime.expectAfter(span, replacement.length + tail.length, rewritesWord = true)
        ime.lastCommit.onReplaced(replacement)
        // Before the unlearn below drops it: the taps meant the word picked.
        val spelled = ime.lexical(replacement)
        ime.tapCalibrator.retarget(ime.lexical(current), spelled)
        val replacementLang = ime.filedLanguage(replacement, ime.languageOf(replacement))
        ime.barContents.recentWords.onReplaced(0, replacement, replacementLang)
        // Same transfer the unigram counts get below: the pair the wrong commit recorded
        // is taken back and the corrected one recorded in its place.
        val prevForPair = ime.composer?.contextSnapshot()?.getOrNull(
            (ime.composer?.contextSnapshot()?.size ?: 0) - 2,
        )
        ime.learner.unlearnLastPair()
        ime.forgetCommitMarks()
        ime.composer?.replaceLastCommit(spelled.lowercase())
        if (prevForPair != null) {
            ime.learner.learnPair(listOf(prevForPair, spelled.lowercase()), spelled, replacementLang)
        }
        // The tapped word is the real final commit: it earns the weight, and
        // the replaced word hands back the count the unwanted commit earned.
        ime.learner.learnWord(replacement, lang = replacementLang)
        if (!current.equals(replacement, ignoreCase = true)) {
            ime.learner.unlearnWord(current)
        } else if (current != replacement) {
            // A case-only pick is a choice of case: down for the lowercase, up for a capital the
            // dictionary does not hold as written.
            val held = heldAsWritten(
                spelled,
                ime.predictorFor(replacementLang)?.holdsExactSpelling(spelled) == true,
                ime.casesFor(replacementLang)[spelled.lowercase()]?.display,
            )
            val vote = when {
                replacement == replacement.lowercase() -> CaseVote(-1, null)
                held || replacement.none { it.isLowerCase() } -> CaseVote.NONE
                else -> CaseVote(1, spelled)
            }
            ime.learner.voteCase(replacement, replacementLang, vote)
        }
        ime.learner.lastLearnedWord = spelled.lowercase()
        ime.learner.lastLearnedWordLang = replacementLang
        ime.notePronounAnchor(spelled, replacementLang)
        // Beside the next words, the first zone now holds the word replaced and the next words
        // follow the new one; the full strip is left as it is.
        if (ime.config.nextWordBeside) ime.barContents.refreshPredictions()
        // The emoji follow the word the strip now names.
        ime.barContents.offerStripEmoji()
    }

    /**
     * The calculator's result takes the place of its sum, read again first: the text can change
     * under an offer with no bar refresh. Nothing is learned and no space is added; spaces typed
     * after the sum stay after the result.
     */
    private fun pickCalc(offer: CalcOffer) {
        if (ime.barContents.readCalc() != offer) {
            DecodeTrace.log { "  calc refused why=moved" }
            ime.barContents.refreshPredictions()
            return
        }
        DecodeTrace.log { "  bar pick kind=calc span=${offer.span} result=${offer.text}" }
        ime.ich.replaceBeforeCursor(offer.span, offer.written)
        ime.expectAfter(offer.span, offer.written.length)
        ime.updateAutoShift()
        ime.barContents.refreshPredictions()
    }

    /**
     * An emoji cell on the bar: [emoji] takes the place of the word in hand, which learns nothing,
     * or of the last commit (the strip's, or the kept cells' word), which gives back what it
     * learned, as a correction does. No space is
     * written after it, as the emoji pane writes none; a replaced commit keeps its own.
     */
    fun onEmojiForWord(emoji: String) {
        ime.autospace.cancel()
        val inHand = ime.wordState.tentativeLength > 0 || ime.composer?.hasPendingWord == true
        if (inHand) {
            DecodeTrace.log { "  bar pick kind=emoji target=hand" }
            ime.replaceTentative(emoji)
            abandonWord()
        } else {
            val current = emojiCommitTarget(ime.lastCommit.stripWord, ime.lastCommit.retypeWord) ?: return
            // The strip can outlive its commit, as in onCorrectionPicked: the span is re-proved.
            val before = ime.ich.textBeforeCursor(current.length + KineticaIME.COMMIT_TAIL_CHARS) ?: ""
            val span = commitSpan(before, current, KineticaIME.COMMIT_TAIL_CHARS)
            // Kept cells outlive text written with no bar refresh (`notes` then an edge-swiped
            // `8`): the kept rule is asked again, or the digits after the word would be taken.
            val kept = ime.lastCommit.stripWord == null
            if (span < 0 || (kept && keptEmojiWord(current, false, before) == null)) {
                DecodeTrace.log { "  emoji refused word=$current" }
                // The idle bar's refresh asks the kept rule and takes the stale cells down.
                if (kept) ime.barContents.refreshPredictions()
                return
            }
            DecodeTrace.log { "  bar pick kind=emoji target=commit" }
            val tail = before.subSequence(before.length - span + current.length, before.length)
            ime.commitHistory.replaced(ime.cursorExpected() - span, current, emoji)
            ime.ich.replaceBeforeCursor(span, emoji + tail)
            ime.expectAfter(span, emoji.length + tail.length, rewritesWord = true)
            // The word was not meant: its pair and its count go back, and the next word follows
            // nothing it wrote.
            ime.learner.unlearnLastPair()
            ime.forgetCommitMarks()
            ime.composer?.reopenLastCommit(ime.lexical(current))
            ime.learner.unlearnWord(current)
            ime.barContents.clearCorrection()
            ime.suggestionBar?.clearSuggestions()
        }
        ime.learner.recordEmojiUse(emoji)
        ime.updateAutoShift()
        ime.barContents.refreshPredictions()
    }

    /** A new field starts the spacebar's speed afresh, its label gone. */
    fun clearTypingSpeed() {
        typingSpeed.clear()
        ime.mainHandler.removeCallbacks(speedHideRunnable)
        ime.keyboardView?.speedLabel = null
    }

    /**
     * Feeds the spacebar's speed with the word just committed. Only a word with real touches
     * behind it counts: a pick of a predicted word has none, and its time would be the
     * user's reading, not their typing.
     */
    private fun recordTypingSpeed(word: String) {
        val start = wordStartMs
        wordStartMs = -1L
        if (!ime.config.typingSpeed || ime.editorState.privateMode || start < 0 || word.isEmpty()) return
        val wpm = typingSpeed.logWord(start, wordEndMs, word.length)
        DecodeTrace.log { "  wpm display=${wpm?.let { "%.1f".format(it) }} rate=${typingSpeed.rate()?.let { "%.1f".format(it) }} letters=${word.length}" }
        val kv = ime.keyboardView ?: return
        kv.speedLabel = wpm?.let { ime.getString(R.string.typing_speed_label, it.roundToInt()) }
        ime.mainHandler.removeCallbacks(speedHideRunnable)
        ime.mainHandler.postDelayed(speedHideRunnable, TypingSpeed.IDLE_BREAK_MS)
    }

    /**
     * Moves each resident language's standing toward the word just committed, and hands the
     * composer the new weights. A word a language does not hold scores zero there, and so does
     * one its trie holds only because the user learned it.
     */
    private fun noteLanguageMomentum(word: String) {
        if (ime.config.languageMode != LanguageMode.FOLLOW || word.isEmpty() || ime.editorState.teachesNothing) return
        val scores = HashMap<String, Float>(3)
        for ((lang, p) in listOf(ime.config.language to ime.residents.predictor, ime.residents.secondaryLanguage to ime.residents.secondaryPredictor, ime.residents.extraLanguage to ime.residents.extraPredictor)) {
            if (lang == null || p == null) continue
            scores[lang] = p.momentumScore(word)
        }
        if (scores.size < 2) return
        ime.momentum.observe(scores)
        val weights = ime.momentum.weightsFor(ime.residentLanguages())
        ime.composer?.languageWeights = weights
        val front = ime.momentum.front(ime.residentLanguages())
        // Under Follow the spacebar names the language the typing leans to, and flashes it on a change.
        val flash = ime.followCue.onFront(front, ime.config.language)
        if (flash != null) {
            ime.views.refreshSpacebarLabel()
            ime.commands.showLanguageNotice(flash)
        }
        DecodeTrace.log { "  momentum word=$word front=$front shown=${ime.followCue.label(ime.config.language)} w=${weights.entries.joinToString(",") { "${it.key}:${"%.2f".format(it.value)}" }}" }
    }

    companion object {
        // How much editor text a kept bar compares to prove nothing changed before a pick.
        // Longer than any word, so a space or a deleted letter after the stale text shows.
        const val KEPT_BAR_TAIL_CHARS = 64
    }
}
