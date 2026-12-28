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

import com.kinetica.keyboard.engine.models.Dwell
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.engine.models.WordCandidate
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException

/**
 * Turns a merged token sequence into scored word candidates.
 *
 * Pipeline per decode: enumerate alternative merge orders, build a MatchPattern
 * per order, run the Anchored Segmental Trie Search (DFS discovering every
 * (word, segmentation) decomposition, geometric prunes shielding DTW), then
 * DTW-score survivors into a top-K heap. Anchors from taps make patterns
 * highly selective; pure-swipe patterns rely on the endpoint/inner prunes.
 *
 * Thread-confined to the decode thread; [geometry] is swapped from the UI
 * thread and read once per decode.
 */
class WordPredictor(
    val trie: Trie,
    private val bigrams: BigramTable,
    @Volatile var geometry: KeyboardGeometry?,
    private val forms: Map<Int, List<WordForm>> = emptyMap(),
    /** Live per-user commit counts (concurrent map: main thread writes,
     *  decode thread reads); see KineticaConstants.PERSONAL_BOOST. */
    private val personalCounts: Map<String, Int> = emptyMap(),
    /**
     * Live per-user pair counts, keyed "prev\u0000next", both lowercased and folded the way
     * the composer's context is. Same concurrent-map contract as [personalCounts].
     *
     * Strings, not trie node ids as in the bundled [BigramTable]: a learned pair may involve a
     * word the trie does not hold, and those pairs are the coverage this store adds. Empty
     * unless the user switched phrase learning on.
     */
    private val personalBigrams: Map<String, Int> = emptyMap(),
    /**
     * Language code stamped onto every candidate this predictor emits. Empty
     * for the single-language fixtures, so it is defaulted and last.
     */
    val language: String = "",
    /** [LoadedDictionary.learned]: spellings in the trie that the bundled list does not hold. */
    private val learnedOnly: Set<String> = emptySet(),
    /**
     * The rows past the list, decoded beside it or after it ([decodeTiers]). Null where the
     * language ships none.
     */
    val tail: WordPredictor? = null,
    /** [LoadedDictionary.blockedSlips]: slip rows the user blocked, read for their reach only. */
    private val blockedSlips: Set<String> = emptySet(),
    /**
     * Live next-word passes, keyed as [personalBigrams]: how often the idle bar offered a word first
     * after another and the user wrote something else ([KineticaConstants.NEXT_PASS_FADE]). Shared by
     * every resident; empty unless phrase learning is on.
     */
    private val nextPasses: Map<String, Int> = emptyMap(),
) {
    /** The letters this predictor's trie and geometry are spelled in. */
    val alphabet: Alphabet get() = trie.alphabet

    /**
     * Words an apostrophe elides before the next word (`nell` of `nell'altro`), from the keyboard's
     * eliding languages. A stroke over the apostrophe key after one goes on as a new word in the same
     * reading; empty, no join.
     */
    @Volatile var elisionHeads: Set<String> = emptySet()
        set(value) {
            headPrefixNodes = value.flatMapTo(HashSet()) { h -> (1..h.length).map { trie.prefixNode(h.substring(0, it)) } }
                .filter { it >= 0 }.toIntArray()
            field = value
        }

    /**
     * True where a list word takes `'s` as a possessive the list does not spell (`mexico's`): read only
     * where a stroke crossed the apostrophe key, then `s` ends it, on that stroke or, in [ThumbBeam], as
     * either thumb's next letter.
     */
    @Volatile var possessive: Boolean = false

    /**
     * True where a tapped `'` whose touch fell inside a stroke belongs to the stroke's word ([carried]).
     * Off, it is read where it falls in time, as a tap always was.
     */
    @Volatile var ridesApostrophes: Boolean = false

    /** The [fit] (DTW distance) of a lone stroke's best word without the `'` tapped in it at [apostropheAt]. */
    class StrokeAlone(val apostropheAt: Long, val fit: Float)

    /**
     * The last lone stroke a `'` rode, read without it. The words with the `'` are measured against it once every
     * language has answered: one language alone fits another's word badly either way.
     */
    @Volatile var strokeAlone: StrokeAlone? = null
        private set

    /**
     * True with Typing > Tap tolerance on: a word typed with taps only reads each tap out to
     * [KineticaConstants.TAP_ONLY_RADIUS_KW]. The tail takes it from its list at each decode.
     */
    @Volatile var tapOnly: Boolean = false

    /**
     * Apostrophes tapped while a stroke was down, taken out of the buffer for this decode: the reading must
     * hold one, anywhere in the word. The thumb taps the key when it is free, not at the letter.
     */
    internal var carried = 0


    /**
     * The trie nodes that spell an elision head or the start of one. Until a reading leaves them, a
     * buffer crossing the apostrophe key may still join, so the node's own words do not bound the
     * letters the buffer still needs.
     */
    @Volatile internal var headPrefixNodes: IntArray = IntArray(0)
        private set

    /** By letter code: whether the word after an elision may start with it ([KineticaConstants.ELISION_TAIL_LETTERS]). */
    private val elisionTail = BooleanArray(trie.alphabet.size).also { tail ->
        for (c in KineticaConstants.ELISION_TAIL_LETTERS) trie.alphabet.codeOf(c).let { if (it >= 0) tail[it] = true }
    }

    private val dtw = DtwMatcher()
    private val idealScratch = FloatArray(2 * KineticaConstants.RESAMPLE_N)

    /**
     * Trace suffix identifying which dictionary a decode line belongs to.
     * Empty (so single-language traces are unchanged) unless a language was
     * given. With two predictors running per word, the in/out pairs are
     * otherwise told apart only by position.
     */
    private val langTag: String = if (language.isEmpty()) "" else "[$language]"

    /** Commit count for [word], 0 when never committed. */
    fun personalCount(word: String): Int = personalCounts[word.lowercase()] ?: 0

    // The learned words a completion cannot reach under COMPLETION_MAX_EXTRA, as letter codes,
    // and the size of the count map they were read from. Decode thread only. Read again when the
    // map grows; a word reaches the trie only through a load, which builds a new predictor.
    private var longLearned: List<IntArray> = emptyList()
    private var longLearnedFrom = -1

    private fun longLearnedWords(): List<IntArray> {
        val size = personalCounts.size
        if (size == longLearnedFrom) return longLearned
        val reach = KineticaConstants.COMPLETION_MIN_PREFIX + KineticaConstants.COMPLETION_MAX_EXTRA
        val out = ArrayList<IntArray>()
        for ((word, count) in personalCounts) {
            if (count < KineticaConstants.PERSONAL_MERGE_MIN_COUNT) continue
            val codes = alphabet.encode(AccentFolder.fold(word)) ?: continue
            if (codes.size > reach && codes.size <= KineticaConstants.MAX_WORD_LEN) out.add(codes)
        }
        longLearned = out
        longLearnedFrom = size
        return out
    }

    /**
     * The boost [word]'s commit count earns at a perfect fit. A candidate
     * receives this passed through [KineticaConstants.appliedBoost], which
     * fades it out as the candidate's own geometry stops carrying information.
     * Only the DTW abandon budget uses the raw value, because that bound must
     * stay optimistic.
     */
    private fun personalBoost(word: String): Float {
        // The counts are keyed lowercase, as personalCount reads them, so a display form such as
        // "Haus" is lowercased first; only when it holds a capital, which keeps the allocation
        // off every other candidate.
        val key = if (word.any { it.isUpperCase() }) word.lowercase() else word
        val count = personalCounts[key] ?: return 1f
        return 1f + KineticaConstants.PERSONAL_BOOST * kotlin.math.ln(1f + count)
    }

    companion object {
        /** A superseded decode's `decode out` list in the DEV trace: stopped, its words never shown. */
        const val SUPERSEDED_OUT = "<superseded>"

        /**
         * The personal pair store's key: both words lowercase and accent-folded, as the trie
         * holds them. Stored unfolded, `perché` never found its pairs, in the decode or in the
         * next-word bar.
         */
        fun pairKey(prev: String, next: String): String =
            AccentFolder.fold(prev.lowercase()) + "\u0000" + AccentFolder.fold(next.lowercase())

        internal val NO_NODES = IntArray(0)

        /** Every apostrophe keyed: the mask for a piece's own letters, read only at apostrophes. */
        private val ALL_KEYED = BooleanArray(KineticaConstants.MAX_WORD_LEN) { true }
    }

    /**
     * The boost this word earns for having followed [prev] before, in this user's own typing.
     * 1.0 when phrase learning is off, when there is no context, or when the pair has never
     * been seen.
     *
     * The same log shape as [personalBoost], not the bundled table's per-context normalisation,
     * which gives the argmax continuation of every previous word the full cap and so promotes
     * common short continuations. A count-based shape says how often this pair happened and
     * nothing about how it ranks among rivals.
     */
    private fun personalBigramBoost(prev: String?, word: String): Float {
        if (prev == null || personalBigrams.isEmpty()) return 1f
        val count = personalBigrams[pairKey(prev, word)] ?: return 1f
        // Judged here, not when the map is built: a pair reaches the live map the moment it is
        // learned and would otherwise boost until the next dictionary load.
        if (count < KineticaConstants.PERSONAL_PAIR_MIN_COUNT) return 1f
        return 1f + KineticaConstants.PERSONAL_BIGRAM_BOOST * kotlin.math.ln(1f + count)
    }

    /** A word offered before any gesture: what usually follows the previous one. */
    data class NextWord(val word: String, val score: Float, val language: String)

    /**
     * The words that most often follow [prev], strongest first, for the idle bar.
     *
     * Ranked by the bundled pair's count byte, plus the learned pair's weight when [personal]
     * allows it ([KineticaConstants.PERSONAL_NEXT_WEIGHT]): a phrase the user typed twice leads
     * every bundled pair they never typed. A learned pair whose word the dictionary no longer
     * holds (blocked, or never merged) is skipped. Then each offer fades by the times it was passed
     * over ([KineticaConstants.NEXT_PASS_FADE]), so neither kind leads only for having led.
     */
    fun nextWords(prev: String, limit: Int, personal: Boolean): List<NextWord> {
        if (limit <= 0) return emptyList()
        val key = AccentFolder.fold(prev.lowercase())
        val prevId = trie.nodeFor(key)
        val score = HashMap<Int, Float>()
        for ((next, byte) in bigrams.successors(prevId, KineticaConstants.NEXT_WORD_POOL)) {
            if (trie.isWord(next)) score[next] = 1f + KineticaConstants.BIGRAM_BOOST_MAX * byte / 255f
        }
        if (personal && personalBigrams.isNotEmpty()) {
            val prefix = pairKey(key, "")
            for ((k, count) in personalBigrams) {
                if (!k.startsWith(prefix) || count < KineticaConstants.PERSONAL_PAIR_MIN_COUNT) continue
                val node = trie.nodeFor(k.substring(prefix.length))
                if (node < 0) continue
                score[node] = (score[node] ?: 1f) + KineticaConstants.PERSONAL_NEXT_WEIGHT * kotlin.math.ln(1f + count)
            }
        }
        if (personal && nextPasses.isNotEmpty()) {
            val prefix = pairKey(key, "")
            for ((k, passes) in nextPasses) {
                if (passes <= 0 || !k.startsWith(prefix)) continue
                val node = trie.nodeFor(k.substring(prefix.length))
                val s = score[node] ?: continue
                score[node] = 1f + (s - 1f) * fadeAfter(passes)
            }
        }
        return score.entries
            .sortedWith(
                compareByDescending<Map.Entry<Int, Float>> { it.value }
                    .thenByDescending { trie.frequency(it.key) }
                    .thenBy { it.key },
            )
            .take(limit)
            .map { (node, s) -> NextWord(displayOf(node), s, language) }
    }

    /** The share of an offer's weight above 1 kept after [passes] passes. */
    private fun fadeAfter(passes: Int): Float =
        Math.pow(KineticaConstants.NEXT_PASS_FADE.toDouble(), passes.coerceAtMost(KineticaConstants.NEXT_PASS_MAX).toDouble()).toFloat()

    /** The spelling shown for [node]: its most frequent display form, else the trie's own. */
    private fun displayOf(node: Int): String =
        forms[node]?.maxByOrNull { it.freqByte }?.display ?: trie.wordOf(node)

    /**
     * A string is a word when its folded form reaches a word node and it is
     * one of that node's spellings: "perche" folds onto the "perché" node but
     * is not itself a word, so autocorrect can restore the accent.
     */
    fun isWord(word: String): Boolean {
        val w = word.lowercase()
        val node = trie.nodeFor(AccentFolder.fold(w))
        if (node == -1) return false
        val variants = forms[node] ?: return true
        return variants.any { it.display == w }
    }

    /** Whether [word] is a spelling this lexicon holds case and all: `Haus`, not `haus`. */
    /** Whether [word] is a slip row here, as [spellsSlipRow] reads one: a list row at count 1. */
    fun isSlipRow(word: String): Boolean {
        val node = trie.nodeFor(AccentFolder.fold(word.lowercase()))
        return node >= 0 && trie.isWord(node) && trie.frequency(node) <= KineticaConstants.SLIP_ROW_MAX_FREQ_BYTE
    }

    fun holdsExactSpelling(word: String): Boolean {
        val node = trie.nodeFor(AccentFolder.fold(word.lowercase()))
        if (node == -1) return false
        val variants = forms[node] ?: return trie.wordOf(node) == word
        return variants.any { it.display == word }
    }

    /**
     * Whether the bundled list holds [lower] as written, lowercase: a capital learned on it competes
     * with it (`LearnedCase.tier`). Not a word only learning put here, nor a German noun held as `Haus`.
     */
    fun listHoldsLowercase(lower: String): Boolean = lower !in learnedOnly && holdsExactSpelling(lower)

    /**
     * [holdsSpelling], by the bundled list alone. With no primary language a learned spelling would
     * otherwise claim the list it was first filed to, and every later commit would be filed and
     * scored there.
     */
    fun holdsListSpelling(word: String): Boolean = holdsSpelling(word) && word.lowercase() !in learnedOnly

    /**
     * What a commit of [word] tells LanguageMomentum about this language: its frequency byte over
     * 255, or 0 where the list does not hold it. A learned-only spelling scores 0, or a word filed
     * here by mistake pulls the momentum here too.
     */
    fun momentumScore(word: String): Float =
        if (isWordIgnoringCase(word) && word.lowercase() !in learnedOnly) frequencyByte(word).coerceAtLeast(0) / 255f else 0f

    /**
     * Whether [word] is one of this lexicon's spellings as written, case aside. [isWord] reads a key with no
     * display forms as holding every spelling that folds onto it, so English would claim Italian
     * `è` through its `e` and the merge would drop it as shared. Here a key with no forms holds
     * only its own unaccented spelling.
     */
    fun holdsSpelling(word: String): Boolean {
        val w = word.lowercase()
        val folded = AccentFolder.fold(w)
        val node = trie.nodeFor(folded)
        if (node == -1) return false
        val variants = forms[node] ?: return folded == w
        return variants.any { it.display.lowercase() == w }
    }

    /**
     * Whether [word] is a word of this lexicon with its accents left off: `pojsc` for `pójść`.
     * Such letters are not offered back as typed; a real pair like `ze`/`że` holds both spellings
     * and answers false.
     */
    fun leavesAccentsOff(word: String): Boolean {
        val w = word.lowercase()
        if (AccentFolder.fold(w) != w) return false
        val node = trie.nodeFor(w)
        if (node == -1) return false
        val variants = forms[node] ?: return false
        return variants.none { it.display.lowercase() == w }
    }

    /** The frequency byte fw is built from, of [word]'s own spelling; -1 when it is not a word. */
    fun frequencyByte(word: String): Int {
        val w = word.lowercase()
        val node = trie.nodeFor(AccentFolder.fold(w))
        if (node == -1) return -1
        val variants = forms[node] ?: return trie.frequency(node)
        // Its own spelling first, then one that differs only in case: `haus` is held as `Haus`.
        return (variants.firstOrNull { it.display == word } ?: variants.firstOrNull { it.display.lowercase() == w })
            ?.freqByte ?: -1
    }

    /**
     * [isWord], blind to case: `haus` is a word because `Haus` is. For the questions that ask
     * whether a word exists at all, momentum and the reload; autocorrect keeps [isWord], so a
     * tapped `haus` is still corrected to its capital.
     */
    fun isWordIgnoringCase(word: String): Boolean {
        if (isWord(word)) return true
        val w = word.lowercase()
        val variants = forms[trie.nodeFor(AccentFolder.fold(w)).takeIf { it != -1 } ?: return false] ?: return false
        return variants.any { it.display.lowercase() == w }
    }

    /**
     * Whether [s] can still be extended into a word: the folded form reaches any node, word or
     * not.
     *
     * Weaker than [isWord]: `autom` is not a word and must answer true, since a half-typed word
     * is in that state. Spelling variants are not consulted either: a prefix has not chosen its
     * accents yet.
     */
    fun isLivePrefix(s: String): Boolean =
        s.isNotEmpty() && trie.prefixNode(AccentFolder.fold(s.lowercase())) != -1

    /** Whether [node]'s word has display forms; a possessive is read only on one without (`scoreReading` spells it). */
    internal fun hasForms(node: Int): Boolean = forms[node] != null

    /**
     * Whether a tapped `'` after [word] may be its `'s` ([possessive]): a list word, not only learned,
     * with no `'` in it and no display forms, so the decode can spell `marco's`.
     */
    fun takesPossessive(word: String): Boolean {
        if (!possessive || word.isEmpty() || '\'' in word) return false
        val node = trie.nodeFor(AccentFolder.fold(word.lowercase()))
        return node != -1 && trie.isWord(node) && forms[node] == null && holdsListSpelling(word)
    }

    /**
     * [isLivePrefix] by the bundled list alone: a word under [s] that the user did not only learn.
     * A learned Italian elision filed to English (`l'ora`) makes `l'` live there, never listed.
     * The walk stops at [KineticaConstants.LIST_PREFIX_NODES]: a prefix that wide is the list's anyway.
     */
    fun holdsListPrefix(s: String): Boolean {
        if (s.isEmpty()) return false
        val start = trie.prefixNode(AccentFolder.fold(s.lowercase()))
        if (start == -1) return false
        val stack = ArrayDeque<Int>()
        stack.addLast(start)
        var seen = 0
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            if (++seen > KineticaConstants.LIST_PREFIX_NODES) return true
            if (trie.isWord(node)) {
                val variants = forms[node]
                val listed = if (variants == null) {
                    trie.wordOf(node) !in learnedOnly
                } else {
                    variants.any { it.display.lowercase() !in learnedOnly }
                }
                if (listed) return true
            }
            val first = trie.firstChild(node)
            for (i in 0 until trie.childCount(node)) stack.addLast(first + i)
        }
        return false
    }

    /** Whether [word]'s key is a word here, in any spelling. */
    fun holdsKey(word: String): Boolean = trie.nodeFor(AccentFolder.fold(word.lowercase())) != -1

    /**
     * Whether the tail holds [word], as [isWord] reads it or, [ignoringCase], [isWordIgnoringCase].
     * Asked only where a word typed out counts as a word: autospace and a reopened word.
     */
    fun holdsInTail(word: String, ignoringCase: Boolean): Boolean {
        val t = tail ?: return false
        return if (ignoringCase) t.isWordIgnoringCase(word) else t.isWord(word)
    }

    /** [frequencyByte] in the tail, on the list's scale; -1 when the tail does not hold [word]. */
    fun tailFrequencyByte(word: String): Int = tail?.frequencyByte(word) ?: -1

    /** One buffer's candidates from the list and from its tail, each ranked on its own. */
    class Tiers(val list: List<WordCandidate>, val tail: List<WordCandidate>)

    /**
     * Ranked candidates for [tokens]. [context] is the last committed words, oldest first
     * (window of 2). [beam] lets the thumb-cursor beam read the buffer too (per
     * [KineticaConstants.SEARCH_ENGINE]); the composer turns it off for the second language,
     * whose stronger foreign readings would otherwise crowd the active list. The tail's words
     * join behind the list's lead ([TailTier.join]).
     */
    fun decode(tokens: List<InputToken>, context: List<String>, beam: Boolean = true): List<WordCandidate> =
        joined(decodeTiers(tokens, context, beam), tokens)

    /** [tiers] as one list, as [decode] gives it for [tokens]. */
    fun joined(tiers: Tiers, tokens: List<InputToken>): List<WordCandidate> {
        if (tiers.tail.isEmpty()) return tiers.list
        return TailTier.join(tiers.list, tiers.tail, tappedLiteral(tokens, trie.alphabet), ::holdsKey)
    }

    /**
     * The list's decode and the tail's, on one board. With [beside] the tail decodes there while the
     * list decodes here, and this call waits for both: after the list it cost 80% of the JVM p99, beside
     * it 19%. Without it, or once [beside] is shut, the tail decodes here after the list. The tail's own
     * lines are dropped for two of its own, so a trace keeps one `decode in` / `decode out` block per list.
     * Once [stale] says true the decode stops at its next check and lists nothing ([supersededNow]).
     */
    fun decodeTiers(
        tokens: List<InputToken>,
        context: List<String>,
        beam: Boolean = true,
        beside: ExecutorService? = null,
        stale: (() -> Boolean)? = null,
    ): Tiers = withStale(stale) { split(tokens, context, beam, beside, stale).let { Tiers(it.list, it.tail()) } }

    /**
     * [decodeTiers] with the tail left to [Split.tail], so the list can be shown while the tail still
     * decodes beside it. The tail is awaited on this thread, by the caller, before the next decode.
     */
    fun decodeSplit(
        tokens: List<InputToken>,
        context: List<String>,
        beam: Boolean = true,
        beside: ExecutorService? = null,
        stale: (() -> Boolean)? = null,
    ): Split = withStale(stale) { split(tokens, context, beam, beside, stale) }

    private fun split(
        tokens: List<InputToken>,
        context: List<String>,
        beam: Boolean,
        beside: ExecutorService?,
        stale: (() -> Boolean)?,
    ): Split {
        passes.reset(DecodeTrace.enabled)
        val t = tail ?: return Split(decodeList(tokens, context, beam), null, emptyList(), false, stale)
        t.geometry = geometry
        t.tapOnly = tapOnly
        val running = beside?.let { tailBeside(it, t, tokens, context, beam, stale) }
        val list = decodeList(tokens, context, beam)
        if (running != null) return Split(list, running, null, superseded, stale)
        if (supersededNow()) return Split(list, null, emptyList(), true, stale)
        val startNs = if (DecodeTrace.enabled) System.nanoTime() else 0L
        val out = tailDecode(t, tokens, context, beam, stale)
        tailLines(out, System.nanoTime() - startNs)
        if (passes.on) {
            // Decoded here, after the list: the list's thread spent the tail's whole time.
            passes.tailNs = System.nanoTime() - startNs
            passes.tailWaitNs = passes.tailNs
        }
        return Split(list, null, out, false, stale)
    }

    /**
     * A decode's list, and its tail: decoded beside the list and awaited by [tail], or already in hand.
     * A superseded decode's tail is awaited all the same, since it reads the same supplier and stops as
     * soon, and a tail left running would hold its thread for the next decode's; it lists nothing.
     */
    inner class Split internal constructor(
        val list: List<WordCandidate>,
        private var running: Future<Pair<List<WordCandidate>, Long>>?,
        private var out: List<WordCandidate>?,
        private val stopped: Boolean,
        private val stale: (() -> Boolean)?,
    ) {
        /** The tail still decodes beside the list: [tail] will wait for it. */
        val pending: Boolean get() = running != null

        fun tail(): List<WordCandidate> {
            out?.let { return it }
            val f = running ?: return emptyList()
            running = null
            val waitNs = if (DecodeTrace.enabled) System.nanoTime() else 0L
            val got = awaitTail(f)
            val result = if (got == null || stopped || stale?.invoke() == true) {
                emptyList()
            } else {
                tailLines(got.first, got.second)
                DecodeTrace.log { "tail wait$langTag: ${"%.2f".format((System.nanoTime() - waitNs) / 1e6)}ms" }
                if (passes.on) {
                    passes.tailNs = got.second
                    passes.tailWaitNs = System.nanoTime() - waitNs
                }
                got.first
            }
            out = result
            return result
        }
    }

    private fun tailDecode(
        t: WordPredictor,
        tokens: List<InputToken>,
        context: List<String>,
        beam: Boolean,
        stale: (() -> Boolean)?,
    ) = t.withStale(stale) { DecodeTrace.quiet { t.decodeList(tokens, context, beam) } }.map { it.copy(tail = true) }

    /**
     * Whether the decode in progress was superseded: a newer request, a commit or a clear leaves its result
     * unread. Null in the probes, which read every decode. Set for one decode on the thread running it.
     */
    private var stale: (() -> Boolean)? = null

    /** True once [stale] said so in this decode; it stays so until the next decode begins. */
    private var superseded = false

    private inline fun <T> withStale(noinline stale: (() -> Boolean)?, block: () -> T): T {
        this.stale = stale
        superseded = false
        try {
            return block()
        } finally {
            this.stale = null
        }
    }

    /**
     * Read at every pass boundary, every [KineticaConstants.SUPERSEDED_POLL_STEPS] trie steps and every
     * beam letter. A superseded decode returns at once with no list, so the thread it held takes the
     * decode that will be shown: on the phone a lift's decode waited 21-49 ms behind one.
     */
    internal fun supersededNow(): Boolean {
        if (superseded) return true
        val s = stale ?: return false
        if (s()) superseded = true
        return superseded
    }

    private fun tailLines(out: List<WordCandidate>, ownNs: Long) {
        DecodeTrace.log { "tail out$langTag: " + traceList(out) }
        DecodeTrace.log { "tail time$langTag: ${"%.2f".format(ownNs / 1e6)}ms" }
    }

    /** The tail's decode and its own time on [executor]; null once the executor is shut. */
    private fun tailBeside(
        executor: ExecutorService,
        t: WordPredictor,
        tokens: List<InputToken>,
        context: List<String>,
        beam: Boolean,
        stale: (() -> Boolean)?,
    ): Future<Pair<List<WordCandidate>, Long>>? = try {
        executor.submit(
            Callable {
                val startNs = System.nanoTime()
                tailDecode(t, tokens, context, beam, stale) to System.nanoTime() - startNs
            },
        )
    } catch (e: RejectedExecutionException) {
        null
    }

    /**
     * The tail's result, or null when this thread was interrupted waiting; a tail that threw
     * rethrows here, on the list's thread, as it would have decoding here.
     */
    private fun <T> awaitTail(f: Future<T>): T? = try {
        f.get()
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (e: ExecutionException) {
        throw (e.cause as? RuntimeException) ?: IllegalStateException("a tail decode died on its executor", e.cause)
    }

    private fun decodeList(tokens: List<InputToken>, context: List<String>, beam: Boolean): List<WordCandidate> {
        val g = geometry ?: return emptyList()
        // A board in another script, for the moment a language switch leaves them apart.
        if (g.alphabet !== trie.alphabet) return emptyList()
        if (tokens.isEmpty() || tokens.size > KineticaConstants.MAX_WORD_LEN) return emptyList()
        // Timed only under a trace sink, so a release build pays nothing for it.
        val startNs = if (DecodeTrace.enabled) System.nanoTime() else 0L
        DecodeTrace.log { "decode in$langTag: " + tokens.sortedBy { it.tStart }.joinToString(" ") { traceToken(it) } + " ctx=$context" }
        val prevWord = context.lastOrNull()?.let { AccentFolder.fold(it.lowercase()) }
        val prevWordId = prevWord?.let { trie.nodeFor(it) } ?: -1
        beginPieces(tokens, g)
        saturation = saturationOf(tokens)

        val touch = keyTouches(tokens, g)
        if (touch.isEmpty()) return finish(decodeRiding(tokens, g, prevWordId, prevWord, beam), startNs)
        // A short stroke that lifts on the apostrophe key may be the key touched off its edge: read both ways.
        DecodeTrace.log { "  apostrophe touch t=${touch.values.joinToString(",") { it.tStart.toString() }}" }
        val asDrawn = decodeRiding(tokens, g, prevWordId, prevWord, beam)
        if (supersededNow()) return finish(emptyList(), startNs)
        val asKey = decodeRiding(tokens.map { touch[it] ?: it }, g, prevWordId, prevWord, beam)
        val best = LinkedHashMap<String, WordCandidate>()
        for (c in asDrawn + asKey) {
            val had = best[c.word]
            if (had == null || c.score > had.score) best[c.word] = c
        }
        return finish(best.values.sortedByDescending { it.score }.take(KineticaConstants.TOP_K), startNs)
    }

    private fun decodeRiding(
        tokens: List<InputToken>,
        g: KeyboardGeometry,
        prevWordId: Int,
        prevWord: String?,
        beam: Boolean,
    ): List<WordCandidate> {
        val riding = ridingApostrophes(tokens)
        if (riding.isEmpty()) return decodeBuffer(tokens, g, prevWordId, prevWord, beam)
        DecodeTrace.log { "  apostrophe rides t=${riding.joinToString(",") { it.tStart.toString() }}" }
        val rest = tokens.filter { it !in riding }
        val stroke = rest.singleOrNull() as? SwipeToken
        if (stroke != null) {
            val own = decodeBuffer(rest, g, prevWordId, prevWord, beam).firstOrNull()?.dtwDistance ?: Float.MAX_VALUE
            strokeAlone = StrokeAlone(riding.first().tStart, own)
        }
        carried = riding.size
        try {
            return decodeBuffer(rest, g, prevWordId, prevWord, beam)
        } finally {
            carried = 0
        }
    }

    /**
     * Short strokes that lift on the apostrophe key, each as the tapped `'` it may be: a touch aimed at the
     * key lands on `l` beside it (0.5 kw wide) and slides on. Timed at the first sample on the key.
     */
    private fun keyTouches(tokens: List<InputToken>, g: KeyboardGeometry): Map<InputToken, TapToken> {
        val a = trie.alphabet.apostrophe
        if (a < 0 || !g.hasApostropheKey) return emptyMap()
        var out: HashMap<InputToken, TapToken>? = null
        for (t in tokens) {
            if (t !is SwipeToken || t.arcLen > KineticaConstants.APOSTROPHE_TOUCH_ARC_KW || t.keyContacts.size > 1) continue
            val end = t.rawPath.lastOrNull() ?: continue
            // Anywhere on the key: a touch is not a pass, and the lifts sat 0.59 kw from its centre.
            if (!g.insideInflated(end.x, end.y, a, 0f)) continue
            val on = t.rawPath.firstOrNull { g.insideInflated(it.x, it.y, a, 0f) } ?: continue
            (out ?: HashMap<InputToken, TapToken>().also { out = it })[t] = TapToken.apostrophe(t.streamId, a, on.t)
        }
        return out ?: emptyMap()
    }

    /**
     * Tapped apostrophes whose touch fell inside a stroke: the other thumb gave `'` while this one drew, so
     * it belongs to the stroke's word, not to the stroke's letter under it at that moment (`c'era` with the
     * tap between `r` and `a`).
     */
    private fun ridingApostrophes(tokens: List<InputToken>): List<TapToken> {
        val a = trie.alphabet.apostrophe
        if (a < 0 || !ridesApostrophes) return emptyList()
        var out: ArrayList<TapToken>? = null
        for (t in tokens) {
            if (t !is TapToken || t.code != a || t.x != TapToken.NO_KEY_KW) continue
            if (tokens.none { it is SwipeToken && t.tStart >= it.tStart && t.tStart <= it.tEnd }) continue
            (out ?: ArrayList<TapToken>().also { out = it }).add(t)
        }
        return out ?: emptyList()
    }

    private fun decodeBuffer(
        tokens: List<InputToken>,
        g: KeyboardGeometry,
        prevWordId: Int,
        prevWord: String?,
        beam: Boolean,
    ): List<WordCandidate> {
        var lap = passes.now()
        val heap = CandidateHeap(KineticaConstants.TOP_K)
        val seqs = MergeAlternatives.sequences(tokens, dtw)
        passes.countOrders(seqs.size)
        val patterns = ArrayList<List<Matcher>>(4)
        for (seq in seqs) {
            patterns.add(Matcher.buildPattern(seq, g) ?: continue)
        }
        // The keys each swipe came within R_INNER_KW of but never touched. 45% of labelled
        // buffers are a gesture that never contacts some letter of its own word, and a capture's
        // contact list alone cannot tell a crossing hysteresis dropped from a corner the thumb
        // cut. `nearPath` is computed from the real resampled path, so here it can. Logged once,
        // off the primary pattern, so a dense buffer does not repeat it per sequence variant.
        if (DecodeTrace.enabled) {
            val line = nearMissLine(patterns.firstOrNull().orEmpty(), g)
            if (line != null) DecodeTrace.log { line }
        }
        // Which search reads a swipe buffer: the passes below (1), the thumb-cursor beam
        // alone (2), or both into one heap (3), the beam last so every pass sees the heap it
        // would see without it. An all-tap buffer always takes the passes, which own tap
        // completion and transposition.
        val engine = KineticaConstants.SEARCH_ENGINE
        val beamReads = beam && engine != 1 && ThumbBeam.applies(seqs.first(), patterns.firstOrNull())
        lap = passes.lap(PassClock.SEQ, lap)
        if (beamReads && engine == 2) {
            ThumbBeam(this, g, seqs.first(), patterns.first(), heap, prevWordId, prevWord).run()
            return heap.sortedByScoreDesc()
        }
        for (p in patterns) {
            if (supersededNow()) return emptyList()
            Search(p, g, prevWordId, prevWord, heap, fuzzyAnchors = false).run()
        }
        lap = passes.lap(PassClock.SEARCH, lap)
        if (supersededNow()) return emptyList()
        // One more pass over the primary sequence in which the search places its own cuts. The
        // generators above commit to a cut before anything knows which word is being spelled,
        // and that guess costs 104 of 899 labelled buffers, 97 of them a lead. Only the primary
        // sequence is cut: the alternatives are already a guess at a cut, and cutting them
        // again multiplies work for readings this pass reaches directly.
        val primary = seqs.firstOrNull()
        var cutBegan = false
        if (heap.count < KineticaConstants.TOP_K && primary != null && primary.any { it is SwipeToken }) {
            val p = patterns.firstOrNull()
            if (p != null && p.size == primary.size) {
                cutBegan = true
                val cuts = cutCandidates(primary)
                if (cuts.isNotEmpty()) {
                    Search(
                        p, g, prevWordId, prevWord, heap, fuzzyAnchors = false,
                        itemStart = LongArray(primary.size) { primary[it].tStart },
                        srcOf = Array(primary.size) { primary[it] as? SwipeToken },
                        cuts = cuts,
                    ).run()
                }
            }
        }
        lap = passes.lap(PassClock.CUT, lap, cutBegan)
        if (supersededNow()) return emptyList()

        // The two-thumb pass: one cursor per thumb, a cut wherever the reading hands over,
        // and a bounded step back in time at each hand-over, so a thumb that reached its key
        // before the other left the letter before it still reads in the word's order.
        var streamBegan = false
        if (primary != null && streamGateOpen(heap)) {
            val p = patterns.firstOrNull()
            val plan = if (p != null) streamPlan(primary, p) else null
            if (plan != null) {
                streamBegan = true
                Search(p!!, g, prevWordId, prevWord, heap, fuzzyAnchors = false, plan = plan).run()
            }
        }
        lap = passes.lap(PassClock.STREAM, lap, streamBegan)
        if (supersededNow()) return emptyList()

        // Fallback passes for sparse results: relaxed anchors (adjacent-key
        // typos, slightly missed taps in merged input), then transpositions
        // for all-tap sequences ("hte" -> "the"). A short tapped word runs them on a full
        // list too: its own completions fill it, and the word one key off is never read.
        val shortTaps = tokens.size <= KineticaConstants.TAP_FALLBACK_FULL_HEAP_MAX_TAPS && tokens.all { it is TapToken }
        val tapsBegan = heap.count < KineticaConstants.TOP_K || shortTaps
        if (tapsBegan) {
            // Letters that spell a slip row (`jt`, `kr`) read the next row's far diagonal too: the slip's
            // own row is junk, and the word meant sits one key up, past FUZZY_TAP_RADIUS_KW.
            val slip = shortTaps && spellsSlipRow(tokens)
            val radius = if (slip) {
                DecodeTrace.log { "  slip reach r=${KineticaConstants.SLIP_TAP_RADIUS_KW}" }
                KineticaConstants.SLIP_TAP_RADIUS_KW
            } else if (tapOnly && tokens.all { it is TapToken }) {
                DecodeTrace.log { "  tap tolerance r=${KineticaConstants.TAP_ONLY_RADIUS_KW}" }
                KineticaConstants.TAP_ONLY_RADIUS_KW
            } else {
                KineticaConstants.FUZZY_TAP_RADIUS_KW
            }
            for (p in patterns) {
                if (p.any { it is Matcher.Anchor }) {
                    Search(p, g, prevWordId, prevWord, heap, fuzzyAnchors = true, tapRadius = radius, upOnly = slip).run()
                }
            }
            val primary = patterns.firstOrNull()
            if (primary != null && tokens.all { it is TapToken } && primary.size >= 2) {
                for (tp in transposedPatterns(primary)) {
                    Search(
                        tp, g, prevWordId, prevWord, heap, fuzzyAnchors = false,
                        basePenalty = KineticaConstants.TRANSPOSE_PENALTY,
                    ).run()
                }
            }
            // One tap too many or one letter never tapped, only when the letters as typed are
            // no word and no start of one: ungated, `moltep` led `molte` over `molteplici`.
            if (primary != null && tokens.all { it is TapToken } && primary.size >= KineticaConstants.TAP_EDIT_MIN_TAPS &&
                KineticaConstants.TAP_EDIT_PEN_KW >= 0f && heap.sortedByScoreDesc().none { it.source.spelledAsTyped() }
            ) {
                Search(primary, g, prevWordId, prevWord, heap, fuzzyAnchors = false, edits = true).run()
            }
        }
        lap = passes.lap(PassClock.TAPS, lap, tapsBegan)
        if (supersededNow()) return emptyList()
        // Rescue: the lead fits its gesture poorly, which is where retyped words
        // sit (median d 0.59 against 0.25 for accepted commits), or nothing was
        // found. One more pass reads the refused gates as costs, under its own budget.
        val first = seqs.firstOrNull()
        var rescueBegan = false
        if (first != null && first.any { it is SwipeToken } && KineticaConstants.RESCUE_MIN_LEAD_D.isFinite()) {
            val lead = heap.best()
            val p = patterns.firstOrNull()
            if (p != null && (lead == null || lead.dtwDistance > KineticaConstants.RESCUE_MIN_LEAD_D)) {
                rescueBegan = true
                Search(
                    p, g, prevWordId, prevWord, heap, fuzzyAnchors = false,
                    plan = streamPlan(first, p), rescue = true,
                ).run()
            }
        }
        lap = passes.lap(PassClock.RESCUE, lap, rescueBegan)
        if (supersededNow()) return emptyList()
        if (!beamReads) {
            val out = heap.sortedByScoreDesc()
            passes.lap(PassClock.FIN, lap)
            return out
        }
        // The beam scores into a copy of the passes' heap, so its abandon budget starts where
        // theirs ended, and may add at most BEAM_MAX_NEW words: a better reading still leads,
        // and the passes' own list keeps its order behind it.
        val found = heap.sortedByScoreDesc()
        val beamHeap = CandidateHeap(KineticaConstants.TOP_K)
        for (c in found) beamHeap.offer(c)
        ThumbBeam(this, g, seqs.first(), patterns.first(), beamHeap, prevWordId, prevWord).run()
        lap = passes.lap(PassClock.BEAM, lap)
        if (supersededNow()) return emptyList()
        // A stray tap inside a long two-thumb word leaves the word no reading at all. When the lead
        // fits poorly, one more run reads one tap as no letter, with its own width and attempts: inside
        // the first run such readings took both from the word typed.
        val lead = beamHeap.best()
        if (seqs.first().size >= 3 && seqs.first().any { it is TapToken } &&
            (lead == null || lead.dtwDistance > KineticaConstants.RESCUE_MIN_LEAD_D)
        ) {
            ThumbBeam(this, g, seqs.first(), patterns.first(), beamHeap, prevWordId, prevWord, dropsTap = true).run()
            lap = passes.lap(PassClock.STRAY, lap)
        }
        val out = mergeBeam(found, beamHeap.sortedByScoreDesc())
        passes.lap(PassClock.FIN, lap)
        return out
    }

    /**
     * True when the taps, in time order, spell a slip row: a list row at count 1. A row the user
     * learned is merged at a higher count and is no slip. One the user blocked has no node and
     * keeps its reach: blocking `jt` asks for `it`, never for `jr`.
     */
    private fun spellsSlipRow(tokens: List<InputToken>): Boolean {
        val sb = StringBuilder(tokens.size)
        for (t in tokens.sortedBy { it.tStart }) {
            val code = (t as? TapToken)?.code ?: return false
            if (code < 0 || code >= trie.alphabet.letterCount) return false
            sb.append(trie.alphabet.charOf(code))
        }
        val node = trie.nodeFor(sb)
        if (node >= 0 && trie.isWord(node) && trie.frequency(node) <= KineticaConstants.SLIP_ROW_MAX_FREQ_BYTE) return true
        return blockedSlips.isNotEmpty() && sb.toString() in blockedSlips
    }

    /**
     * The passes' list, re-scored where the beam read a word better, plus the beam's own words
     * that outscore the passes' lead, at most BEAM_MAX_NEW of them. Below the lead a beam word
     * only takes a free slot: pushing the passes' tail out loses `sarei`, a free slot holds
     * `landscape`. When the passes found nothing, the beam's list is the list.
     */
    private fun mergeBeam(passes: List<WordCandidate>, beam: List<WordCandidate>): List<WordCandidate> {
        if (passes.isEmpty()) return beam
        val known = passes.mapTo(HashSet()) { it.word }
        val lead = passes.first().score
        val out = ArrayList<WordCandidate>(KineticaConstants.TOP_K)
        var added = 0
        var filled = 0
        for (c in beam) {
            if (c.word in known) continue
            if (added < KineticaConstants.BEAM_MAX_NEW && c.score > lead) {
                out.add(c)
                added++
            } else if (passes.size + added + filled < KineticaConstants.TOP_K) {
                out.add(c)
                filled++
            }
        }
        val byWord = beam.associateBy { it.word }
        for (c in passes) out.add(byWord[c.word]?.takeIf { it.score > c.score } ?: c)
        out.sortByDescending { it.score }
        return if (out.size > KineticaConstants.TOP_K) out.subList(0, KineticaConstants.TOP_K) else out
    }

    /** The ranked list's trace lines, which every decode ends with. */
    private fun finish(out: List<WordCandidate>, startNs: Long): List<WordCandidate> {
        // Full score components per candidate: rank upsets are usually decided by fw/boost
        // arithmetic, not geometry. Every factor of score = fw * geo * bm * pb * pbm * ck is
        // printed, so a captured row closes arithmetically. `geo` is the term as applied: the
        // buffer's cap (0.5, or 0.9 on a long stroke) or none for a beam reading, so it is not a
        // function of `d` alone. It comes after the source, so older parsers' groups hold. `bm` and `pb` are the applied
        // values, after their fit conditions (appliedBoost): `pb` reads 1.0 on a word with no
        // commits and on a reinforced word whose fit landed past GEO_SATURATION_KW, and `bm`
        // reads its attenuated value there. A `bm` or `pb` between 1.0 and its raw value shows
        // the fade firing; 1.0 past one key hop is its far end.
        //
        // `ck` reads UNCONTACTED_LETTER_KEEP once per never-touched letter, so 0.85 is one such
        // letter, 0.72 two, and 1.0 either a clean reading or a buffer with no contacts to judge
        // by, which the trace's own `keys=` settles. It also carries shortReadingKeep: a value
        // off those steps is a word shorter than its long stroke.
        // Only a decode that found pieces an earlier one built writes it, so a cold decode's block is unchanged.
        if (piecesKept > 0) DecodeTrace.log { "  carry kept=$piecesKept built=${piecesBuilt - piecesKept}" }
        DecodeTrace.log { "decode out$langTag: " + if (superseded) SUPERSEDED_OUT else traceList(out) }
        // The phone's own decode cost, which the JVM corpus can only bound from below.
        DecodeTrace.log { "decode time$langTag: ${"%.2f".format((System.nanoTime() - startNs) / 1e6)}ms" }
        if (passes.on) passes.listNs = System.nanoTime() - startNs
        return if (superseded) emptyList() else out
    }

    private fun traceList(out: List<WordCandidate>): String = if (out.isEmpty()) "<empty>" else
        out.take(5).joinToString(" ") {
            "${it.word}(d=${(it.dtwDistance * 100).toInt() / 100f}," +
                "s=${(it.score * 1000).toInt() / 1000f}," +
                "fw=${(it.frequencyWeight * 100).toInt() / 100f}," +
                "bm=${(it.bigramMultiplier * 100).toInt() / 100f}," +
                "pb=${(it.personalBoost * 100).toInt() / 100f}," +
                "ck=${(it.contactKeep * 100).toInt() / 100f}," +
                "pbm=${(it.personalBigram * 100).toInt() / 100f},${it.source}," +
                "geo=${(it.geo * 1000).toInt() / 1000f})"
        }

    /**
     * The stream pass alone, whatever [KineticaConstants.STREAM_SEARCH_GATE] says, so a test
     * can check its own rules without the other passes finding the same words first.
     */
    internal fun streamPassOnly(tokens: List<InputToken>): List<WordCandidate> {
        val g = geometry ?: return emptyList()
        dropPieces()
        saturation = saturationOf(tokens)
        val heap = CandidateHeap(KineticaConstants.TOP_K)
        val primary = MergeAlternatives.sequences(tokens, dtw).firstOrNull() ?: return emptyList()
        val p = Matcher.buildPattern(primary, g) ?: return emptyList()
        val plan = streamPlan(primary, p) ?: return emptyList()
        Search(p, g, -1, null, heap, fuzzyAnchors = false, plan = plan).run()
        return heap.sortedByScoreDesc()
    }

    private fun streamGateOpen(heap: CandidateHeap): Boolean = when (KineticaConstants.STREAM_SEARCH_GATE) {
        1 -> heap.count < KineticaConstants.TOP_K
        3 -> true
        else -> false
    }

    /**
     * Each thumb's items in time order, for the stream pass, or null when the buffer is not
     * two thumbs with at least one swipe between them.
     */
    private fun streamPlan(primary: List<InputToken>, pattern: List<Matcher>): StreamPlan? {
        if (pattern.size != primary.size || primary.none { it is SwipeToken }) return null
        val byStream = Array(StreamId.values().size) { ArrayList<Int>() }
        for ((i, t) in primary.withIndex()) byStream[t.streamId.ordinal].add(i)
        if (byStream.any { it.isEmpty() }) return null
        return StreamPlan(
            Array(byStream.size) { s -> byStream[s].map { pattern[it] } },
            Array(byStream.size) { s -> byStream[s].map { primary[it] } },
            cutCandidates(primary),
        )
    }

    /**
     * Where the other thumb was busy inside each swipe: the times a cut is worth trying.
     *
     * The same evidence the generators draw on, the other stream's token boundaries and its
     * key-contact entries: a cut nothing in the input points at is a guess. Times land strictly
     * inside the swipe and are capped, since each one is a branch the search has to walk.
     */
    private fun cutCandidates(primary: List<InputToken>): Map<SwipeToken, LongArray> {
        val out = HashMap<SwipeToken, LongArray>()
        for ((i, tok) in primary.withIndex()) {
            if (tok !is SwipeToken) continue
            val times = sortedSetOf<Long>()
            for ((k, o) in primary.withIndex()) {
                if (k == i || o.streamId == tok.streamId) continue
                for (t in longArrayOf(o.tStart, o.tEnd)) {
                    if (t > tok.tStart && t < tok.tEnd) times.add(t)
                }
                if (o is SwipeToken) {
                    for (c in o.keyContacts) {
                        if (c.tEnter > tok.tStart && c.tEnter < tok.tEnd) times.add(c.tEnter)
                    }
                }
            }
            if (times.isEmpty()) continue
            out[tok] = times.take(KineticaConstants.MAX_SEARCH_CUT_TIMES).toLongArray()
        }
        return out
    }

    /** Compact token label for DecodeTrace: type, stream, letter/interval. */
    private fun traceToken(t: InputToken): String = when (t) {
        is TapToken -> "tap[${alphabet.charOf(t.code)},${t.streamId},t=${t.tStart}]"
        is SwipeToken -> "swipe[${t.streamId},t=${t.tStart}..${t.tEnd}" +
            (if (t.softStart) ",softStart" else "") + (if (t.softEnd) ",softEnd" else "") +
            // Contact letters make a captured gesture reconstructible as a golden fixture;
            // without them a failing buffer's swipe paths are unknowable.
            //
            // Contact times too: letters show which keys each thumb crossed but not when, and
            // two overlapping swipes carry one event time between them, so the handovers a
            // reading needs are only here, on both streams' shared clock. Offsets are relative
            // to the token's own tStart; absolute device uptime is six digits of noise.
            (if (t.keyContacts.isEmpty()) "" else {
                t.keyContacts.joinToString(",", ",keys=") {
                    "${alphabet.charOf(it.code)}@${it.tEnter - t.tStart}-${it.tExit - t.tStart}"
                }
            }) +
            // Dwell span, peak displacement and sample count. Displacement is
            // here because times alone cannot constrain DWELL_RADIUS_KW.
            (if (t.dwells.isEmpty()) "" else {
                t.dwells.joinToString(";", ",dwell=") { d ->
                    "${d.tEnter}-${d.tExit}/${dwellSpanKw(t, d)}kw/${d.exitIdx - d.enterIdx + 1}n"
                }
            }) +
            // Arc and sampling, appended last because TraceReplay's swipe pattern
            // requires `keys=` to follow the interval, and a field inserted between them
            // silently stops every committed fixture from parsing.
            //
            // Arc is what a reconstruction destroys: a replayed buffer is a clean polyline
            // through the contacted keys, shorter than the thumb's path, and arc decides
            // minLetters and both length bands (a recorded `provando` piece fails on the
            // device at arc 3.20 kw, where the word needs one letter).
            //
            // Sample count and mean interval show whether a contact can be missed: one is recorded only
            // when a sample lands inside a different key's rect after leaving the current
            // key's inflated one (GestureStream.addPoint), so a key crossed between two
            // samples would record nothing.
            ",arc=${(t.arcLen * 100).toInt() / 100f}" +
            ",n=${t.rawPath.size}/${(t.tEnd - t.tStart) / maxOf(1, t.rawPath.size - 1)}ms" +
            "]"
    }

    /** Peak displacement (kw, 2dp) of [d]'s samples from where the run began. */
    private fun dwellSpanKw(t: SwipeToken, d: Dwell): Float {
        val path = t.rawPath
        if (d.enterIdx !in path.indices || d.exitIdx !in path.indices) return -1f
        val a = path[d.enterIdx]
        var peak = 0f
        for (i in d.enterIdx..d.exitIdx) {
            val dx = path[i].x - a.x
            val dy = path[i].y - a.y
            val dist = kotlin.math.sqrt(dx * dx + dy * dy)
            if (dist > peak) peak = dist
        }
        return (peak * 100).toInt() / 100f
    }

    /**
     * Autocorrect decision at a word delimiter: replace only when the literal
     * tap string is not a word and the best candidate's *geometric* confidence
     * clears the threshold. Frequency and context chose which alternative;
     * confidence decides whether to act at all.
     */
    fun autocorrectTarget(
        literal: String,
        candidates: List<WordCandidate>,
        confidenceThreshold: Float,
    ): WordCandidate? {
        if (literal.isEmpty() || isWord(literal)) return null
        val best = candidates.firstOrNull() ?: return null
        // Completions are pick-only: the bar may offer "the" for t,h, but a
        // delimiter keeps the typed letters.
        if (best.source == WordCandidate.Source.COMPLETION) return null
        if (best.word == literal) return null
        val confidence = 1f / (1f + best.dtwDistance)
        return if (confidence > confidenceThreshold) best else null
    }

    /**
     * The autocorrection a delimiter applies to a tapped word, or null to keep the letters.
     *
     * Only [lead] may correct, the candidate [WordComposer.merge] cleared to lead, and never
     * the head of the list. They differ in one case: the active language decoded nothing, the
     * head is a word from the other language the merge refused, and correcting to it would
     * turn Italian `conquesta` into English `conquests`. With one language they are the same
     * candidate, so single-language autocorrect is unchanged.
     *
     * Letters that spell a word yield only to a lead scoring TAP_LITERAL_YIELD_RATIO times
     * [literalScore], their own best reading in either list (`WordComposer.literalScore`): a junk
     * list row (`kr`, 231 uses) gives way to `or`, a word of the other language (`ti`, `bene`) is
     * kept. Without [literalScore] they are written as typed, as before.
     */
    fun tapAutocorrect(
        literal: String,
        lead: WordCandidate?,
        confidenceThreshold: Float,
        literalScore: Float = Float.NaN,
    ): WordCandidate? {
        if (lead == null || literal.isEmpty() || !isWord(literal)) {
            return autocorrectTarget(literal, listOfNotNull(lead), confidenceThreshold)
        }
        val ratio = KineticaConstants.TAP_LITERAL_YIELD_RATIO
        if (ratio < 0f || literalScore.isNaN()) return null
        if (lead.source == WordCandidate.Source.COMPLETION || lead.word.equals(literal, ignoreCase = true)) return null
        if (lead.score < ratio * literalScore) return null
        val confidence = 1f / (1f + lead.dtwDistance)
        return if (confidence > confidenceThreshold) lead else null
    }

    private fun transposedPatterns(pattern: List<Matcher>): List<List<Matcher>> {
        val out = ArrayList<List<Matcher>>()
        for (i in 0 until pattern.size - 1) {
            val a = pattern[i] as? Matcher.Anchor ?: continue
            val b = pattern[i + 1] as? Matcher.Anchor ?: continue
            if (a.code == b.code) continue
            val v = ArrayList(pattern)
            v[i] = b
            v[i + 1] = a
            out.add(v)
        }
        return out
    }

    /** The stream pass's input: each thumb's matchers and tokens in time order, and cut times. */
    private class StreamPlan(
        val items: Array<List<Matcher>>,
        val tokens: Array<List<InputToken>>,
        val cuts: Map<SwipeToken, LongArray>,
    )

    /**
     * One cut: the head's Segment, and the tail's token (so it can be cut again) and Segment, built
     * the first time a search resumes the tail. Most heads find no reading before it is due.
     */
    private inner class Halves(
        val head: Matcher.Segment,
        private val cut: MergeAlternatives.Cut,
        private val g: KeyboardGeometry,
    ) {
        private var resumed: Tail? = null

        val tailStart: Long get() = cut.tailStart
        val tailToken: SwipeToken get() = tail().token
        val tail: Matcher.Segment get() = tail().segment

        private fun tail(): Tail = resumed ?: tailOf(cut, g).also { resumed = it }
    }

    /**
     * A tail and its Segment, one per (swipe, resume sample): two cuts resuming at the same sample
     * share it, so the cuts made in it are found once by its token.
     */
    private class Tail(val token: SwipeToken, private val g: KeyboardGeometry) {
        private var built: Matcher.Segment? = null
        val segment: Matcher.Segment get() = built ?: Matcher.buildSegment(token, g).also { built = it }
    }

    private fun tailOf(cut: MergeAlternatives.Cut, g: KeyboardGeometry): Tail {
        val perSwipe = tailMemo.getOrPut(cut.src) { HashMap() }
        return perSwipe[cut.from] ?: Tail(cut.tail(), g).also {
            perSwipe[cut.from] = it
            piecesBuilt++
        }
    }

    // A word's halves, per (swipe, cut time), and its tails, per (swipe, resume sample): the cut,
    // stream and rescue passes cut the same swipes at the same times, and each lift decodes the
    // buffer so far, so the next decode cuts them again. Built per pass, halves were 40% of the
    // stream pass's samples on two-thumb long buffers. Kept while a word's buffer grows on one board
    // ([beginPieces]); each is a pure function of its token, its time and the board. Decode thread only.
    /** The score's saturation for the decode in progress, from its buffer's swiped arc. */
    private var saturation = KineticaConstants.GEO_SATURATION_KW
    private val cutMemo = HashMap<SwipeToken, HashMap<Long, Halves?>>()
    private val ownMemo = HashMap<SwipeToken, HashMap<Long, Halves?>>()
    private val tailMemo = HashMap<SwipeToken, HashMap<Int, Tail>>()

    /** The buffer and board the pieces were built for; pieces built in all, and those an earlier decode built. */
    private var piecesOf: List<InputToken> = emptyList()
    private var piecesOn: KeyboardGeometry? = null
    private var piecesBuilt = 0
    private var piecesKept = 0

    /**
     * Keeps the pieces when [tokens] still holds every token the last decode read, on the same board
     * object: the buffer grew by a lift, or the same buffer decodes again. A new word, a backspace in
     * the word or another board drops them, so only one word's pieces are ever held.
     */
    private fun beginPieces(tokens: List<InputToken>, g: KeyboardGeometry) {
        val grows = g === piecesOn && piecesOf.all { last -> tokens.any { it === last } }
        if (!grows) dropPieces()
        piecesOf = tokens.toList()
        piecesOn = g
        piecesKept = piecesBuilt
    }

    private fun dropPieces() {
        cutMemo.clear()
        ownMemo.clear()
        tailMemo.clear()
        piecesOf = emptyList()
        piecesOn = null
        piecesBuilt = 0
        piecesKept = 0
    }

    /** The tokens the kept pieces are built from, by identity: tests read that one word's are held. */
    internal fun pieceSources(): Set<SwipeToken> {
        val out = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<SwipeToken, Boolean>())
        out.addAll(cutMemo.keys)
        out.addAll(ownMemo.keys)
        out.addAll(tailMemo.keys)
        return out
    }

    /** Children in frequency order, kept for the predictor's life; decode thread only. */
    private val freqOrder by lazy(LazyThreadSafetyMode.NONE) { ChildOrder(trie) }

    /** The last [decodeTiers]' time by pass, for the DEV build's latency line; read on this thread only. */
    internal val passes = PassClock()

    private fun saturationOf(tokens: List<InputToken>): Float {
        var arc = 0f
        for (t in tokens) if (t is SwipeToken) arc += t.arcLen
        return KineticaConstants.saturationFor(arc)
    }

    /** How scoring one reading ended, for the calling pass's own counters. */
    internal enum class Scored { OFFERED, BOUND, PATHLESS, OVER_BUDGET }

    /**
     * Scores the word at [node], spelled by [letters] to [depth], against [pieceCount] pieces,
     * and offers it to [heap]. Piece `pi` is `pieceSeg[pi]` drawn through letters
     * `pieceFrom[pi]` until `pieceTo[pi]` of `pieceLetters[pi]`, or of the word itself when
     * [pieceLetters] is null: the DFS reads contiguous stretches of the word, a thumb-cursor
     * search the thumb's own subsequence.
     */
    internal fun scoreReading(
        g: KeyboardGeometry,
        heap: CandidateHeap,
        prevWordId: Int,
        prevWord: String?,
        node: Int,
        letters: IntArray,
        depth: Int,
        pieceCount: Int,
        pieceSeg: Array<Matcher.Segment?>,
        pieceLetters: Array<IntArray?>?,
        pieceFrom: IntArray,
        pieceTo: IntArray,
        tapPen: Float,
        contactKeep: Float,
        source: WordCandidate.Source,
        unsaturated: Boolean = false,
        /** Apostrophes read at the key, by letter index: vertices of the ideal path. Null: all free. */
        keyed: BooleanArray? = null,
        /** Letters before an elision join, `'` included: the word's forms are spelled after them. */
        prefixLen: Int = 0,
    ): Scored {
        // An elision stands only before a vowel or `h`: a join whose word starts otherwise is no reading.
        if (prefixLen in 1 until depth && !elisionTail[letters[prefixLen]]) return Scored.BOUND
        val fw = KineticaConstants.FREQ_WEIGHT_FLOOR +
            (1f - KineticaConstants.FREQ_WEIGHT_FLOOR) * trie.frequency(node) / 255f
        val bm = bigrams.multiplier(prevWordId, node)
        val variants = forms[node]
        val word: String?
        // The abandon budget must use the best score this node can still reach, every boost
        // included (word, context and pair), or a boosted word would be abandoned on its
        // unboosted numerator. So it takes the unattenuated values: the fit is not known yet,
        // and the bound has to stay optimistic. Too loose costs latency, too tight drops a
        // winner (see maxDTotalForScore); appliedBoost is <= its raw input for every
        // multiplier, which keeps this admissible.
        val maxNumerator: Float
        if (variants == null) {
            val sb = StringBuilder(depth)
            for (i in 0 until depth) sb.append(alphabet.charOf(letters[i]))
            word = sb.toString()
            maxNumerator = fw * bm * personalBoost(word) * personalBigramBoost(prevWord, word)
        } else {
            word = null
            var best = 0f
            for (v in variants) {
                val fwV = KineticaConstants.FREQ_WEIGHT_FLOOR +
                    (1f - KineticaConstants.FREQ_WEIGHT_FLOOR) * v.freqByte / 255f
                val n = fwV * personalBoost(v.display) * personalBigramBoost(prevWord, v.display)
                if (n > best) best = n
            }
            maxNumerator = best * bm
        }

        // One uncut stroke read as a word far shorter than the stroke, charged through `ck`.
        // Known before the DTW and at most 1, so it also tightens the budget below: a short word
        // on a long stroke is dropped before its fit is computed, and leaves its candidate slot.
        var shortKeep = 1f
        if (pieceCount == 1 && pieceLetters == null) {
            val arc = pieceSeg[0]!!.letterArcLen
            if (arc >= KineticaConstants.SHORT_READING_ARC_KW) {
                shortKeep = KineticaConstants.shortReadingKeep(dtw.idealLength(letters, pieceFrom[0], pieceTo[0], g, keyed), arc)
            }
        }
        val keep = contactKeep * shortKeep

        // The normalizer counts the pieces this branch closed, which for a pattern
        // fixed up front is the same numSegs it always was.
        val totalSteps = pieceCount * KineticaConstants.RESAMPLE_N
        var budget = Float.POSITIVE_INFINITY
        val minScore = heap.minScoreIfFull()
        if (minScore > 0f) {
            // Inverse of the score's geometric term. Past the saturation the term is flat, so
            // a node whose saturated score still clears the heap minimum has no distance bound
            // and the budget stays infinite: correctness first, latency is held by
            // MAX_EMIT_ATTEMPTS and measured by the *LatencyIsBounded goldens.
            val dMax = KineticaConstants.maxDTotalForScore(maxNumerator * shortKeep, minScore, saturation) - tapPen
            if (dMax <= 0f) {
                return Scored.BOUND
            }
            if (totalSteps > 0 && dMax.isFinite()) budget = dMax * totalSteps
        }
        // A join is two words read in one stroke: one that fits worse than the bound was not drawn. Its DTW
        // abandons there, which spares the rest of the search the work; the check below refuses the rest.
        if (prefixLen > 0) budget = minOf(budget, (KineticaConstants.ELISION_JOIN_MAX_D_KW - tapPen) * totalSteps)

        var accum = 0f
        for (pi in 0 until pieceCount) {
            val m = pieceSeg[pi]!!
            // A piece's own letters (the beam) hold an apostrophe only where its stroke crossed the key:
            // the beam's free one belongs to no piece.
            val pieceKeyed = if (pieceLetters == null) keyed else if (g.hasApostropheKey) ALL_KEYED else null
            if (!dtw.idealPath(pieceLetters?.get(pi) ?: letters, pieceFrom[pi], pieceTo[pi], g, idealScratch, pieceKeyed)) {
                return Scored.PATHLESS
            }
            val d = dtw.distanceAccum(m.resampled, idealScratch, budget - accum)
            if (d == Float.POSITIVE_INFINITY) {
                return Scored.OVER_BUDGET
            }
            accum += d
        }
        // geoFit is the shape evidence alone; dTotal adds the tap and
        // completion penalties on top of it. The personal boost is
        // conditioned on the former, the geometric term on the latter.
        val geoFit = if (totalSteps > 0) accum / totalSteps else 0f
        val dTotal = geoFit + tapPen
        if (prefixLen > 0 && dTotal > KineticaConstants.ELISION_JOIN_MAX_D_KW) return Scored.OVER_BUDGET

        val geo = if (unsaturated) {
            KineticaConstants.geometricTermUnsaturated(dTotal)
        } else {
            KineticaConstants.geometricTerm(dTotal, saturation)
        }
        // Both boosts are weighted by geoFit through the same rule and stored
        // as applied, so a captured row closes arithmetically. The abandon
        // budget above keeps the raw values.
        val bmApplied = KineticaConstants.appliedBoost(bm, geoFit)
        if (word != null) {
            val pb = KineticaConstants.appliedBoost(personalBoost(word), geoFit)
            val pbm = KineticaConstants.appliedBoost(personalBigramBoost(prevWord, word), geoFit)
            val score = fw * geo * bmApplied * pb * pbm * keep
            heap.offer(
                WordCandidate(
                    word, score, dTotal, fw, bmApplied, node, source, language, pb,
                    keep, pbm, joinAt = prefixLen - 1, geo = geo,
                ),
            )
        } else {
            // One geometric match, several spellings ("senti"/"sentì"):
            // each variant competes with its own frequency.
            val prefix = if (prefixLen > 0) {
                buildString { for (i in 0 until prefixLen) append(alphabet.charOf(letters[i])) }
            } else {
                ""
            }
            for (v in variants!!) {
                val fwV = KineticaConstants.FREQ_WEIGHT_FLOOR +
                    (1f - KineticaConstants.FREQ_WEIGHT_FLOOR) * v.freqByte / 255f
                val pbV = KineticaConstants.appliedBoost(personalBoost(v.display), geoFit)
                val pbmV =
                    KineticaConstants.appliedBoost(personalBigramBoost(prevWord, v.display), geoFit)
                val score = fwV * geo * bmApplied * pbV * pbmV * keep
                heap.offer(
                    WordCandidate(
                        prefix + v.display, score, dTotal, fwV, bmApplied, node, source, language, pbV,
                        keep, pbmV, joinAt = prefixLen - 1, geo = geo,
                    ),
                )
            }
        }
        return Scored.OFFERED
    }

    /**
     * DFS over the trie discovering all pattern-consistent words. DTW is
     * deferred to complete words so the cheap prunes shield the expensive
     * metric; a running top-K minimum feeds DTW early-abandon budgets.
     */
    private inner class Search(
        private val pattern: List<Matcher>,
        private val g: KeyboardGeometry,
        private val prevWordId: Int,
        /** The folded previous word, for the personal pair store which is keyed on strings. */
        private val prevWord: String?,
        private val heap: CandidateHeap,
        private val fuzzyAnchors: Boolean,
        private val basePenalty: Float = 0f,
        /** Token start times per pattern position; only a cutting pass needs them. */
        private val itemStart: LongArray? = null,
        /** The swipe behind each Segment position, so a piece can be re-cut. */
        private val srcOf: Array<SwipeToken?>? = null,
        /** Candidate cut times per swipe, from the other stream's own events. */
        private val cuts: Map<SwipeToken, LongArray>? = null,
        /** Present only for the stream pass, which reads each thumb with its own cursor. */
        private val plan: StreamPlan? = null,
        /**
         * A rescue pass: run only when the decode fits poorly, it reads an off-radius
         * first letter and a close through any letter with a pass as charged costs, not
         * refusals, under its own step budget.
         */
        private val rescue: Boolean = false,
        /** An all-tap pass that may skip one tap or add one untapped letter, charged. */
        private val edits: Boolean = false,
        /** How far from a tap a fuzzy anchor reads another key, kw. */
        private val tapRadius: Float = KineticaConstants.FUZZY_TAP_RADIUS_KW,
        /** Past FUZZY_TAP_RADIUS_KW, read only a key of a row above the tapped one: a slip row's reach. */
        private val upOnly: Boolean = false,
    ) {
        // A reading at the edge of a wider reach costs what one at FUZZY_TAP_RADIUS_KW does, or the
        // confidence gate keeps the slip as typed: `it` from a tap on `j` reads d 0.20 against 0.18.
        private val tapPenScale = KineticaConstants.FUZZY_TAP_RADIUS_KW / tapRadius
        private var editsLeft = if (edits) 1 else 0
        private val cutting = itemStart != null && srcOf != null && cuts != null
        private val streaming = plan != null
        // Tails waiting to be resumed, one per cut this branch has open. A set, not one slot:
        // the reading the cut exists for is head, other thumb, tail on both swipes at once,
        // and with one slot only one swipe per buffer could be cut, which on the corpus
        // reaches nothing the generators do not already find.
        private val pendingTail = arrayOfNulls<Halves>(KineticaConstants.MAX_SEARCH_CUTS + 1)
        private val pendingStart = LongArray(KineticaConstants.MAX_SEARCH_CUTS + 1)

        /**
         * The whole swipe each open cut came from.
         *
         * A tail is a SwipeToken like any other and can be cut again, which makes a third cut
         * reachable. The tail's token is what gets split; the original keys the candidate cut
         * times, which come from the other stream's events inside the whole gesture.
         */
        private val pendingOrigin = arrayOfNulls<SwipeToken>(KineticaConstants.MAX_SEARCH_CUTS + 1)
        private var cutsOpen = 0
        private val letters = IntArray(KineticaConstants.MAX_WORD_LEN)
        // The apostrophes this branch read at the key, by letter index: set and cleared by keyedOver,
        // read by emit for the ideal path.
        private val keyedAt = BooleanArray(KineticaConstants.MAX_WORD_LEN)
        private var keyedCount = 0
        // Where an elision joined a new word over the key: the `'`'s index, and the corner past the
        // key the word starts at (index and point). Set and restored by keyedOver.
        private var joinDepth = -1
        // After a keyed `'`: no letter touched more than APOSTROPHE_PASS_STEP_BACK_MS before the key.
        private var aposFloorT = Long.MIN_VALUE
        private var joinFloorIdx = -1
        private var joinFloorX = 0f
        private var joinFloorY = 0f
        private val heads = elisionHeads
        private val maxHeadLen = heads.maxOfOrNull { it.length } ?: 0
        // A buffer whose strokes cross the apostrophe key may join an elision after a head.
        // A primitive array, read only when it holds a node: the prune it guards is the search's hottest test.
        private val joinHeads: IntArray =
            if (pattern.any { it is Matcher.Segment && it.apostrophePasses.isNotEmpty() }) headPrefixNodes else NO_NODES
        // The pieces this branch has closed, in closing order, with the letter range each
        // consumed. A piece belongs to the branch, not to a pattern slot, so the search can
        // place its own cuts. Bounded by MAX_WORD_LEN because every piece consumes a letter.
        // For a fixed pattern, emit sits at ti == pattern.size with every segment closed
        // once, so the stack holds the pattern's segments in order.
        private val pieceSeg = arrayOfNulls<Matcher.Segment>(KineticaConstants.MAX_WORD_LEN + 1)
        private val pieceFrom = IntArray(KineticaConstants.MAX_WORD_LEN + 1)
        private val pieceTo = IntArray(KineticaConstants.MAX_WORD_LEN + 1)
        private var pieceCount = 0
        private val childOrder = Array(KineticaConstants.MAX_WORD_LEN + 1) { IntArray(Alphabet.MAX_SIZE + 1) }
        private val numSegs = pattern.count { it is Matcher.Segment }

        // The fewest letters the input from each position on still has to spell: one per tap,
        // a piece's minLetters per swipe. A subtree whose longest word is shorter cannot emit,
        // so descend skips it. Cuts and pending tails only
        // add pieces, and apostrophes, doubled taps and completions only add letters, so the
        // bound never removes a reading.
        private val restMin = suffixMin(pattern)
        private val streamRestMin: Array<IntArray>? = plan?.items?.map { suffixMin(it) }?.toTypedArray()

        private fun suffixMin(items: List<Matcher>): IntArray {
            val out = IntArray(items.size + 1)
            for (j in items.size - 1 downTo 0) {
                val m = items[j]
                out[j] = out[j + 1] + if (m is Matcher.Segment) maxOf(1, m.minLetters) else 1
            }
            return out
        }

        /**
         * Letters the input outside the open piece still needs. Fixed while one piece is read: the
         * cursors, parked tails and pending tails change only between pieces. Read once per piece
         * into [pieceRest], not at every letter: per letter it was an eighth of the stream pass.
         */
        private fun restOutside(nextTi: Int): Int {
            var need = 0
            val sr = streamRestMin
            if (sr != null) {
                for (s in sr.indices) {
                    need += sr[s][minOf(sCursor[s], sr[s].size - 1)]
                    if (sParked[s] != null) need++
                }
            } else {
                need += restMin[minOf(nextTi, pattern.size)]
                for (t in pendingTail) if (t != null) need++
            }
            return need
        }
        private var emitted = 0

        // Two separate budgets:
        //   emitted:  words that reached the heap, bounded by MAX_CANDIDATES
        //             and sliced per start subtree below;
        //   attempts: emit calls, bounded by MAX_EMIT_ATTEMPTS, the DTW work
        //             the search may spend looking for those candidates.
        // One counter for both would bound walked words, and since the abandon
        // prunes reject ~94% of them, a long zigzag path could exhaust its slice
        // on words that never became candidates and lose its own word ("parlare").
        private var attempts = 0

        // Per-branch emit ceiling. MAX_CANDIDATES by default; at the pattern
        // root, descend tightens it so each admissible start-letter subtree
        // gets an even slice of the budget. Without the slice, frequency-first
        // child order lets one giant neighbour subtree (es: d-, holding "de")
        // exhaust the budget before the intended word's subtree is visited, and
        // "siempre" was unreachable on its own clean path (StartSubtreeFairnessTest).
        private var emitCap = KineticaConstants.MAX_CANDIDATES

        /** Branch budget: this subtree's candidate slice, or the global work ceiling. */
        private fun branchExhausted(): Boolean =
            stopped || emitted >= emitCap || attempts >= KineticaConstants.MAX_EMIT_ATTEMPTS || stepsExhausted()

        /** Whole-pass budget, for the sites that ignore the per-subtree slice. */
        private fun passExhausted(): Boolean =
            stopped || emitted >= KineticaConstants.MAX_CANDIDATES ||
                attempts >= KineticaConstants.MAX_EMIT_ATTEMPTS || stepsExhausted()

        // A superseded decode ends this pass as a spent budget would ([supersededNow]).
        private val polled = stale != null
        private var polls = 0
        private var stopped = false

        // The stream pass's cost is trie walking, not DTW: the slow phone decodes ran hundreds
        // of thousands of gate checks for a handful of attempts, which the two budgets above
        // never see. So the pass also stops after a number of descend steps.
        private var steps = 0

        private fun stepsExhausted(): Boolean = when {
            rescue -> steps >= KineticaConstants.RESCUE_STEP_BUDGET ||
                attempts >= KineticaConstants.RESCUE_MAX_ATTEMPTS
            streaming -> steps >= KineticaConstants.STREAM_SEARCH_STEP_BUDGET
            else -> false
        }

        // Live completions extend only the exact all-anchor pass: a fuzzy or
        // transposed prefix is already a guess, and completing a guess would
        // dress typos up as confident-looking words.
        private val completesPrefix = numSegs == 0 && !fuzzyAnchors && basePenalty == 0f && !edits &&
            pattern.size >= KineticaConstants.COMPLETION_MIN_PREFIX

        // Emit accounting, for diagnosing decode reachability. It also exposes an open
        // property: the fairness slice exists only at a segment's first letter, so the leading
        // second letters can still consume a start subtree's whole slice before a later one is
        // visited. On the clean "parlare" path against the full it dictionary, with one shared
        // budget: attempts=533, cands=34, dtw-abandoned=499 (93.6% waste), the p- slice
        // exhausted at MAX_CANDIDATES/2, firstStop="pregate", 267 units of the global budget
        // unspent; with the two budgets, attempts=853 and stops=0.
        // Allocated and counted only while a DecodeTrace sink is attached; the
        // flag is read once, so a disabled trace costs one field test per emit.
        private val traced = DecodeTrace.enabled
        private var abandonedScore = 0
        private var abandonedIdeal = 0
        private var abandonedDtw = 0
        private var budgetStops = 0
        private var firstStopPrefix: String? = null
        private val attemptsByFirst = if (traced) IntArray(Alphabet.MAX_SIZE) else null
        private val visitsByFirst = if (traced) IntArray(Alphabet.MAX_SIZE) else null

        // Which segment gate refused a letter, and which refused a segment's
        // close. On one capture every empty decode reported attempts=0 on every
        // search line (93 decodes, 1 567 lines), so an empty decode is never the
        // DTW budget or ranking; it is these gates. Counted only under a trace
        // sink, like the arrays above.
        private var gateStart = 0      // first letter not near the path's start
        private var gatePass = 0       // no admissible pass at or after lastIdx
        private var gateBandHi = 0     // ideal length over the upper band
        private var gateMinLetters = 0 // could close but has consumed too few letters
        private var gateCloses = 0     // enough letters, but no letter may end the piece
        private var gateBandLo = 0     // closes, but the ideal is too short for the arc
        private var gateMaxLetters = 0 // segment full, cannot take another letter

        fun run() {
            if (streaming) streamNext(trie.root, 0, basePenalty, 1f) else dfs(trie.root, 0, 0, basePenalty)
            if (traced) DecodeTrace.log { searchSummary() }
        }

        // ---- the stream pass: one cursor per thumb ------------------------------------
        //
        // A reading is built letter by letter on either thumb. Each thumb keeps its own next
        // item and, after a cut, its own parked tail, so a thumb's pieces stay in its own
        // order while the other thumb is free. A piece that opens on the other thumb must
        // have its first letter no earlier than the last letter's time minus
        // HANDOVER_ALLOWANCE_MS, which is the only order the two thumbs owe each other.
        // Every piece is an ordinary Segment or Anchor, checked by descend's own rules and
        // scored by emit, so nothing here scores anything.

        private val sCursor = IntArray(StreamId.values().size)
        private val sParked = arrayOfNulls<Halves>(StreamId.values().size)
        private val sParkedOrigin = arrayOfNulls<SwipeToken>(StreamId.values().size)
        private var sLastT = Long.MIN_VALUE
        private var sLastStream = -1
        private var sMustSwitch = false
        private var sCutsMade = 0

        /** The first letter of the piece being opened may not be earlier than this. */
        private var openFloorT = Long.MIN_VALUE

        /**
         * The letter the open piece must close on, or -1. A head cut where one of the thumb's
         * own keys ends claims that key was its last letter, so it may close on nothing else.
         */
        private var openCloseLetter = -1

        /** When the key the head's cut leaves was entered: a letter matched after it is on that key. */
        private var openCloseEnter = Long.MAX_VALUE

        private var handbacks = 0
        private var gateHandover = 0

        private fun streamNext(node: Int, depth: Int, tapPen: Float, contactKeep: Float) {
            if (branchExhausted()) {
                if (traced) noteBudgetStop(depth)
                return
            }
            val p = plan!!
            var done = true
            for (s in sCursor.indices) {
                if (sParked[s] != null || sCursor[s] < p.items[s].size) done = false
            }
            if (done) {
                if (depth > 0 && trie.isWord(node)) emit(node, depth, tapPen, contactKeep)
                return
            }
            // The thumb whose next piece started first is tried first, so the time order is
            // walked before any reading that steps back from it.
            val first = if (nextStart(0) <= nextStart(1)) 0 else 1
            for (k in 0..1) {
                val s = if (k == 0) first else 1 - first
                if (sMustSwitch && s == sLastStream) continue
                openOn(s, node, depth, tapPen, contactKeep)
            }
        }

        private fun nextStart(s: Int): Long {
            sParked[s]?.let { return it.tailStart }
            val p = plan!!
            return if (sCursor[s] < p.tokens[s].size) p.tokens[s][sCursor[s]].tStart else Long.MAX_VALUE
        }

        /** Opens thumb [s]'s next piece: its parked tail if it has one, else its next item. */
        private fun openOn(s: Int, node: Int, depth: Int, tapPen: Float, contactKeep: Float) {
            val p = plan!!
            val floor = if (sLastStream >= 0 && sLastStream != s) {
                sLastT - KineticaConstants.HANDOVER_ALLOWANCE_MS
            } else {
                Long.MIN_VALUE
            }
            val parked = sParked[s]
            if (parked != null) {
                val origin = sParkedOrigin[s]!!
                sParked[s] = null
                sParkedOrigin[s] = null
                openPiece(s, node, depth, tapPen, contactKeep, parked.tail, parked.tailToken, origin, floor)
                sParked[s] = parked
                sParkedOrigin[s] = origin
                return
            }
            val i = sCursor[s]
            if (i >= p.items[s].size) return
            sCursor[s] = i + 1
            when (val item = p.items[s][i]) {
                is Matcher.Anchor -> if (item.t >= floor) {
                    streamAnchor(node, s, item, depth, tapPen, contactKeep, allowApostrophe = true)
                } else if (traced) {
                    gateHandover++
                }
                is Matcher.Segment -> {
                    val token = p.tokens[s][i] as SwipeToken
                    openPiece(s, node, depth, tapPen, contactKeep, item, token, token, floor)
                }
            }
            sCursor[s] = i
        }

        /**
         * One piece of a swipe on thumb [s]: whole, or cut at one of [origin]'s candidate
         * times with the tail parked for the thumb's next turn.
         */
        private fun openPiece(
            s: Int,
            node: Int,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
            seg: Matcher.Segment,
            token: SwipeToken,
            origin: SwipeToken,
            floor: Long,
        ) {
            val savedFloor = openFloorT
            val savedClose = openCloseLetter
            val savedCloseEnter = openCloseEnter
            openFloorT = floor
            openCloseLetter = -1
            openCloseEnter = Long.MAX_VALUE
            descend(
                node, 0, depth,
                segStartDepth = depth, lettersInSeg = 0, idealLen = 0f,
                lastIdx = -KineticaConstants.MONOTONE_SLACK, prevLetter = -1, tapPen = tapPen,
                contactKeep = contactKeep, seg = seg, nextTi = 0,
            )
            val cuts = pieceCutsOf(token, origin)
            val times = cuts.times
            val ownStart = cuts.ownFrom
            if (times.isNotEmpty() && sCutsMade < KineticaConstants.STREAM_SEARCH_MAX_CUTS) {
                for (i in times.indices) {
                    if (passExhausted()) break
                    val t = times[i]
                    if (t <= token.tStart || t >= token.tEnd) continue
                    val halves = cuts.halvesAt(i) { if (i < ownStart) cutHalves(token, t) else ownHalves(token, t) } ?: continue
                    sCutsMade++
                    sParked[s] = halves
                    sParkedOrigin[s] = origin
                    val left = if (i >= ownStart && KineticaConstants.STREAM_SEARCH_OWN_CUT_CLOSES_ON_KEY) {
                        token.keyContacts.firstOrNull { it.tExit == t }
                    } else {
                        null
                    }
                    openCloseLetter = left?.code ?: -1
                    openCloseEnter = if (left != null && KineticaConstants.STREAM_SEARCH_CLOSE_INSIDE_LAST_KEY) {
                        left.tEnter
                    } else {
                        Long.MAX_VALUE
                    }
                    descend(
                        node, 0, depth,
                        segStartDepth = depth, lettersInSeg = 0, idealLen = 0f,
                        lastIdx = -KineticaConstants.MONOTONE_SLACK, prevLetter = -1, tapPen = tapPen,
                        contactKeep = contactKeep, seg = halves.head, nextTi = 0,
                    )
                    sParked[s] = null
                    sParkedOrigin[s] = null
                    sCutsMade--
                }
            }
            openFloorT = savedFloor
            openCloseLetter = savedClose
            openCloseEnter = savedCloseEnter
        }

        // Where the swipe's own key boundaries begin in the last list streamCutTimes built.
        private var ownFrom = 0

        /**
         * One piece's cut times and their halves, found once per pass. A piece opens again at every
         * state that reaches it; looked up per open by (swipe, time), the halves cost a tenth of the
         * stream pass in hashing and boxing. A token's origin never changes, so the token alone keys it.
         */
        private inner class PieceCuts(val times: LongArray, val ownFrom: Int) {
            private val halves = arrayOfNulls<Halves>(times.size)
            private val known = BooleanArray(times.size)

            inline fun halvesAt(i: Int, build: () -> Halves?): Halves? {
                if (!known[i]) {
                    halves[i] = build()
                    known[i] = true
                }
                return halves[i]
            }
        }

        private val pieceCuts = java.util.IdentityHashMap<SwipeToken, PieceCuts>()

        private fun pieceCutsOf(token: SwipeToken, origin: SwipeToken): PieceCuts =
            pieceCuts[token] ?: streamCutTimes(token, origin).let { PieceCuts(it, ownFrom) }.also { pieceCuts[token] = it }

        /**
         * The candidate cut times for [token]: the other thumb's events inside the whole
         * swipe, then, from [ownFrom], the token's own interior key boundaries.
         */
        private fun streamCutTimes(token: SwipeToken, origin: SwipeToken): LongArray {
            val other = plan!!.cuts[origin] ?: LongArray(0)
            ownFrom = other.size
            if (!KineticaConstants.STREAM_SEARCH_OWN_CUTS) return other
            val own = ArrayList<Long>(token.keyContacts.size)
            for (c in token.keyContacts) {
                if (c.tExit > token.tStart && c.tExit < token.tEnd && c.tExit !in other) own.add(c.tExit)
            }
            return other + own.toLongArray()
        }

        /** Memoized like [cutHalves], for a cut exactly at one of the swipe's own key boundaries. */
        private fun ownHalves(src: SwipeToken, t: Long): Halves? {
            val perSwipe = ownMemo.getOrPut(src) { HashMap() }
            if (perSwipe.containsKey(t)) return perSwipe[t]
            val built = MergeAlternatives.cutAtOwnContact(src, t, dtw)?.let {
                Halves(Matcher.buildSegment(it.head, g), it, g)
            }
            perSwipe[t] = built
            piecesBuilt++
            return built
        }

        private fun streamAnchor(
            node: Int,
            s: Int,
            m: Matcher.Anchor,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
            allowApostrophe: Boolean,
        ) {
            if (depth >= KineticaConstants.MAX_WORD_LEN) return
            val next = trie.child(node, m.code)
            if (next != -1) {
                letters[depth] = m.code
                afterLetter(next, depth + 1, tapPen, contactKeep, s, m.t, isHead = false)
                val twice = doubledChild(next, m.code, depth + 1)
                if (twice != null) {
                    letters[depth + 1] = m.code
                    afterLetter(
                        twice, depth + 2, tapPen + KineticaConstants.DOUBLE_TAP_PEN_KW, contactKeep, s, m.t,
                        isHead = false,
                    )
                }
            }
            if (allowApostrophe) {
                // A dictionary apostrophe costs no input, as in anchorStep.
                val apo = trie.child(node, alphabet.apostrophe)
                if (apo != -1 && depth + 1 < KineticaConstants.MAX_WORD_LEN) {
                    letters[depth] = alphabet.apostrophe
                    streamAnchor(apo, s, m, depth + 1, tapPen, contactKeep, allowApostrophe = false)
                }
            }
        }

        /**
         * A piece or a tap on thumb [s] has just ended with a letter at time [t]: record it
         * as the reading's latest letter and go on to the next piece.
         */
        private fun afterLetter(
            node: Int,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
            s: Int,
            t: Long,
            isHead: Boolean,
        ) {
            val savedT = sLastT
            val savedStream = sLastStream
            val savedSwitch = sMustSwitch
            if (sLastStream >= 0 && sLastStream != s && t < sLastT) handbacks++
            sLastT = t
            sLastStream = s
            // A head must hand over: reading its own tail next would be the unsplit swipe
            // read in two pieces, a cheaper fit for rivals and never a new reading.
            sMustSwitch = isHead
            streamNext(node, depth, tapPen, contactKeep)
            sLastT = savedT
            sLastStream = savedStream
            sMustSwitch = savedSwitch
        }


        private fun prefixOf(depth: Int): String {
            val sb = StringBuilder(depth)
            for (i in 0 until depth) sb.append(alphabet.charOf(letters[i]))
            return sb.toString()
        }

        /** Records where the emit budget first cut exploration off. */
        private fun noteBudgetStop(depth: Int) {
            budgetStops++
            if (firstStopPrefix == null) firstStopPrefix = prefixOf(depth)
        }

        /** One line per Search pass; read via DecodeTrace on device or in tests. */
        private fun searchSummary(): String {
            fun top(counts: IntArray?): String = counts
                ?.withIndex()
                ?.filter { it.value > 0 }
                ?.sortedByDescending { it.value }
                ?.take(6)
                ?.joinToString(",") { "${alphabet.charOf(it.index)}:${it.value}" }
                ?: ""
            val label = (if (rescue) "rescue " else "") + if (streaming) {
                "stream[segs=$numSegs,anchors=${pattern.size - numSegs},handbacks=$handbacks," +
                    "refusedHandover=$gateHandover] "
            } else {
                "search[segs=$numSegs,anchors=${pattern.size - numSegs}," +
                    (if (fuzzyAnchors) "fuzzy" else "exact") + "] "
            }
            return label +
                "attempts=$attempts cands=$emitted " +
                "abandon(score=$abandonedScore,ideal=$abandonedIdeal,dtw=$abandonedDtw) " +
                "cap=$emitCap stops=$budgetStops firstStop=${firstStopPrefix ?: "-"} " +
                "attemptsByFirst=${top(attemptsByFirst)} nodesByFirst=${top(visitsByFirst)} " +
                "gates(start=$gateStart,pass=$gatePass,bandHi=$gateBandHi," +
                "minLetters=$gateMinLetters,closes=$gateCloses,bandLo=$gateBandLo," +
                "maxLetters=$gateMaxLetters)"
        }

        private fun dfs(node: Int, ti: Int, depth: Int, tapPen: Float, contactKeep: Float = 1f) {
            if (branchExhausted()) {
                if (traced) noteBudgetStop(depth)
                return
            }
            // A swipe cut open earlier resumes as soon as nothing else started before it, the
            // ordering `MergeAlternatives.orderByTime` applies to a finished sequence. Doing it
            // here lets the search place the cut: the readings worth finding are head, other
            // thumb, tail.
            val due = earliestPending(ti)
            if (due >= 0) {
                val cut = pendingTail[due]!!
                val start = pendingStart[due]
                val origin = pendingOrigin[due]
                pendingTail[due] = null
                descend(
                    node, ti, depth,
                    segStartDepth = depth, lettersInSeg = 0, idealLen = 0f,
                    lastIdx = -KineticaConstants.MONOTONE_SLACK, prevLetter = -1, tapPen = tapPen,
                    contactKeep = contactKeep, seg = cut.tail, nextTi = ti,
                )
                // And the tail may itself be cut, the only way to reach a third piece of one
                // swipe. It closes back to ti like the tail it replaces.
                if (origin != null) {
                    offerCuts(node, ti, depth, tapPen, contactKeep, cut.tailToken, origin, nextTi = ti)
                }
                pendingTail[due] = cut
                pendingStart[due] = start
                pendingOrigin[due] = origin
                return
            }
            if (ti == pattern.size) {
                if (depth > 0 && trie.isWord(node)) emit(node, depth, tapPen, contactKeep)
                if (completesPrefix) {
                    completeFrom(node, depth, extra = 0, tapPen = tapPen, contactKeep = contactKeep)
                    completeLearned(node, depth, tapPen, contactKeep)
                }
                // The last letter was never tapped.
                if (editsLeft > 0 && depth > 0 && depth < KineticaConstants.MAX_WORD_LEN) {
                    val first = trie.firstChild(node)
                    for (i in 0 until trie.childCount(node)) {
                        val child = first + i
                        val code = trie.letter(child)
                        if (code == alphabet.apostrophe || !trie.isWord(child)) continue
                        letters[depth] = code
                        emit(child, depth + 1, tapPen + KineticaConstants.TAP_EDIT_PEN_KW, contactKeep)
                    }
                }
                return
            }
            when (val item = pattern[ti]) {
                is Matcher.Anchor -> anchorStep(node, ti, depth, tapPen, contactKeep, allowApostrophe = true)
                is Matcher.Segment -> {
                    descend(
                        node, ti, depth,
                        segStartDepth = depth, lettersInSeg = 0, idealLen = 0f,
                        lastIdx = -KineticaConstants.MONOTONE_SLACK, prevLetter = -1, tapPen = tapPen,
                        contactKeep = contactKeep, seg = item, nextTi = ti + 1,
                    )
                    srcOf?.get(ti)?.let { src ->
                        offerCuts(node, ti, depth, tapPen, contactKeep, src, src, nextTi = ti + 1)
                    }
                }
            }
        }

        /**
         * The same swipe, read as a head and a tail with the other thumb's letters between.
         *
         * The cut is chosen here, before any letter is assigned, so each half is validated
         * against its own geometry by the ordinary gates. A head is a softEnd piece and a tail
         * a softStart one, as the split generators produce, and nothing downstream can tell
         * where a piece came from.
         *
         * Bounded three ways, because this multiplies the search: only the primary pattern
         * cuts, only [KineticaConstants.MAX_SEARCH_CUTS] cuts may be open at once, and the
         * candidate times are the other stream's own events, where the generators look too.
         */
        private fun offerCuts(
            node: Int,
            ti: Int,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
            token: SwipeToken,
            origin: SwipeToken,
            nextTi: Int,
        ) {
            if (!cutting) return
            if (cutsOpen >= KineticaConstants.MAX_SEARCH_CUTS) return
            val times = cuts!![origin] ?: return
            val slot = cutsOpen
            for (t in times) {
                if (passExhausted()) return
                // A tail only owns the part of the gesture after its own start, so a time
                // outside it would re-cut travel this branch has already spent.
                if (t <= token.tStart || t >= token.tEnd) continue
                val halves = cutHalves(token, t) ?: continue
                cutsOpen++
                pendingTail[slot] = halves
                pendingStart[slot] = t
                pendingOrigin[slot] = origin
                descend(
                    node, ti, depth,
                    segStartDepth = depth, lettersInSeg = 0, idealLen = 0f,
                    lastIdx = -KineticaConstants.MONOTONE_SLACK, prevLetter = -1, tapPen = tapPen,
                    contactKeep = contactKeep, seg = halves.head, nextTi = nextTi,
                )
                pendingTail[slot] = null
                pendingOrigin[slot] = null
                cutsOpen--
            }
        }

        /**
         * The tail due next at pattern position [ti], or -1 while something started first.
         *
         * Earliest start wins, which is the rule MergeAlternatives.orderByTime applies to a
         * finished sequence. A tail cut before the next token started is consumed first;
         * a token starting before or at the cut goes in between ([tailResumesFirst]).
         */
        private fun earliestPending(ti: Int): Int {
            var best = -1
            for (i in 0 until pendingTail.size) {
                val t = pendingTail[i] ?: continue
                if (best < 0 || pendingStart[i] < pendingStart[best]) best = i
            }
            if (best < 0) return -1
            if (ti < pattern.size && !tailResumesFirst(itemStart!![ti], pendingStart[best])) return -1
            return best
        }

        /** Memoized per (swipe, cut time): building a Segment costs 26 keys x 32 samples. */
        private fun cutHalves(src: SwipeToken, t: Long): Halves? {
            val perSwipe = cutMemo.getOrPut(src) { HashMap() }
            if (perSwipe.containsKey(t)) return perSwipe[t]
            val built = MergeAlternatives.cutSwipe(src, t, dtw)?.let {
                Halves(Matcher.buildSegment(it.head, g), it, g)
            }
            perSwipe[t] = built
            piecesBuilt++
            return built
        }

        private fun anchorStep(
            node: Int,
            ti: Int,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
            allowApostrophe: Boolean,
        ) {
            if (depth >= KineticaConstants.MAX_WORD_LEN) return
            val m = pattern[ti] as Matcher.Anchor
            if (editsLeft > 0) {
                val pen = tapPen + KineticaConstants.TAP_EDIT_PEN_KW
                editsLeft--
                // This tap was a stray: the word goes on from the next one. Never a tapped
                // apostrophe: it is pressed on purpose, and `l'altro` read as `laltro` drops it.
                if (!m.keyless) dfs(node, ti + 1, depth, pen, contactKeep)
                // A letter before this tap was never tapped.
                if (depth + 1 < KineticaConstants.MAX_WORD_LEN) {
                    val first = trie.firstChild(node)
                    for (i in 0 until trie.childCount(node)) {
                        val child = first + i
                        val code = trie.letter(child)
                        if (code == alphabet.apostrophe) continue
                        letters[depth] = code
                        anchorStep(child, ti, depth + 1, pen, contactKeep, allowApostrophe)
                    }
                }
                editsLeft++
            }
            if (m.keyless) possessiveTap(node, ti, depth, tapPen, contactKeep)
            // A tapped apostrophe stands for no other key: the loop below visits letters only, so
            // the fuzzy pass would lose it and `i's` would never reach `i'd`.
            if (!fuzzyAnchors || m.keyless) {
                tryAnchor(node, m.code, 0f, ti, depth, tapPen, contactKeep)
            } else {
                for (code in 0 until alphabet.letterCount) {
                    if (!g.hasKey(code)) continue
                    val d = g.distToCenter(m.x, m.y, code)
                    if (code != m.code && d > tapRadius) continue
                    if (upOnly && d > KineticaConstants.FUZZY_TAP_RADIUS_KW &&
                        g.centerY(code) > g.centerY(m.code) - KineticaConstants.SLIP_UP_MIN_RISE_KW
                    ) continue
                    val pen = if (code == m.code) 0f else KineticaConstants.FUZZY_TAP_LAMBDA * d * tapPenScale
                    tryAnchor(node, code, pen, ti, depth, tapPen, contactKeep)
                }
            }
            if (allowApostrophe) {
                // Consume a dictionary apostrophe without consuming input, so a
                // tapped t after swiping d-o-n still reaches "don't".
                val apo = trie.child(node, alphabet.apostrophe)
                if (apo != -1 && depth + 1 < KineticaConstants.MAX_WORD_LEN) {
                    letters[depth] = alphabet.apostrophe
                    anchorStep(apo, ti, depth + 1, tapPen, contactKeep, allowApostrophe = false)
                }
            }
        }

        private fun tryAnchor(
            node: Int,
            code: Int,
            penalty: Float,
            ti: Int,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
        ) {
            val next = trie.child(node, code)
            if (next == -1) return
            letters[depth] = code
            dfs(next, ti + 1, depth + 1, tapPen + penalty, contactKeep)
            val twice = doubledChild(next, code, depth + 1) ?: return
            letters[depth + 1] = code
            dfs(twice, ti + 1, depth + 2, tapPen + penalty + KineticaConstants.DOUBLE_TAP_PEN_KW, contactKeep)
        }

        /**
         * The node one tap reaches when it stands for a doubled letter, `tt` in `ottima` from a
         * single `t`: the child of [node] with [code] again, or null when the allowance is off or
         * the word does not double here.
         */
        private fun doubledChild(node: Int, code: Int, depth: Int): Int? {
            if (KineticaConstants.DOUBLE_TAP_PEN_KW < 0f || depth >= KineticaConstants.MAX_WORD_LEN) return null
            val twice = trie.child(node, code)
            return if (twice == -1) null else twice
        }

        /** [restOutside] for the piece being read; set by its first letter's call, restored after. */
        private var pieceRest = 0

        private fun descend(
            node: Int,
            ti: Int,
            depth: Int,
            segStartDepth: Int,
            lettersInSeg: Int,
            idealLen: Float,
            lastIdx: Int,
            prevLetter: Int,
            tapPen: Float,
            contactKeep: Float,
            // The piece being consumed and where to go when it closes. A resumed half is
            // consumed at the pattern position it interrupts, so it closes back to the same
            // index, not past it.
            seg: Matcher.Segment,
            nextTi: Int,
        ) {
            if (lettersInSeg != 0) {
                return descendLetters(node, ti, depth, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter, tapPen, contactKeep, seg, nextTi)
            }
            val outer = pieceRest
            pieceRest = restOutside(nextTi)
            descendLetters(node, ti, depth, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter, tapPen, contactKeep, seg, nextTi)
            pieceRest = outer
        }

        private fun descendLetters(
            node: Int,
            ti: Int,
            depth: Int,
            segStartDepth: Int,
            lettersInSeg: Int,
            idealLen: Float,
            lastIdx: Int,
            prevLetter: Int,
            tapPen: Float,
            contactKeep: Float,
            seg: Matcher.Segment,
            nextTi: Int,
        ) {
            if (branchExhausted()) {
                if (traced) noteBudgetStop(depth)
                return
            }
            if (depth >= KineticaConstants.MAX_WORD_LEN) return
            if (traced && depth > 0) visitsByFirst!![letters[0]]++
            if (streaming || rescue) steps++
            if (polled && ++polls >= KineticaConstants.SUPERSEDED_POLL_STEPS) {
                polls = 0
                if (supersededNow()) {
                    stopped = true
                    return
                }
            }
            val m = seg
            // An elision head spelled and the stroke going on over the apostrophe key: the reading
            // may write `'` there and spell a new word from the trie's root.
            if (joinDepth < 0 && lettersInSeg > 0 && depth <= maxHeadLen && m.apostrophePasses.isNotEmpty() &&
                trie.isWord(node) && spelledHead(depth)
            ) {
                keyedOver(
                    trie.root, ti, depth, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter,
                    tapPen, contactKeep, seg, nextTi, join = true,
                )
            }
            // A carried `'` after an elision head: written there, the word after it from the trie's root.
            if (carried > 0 && joinDepth < 0 && depth in 1..maxHeadLen && trie.isWord(node) && spelledHead(depth) &&
                (0 until depth).none { letters[it] == alphabet.apostrophe }
            ) {
                carriedJoin(ti, depth, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter, tapPen, contactKeep, seg, nextTi)
            }
            if (possessive && joinDepth < 0 && lettersInSeg > 0 && nextTi == pattern.size &&
                (m.apostrophePasses.isNotEmpty() || carried > 0) && trie.isWord(node) && forms[node] == null
            ) {
                possessiveOver(node, ti, depth, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter, tapPen, contactKeep, seg, nextTi)
            }
            // After an elision join the trie's lengths count from the join, not the reading's start.
            val joinedLetters = if (joinDepth >= 0) joinDepth + 1 else 0
            val shortest = if (KineticaConstants.LENGTH_BOUND_PRUNE) {
                depth - joinedLetters + 1 + maxOf(0, m.minLetters - (lettersInSeg + 1)) + pieceRest
            } else {
                0
            }
            // A piece's first letter on a strict start reads only the keys its start admits.
            val strictStart = lettersInSeg == 0 && !m.softStart && !rescue && aposFloorT == Long.MIN_VALUE &&
                !(ti == 0 && depth == 0)
            val count = if (strictStart) orderStartChildren(node, depth, m) else orderChildrenByFreq(node, depth)
            if (count == 0) {
                if (strictStart && traced) traceSkippedStarts(node, depth, m, shortest, -1)
                return
            }
            val order = childOrder[depth]

            // Root fairness: the key nearest the path's start point is the strongest geometric
            // signal, so its subtree is explored first with half the emit budget (deep words
            // behind a flood of higher-frequency siblings, "cuñado" behind con-/co-, need room).
            // The other admissible starts share the rest, each capped at an even rollover slice
            // so no giant subtree (es: d-, holding "de") exhausts the budget before a later start
            // letter is visited.
            val rootFairness = ti == 0 && depth == 0 && lettersInSeg == 0
            var remainingStarts = 0
            if (rootFairness) {
                for (i in 0 until count) {
                    val code = trie.letter(order[i])
                    if (code == alphabet.apostrophe || !g.hasKey(code)) continue
                    val ok = if (m.softStart) {
                        m.passAtOrAfter(code, lastIdx - KineticaConstants.MONOTONE_SLACK) != -1
                    } else {
                        m.isStart(code)
                    }
                    if (ok) remainingStarts++
                }
                // Move the nearest-start child to the front of the frequency
                // order; the fallback keeps plain frequency order when the
                // nearest key has no subtree in this dictionary.
                var best = -1
                var bestD = Float.MAX_VALUE
                for (i in 0 until count) {
                    val code = trie.letter(order[i])
                    if (code == alphabet.apostrophe || !g.hasKey(code)) continue
                    val d = g.distToCenter(m.resampled[0], m.resampled[1], code)
                    if (d < bestD) {
                        bestD = d
                        best = i
                    }
                }
                if (best > 0) {
                    val nearest = order[best]
                    for (j in best downTo 1) order[j] = order[j - 1]
                    order[0] = nearest
                }
            }
            var firstStart = rootFairness

            for (i in 0 until count) {
                if (passExhausted()) {
                    if (traced) {
                        noteBudgetStop(depth)
                        if (strictStart && i > 0) gateStart += startRefusals(node, m, shortest, order[i - 1])
                    }
                    return
                }
                if (rootFairness && remainingStarts > 0) {
                    val share = if (firstStart) {
                        KineticaConstants.MAX_CANDIDATES / 2
                    } else {
                        maxOf(1, (KineticaConstants.MAX_CANDIDATES - emitted) / remainingStarts)
                    }
                    emitCap = minOf(KineticaConstants.MAX_CANDIDATES, emitted + share)
                }
                val child = order[i]
                val code = trie.letter(child)
                if (code != alphabet.apostrophe && trie.maxWordLen(child) < shortest &&
                    (joinHeads.isEmpty() || child !in joinHeads)
                ) {
                    continue
                }

                if (code == alphabet.apostrophe) {
                    // Transparent: apostrophes have no key and zero path length. Never charged, even
                    // on a board with the key: a stroke past it still spells `don't` as before.
                    letters[depth] = code
                    descend(
                        child, ti, depth + 1, segStartDepth, lettersInSeg, idealLen,
                        lastIdx, prevLetter, tapPen, contactKeep, seg, nextTi,
                    )
                    // The same apostrophe read where the stroke crossed the key.
                    if (m.apostrophePasses.isNotEmpty()) {
                        keyedOver(
                            child, ti, depth, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter,
                            tapPen, contactKeep, seg, nextTi,
                        )
                    }
                    continue
                }
                if (!g.hasKey(code)) continue

                // A letter may match any pass of the path near its key (first
                // or second visit, or a flyover between two other keys); the
                // earliest admissible pass keeps the order constraint loosest.
                // The first letter after an elision join is the one at the corner past the key.
                val pass = if (joinFloorIdx >= 0 && depth == joinDepth + 1) {
                    passAtCorner(m, code)
                } else {
                    m.passAtOrAfter(code, lastIdx - KineticaConstants.MONOTONE_SLACK)
                }
                if (aposFloorT != Long.MIN_VALUE &&
                    m.letterTime(code, if (pass >= 0) pass else 0) < aposFloorT
                ) {
                    continue
                }
                var startKeep = 1f
                if (lettersInSeg == 0) {
                    // A normal segment's first letter must sit near the path's
                    // start point. A split second half (softStart) resumes
                    // mid-word after a rest, so its first letter may be any key
                    // the resumed path passes near; the peak-trimmed resume
                    // usually starts on it, and this covers straight resumes
                    // that fell back to the fixed trim.
                    if (m.softStart) {
                        if (pass == -1) {
                            if (traced) gatePass++
                            continue
                        }
                    } else if (!m.isStart(code)) {
                        if (rescue && pass != -1) {
                            startKeep = KineticaConstants.RESCUE_GATE_KEEP
                        } else {
                            if (traced) gateStart++
                            continue
                        }
                    }
                    // The first letter of a piece on the other thumb may step back from the
                    // last letter by HANDOVER_ALLOWANCE_MS and no further.
                    if (streaming && openFloorT != Long.MIN_VALUE &&
                        m.letterTime(code, if (pass >= 0) pass else 0) < openFloorT
                    ) {
                        if (traced) gateHandover++
                        continue
                    }
                } else {
                    if (pass == -1) {
                        if (traced) gatePass++
                        continue
                    }
                }
                val step = if (lettersInSeg == 0 || prevLetter == code) 0f else g.keyDist(prevLetter, code)
                val len2 = idealLen + step
                if (len2 > KineticaConstants.LEN_BAND_HI * m.arcLen + KineticaConstants.LEN_BAND_MARGIN_KW) {
                    if (traced) gateBandHi++
                    continue
                }

                letters[depth] = code
                val consumed = lettersInSeg + 1
                // Charged where the letter is taken, so a reading pays once per letter
                // the finger was never on. m.contacted is empty for a token that carries
                // no contacts, which charges nothing: a missing contact list is no
                // evidence either way.
                val keep = if (m.contacted.isEmpty() || m.contacted[code]) {
                    contactKeep
                } else {
                    contactKeep * KineticaConstants.UNCONTACTED_LETTER_KEEP
                }
                // A split first half (softEnd) ends at the cut sample, which is
                // mid-travel whenever the interrupted thumb was moving; its
                // real last letter can sit far behind the cut point, so any
                // letter with a pass on the path may close it. The length band
                // below still polices closings, so mid-path junk stays blocked.
                val closesStrict = m.isEnd(code) || (m.softEnd && pass >= 0)
                val closes = closesStrict || (rescue && pass >= 0)
                val k = keep * startKeep
                val closeKeep = if (closesStrict) k else k * KineticaConstants.RESCUE_GATE_KEEP
                // Lower band reads letterArcLen, not arcLen: on a softStart
                // piece the lead-in travel is not evidence that more letters
                // were spelled (Matcher.buildSegment).
                // The three reasons a close is refused are counted separately
                // because they need different fixes, in order of increasing
                // evidence: too few letters to be a piece, then no letter that
                // may end the piece, then a reading too short for the arc
                // travelled. Refusals count once per letter reached, the same
                // denominator attemptsByFirst uses.
                val bandLoOk = len2 >= KineticaConstants.LEN_BAND_LO * m.letterArcLen -
                    KineticaConstants.LEN_BAND_MARGIN_KW
                val closeLetterOk = !streaming || openCloseLetter < 0 || code == openCloseLetter ||
                    m.sampleT[(if (pass >= 0) pass else maxOf(lastIdx, 0)).coerceIn(0, m.sampleT.size - 1)] >= openCloseEnter
                if (consumed >= m.minLetters && closes && bandLoOk && closeLetterOk) {
                    pieceSeg[pieceCount] = m
                    pieceFrom[pieceCount] = segStartDepth
                    pieceTo[pieceCount] = depth + 1
                    pieceCount++
                    if (streaming) {
                        val s = m.stream.ordinal
                        val closeIdx = if (pass >= 0) pass else maxOf(lastIdx, 0)
                        afterLetter(child, depth + 1, tapPen, closeKeep, s, m.letterTime(code, closeIdx), sParked[s] != null)
                    } else {
                        dfs(child, nextTi, depth + 1, tapPen, closeKeep)
                    }
                    pieceCount--
                } else if (traced) {
                    when {
                        consumed < m.minLetters -> gateMinLetters++
                        !closes || !closeLetterOk -> gateCloses++
                        else -> gateBandLo++
                    }
                }
                if (consumed >= m.maxLetters && traced) gateMaxLetters++
                if (consumed < m.maxLetters) {
                    descend(
                        child, ti, depth + 1, segStartDepth, consumed, len2,
                        if (pass >= 0) maxOf(lastIdx, pass) else lastIdx, code, tapPen, k,
                        seg, nextTi,
                    )
                }
                // This start subtree is done (only start letters reach here at
                // the root): move the rollover accounting to the next one.
                if (rootFairness) {
                    firstStart = false
                    remainingStarts--
                }
            }
            if (strictStart && traced) traceSkippedStarts(node, depth, m, shortest, order[count - 1])
        }

        /**
         * The trace's start gate and budget stop as the loop over every child counts them, for a strict
         * start that walked only [orderStartChildren]'s. A budget spent after [last] (-1: before any
         * child) stops that loop at the next child, so it counts the refusals before [last] alone.
         */
        private fun traceSkippedStarts(node: Int, depth: Int, m: Matcher.Segment, shortest: Int, last: Int) {
            if (!passExhausted()) {
                gateStart += startRefusals(node, m, shortest, -1)
                return
            }
            if (last < 0) {
                if (trie.childCount(node) > 0) noteBudgetStop(depth)
                return
            }
            gateStart += startRefusals(node, m, shortest, last)
            if (childrenAfter > 0) noteBudgetStop(depth)
        }

        /** Children of the last [startRefusals] call that the full order puts after its `last`. */
        private var childrenAfter = 0

        /**
         * Children [orderStartChildren] skips that the start gate refuses, as the full loop counts them:
         * every key letter the length bound keeps that does not open the piece. With [last] >= 0, only
         * those the stable frequency order puts before [last].
         */
        private fun startRefusals(node: Int, m: Matcher.Segment, shortest: Int, last: Int): Int {
            val count = trie.childCount(node)
            val first = trie.firstChild(node)
            val lastFreq = if (last >= 0) trie.maxDescendantFreq(last) else 0
            var refused = 0
            var after = 0
            for (i in 0 until count) {
                val child = first + i
                if (last >= 0) {
                    val f = trie.maxDescendantFreq(child)
                    val before = f > lastFreq || (f == lastFreq && child < last)
                    if (!before) {
                        if (child != last) after++
                        continue
                    }
                }
                val code = trie.letter(child)
                if (code == alphabet.apostrophe || !g.hasKey(code) || m.isStart(code)) continue
                if (trie.maxWordLen(child) < shortest && (joinHeads.isEmpty() || child !in joinHeads)) continue
                refused++
            }
            childrenAfter = after
            return refused
        }

        /**
         * A carried `'` as an elision's: no key and no leg on the ideal path, the tail from the root on the same
         * piece. Its candidates take a slice of their own, as a keyed join's do.
         */
        private fun carriedJoin(
            ti: Int,
            depth: Int,
            segStartDepth: Int,
            lettersInSeg: Int,
            idealLen: Float,
            lastIdx: Int,
            prevLetter: Int,
            tapPen: Float,
            contactKeep: Float,
            seg: Matcher.Segment,
            nextTi: Int,
        ) {
            if (depth + 1 >= KineticaConstants.MAX_WORD_LEN) return
            letters[depth] = alphabet.apostrophe
            val savedEmitted = emitted
            val savedCap = emitCap
            joinDepth = depth
            emitCap = KineticaConstants.MAX_CANDIDATES
            descend(
                trie.root, ti, depth + 1, segStartDepth, lettersInSeg, idealLen, lastIdx, prevLetter,
                tapPen, contactKeep, seg, nextTi,
            )
            joinDepth = -1
            emitted = savedEmitted
            emitCap = savedCap
        }

        /**
         * `'` read as a letter where the piece passed over the apostrophe key after its last letter:
         * the key a vertex of the ideal path, then on to [target], the trie's `'` child, or the root when
         * [join] makes it an elision (`nell` `'` `altro`). Never a piece's first letter. The letters after
         * it come after the key, with no slack back across it.
         */
        private fun keyedOver(
            target: Int,
            ti: Int,
            depth: Int,
            segStartDepth: Int,
            lettersInSeg: Int,
            idealLen: Float,
            lastIdx: Int,
            prevLetter: Int,
            tapPen: Float,
            contactKeep: Float,
            seg: Matcher.Segment,
            nextTi: Int,
            join: Boolean = false,
        ) {
            if (streaming || rescue) return
            if (lettersInSeg == 0 || prevLetter < 0 || depth + 1 >= KineticaConstants.MAX_WORD_LEN) return
            val m = seg
            val pass = m.apostrophePassAtOrAfter(lastIdx - KineticaConstants.MONOTONE_SLACK)
            if (pass == -1) return
            val a = alphabet.apostrophe
            val len2 = idealLen + g.keyDist(prevLetter, a)
            if (len2 > KineticaConstants.LEN_BAND_HI * m.arcLen + KineticaConstants.LEN_BAND_MARGIN_KW) return
            letters[depth] = a
            keyedAt[depth] = true
            keyedCount++
            val savedFloorT = aposFloorT
            aposFloorT = maxOf(aposFloorT, m.letterTime(a, pass) - KineticaConstants.APOSTROPHE_PASS_STEP_BACK_MS)
            val savedJoin = joinDepth
            val savedFloor = joinFloorIdx
            val savedFloorX = joinFloorX
            val savedFloorY = joinFloorY
            // A join walks the whole trie again as its tail, so its candidates take a slice of their own,
            // given back after; the start letter's slice would otherwise be spent on one head's tails
            // before the next head is reached (`dall` before `dell`). 16, 64 and 200 lost 33, 11 and 3 of
            // 60 one-stroke elisions on goldens; the whole heap lost none.
            val savedEmitted = emitted
            val savedCap = emitCap
            if (join) {
                joinDepth = depth
                // A straight run from the key gives no corner: then any letter on it may begin the word.
                val start = m.tailStartAfter(pass)
                joinFloorIdx = if (start > pass) start else -1
                val o = m.apostropheOrdinal(pass)
                if (o >= 0) {
                    joinFloorX = m.apostropheTailX[o]
                    joinFloorY = m.apostropheTailY[o]
                }
                emitCap = KineticaConstants.MAX_CANDIDATES
            }
            val consumed = lettersInSeg + 1
            // A piece may close on the key itself: a thumb that lifts there, the other drawing on.
            val closes = m.endsOnKey || (m.softEnd && pass >= 0)
            val bandLoOk = len2 >= KineticaConstants.LEN_BAND_LO * m.letterArcLen - KineticaConstants.LEN_BAND_MARGIN_KW
            if (consumed >= m.minLetters && closes && bandLoOk) {
                pieceSeg[pieceCount] = m
                pieceFrom[pieceCount] = segStartDepth
                pieceTo[pieceCount] = depth + 1
                pieceCount++
                dfs(target, nextTi, depth + 1, tapPen, contactKeep)
                pieceCount--
            }
            if (consumed < m.maxLetters) {
                descend(
                    target, ti, depth + 1, segStartDepth, consumed, len2,
                    maxOf(lastIdx, pass + KineticaConstants.MONOTONE_SLACK), a, tapPen, contactKeep, seg, nextTi,
                )
            }
            if (join) {
                emitted = savedEmitted
                emitCap = savedCap
            }
            joinDepth = savedJoin
            joinFloorIdx = savedFloor
            joinFloorX = savedFloorX
            joinFloorY = savedFloorY
            aposFloorT = savedFloorT
            keyedCount--
            keyedAt[depth] = false
        }

        /**
         * `'s` after the list word at [node]: `'` where the stroke crossed the key after its last letter,
         * then `s` as the stroke's last letter. Scored on the word itself; the reading ends there.
         */
        @Suppress("UNUSED_PARAMETER")
        private fun possessiveOver(
            node: Int,
            ti: Int,
            depth: Int,
            segStartDepth: Int,
            lettersInSeg: Int,
            idealLen: Float,
            lastIdx: Int,
            prevLetter: Int,
            tapPen: Float,
            contactKeep: Float,
            seg: Matcher.Segment,
            nextTi: Int,
        ) {
            val a = alphabet.apostrophe
            val sCode = alphabet.codeOf('s')
            if (prevLetter < 0 || sCode < 0 || !g.hasKey(sCode) || depth + 2 > KineticaConstants.MAX_WORD_LEN) return
            // A word that already holds `'` takes no `'s` (`he'll's`).
            for (i in 0 until depth) if (letters[i] == a) return
            val m = seg
            val consumed = lettersInSeg + 2
            if (consumed < m.minLetters || consumed > m.maxLetters) return
            val keyPass = m.apostrophePassAtOrAfter(lastIdx - KineticaConstants.MONOTONE_SLACK)
            // A carried `'` was tapped, not drawn: no pass over the key, no leg to it on the ideal path.
            val keyed = keyPass != -1
            if (!keyed && carried == 0) return
            val pass = if (keyed) keyPass else lastIdx - KineticaConstants.MONOTONE_SLACK
            val sPass = m.passAtOrAfter(sCode, pass)
            if (sPass == -1 || !(m.isEnd(sCode) || m.softEnd)) return
            val len2 = if (keyed) {
                idealLen + g.keyDist(prevLetter, a) + g.keyDist(a, sCode)
            } else {
                idealLen + g.keyDist(prevLetter, sCode)
            }
            if (len2 > KineticaConstants.LEN_BAND_HI * m.arcLen + KineticaConstants.LEN_BAND_MARGIN_KW) return
            if (len2 < KineticaConstants.LEN_BAND_LO * m.letterArcLen - KineticaConstants.LEN_BAND_MARGIN_KW) return
            letters[depth] = a
            letters[depth + 1] = sCode
            if (keyed) {
                keyedAt[depth] = true
                keyedCount++
            }
            pieceSeg[pieceCount] = m
            pieceFrom[pieceCount] = segStartDepth
            pieceTo[pieceCount] = depth + 2
            pieceCount++
            dfs(node, nextTi, depth + 2, tapPen, contactKeep * KineticaConstants.POSSESSIVE_KEEP)
            pieceCount--
            if (keyed) {
                keyedCount--
                keyedAt[depth] = false
            }
        }

        /**
         * `'s` after the list word at [node] through a tapped `'` (the keyless anchor at [ti]) and a last tap
         * reading `s`. Emitted here, not walked on: a completion from the word would write `marco'ss`.
         */
        private fun possessiveTap(node: Int, ti: Int, depth: Int, tapPen: Float, contactKeep: Float) {
            if (!possessive || joinDepth >= 0 || cutsOpen > 0 || ti + 2 != pattern.size) return
            if (depth == 0 || depth + 2 > KineticaConstants.MAX_WORD_LEN || !trie.isWord(node) || forms[node] != null) return
            val a = alphabet.apostrophe
            for (i in 0 until depth) if (letters[i] == a) return
            val sTap = pattern[ti + 1] as? Matcher.Anchor ?: return
            val sCode = alphabet.codeOf('s')
            if (sTap.keyless || sCode < 0 || !g.hasKey(sCode)) return
            val pen = if (sTap.code == sCode) {
                0f
            } else {
                if (!fuzzyAnchors) return
                val d = g.distToCenter(sTap.x, sTap.y, sCode)
                if (d > tapRadius) return
                KineticaConstants.FUZZY_TAP_LAMBDA * d * tapPenScale
            }
            letters[depth] = a
            letters[depth + 1] = sCode
            emit(node, depth + 2, tapPen + pen, contactKeep * KineticaConstants.POSSESSIVE_KEEP)
        }

        /** True when the letters so far spell one of the elision heads. */
        private fun spelledHead(depth: Int): Boolean {
            val sb = StringBuilder(depth)
            for (i in 0 until depth) sb.append(alphabet.charOf(letters[i]))
            return sb.toString() in heads
        }

        /**
         * The pass of [code] for the first letter after an elision join: its key holds the corner past
         * the apostrophe key, within [KineticaConstants.ELISION_TAIL_TOL_KW], and its pass is the one
         * nearest that corner. -1 when its key is elsewhere.
         */
        private fun passAtCorner(m: Matcher.Segment, code: Int): Int {
            if (g.distToCenter(joinFloorX, joinFloorY, code) > KineticaConstants.ELISION_TAIL_TOL_KW) return -1
            var near = -1
            for (idx in m.passesOf(code)) {
                if (near < 0 || kotlin.math.abs(idx - joinFloorIdx) < kotlin.math.abs(near - joinFloorIdx)) near = idx
            }
            return near
        }

        /** Fills childOrder[depth] with [node]'s children best-first ([ChildOrder]) and returns their count. */
        private fun orderChildrenByFreq(node: Int, depth: Int): Int = freqOrder.fill(node, childOrder[depth])

        /**
         * [orderChildrenByFreq] for a piece's first letter on a strict start: only the children that
         * may open it, a start key or the apostrophe read through, in the order the full sort gives
         * them. The rest refuse at the start gate with no other work; ordering them first was most of
         * the sort's cost in the stream pass. Under a trace [traceSkippedStarts] counts them.
         */
        private fun orderStartChildren(node: Int, depth: Int, m: Matcher.Segment): Int {
            val count = trie.childCount(node)
            if (count == 0) return 0
            val first = trie.firstChild(node)
            val order = childOrder[depth]
            var n = 0
            for (i in 0 until count) {
                val child = first + i
                val code = trie.letter(child)
                if (code == alphabet.apostrophe || (g.hasKey(code) && m.isStart(code))) order[n++] = child
            }
            for (i in 1 until n) {
                val v = order[i]
                val key = trie.maxDescendantFreq(v)
                var j = i - 1
                while (j >= 0 && trie.maxDescendantFreq(order[j]) < key) {
                    order[j + 1] = order[j]
                    j--
                }
                order[j + 1] = v
            }
            return n
        }

        /**
         * Bounded frequency-first descent below a fully-consumed all-anchor
         * prefix, emitting every dictionary word that extends the typed
         * letters as a pick-only Source.COMPLETION candidate. Each extra
         * letter (apostrophes included) adds COMPLETION_PENALTY_PER_LETTER to
         * dTotal, so the exact-length word always outranks its own extensions
         * and shorter completions outrank longer ones at equal frequency.
         */
        private fun completeFrom(
            node: Int,
            depth: Int,
            extra: Int,
            tapPen: Float,
            contactKeep: Float,
        ) {
            if (passExhausted()) return
            if (extra >= KineticaConstants.COMPLETION_MAX_EXTRA) return
            if (depth >= KineticaConstants.MAX_WORD_LEN) return
            val count = orderChildrenByFreq(node, depth)
            val order = childOrder[depth]
            for (i in 0 until count) {
                if (passExhausted()) return
                val child = order[i]
                letters[depth] = trie.letter(child)
                if (trie.isWord(child)) {
                    emit(
                        child, depth + 1,
                        tapPen + KineticaConstants.COMPLETION_PENALTY_PER_LETTER * (extra + 1),
                        contactKeep,
                        completion = true,
                    )
                }
                completeFrom(child, depth + 1, extra + 1, tapPen, contactKeep)
            }
        }

        /**
         * The learned words [completeFrom] stops short of, charged as it charges, a letter at a
         * time. A word typed again and again is worth offering from its first letters however
         * long it is: `fakeco` for `FakeCompanyName`.
         */
        private fun completeLearned(node: Int, depth: Int, tapPen: Float, contactKeep: Float) {
            for (codes in longLearnedWords()) {
                if (passExhausted()) return
                val extra = codes.size - depth
                if (extra <= KineticaConstants.COMPLETION_MAX_EXTRA) continue
                if (!sharesLetters(codes, depth)) continue
                var cur = node
                var i = depth
                while (i < codes.size && cur != -1) {
                    cur = trie.child(cur, codes[i])
                    letters[i] = codes[i]
                    i++
                }
                if (cur == -1 || !trie.isWord(cur)) continue
                emit(
                    cur, codes.size,
                    tapPen + KineticaConstants.COMPLETION_PENALTY_PER_LETTER * extra,
                    contactKeep,
                    completion = true,
                )
            }
        }

        /** Whether [codes] starts with the [depth] letters this branch has spelled. */
        private fun sharesLetters(codes: IntArray, depth: Int): Boolean {
            for (i in 0 until depth) if (codes[i] != letters[i]) return false
            return true
        }

        private fun emit(
            node: Int,
            depth: Int,
            tapPen: Float,
            contactKeep: Float,
            completion: Boolean = false,
        ) {
            // A `'` tapped while a stroke was down is in the word somewhere.
            if (carried > 0 && (0 until depth).none { letters[it] == alphabet.apostrophe }) return
            // An attempt is charged here, where the work is about to happen; a
            // candidate is charged below, only once this word survives every
            // abandon prune and reaches the heap.
            attempts++
            if (traced) attemptsByFirst!![letters[0]]++
            val source = when {
                completion -> WordCandidate.Source.COMPLETION
                rescue -> WordCandidate.Source.RESCUE
                fuzzyAnchors || basePenalty > 0f || edits -> WordCandidate.Source.FUZZY_TAP
                numSegs == 0 -> WordCandidate.Source.EXACT_TAP
                pattern.size == 1 -> WordCandidate.Source.SWIPE
                else -> WordCandidate.Source.MERGED
            }
            val outcome = scoreReading(
                g, heap, prevWordId, prevWord, node, letters, depth,
                pieceCount, pieceSeg, null, pieceFrom, pieceTo, tapPen, contactKeep, source,
                keyed = if (keyedCount > 0) keyedAt else null,
                prefixLen = joinDepth + 1,
            )
            when (outcome) {
                Scored.OFFERED -> emitted++
                Scored.BOUND -> if (traced) abandonedScore++
                Scored.PATHLESS -> if (traced) abandonedIdeal++
                Scored.OVER_BUDGET -> if (traced) abandonedDtw++
            }
        }
    }
}

/** Tiny fixed-capacity top-K set, deduped by word (best score wins). */
class CandidateHeap(private val cap: Int) {
    private val items = ArrayList<WordCandidate>(cap + 1)

    val count: Int get() = items.size

    /** Minimum retained score once full; 0 while below capacity (no abandon budget yet). */
    fun minScoreIfFull(): Float {
        if (items.size < cap) return 0f
        var m = Float.MAX_VALUE
        for (c in items) if (c.score < m) m = c.score
        return m
    }

    fun offer(c: WordCandidate) {
        for (i in items.indices) {
            if (items[i].word == c.word) {
                if (c.score > items[i].score) items[i] = c
                return
            }
        }
        if (items.size < cap) {
            items.add(c)
            return
        }
        var minIdx = 0
        for (i in 1 until items.size) {
            if (items[i].score < items[minIdx].score) minIdx = i
        }
        if (c.score > items[minIdx].score) items[minIdx] = c
    }

    fun sortedByScoreDesc(): List<WordCandidate> = items.sortedByDescending { it.score }

    fun best(): WordCandidate? = items.maxByOrNull { it.score }
}

/**
 * Whether a swipe tail cut at [cutAt] resumes before the next pattern item, which starts at
 * [nextStart]. An item starting at the cut goes first, as in `MergeAlternatives.orderByTime`:
 * cuts are offered at other tokens' own starts, so a tie is the commonest case, and reading
 * the tail first there spells the swipe whole with the other thumb after it.
 */
internal fun tailResumesFirst(nextStart: Long, cutAt: Long): Boolean = nextStart > cutAt

/**
 * One line naming, per swipe piece, the keys its path came within R_INNER_KW of but never
 * touched, or null when there are none, so a quiet buffer costs no line.
 *
 * 45% of labelled buffers are a gesture that never contacts some letter of its own word, and
 * the contact list alone cannot tell a crossing hysteresis dropped from a corner the thumb
 * cut. A path rebuilt through the contact centres cannot settle it either: every neighbour of
 * a touched key sits about 1.0 kw from such a polyline whether the thumb went there or not.
 * `nearPath` is computed from the real resampled path, so here it can. `[-]` marks a piece
 * carrying no contacts, which is no evidence of a miss.
 */
internal fun nearMissLine(pattern: List<Matcher>, g: KeyboardGeometry): String? {
    val sb = StringBuilder("  nearmiss")
    var any = false
    for (m in pattern) {
        if (m !is Matcher.Segment) continue
        sb.append(' ')
        if (m.contacted.isEmpty()) {
            sb.append("[-]")
            continue
        }
        // Closest approach per uncontacted key, nearest first. The distance is what matters:
        // nearPath alone means "within R_INNER_KW = 1.8 kw", nearly two key widths either side
        // of the stroke, and names 4 to 15 keys per piece, median 7 or 8. With a distance,
        // a missed contact can be told from scenery: a key the path came within a fraction of a key
        // width of without recording is a crossing hysteresis dropped; one at 1.5 kw is scenery.
        val near = ArrayList<Pair<Int, Float>>(4)
        for (code in 0 until g.letterCount) {
            if (m.contacted[code] || !g.hasKey(code)) continue
            var best = Float.MAX_VALUE
            for (k in 0 until KineticaConstants.RESAMPLE_N) {
                val d = g.distToCenter(m.resampled[2 * k], m.resampled[2 * k + 1], code)
                if (d < best) best = d
            }
            if (best <= KineticaConstants.R_INNER_KW) near.add(code to best)
        }
        near.sortBy { it.second }
        sb.append('[')
        for ((i, e) in near.withIndex()) {
            // Capped so a sloppy stroke cannot flood the capture; the tail is scenery by
            // construction, since the list is sorted.
            if (i >= NEARMISS_PER_PIECE) break
            if (i > 0) sb.append(' ')
            sb.append(g.alphabet.charOf(e.first))
            sb.append(((e.second * 10).toInt() / 10f).toString())
            any = true
        }
        sb.append(']')
    }
    return if (any) sb.toString() else null
}

/** Keys reported per piece, nearest first; the rest are further away by construction. */
private const val NEARMISS_PER_PIECE = 6

/**
 * One line per commit naming, per letter of the committed word and in word order, how
 * close the gesture came to that letter and whether it ever touched it.
 *
 * Per-key near-miss lists saturate (128 of 152 full at a cap of six) and measure how crowded a
 * QWERTY neighbourhood is. The question is about the letters of a named word, and retyping until
 * it commits names it, so the label arrives free at commit time.
 * 254 of 570 labelled buffers never touch some letter of their own word, 158 of them one.
 *
 *  - Per occurrence, not per key: `praticamente` needs `a` twice, and a per-key list
 *    misses the second because `a` was contacted once.
 *  - In order: each occurrence is credited only to a contact at or after the previous
 *    occurrence's, so a letter the thumb reached only too early is marked, not credited (in
 *    that `praticamente` the left thumb held `t` at 256 ms and reached `a` only at 607).
 *
 * Distances come off the real resampled path: measured through contact centres, all 414
 * never-contacted letter instances read "near the path" at a median 1.00 kw.
 *
 * Format, one token per letter occurrence: `<letter><piece>:<kw>@<index>` for the closest
 * the path ever came, plus a mark: `!` a contact at or after the previous occurrence's,
 * `=` the second of a doubled letter sharing one contact, `<` contacted but only earlier
 * than this occurrence needs, and nothing for a letter no thumb ever touched.
 * `note=seeded` or `note=unrelated` flags a line whose buffer is not the word's gesture.
 *
 * `missing=` counts letters no thumb touched (75% of the inadmissible bucket) and `back=`
 * letters touched in the wrong order, most of the rest. Neither needs a threshold, so the
 * order mark is contact-based: with 32 resample points some index is always left to match
 * against, and a distance test would never fire.
 */
internal fun commitMissLine(
    word: String,
    tokens: List<InputToken>,
    pattern: List<Matcher>,
    g: KeyboardGeometry,
    src: String,
    gapMs: Long,
): String? {
    if (word.isEmpty() || pattern.isEmpty()) return null
    // Contacts carry a time and the Matcher's `contacted` array does not: it is one boolean
    // per piece, so it cannot say whether a letter was touched before or after the point a
    // reading needs it. So the order comes off this timeline and the distance off the path,
    // kept separate: measuring distance over the path remaining after the previous letter
    // put 146 of 1 506 contacted letters over 1.8 kw, impossible for a key the finger was
    // on. The distance is the closest the path ever came.
    val timeline = ArrayList<Triple<Long, Int, Int>>()
    for ((i, t) in tokens.withIndex()) {
        when (t) {
            is TapToken -> timeline.add(Triple(t.tStart, t.code, i))
            is SwipeToken -> for (c in t.keyContacts) timeline.add(Triple(c.tEnter, c.code, i))
        }
    }
    timeline.sortBy { it.first }
    var cursor = 0

    val letters = StringBuilder()
    var counted = 0
    var missing = 0
    var broke = 0
    var prev = ' '
    for (ch in word) {
        val code = g.alphabet.codeOf(ch)
        if (code !in 0 until g.letterCount || !g.hasKey(code)) continue
        val hit = closest(pattern, g, code) ?: continue
        counted++
        letters.append(' ').append(ch).append(hit.piece).append(':')
        letters.append((hit.dist * 100).toInt() / 100f).append('@').append(hit.idx)
        val at = (cursor until timeline.size).firstOrNull { timeline[it].second == code }
        when {
            at != null -> { letters.append('!'); cursor = at + 1 }
            // A doubled letter is drawn with one contact, so the second occurrence has no
            // later contact to claim and is not an order violation; on one capture 78 of 431
            // `<` marks were this case.
            ch == prev -> letters.append('=')
            timeline.any { it.second == code } -> { letters.append('<'); broke++ }
            else -> missing++
        }
        prev = ch
    }
    if (letters.isEmpty()) return null

    val sb = StringBuilder("  commitmiss src=")
    sb.append(src)
    sb.append(" word=").append(word)
    if (gapMs >= 0) sb.append(" gap=").append(gapMs)
    // A commit whose buffer is not this word's gesture (a picked suggestion, a completion,
    // or the synthetic reload that seeds anchors from committed text) reports every letter
    // missing and would otherwise count as evidence about a thumb.
    val note = ArrayList<String>(2)
    if (isSeeded(tokens)) note.add("seeded")
    if (counted > 0 && missing == counted) note.add("unrelated")
    if (note.isNotEmpty()) sb.append(" note=").append(note.joinToString(","))
    sb.append(" missing=").append(missing).append(" back=").append(broke)
    sb.append(letters)
    return sb.toString()
}

/**
 * The synthetic buffer `reloadWordUnderCursor` seeds from already-committed text, by item
 * 46's signature: every token a tap, timestamps a millisecond apart because they come from
 * one `uptimeMillis` call, not from real touches.
 */
internal fun isSeeded(tokens: List<InputToken>): Boolean {
    if (tokens.size < 2 || tokens.any { it !is TapToken }) return false
    val t = tokens.map { it.tStart }.sorted()
    return t.last() - t.first() <= SEEDED_SPAN_MS * (t.size - 1)
}

/** The closest [code]'s key centre ever comes to [pattern]'s path, anywhere on it. */
private fun closest(pattern: List<Matcher>, g: KeyboardGeometry, code: Int): Approach? {
    var out: Approach? = null
    for ((p, m) in pattern.withIndex()) {
        when (m) {
            is Matcher.Anchor ->
                out = better(out, Approach(p, 0, g.distToCenter(m.x, m.y, code), m.code == code))
            is Matcher.Segment -> {
                var bestD = Float.MAX_VALUE
                var bestI = -1
                for (k in 0 until KineticaConstants.RESAMPLE_N) {
                    val d = g.distToCenter(m.resampled[2 * k], m.resampled[2 * k + 1], code)
                    if (d < bestD) { bestD = d; bestI = k }
                }
                val touched = m.contacted.isNotEmpty() && m.contacted[code]
                if (bestI >= 0) out = better(out, Approach(p, bestI, bestD, touched))
            }
        }
    }
    return out
}

/** A contacting piece always wins; distance decides between equals. */
private fun better(a: Approach?, b: Approach): Approach? {
    if (a == null) return b
    if (a.contacted != b.contacted) return if (a.contacted) a else b
    return if (b.dist < a.dist) b else a
}

/** Milliseconds a seeded anchor may sit from its neighbour; real taps are 100-600 apart. */
private const val SEEDED_SPAN_MS = 2L

private class Approach(val piece: Int, val idx: Int, val dist: Float, val contacted: Boolean)

/** The typed letters are a word or the start of one, so nothing was mistyped. */
private fun WordCandidate.Source.spelledAsTyped(): Boolean =
    this == WordCandidate.Source.EXACT_TAP || this == WordCandidate.Source.COMPLETION
