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

import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

/**
 * Buffers the tokens of the word in progress, re-decodes the *full* token list
 * after every finalized token (so candidates refine gesture by gesture), and
 * keeps the two-word commit context for bigram boosting.
 *
 * Threading: tokens are owned by the main thread; each decode runs on
 * [decodeExecutor] over an immutable snapshot stamped with a generation
 * counter, and stale results (a newer token arrived while decoding) are
 * dropped on the way back through [mainExecutor].
 */
class WordComposer(
    private val predictor: WordPredictor,
    private val decodeExecutor: Executor,
    private val mainExecutor: Executor,
    private val callbacks: Callbacks,
    /**
     * Where the second language decodes, beside the first, or null to decode it after the first
     * on the decode thread. Single-threaded, so the alternate predictor has one owner as the
     * active one does.
     */
    private val alternateExecutor: ExecutorService? = null,
    /** Where a third language decodes, with no primary language: its own thread, as above. */
    private val extraExecutor: ExecutorService? = null,
    /** Where each language's tail decodes beside its list, or null to decode each after its list. */
    private val tailExecutors: TailExecutors? = null,
) {
    /**
     * One tail thread per decode thread, so a tail has one owner as its list has. A tail decoded after
     * its list cost 80% of the JVM p99, beside it 19%.
     */
    class TailExecutors(val active: ExecutorService, val alternate: ExecutorService, val extra: ExecutorService)

    interface Callbacks {
        /**
         * Fresh candidates for the current word, ranked across every enabled
         * language and each tagged with the dictionary it came from. [literal]
         * is the exact tap string when every token is a tap, else empty.
         *
         * [tentative] is the one candidate that may auto-commit: [candidates]
         * first when non-null, and null when nothing has earned the editor (an
         * undecodable gesture, or a word only a non-active language explains,
         * see [merge]). A null tentative is the stale-tentative path,
         * not an empty bar: the candidates are still shown
         * and pickable, so the languages are ranked together, not swapped.
         *
         * [literalScore] is the best reading of [literal] in either language's list ([literalScore]
         * of the composer), what a tapped word that spells a word must be outscored by before
         * autocorrect may change it. NaN when [literal] is empty.
         *
         * Main thread.
         */
        fun onCandidates(
            candidates: List<WordCandidate>,
            tentative: WordCandidate?,
            literal: String,
            generation: Int,
            literalScore: Float,
        )

        /**
         * The active language's tail joined behind [candidates] already shown by [onCandidates] for the same
         * [generation]: only the bar changes, past its first page, and the word in hand is the one written.
         * Main thread.
         */
        fun onTailJoined(candidates: List<WordCandidate>, generation: Int) {}

        /**
         * A provisional decode's list ([provisional]): the buffer with every stroke still down read as if lifted
         * now. For the bar only: nothing is written, armed or learned. Main thread.
         */
        fun onProvisional(candidates: List<WordCandidate>, generation: Int) {}
    }

    private val tokens = ArrayList<InputToken>()
    private val context = ArrayDeque<String>()
    private val generation = AtomicInteger()

    /** The newest decode request's generation: a result at or past it has every token sent so far. */
    val currentGeneration: Int get() = generation.get()

    /**
     * At most one decode worker is queued at a time. Fast taps could otherwise
     * queue a full dictionary decode per letter faster than the decode thread
     * consumes them, each stale before it starts and each delaying the one
     * result the user sees.
     *
     * The pending slot is latest-wins: a running worker finishes its current
     * predictor call (WordPredictor is thread-confined and not interruptible),
     * then jumps to the newest snapshot, so obsolete work is bounded to one
     * in-flight active-language decode. The generation checks also skip the
     * second-language decode once the first has gone stale.
     */
    private data class DecodeRequest(
        val tokens: List<InputToken>,
        val context: List<String>,
        val generation: Int,
        val literal: String,
        val alternate: WordPredictor?,
        val spare: WordPredictor? = null,
        val langWeights: Map<String, Float>? = null,
        val timing: DecodeTiming? = null,
        /** Read while a stroke is still down: the current generation, its own slot, delivered to the bar only. */
        val provisional: Boolean = false,
        /** [provisionalEpoch] when a provisional request was made: [endProvisional] moves past it. */
        val epoch: Int = 0,
    )

    /**
     * True once a newer token, a commit or a clear has moved past [request]: its decodes stop at their
     * next check and the worker takes the newest request (KineticaConstants.SUPERSEDED_POLL_STEPS).
     */
    private fun staleOf(request: DecodeRequest): () -> Boolean = {
        request.generation != generation.get() || (request.provisional && request.epoch != provisionalEpoch.get())
    }

    private val decodeLock = Any()
    private var pendingDecode: DecodeRequest? = null

    /**
     * A provisional request waits in its own latest-wins slot, taken only when no real request waits: it
     * keeps the generation, so a lift supersedes it and it never supersedes a lift.
     */
    private var pendingProvisional: DecodeRequest? = null
    private val provisionalEpoch = AtomicInteger()
    private var decodeWorkerScheduled = false
    private val decodeWorker = Runnable {
        try {
            drainDecodes()
        } catch (e: RuntimeException) {
            // On this executor an exception kills the keyboard's process. A decode that throws
            // costs its own buffer's candidates, never the keyboard.
            DecodeTrace.log { "decode failed ${e.javaClass.simpleName}: ${e.message}" }
        } finally {
            // A predictor or main-executor failure must not leave the composer
            // "scheduled" forever. If input arrived while the failed worker ran,
            // hand that snapshot to a fresh executor task; otherwise reopen
            // scheduling for the next token.
            val reschedule = synchronized(decodeLock) {
                decodeWorkerScheduled = false
                if (pendingDecode != null || pendingProvisional != null) {
                    decodeWorkerScheduled = true
                    true
                } else {
                    false
                }
            }
            if (reschedule) submitDecodeWorker()
        }
    }

    /**
     * Second enabled language: when set, every word also decodes against it and
     * both lists are ranked into one (see [merge]). Main thread writes, decode
     * thread reads.
     */
    @Volatile
    var alternatePredictor: WordPredictor? = null

    /** A third resident language, used only with no primary language. */
    @Volatile
    var extraPredictor: WordPredictor? = null

    /**
     * Language weights (LanguageMomentum), set only with no primary language (the opt-in).
     * Non-null switches a swipe to [equalFootingMerge]: every resident language decodes with the
     * beam and one ranking weighs each word by its language. Main thread writes a fresh map, the
     * decode thread reads it.
     */
    @Volatile
    var languageWeights: Map<String, Float>? = null

    /**
     * Tail words take bar places by score, the first page included; off, the lists' next
     * [KineticaConstants.TAIL_BAR_LIST_SLOTS] words come first. Main thread writes, decode thread reads.
     */
    @Volatile
    var tailsByScore: Boolean = false

    /**
     * Told each delivered decode's [DecodeTiming] on the main thread, after [Callbacks.onCandidates]. Set by
     * the DEV build only; a timing is made only under a trace sink. Main thread only.
     */
    var latencySink: ((DecodeTiming) -> Unit)? = null

    val hasPendingWord: Boolean get() = tokens.isNotEmpty()

    /** When the last thumb lifted on the word in hand, or -1 with no token. Main thread. */
    val lastTokenEnd: Long get() = tokens.maxOfOrNull { it.tEnd } ?: -1L
    val tokenCount: Int get() = tokens.size

    /** Whether the word in hand was reloaded from the editor rather than typed ([isSeeded]). Main thread. */
    val bufferSeeded: Boolean get() = isSeeded(tokens)

    fun hasSwipeToken(): Boolean = tokens.any { it !is TapToken }

    /** Whether the buffer's last token in time is a tapped `'`, a word waiting for its next letter. */
    val endsOnTappedApostrophe: Boolean
        get() = (tokens.maxByOrNull { it.tStart } as? TapToken)?.x == TapToken.NO_KEY_KW

    /**
     * Decodes the buffer again, unchanged. A result that landed while a finger was still down
     * could not arm the autospace; once that finger is dropped as resting, this lets it.
     */
    fun redecode() {
        if (tokens.isNotEmpty()) requestDecode()
    }

    fun onToken(token: InputToken) {
        tokens.add(token)
        requestDecode()
    }

    /**
     * Takes the tapped `'` out of the buffer and decodes the rest: the strokes read nothing with it.
     * False when there is none, or nothing else.
     */
    fun decodeWithoutApostrophe(): Boolean {
        val rest = tokens.filterNot { (it as? TapToken)?.x == TapToken.NO_KEY_KW }
        if (rest.isEmpty() || rest.size == tokens.size) return false
        seed(rest)
        return true
    }

    /**
     * Seeds the buffer from already-committed text: when backspace edits into
     * a committed word, its remaining characters return as exact tap anchors,
     * so later tokens continue that word instead of starting a fragment and
     * the eventual commit carries the whole word into personal weighting.
     */
    fun seed(seedTokens: List<InputToken>) {
        tokens.clear()
        tokens.addAll(seedTokens)
        requestDecode()
    }

    /**
     * Keeps the first [count] tokens, in the order the thumbs lifted, and decodes them again:
     * backspace taking the last tap or swipe of the word back. Decoding is deterministic, so the
     * bar comes back as it was before that gesture. At 0 the word is gone, as after [clear].
     */
    fun truncate(count: Int) {
        if (count >= tokens.size) return
        if (count <= 0) {
            clear()
            return
        }
        while (tokens.size > count) tokens.removeAt(tokens.size - 1)
        requestDecode()
    }

    fun literal(): String = tappedLiteral(tokens, predictor.alphabet)

    /** The keys the buffer touched, in time order: what a swipe that decodes nothing writes ([keyLiteral]). Main thread. */
    fun guessLiteral(): String = keyLiteral(tokens, predictor.alphabet)

    /** The buffer as it stands, in lift order; kept past a commit so a backspace can restore it. */
    fun tokensSnapshot(): List<InputToken> = tokens.toList()

    /** Word committed to the editor: becomes bigram context, buffer resets. */
    /**
     * The last committed word in the context replaced by [words], in order: an elision committed as one
     * word (`nell'altro`) is context `nell`, `altro`, as a tapped `'` would have left it.
     */
    fun replaceLastContext(words: List<String>) {
        if (context.isEmpty()) return
        context.removeLast()
        for (w in words) context.addLast(w)
        while (context.size > 2) context.removeFirst()
    }

    fun commitWord(word: String) {
        if (DecodeTrace.enabled) traceCommitMiss(word)
        previousBuffer = if (tokens.isEmpty()) previousBuffer else ArrayList(tokens)
        context.addLast(word)
        while (context.size > 2) context.removeFirst()
        tokens.clear()
        generation.incrementAndGet()
    }

    /**
     * The buffer before the one being committed. A failed attempt followed by a retype is
     * the pairing the labelled corpus is built from, so the word eventually committed labels
     * the buffer that failed in [commitMissLine]. Main thread only, like [tokens].
     */
    private var previousBuffer: List<InputToken> = emptyList()

    /**
     * Emits the commit-time miss line for the committing buffer and the one before it, off
     * the decode thread. The committing buffer is the control, the previous one a failure
     * with a label. The gap between them is printed and only loosely bounded by
     * MAX_RETYPE_GAP_MS: a retype after a wrong word took 1 456 and 1 651 ms against a
     * 170 ms median typing gap, so the reader tells a real pairing from an unrelated one.
     */
    private fun traceCommitMiss(word: String) {
        val committed = ArrayList(tokens)
        val previous = previousBuffer
        decodeExecutor.execute {
            // A trace line is never worth the keyboard: the same executor's failure kills it.
            try {
                val g = predictor.geometry ?: return@execute
                emitCommitMiss(word, committed, g, "commit", -1L)
                val gap = gapBetween(previous, committed)
                if (gap in 0..KineticaConstants.MAX_RETYPE_GAP_MS) emitCommitMiss(word, previous, g, "previous", gap)
            } catch (e: RuntimeException) {
                DecodeTrace.log { "commit miss trace failed ${e.javaClass.simpleName}" }
            }
        }
    }

    private fun emitCommitMiss(
        word: String,
        buffer: List<InputToken>,
        g: KeyboardGeometry,
        src: String,
        gapMs: Long,
    ) {
        if (buffer.isEmpty()) return
        val sorted = buffer.sortedBy { it.tStart }
        val pattern = Matcher.buildPattern(sorted, g) ?: return
        val line = commitMissLine(word, sorted, pattern, g, src, gapMs) ?: return
        DecodeTrace.log { line }
    }

    /** Milliseconds between the end of [before] and the start of [after], or -1. */
    private fun gapBetween(before: List<InputToken>, after: List<InputToken>): Long {
        val end = before.maxOfOrNull { it.tEnd } ?: return -1L
        val start = after.minOfOrNull { it.tStart } ?: return -1L
        return start - end
    }

    /**
     * Makes [prev] the word the next commit follows, when the editor says so and the
     * composer's memory does not: a prediction can be picked after a cursor move.
     */
    fun anchorContext(prev: String) {
        val p = prev.lowercase()
        if (context.lastOrNull() == p) return
        context.clear()
        context.addLast(p)
    }

    /**
     * Makes the context the word the text has before the cursor, [prev], or empty with none: a word deleted, or
     * sent and cleared by the app, stayed the previous word of the next decode. An elision reads whole in the
     * text (`l'altro`) and keeps its pieces here.
     */
    fun followText(prev: String?) {
        if (prev == null) {
            context.clear()
            return
        }
        val last = context.lastOrNull()
        if (last != null && prev.lowercase().endsWith("'$last")) return
        anchorContext(prev)
    }

    /**
     * Takes [word] back out of the context when it is the last commit: reopened to keep
     * typing, it is the word in progress again, not the one before it. False when it is not.
     */
    fun reopenLastCommit(word: String): Boolean {
        if (context.lastOrNull() != word.lowercase()) return false
        context.removeLast()
        return true
    }

    /**
     * Puts back a commit [reopenLastCommit] took out, when the cursor left the word standing: the
     * next word follows it again.
     */
    fun restoreLastCommit(word: String) {
        context.addLast(word.lowercase())
        while (context.size > 2) context.removeFirst()
    }

    /** The correction strip swapped the last committed word. */
    fun replaceLastCommit(word: String) {
        if (context.isNotEmpty()) context.removeLast()
        context.addLast(word)
    }

    /**
     * The recent-words bar swapped the commit [back] words before the last (0 is the last),
     * where the context still holds [old].
     */
    fun replaceCommit(back: Int, old: String, word: String) {
        val i = context.size - 1 - back
        if (i in context.indices && context[i] == old) context[i] = word
    }

    /** Abandon the pending word (cursor moved, field changed, backspace). */
    fun clear() {
        // Kept for the commit-time miss line: this is the buffer a retype is about to
        // replace, and the retyped word is its label.
        if (tokens.isNotEmpty()) previousBuffer = ArrayList(tokens)
        tokens.clear()
        generation.incrementAndGet()
    }

    /** Also forget commit context (new input field). */
    fun reset() {
        clear()
        context.clear()
    }

    fun contextSnapshot(): List<String> = context.toList()

    private fun requestDecode() {
        val snapshot = ArrayList(tokens)
        val gen = generation.incrementAndGet()
        val request = DecodeRequest(
            tokens = snapshot,
            context = context.toList(),
            generation = gen,
            literal = tappedLiteral(snapshot, predictor.alphabet),
            alternate = alternatePredictor,
            spare = extraPredictor,
            langWeights = languageWeights,
            timing = if (DecodeTrace.enabled) DecodeTiming(gen, System.nanoTime()) else null,
        )
        val scheduleWorker = synchronized(decodeLock) {
            pendingDecode = request
            pendingProvisional = null
            if (decodeWorkerScheduled) {
                false
            } else {
                decodeWorkerScheduled = true
                true
            }
        }
        if (scheduleWorker) submitDecodeWorker()
    }

    /**
     * Decodes the buffer with [strokes], the strokes still down, as if lifted now; the result goes to
     * [Callbacks.onProvisional]. A token, a commit, a clear or [endProvisional] drops it. Main thread.
     */
    fun provisional(strokes: List<SwipeToken>) {
        if (strokes.isEmpty()) return
        val snapshot = ArrayList<InputToken>(tokens.size + strokes.size)
        snapshot.addAll(tokens)
        snapshot.addAll(strokes)
        val request = DecodeRequest(
            tokens = snapshot,
            context = context.toList(),
            generation = generation.get(),
            literal = tappedLiteral(snapshot, predictor.alphabet),
            alternate = alternatePredictor,
            spare = extraPredictor,
            langWeights = languageWeights,
            provisional = true,
            epoch = provisionalEpoch.get(),
        )
        val scheduleWorker = synchronized(decodeLock) {
            pendingProvisional = request
            if (decodeWorkerScheduled) {
                false
            } else {
                decodeWorkerScheduled = true
                true
            }
        }
        if (scheduleWorker) submitDecodeWorker()
    }

    /** The strokes went away without a lift (cancelled, or the switch off): no provisional result may show. */
    fun endProvisional() {
        provisionalEpoch.incrementAndGet()
        synchronized(decodeLock) { pendingProvisional = null }
    }

    private fun submitDecodeWorker() {
        try {
            decodeExecutor.execute(decodeWorker)
        } catch (e: RuntimeException) {
            synchronized(decodeLock) { decodeWorkerScheduled = false }
            throw e
        }
    }

    private fun drainDecodes() {
        while (true) {
            val request = synchronized(decodeLock) {
                pendingDecode?.also { pendingDecode = null } ?: pendingProvisional?.also { pendingProvisional = null }
            } ?: return
            // A clear/commit or newer token can supersede a request before its
            // queued worker starts. Do not spend any dictionary work on it.
            if (request.generation != generation.get()) continue
            if (request.provisional) {
                if (request.epoch != provisionalEpoch.get()) continue
                // Its blocks would read as the lift's to the corpus tools: no line of it is written.
                DecodeTrace.quiet { decodeOne(request) }
            } else {
                decodeOne(request)
            }
        }
    }

    /** One request decoded and delivered, or dropped where it went stale. Decode thread. */
    private fun decodeOne(request: DecodeRequest) {
        val timing = request.timing
        if (timing != null) {
            timing.startNs = System.nanoTime()
            timing.traceFromNs = DecodeTrace.spentNs()
        }

        val alternate = request.alternate
        val weights = request.langWeights
        val stale = staleOf(request)
        if (weights != null && alternate != null && request.literal.isEmpty()) {
            val merged = equalFootingDecode(request, alternate, weights) ?: return
            deliver(request, merged)
            return
        }
        // The second language decodes beside the first, so a bilingual buffer waits for the
        // slower decode, not both in turn: in sequence a buffer took 95 ms at p99 against 58
        // per decode.
        val beside = if (alternate != null && alternateExecutor != null) {
            alternateExecutor.submit(
                Callable {
                    if (request.generation != generation.get()) {
                        null
                    } else {
                        val t0 = if (timing != null) System.nanoTime() else 0L
                        held(request) {
                            alternate.decodeTiers(
                                request.tokens, request.context, beam = false, beside = tailExecutors?.alternate, stale = stale,
                            )
                        }.also { if (timing != null) timing.altNs = System.nanoTime() - t0 }
                    }
                },
            )
        } else {
            null
        }
        // Under Follow with three lists a tapped word reads the third too: typed out key by key behind
        // Italian and English, a German word lost its umlaut. A stroke reads it in equalFootingDecode.
        val extra = if (alternate != null && request.literal.isNotEmpty()) request.spare else null
        val third = if (extra != null && extraExecutor != null) {
            besideTiers(request, extra, extraExecutor, tailExecutors?.extra, stale) { timing?.extraNs = it }
        } else {
            null
        }
        // The active tail decodes beside the list, awaited below: after the second language, and
        // after the bar when no tail word can reach its first page.
        val split = timedActive(timing) {
            predictor.decodeSplit(request.tokens, request.context, beside = tailExecutors?.active, stale = stale)
        }
        val active = split.list
        // If input advanced during the active-language pass, drop the second-language pass
        // and immediately drain the newest snapshot instead.
        if (request.generation != generation.get()) {
            beside?.cancel(false)
            third?.cancel(false)
            split.tail()
            return
        }

        // Tapped words merge too: skipped, a tapped English word with
        // Polish active was never found and was learned into Polish.
        // tapLeadAllowed and WordPredictor.tapAutocorrect keep autocorrect sound.
        var otherTiers = WordPredictor.Tiers(emptyList(), emptyList())
        var thirdTiers = WordPredictor.Tiers(emptyList(), emptyList())
        val awaitFrom = if (timing != null) System.nanoTime() else 0L
        if (alternate != null) {
            otherTiers = if (beside != null) {
                val done = awaitBeside(beside)
                if (done == null) {
                    third?.cancel(false)
                    split.tail()
                    return
                }
                DecodeTrace.write(done.second)
                done.first
            } else {
                alternate.decodeTiers(request.tokens, request.context, beam = false, beside = tailExecutors?.alternate, stale = stale)
                    .also { if (timing != null) timing.altNs = System.nanoTime() - awaitFrom }
            }
            if (extra != null) {
                thirdTiers = if (third != null) {
                    val done = awaitBeside(third)
                    if (done == null) {
                        split.tail()
                        return
                    }
                    DecodeTrace.write(done.second)
                    done.first
                } else {
                    val t0 = if (timing != null) System.nanoTime() else 0L
                    extra.decodeTiers(request.tokens, request.context, beam = false, beside = tailExecutors?.extra, stale = stale)
                        .also { if (timing != null) timing.extraNs = System.nanoTime() - t0 }
                }
            }
            if (request.generation != generation.get()) {
                split.tail()
                return
            }
            if (timing != null) timing.awaitNs = System.nanoTime() - awaitFrom
        }
        val others = if (extra != null) listOf(otherTiers, thirdTiers) else listOf(otherTiers)
        val ranked = if (alternate != null) {
            mergeRanked(active, others.map { it.list }, request.literal, listOfNotNull(alternate, extra))
        } else {
            singleRanked(active)
        }
        val otherTails = if (alternate != null) others.map { foreignTail(it.tail) } else emptyList()
        if (showsBeforeTail(request, split, ranked, otherTails, awaitFrom)) return
        val waitFrom = if (timing != null) System.nanoTime() else 0L
        val activeTail = split.tail()
        val waited = if (timing != null) System.nanoTime() - waitFrom else 0L
        if (timing != null) {
            // Counted in the decode, as when the decode awaited its own tail.
            timing.decNs += waited
            timing.copyTail(predictor.passes)
        }
        if (request.generation != generation.get()) return
        val merged = ranked.join(listOf(activeTail) + otherTails, request.literal)
        val score = if (request.literal.isEmpty()) {
            Float.NaN
        } else {
            literalScore(request.literal, listOf(merged.candidates, active, activeTail) + others.flatMap { listOf(it.list, it.tail) })
        }
        if (timing != null) timing.mergeNs = System.nanoTime() - awaitFrom - maxOf(timing.awaitNs, 0L) - waited
        deliver(request, merged, score)
    }

    /**
     * Shows [ranked] before the active tail is awaited, when no tail word can reach the bar's first page
     * ([Merged.pageFixed]); then awaits the tail and gives the bar the joined list ([Callbacks.onTailJoined]).
     * False, with nothing shown, otherwise. The page and the word in hand are those the joined list gives.
     */
    private fun showsBeforeTail(
        request: DecodeRequest,
        split: WordPredictor.Split,
        ranked: Ranked,
        otherTails: List<List<WordCandidate>>,
        awaitFrom: Long,
    ): Boolean {
        if (request.provisional || !split.pending || request.literal.isNotEmpty()) return false
        // Asked before the early list is built: with rare words on the first page no slot is held, and the
        // list was built only to be refused, about 0.4 ms a stroke word on the phone.
        val held = heldSlots()
        if (!ranked.pageFixed(held)) return false
        val early = DecodeTrace.quiet { ranked.join(listOf(emptyList<WordCandidate>()) + otherTails, request.literal, held) }
        val timing = request.timing
        if (timing != null) {
            timing.early = true
            timing.mergeNs = System.nanoTime() - awaitFrom - maxOf(timing.awaitNs, 0L)
        }
        deliver(request, early)
        val tail = split.tail()
        timing?.copyTail(predictor.passes)
        if (request.generation != generation.get()) return true
        val joined = ranked.join(listOf(tail) + otherTails, request.literal, held)
        mainExecutor.execute {
            if (request.generation == generation.get()) callbacks.onTailJoined(joined.candidates, request.generation)
        }
        return true
    }

    private fun deliver(request: DecodeRequest, merged: Merged, literalScore: Float = Float.NaN) {
        if (request.provisional) {
            mainExecutor.execute {
                if (request.generation == generation.get() && request.epoch == provisionalEpoch.get()) {
                    callbacks.onProvisional(merged.candidates, request.generation)
                }
            }
            return
        }
        val timing = request.timing
        if (timing != null) {
            timing.traceNs = DecodeTrace.spentNs() - timing.traceFromNs
            timing.postNs = System.nanoTime()
        }
        mainExecutor.execute {
            if (request.generation == generation.get()) {
                val traceFrom = if (timing != null) DecodeTrace.spentNs() else 0L
                if (timing != null) timing.mainStartNs = System.nanoTime()
                callbacks.onCandidates(
                    merged.candidates, merged.tentative,
                    request.literal, request.generation, literalScore,
                )
                if (timing != null) {
                    timing.mainEndNs = System.nanoTime()
                    timing.mainTraceNs = DecodeTrace.spentNs() - traceFrom
                    latencySink?.invoke(timing)
                }
            }
        }
    }

    /**
     * [p]'s tiers decoded on [executor] with its tail on [tails], its trace lines held for the decode thread to
     * write after the active block; null when [request] went stale before it started. [took] gets its time.
     */
    private fun besideTiers(
        request: DecodeRequest,
        p: WordPredictor,
        executor: ExecutorService,
        tails: ExecutorService?,
        stale: () -> Boolean,
        took: (Long) -> Unit,
    ): Future<Pair<WordPredictor.Tiers, List<String>>?> = executor.submit(
        Callable {
            if (request.generation != generation.get()) {
                null
            } else {
                val t0 = System.nanoTime()
                held(request) { p.decodeTiers(request.tokens, request.context, beam = false, beside = tails, stale = stale) }
                    .also { took(System.nanoTime() - t0) }
            }
        },
    )

    /** [block]'s lines held for the decode thread to write, or none for a provisional request. */
    private fun <T> held(request: DecodeRequest, block: () -> T): Pair<T, List<String>> =
        if (request.provisional) DecodeTrace.quiet(block) to emptyList() else DecodeTrace.holding(block)

    /** [decode], the active language's tiers, timed into [timing] with its list's passes when there is one. */
    private inline fun <T> timedActive(timing: DecodeTiming?, decode: () -> T): T {
        if (timing == null) return decode()
        val t0 = System.nanoTime()
        val out = decode()
        timing.decNs = System.nanoTime() - t0
        timing.copyPasses(predictor.passes)
        return out
    }

    /**
     * The best score [literal] reads at, as spelled, in any of [lists]: the merged list and both
     * languages' own, tails included. The merge drops the other language's reading of a spelling both lists hold,
     * so Italian `ti` would otherwise be judged by the English list's rare `ti`. 0 when no list
     * reads it.
     */
    internal fun literalScore(literal: String, lists: List<List<WordCandidate>>): Float {
        var best = 0f
        for (list in lists) for (c in list) if (c.score > best && c.word.equals(literal, ignoreCase = true)) best = c.score
        return best
    }

    /**
     * No primary language: every resident decodes with the beam, each beside the others, and
     * [equalFootingMerge] ranks them as one. Null when the request went stale on the way.
     */
    private fun equalFootingDecode(request: DecodeRequest, alternate: WordPredictor, weights: Map<String, Float>): Merged? {
        val timing = request.timing
        val stale = staleOf(request)
        fun besideOn(
            executor: ExecutorService?,
            p: WordPredictor?,
            tails: ExecutorService?,
            took: (Long) -> Unit,
        ): Future<Pair<WordPredictor.Tiers, List<String>>?>? {
            if (p == null || executor == null) return null
            return executor.submit(
                Callable {
                    if (request.generation != generation.get()) {
                        null
                    } else {
                        val t0 = if (timing != null) System.nanoTime() else 0L
                        held(request) { p.decodeTiers(request.tokens, request.context, beam = true, beside = tails, stale = stale) }
                            .also { if (timing != null) took(System.nanoTime() - t0) }
                    }
                },
            )
        }
        val second = besideOn(alternateExecutor, alternate, tailExecutors?.alternate) { timing?.altNs = it }
        val third = besideOn(extraExecutor, request.spare, tailExecutors?.extra) { timing?.extraNs = it }
        val split = timedActive(timing) {
            predictor.decodeSplit(request.tokens, request.context, beside = tailExecutors?.active, stale = stale)
        }
        if (request.generation != generation.get()) {
            second?.cancel(false)
            third?.cancel(false)
            split.tail()
            return null
        }
        val awaitFrom = if (timing != null) System.nanoTime() else 0L
        val others = ArrayList<WordPredictor.Tiers>(2)
        if (second != null) {
            val done = awaitBeside(second)
            if (done == null) {
                split.tail()
                return null
            }
            DecodeTrace.write(done.second)
            others.add(done.first)
        } else {
            others.add(alternate.decodeTiers(request.tokens, request.context, beam = true, beside = tailExecutors?.alternate, stale = stale))
            if (timing != null) timing.altNs = System.nanoTime() - awaitFrom
        }
        if (third != null) {
            val done = awaitBeside(third)
            if (done == null) {
                split.tail()
                return null
            }
            DecodeTrace.write(done.second)
            others.add(done.first)
        }
        if (request.generation != generation.get()) {
            split.tail()
            return null
        }
        if (timing != null) timing.awaitNs = System.nanoTime() - awaitFrom
        val residents = listOfNotNull(predictor, alternate, request.spare)
        val ranked = equalFootingRanked(listOf(split.list) + others.map { it.list }, weights, residents)
        val otherTails = others.map { it.tail }
        // Shown already, the tail joined after: nothing left to deliver.
        if (showsBeforeTail(request, split, ranked, otherTails, awaitFrom)) return null
        val waitFrom = if (timing != null) System.nanoTime() else 0L
        val activeTail = split.tail()
        val waited = if (timing != null) System.nanoTime() - waitFrom else 0L
        if (timing != null) {
            timing.decNs += waited
            timing.copyTail(predictor.passes)
        }
        if (request.generation != generation.get()) return null
        val mergeFrom = if (timing != null) System.nanoTime() else 0L
        return ranked.join(listOf(activeTail) + otherTails, request.literal)
            .also { if (timing != null) timing.mergeNs = System.nanoTime() - mergeFrom }
    }

    /** One language's tiers as the composer ranks them: a rescue-only list held, the tail behind it. */
    internal fun singleTiers(tiers: WordPredictor.Tiers, literal: String): Merged =
        singleRanked(tiers.list).join(listOf(tiers.tail), literal)

    private fun singleRanked(list: List<WordCandidate>): Ranked =
        Ranked(rescueHeld(Merged(list, list.firstOrNull(), foreignKept = 0, reason = "single")), listOf(predictor), null)

    /**
     * The lists ranked as one, a rescue-only lead held, before any tail: [join] puts the tails behind them.
     * Ranked once, so a list shown before its tail ([Merged.pageFixed]) and the list after it share every
     * decision but the tail's.
     */
    internal inner class Ranked(
        val pre: Merged,
        private val residents: List<WordPredictor>,
        private val weights: Map<String, Float>?,
    ) {
        fun join(tails: List<List<WordCandidate>>, literal: String, held: Int = heldSlots()): Merged =
            joinTails(pre, tails, literal, residents, weights, held)

        /** What [join]'s [Merged.pageFixed] says for an empty literal, asked before any tail is joined. */
        fun pageFixed(held: Int): Boolean = TailTier.pageFixed(pre, weightOf(weights), held)
    }

    /** The bar's places kept for the lists' words before any tail word: none with rare words on the first page. */
    private fun heldSlots(): Int = if (tailsByScore) 0 else KineticaConstants.TAIL_BAR_LIST_SLOTS

    private fun weightOf(weights: Map<String, Float>?): (WordCandidate) -> Float = { c -> weights?.get(c.language) ?: 1f }

    /**
     * Every resident's tiers with no primary language: the lists ranked as one ([equalFootingMerge]),
     * a rescue-only lead held, then every tail behind them. [residents] in [tiers]' order.
     */
    internal fun equalFootingTiers(
        tiers: List<WordPredictor.Tiers>,
        weights: Map<String, Float>,
        literal: String,
        residents: List<WordPredictor>,
    ): Merged = equalFootingRanked(tiers.map { it.list }, weights, residents).join(tiers.map { it.tail }, literal)

    private fun equalFootingRanked(lists: List<List<WordCandidate>>, weights: Map<String, Float>, residents: List<WordPredictor>): Ranked {
        val merged = equalFootingMerge(lists, weights).also { m ->
            DecodeTrace.log {
                "merge equal w=${weights.entries.joinToString(",") { "${it.key}:${"%.2f".format(it.value)}" }} -> " +
                    "lead=${m.tentative?.word ?: "<none>"}[${m.tentative?.language ?: "-"}] ${m.reason}"
            }
        }
        return Ranked(rescueHeld(merged), residents, weights)
    }

    /**
     * Two languages' tiers as the composer ranks them: the lists merged ([merge]), a rescue-only list
     * held ([rescueHeld]), then both tails behind them ([joinTails]), the other's less what the active
     * list spells.
     */
    internal fun mergeTiers(
        active: WordPredictor.Tiers,
        other: WordPredictor.Tiers,
        literal: String,
        alternate: WordPredictor,
    ): Merged = mergeTiers(active, listOf(other), literal, listOf(alternate))

    /**
     * [mergeTiers] over every other resident's tiers, [others] in [alternates]' order: their lists form one
     * foreign side of [merge], their tails each lose what the active list spells.
     */
    internal fun mergeTiers(
        active: WordPredictor.Tiers,
        others: List<WordPredictor.Tiers>,
        literal: String,
        alternates: List<WordPredictor>,
    ): Merged = mergeRanked(active.list, others.map { it.list }, literal, alternates)
        .join(listOf(active.tail) + others.map { foreignTail(it.tail) }, literal)

    private fun mergeRanked(
        active: List<WordCandidate>,
        others: List<List<WordCandidate>>,
        literal: String,
        alternates: List<WordPredictor>,
    ): Ranked {
        val other = if (others.size == 1) others[0] else others.flatten()
        val m = merge(active, other, tapOnly = literal.isNotEmpty())
        DecodeTrace.log {
            val a = active.firstOrNull()
            val t = m.tentative
            val each = alternates.indices.joinToString(" ") { i ->
                val o = others.getOrNull(i)?.firstOrNull()
                "${alternates[i].language}=${o?.word}(d=${o?.dtwDistance})"
            }
            "merge ${predictor.language}=${a?.word}(d=${a?.dtwDistance}) $each " +
                "shared=${other.size - m.foreignKept} -> " +
                "lead=${t?.word ?: "<none>"}[${t?.language ?: "-"}] ${m.reason}"
        }
        return Ranked(rescueHeld(m), listOf(predictor) + alternates, null)
    }

    /** The other language's tail words, less the spellings the active list holds: rule 1 of [merge]. */
    private fun foreignTail(tail: List<WordCandidate>): List<WordCandidate> =
        if (tail.isEmpty()) tail else tail.filter { !predictor.holdsSpelling(it.word) }

    /**
     * [TailTier.joinMerged] over every resident's tail, a word typed out judged against every
     * [residents] list, and its trace line. [weights] are the flow weights an equal-footing merge
     * ranked by; [held] the list places before any tail word ([heldSlots]).
     */
    private fun joinTails(
        m: Merged,
        tails: List<List<WordCandidate>>,
        literal: String,
        residents: List<WordPredictor>,
        weights: Map<String, Float>?,
        held: Int,
    ): Merged {
        val all = tails.flatten()
        val weight = weightOf(weights)
        val fixed = literal.isEmpty() && TailTier.pageFixed(m, weight, held)
        if (all.isEmpty()) return m.copy(pageFixed = fixed)
        val joined = TailTier.joinMerged(
            m, all, literal,
            listHolds = { w -> residents.any { it.holdsKey(w) } },
            weight = weight,
            held = held,
        ).copy(pageFixed = fixed)
        DecodeTrace.log {
            val t = joined.tentative
            "tier lead=${t?.word ?: "<none>"}[${t?.language ?: "-"}] tail=${joined.candidates.count { it.tail }} ${joined.reason}"
        }
        return joined
    }

    /**
     * The second language's decode and its held trace lines, or null when it was skipped as
     * stale or interrupted. A decode that threw rethrows here, on the decode thread, as it
     * did when both ran there.
     */
    private fun <T> awaitBeside(f: Future<T?>): T? = try {
        f.get()
    } catch (e: CancellationException) {
        null
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (e: ExecutionException) {
        throw (e.cause as? RuntimeException) ?: IllegalStateException("decode failed on its executor", e.cause)
    }

    /**
     * One ranked list plus the candidate allowed to auto-commit.
     * [foreignKept] and [reason] exist for DecodeTrace and the goldens.
     */
    internal data class Merged(
        val candidates: List<WordCandidate>,
        val tentative: WordCandidate?,
        val foreignKept: Int,
        val reason: String,
        /** No tail joined after this merge can change the bar's first page or [tentative] ([TailTier.pageFixed]). */
        val pageFixed: Boolean = false,
    )

    /**
     * Ranks the active and other language's candidates into one list.
     *
     * A whole-list swap asked which language a word is in and could not answer: on device
     * geometry the same-language and foreign confidence ratios overlap in [1.000, 1.095], and a
     * wrong answer discarded the right word. Ranking together needs no such answer. Scores are
     * comparable across the bundled dictionaries (Trie.freqByteFor normalises each asset to its
     * own maximum; see the cross-language note in [KineticaConstants]), so no cross-dictionary
     * normalisation is applied.
     *
     * Two provenance rules, neither a tuned threshold:
     *
     * 1. A candidate of the other language whose exact spelling the active dictionary holds is
     *    dropped. A shared word carries no cross-language information, and keeping it would
     *    re-rank an active word by foreign frequency (`sergei` is in both lists and used to beat
     *    `sarei`). The dedup below is the defensive remainder.
     * 2. A foreign candidate may lead, becoming the tentative a delimiter commits, only on
     *    positive geometric evidence:
     *      a. the active language produced a candidate: an empty active decode says the gesture
     *         was undecodable, not which language it was in, and `patéale` came from there. With
     *         none, a swiped fit under [KineticaConstants.NO_NATIVE_LEAD_KW] still leads;
     *      b. its own fit carries information, `dtwDistance < GEO_SATURATION_KW`, the score's
     *         own bound: past it a d=0.6 and a d=1.5 match both say "not the shape you drew";
     *      c. it fits strictly better than the active language's best fit. An equal fit is not
     *         evidence: `interesante` (es) and `interessante` (it) both decode at d=0.000, since
     *         a doubled letter shares its ideal path (DtwMatcherTest), and the Italian word
     *         would lose its own gesture to a 0.8% frequency difference. Free on 110 device rows;
     *      d. for a tapped word ([tapOnly]), it is at least as frequent as the active lead; see
     *         [tapLeadAllowed].
     *
     * A demoted foreign candidate stays in the list and stays pickable, so a wrong lead is
     * recoverable. On 110 language decisions replayed from device captures 12 top-1 change, all
     * foreign words the swap missed (`ayudarte` x5, `mujer` x3, `cuando` x2, `nosotros`), and no
     * other row moves.
     *
     * Internal so the decision stays unit-testable with captured candidate tuples
     * (LanguagePreferenceTest).
     */
    internal fun merge(
        active: List<WordCandidate>,
        other: List<WordCandidate>,
        tapOnly: Boolean = false,
    ): Merged {
        // Rule 1, and the fast path: two Romance dictionaries share most of their top candidates,
        // so this usually empties the foreign list. Exact spelling: English holds `e`, not Italian
        // `è`, which a folded lookup dropped as shared. No lead moves by it (0 of 8 872 captured
        // leads), since an equal fit keeps the active word.
        val foreign = other.filter { !predictor.holdsSpelling(it.word) }
        if (foreign.isEmpty()) {
            return Merged(active, active.firstOrNull(), 0, "no-foreign")
        }
        // Best score wins per word, matching CandidateHeap.offer's own dedup.
        val seen = HashSet<String>(active.size + foreign.size)
        val ranked = (active + foreign)
            .sortedByDescending { it.score }
            .filter { seen.add(it.word) }
            .take(KineticaConstants.TOP_K)
        val head = ranked.firstOrNull()
            ?: return Merged(emptyList(), null, foreign.size, "empty")
        if (head.language == predictor.language) {
            return Merged(ranked, head, foreign.size, "native-lead")
        }
        // Rule 2. Both operands come from the full active decode, not the ranked window: a
        // strong foreign candidate can push every active word past TOP_K, and a clean `ciudad`
        // (Spanish d=0.000, Italian's best 0.795) then looked like an empty active decode and
        // committed nothing.
        val activeFit = active.minOfOrNull { it.dtwDistance }
        if (activeFit == null) {
            // Nothing from the active language to compare against. A tight fit from the other
            // is still the word drawn (`understanding` under Italian); a loose one is the
            // `patéale` case, and a tapped word keeps its letters.
            return if (!tapOnly && head.dtwDistance < KineticaConstants.NO_NATIVE_LEAD_KW) {
                Merged(ranked, head, foreign.size, "no-native-lead")
            } else {
                Merged(ranked, null, foreign.size, "no-native")
            }
        }
        if (head.dtwDistance < KineticaConstants.GEO_SATURATION_KW &&
            head.dtwDistance < activeFit &&
            (!tapOnly || tapLeadAllowed(head, active.first()))
        ) {
            return Merged(ranked, head, foreign.size, "foreign-lead")
        }
        // Demote: the list keeps score order behind a native lead, so the bar's first zone is
        // the word a delimiter would commit. The lead is the highest-scoring active candidate,
        // which differs from the best fit above when frequency and geometry disagree, put back
        // at the front if the window crowded it out.
        val bestActive = ranked.firstOrNull { it.language == predictor.language }
            ?: active.first()
        val demoted = ArrayList<WordCandidate>(ranked.size + 1)
        demoted.add(bestActive)
        for (c in ranked) if (c !== bestActive) demoted.add(c)
        val why = when {
            head.dtwDistance >= KineticaConstants.GEO_SATURATION_KW -> "demoted-past-cap"
            head.dtwDistance < activeFit -> "demoted-tap-rarer"
            else -> "demoted-no-better-fit"
        }
        return Merged(demoted.take(KineticaConstants.TOP_K), bestActive, foreign.size, why)
    }

    /**
     * No primary language (the opt-in): one ranking over every resident language's list, each
     * word's score times its language's flow weight, and the head leads whatever its language.
     * Labelled foreign rows go 83 -> 210 of 487, native 214 -> 210 and shared 263 -> 250, but
     * 286 of 4 527 captured leads change, so it is not the default.
     */
    internal fun equalFootingMerge(lists: List<List<WordCandidate>>, weights: Map<String, Float>): Merged {
        val seen = HashSet<String>()
        val ranked = lists.flatten()
            .sortedByDescending { it.score * (weights[it.language] ?: 1f) }
            .filter { seen.add(it.word) }
            .take(KineticaConstants.TOP_K)
        return Merged(ranked, ranked.firstOrNull(), ranked.count { it.language != predictor.language }, "equal")
    }

    /**
     * Whether another language's [head] may lead a tapped word over the active language's
     * [activeLead]: only when it is at least as frequent, on top of rule c's better fit.
     *
     * Frequency weight, not score: score charges the active reading its tap penalty and the
     * frequency floor lifts a rank-40 000 word within reach, so English `maa` beat Italian
     * `ama`. Over 2 510 captured tapped buffers rule c alone changed 20 commits, none meant in
     * the other language (`comun` to `comin`); with this, none. English `add` (rank 1 767)
     * still leads Polish `asd` (33 860).
     */
    private fun tapLeadAllowed(head: WordCandidate, activeLead: WordCandidate): Boolean =
        head.frequencyWeight >= activeLead.frequencyWeight

}

/** The letters of an all-tap buffer in time order; "" when a stroke is in it. */
internal fun tappedLiteral(list: List<InputToken>, alphabet: Alphabet): String {
    if (list.isEmpty() || list.any { it !is TapToken }) return ""
    val sorted = list.sortedBy { it.tStart }
    val sb = StringBuilder(sorted.size)
    for (t in sorted) {
        val code = (t as TapToken).code
        // A tap read on another script's board, between a language switch and its dictionary
        // loading, has no letter here: it gives no literal, not an index past the alphabet.
        if (code !in 0 until alphabet.size) return ""
        sb.append(alphabet.charOf(code))
    }
    return sb.toString()
}

/**
 * Every key the buffer touched, both thumbs, in time order: a tap at its down, a stroke's key
 * contacts at each entry. A letter equal to the one before it is dropped, unless both are taps:
 * a stroke re-entering a key, or a tap on the key a stroke ended on, is one letter, while two taps
 * type a double letter. A code outside [alphabet] gives "", as the tapped literal does.
 */
internal fun keyLiteral(tokens: List<InputToken>, alphabet: Alphabet): String {
    class Touch(val t: Long, val code: Int, val tap: Boolean)
    val touches = ArrayList<Touch>()
    for (token in tokens) {
        when (token) {
            is TapToken -> touches.add(Touch(token.tStart, token.code, tap = true))
            is SwipeToken -> for (c in token.keyContacts) touches.add(Touch(c.tEnter, c.code, tap = false))
        }
    }
    touches.sortBy { it.t }
    val sb = StringBuilder(touches.size)
    var prev: Touch? = null
    for (touch in touches) {
        if (touch.code !in 0 until alphabet.size) return ""
        val p = prev
        prev = touch
        if (p != null && p.code == touch.code && !(p.tap && touch.tap)) continue
        sb.append(alphabet.charOf(touch.code))
    }
    return sb.toString()
}

/**
 * A list the rescue pass alone produced goes to the bar and not the editor. Of 46
 * labelled buffers it rescued from nothing, 10 led with the word, so a tap is cheaper than a
 * retype on the other 36. A lead that fits well and stands clear commits ([rescueCommits]).
 */
internal fun rescueHeld(m: WordComposer.Merged): WordComposer.Merged {
    val lead = m.tentative
    if (lead == null || m.candidates.any { it.source != WordCandidate.Source.RESCUE }) return m
    if (rescueCommits(lead, m.candidates)) {
        DecodeTrace.log { "rescue commit n=${m.candidates.size} first=${lead.word} d=${lead.dtwDistance}" }
        return m
    }
    DecodeTrace.log { "rescue pick-only n=${m.candidates.size} first=${m.candidates.first().word}" }
    return m.copy(tentative = null, reason = "rescue-only")
}

/** A rescue lead that fits within RESCUE_COMMIT_D and leads alone or RESCUE_COMMIT_CLEAR times the next word. */
internal fun rescueCommits(lead: WordCandidate, list: List<WordCandidate>): Boolean {
    if (lead.dtwDistance > KineticaConstants.RESCUE_COMMIT_D) return false
    val next = list.firstOrNull { it.word != lead.word } ?: return true
    return KineticaConstants.RESCUE_COMMIT_CLEAR > 0f && lead.score >= KineticaConstants.RESCUE_COMMIT_CLEAR * next.score
}
