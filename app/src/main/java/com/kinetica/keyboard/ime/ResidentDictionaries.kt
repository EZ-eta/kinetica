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

import android.content.Context
import android.os.Handler
import android.util.Log
import com.kinetica.keyboard.data.DictionaryStore
import com.kinetica.keyboard.data.ImportGuard
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.data.NextPass
import com.kinetica.keyboard.data.UserBigram
import com.kinetica.keyboard.data.UserWord
import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.engine.BigramTable
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.engine.LoadedDictionary
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.LanguageMode
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException

/**
 * The dictionaries resident for decoding and the personal data each one ranks with: the active
 * language, the auto-detect second, and a third with no primary language.
 *
 * Loaded off the main thread and installed on it. The decode threads read the predictors, and the
 * maps through them, so the maps are concurrent and the main thread is their only writer.
 */
internal class ResidentDictionaries(
    private val context: Context,
    private val mainHandler: Handler,
    private val dbExecutor: Executor,
) {

    // Populated asynchronously once the dictionary is parsed.
    @Volatile
    var predictor: WordPredictor? = null
        private set

    // Other-language predictor for the experimental per-word auto-detect;
    // null unless the setting is on and a second language is enabled.
    var secondaryPredictor: WordPredictor? = null
        private set

    // Personal commit counts, mirrored from user_words. Main thread writes, the decode thread
    // reads through the predictor: concurrent map. One map per resident predictor, because
    // user_words and the boost are keyed by language.
    private var personalCounts = ConcurrentHashMap<String, Int>()
    // Learned word pairs, keyed "prev\u0000next", same concurrent contract as the counts
    // above. Empty and never written unless the phrase setting is on.
    private var personalPairs = ConcurrentHashMap<String, Int>()
    private var secondaryPairs = ConcurrentHashMap<String, Int>()
    private var secondaryCounts = ConcurrentHashMap<String, Int>()
    var secondaryLanguage: String? = null
        private set

    // The third resident, only with no primary language (LanguageMode.FOLLOW). Same contract as the
    // secondary fields above.
    var extraPredictor: WordPredictor? = null
        private set
    private var extraCounts = ConcurrentHashMap<String, Int>()
    private var extraPairs = ConcurrentHashMap<String, Int>()

    /**
     * Live next-word passes for every resident, keyed as the pairs, rebuilt at each install from the
     * resident languages' rows; written by [Learner.notePass]. Empty with phrase learning off.
     */
    @Volatile
    var nextPasses = ConcurrentHashMap<String, Int>()
        private set
    var extraLanguage: String? = null
        private set

    /**
     * Every blocked spelling, any language, lowercased. The trie never holds one, but the typed
     * letters, the correction strip, the recent columns and the mid-word history are kept
     * strings, and a blocked word could come back through them (`anb` for `and`).
     */
    @Volatile var blockedSpellings: Set<String> = emptySet()

    // Each language's learned capitals, lowercase word -> capital and votes, mirrored from
    // user_words at load and kept by learnWord, so a commit knows a capital it has learned.
    private val learnedCases = ConcurrentHashMap<String, ConcurrentHashMap<String, DictionaryLoader.LearnedCase>>()

    // A parsed load waiting for the word in progress to end. Main thread only.
    private val heldInstall = HeldInstall()
    val holdsInstall: Boolean get() = heldInstall.isHeld

    // Count changes since each load's rows were read. Main thread only.
    private val learnJournal = LearnJournal()

    // The installed lists and the inputs each was built from: a reload rebuilds only the changed.
    private val reuse = ResidentReuse<Pair<LoadedDictionary, BigramTable>>()

    // The installed tails, by language and blocked set alone: a learn or a setting reload keeps them.
    private val tails = ResidentReuse<LoadedDictionary>()

    // The tails the assets ship, read once.
    private val shippedTails: Set<String> by lazy {
        try {
            context.assets.list("dictionaries").orEmpty().filter { it.endsWith(TAIL_SUFFIX) }.toSet()
        } catch (e: IOException) {
            Log.w(KineticaIME.TAG, "dictionary assets unlisted", e)
            emptySet()
        }
    }

    /** A count change a load in flight has not read; its install replays it. Main thread. */
    fun noteLearn(lang: String, word: String, amount: Int) = learnJournal.note(lang, word, amount)

    /** The journal's token for a learn now; see [correctLearn]. Main thread. */
    fun learnMark(): Int = learnJournal.mark()

    /** A learn's live count read [gap] short of its row; true when the live map needs it. Main thread. */
    fun correctLearn(mark: Int, lang: String, word: String, gap: Int): Boolean =
        learnJournal.correct(mark, lang, word, gap)

    /**
     * Loads the active language and the residents beside it, and installs them on the main
     * thread; [onReady] then gets the active predictor. [config] is read where the load reads
     * it: the languages now, the phrase and spelling settings on the load thread, the language
     * again on install, since the user may have switched it mid-parse. While [wordPending] the
     * install waits for [releaseInstall]. [onStale] asks another load: a word learned mid-load
     * crossed the merge floor after its rows were read.
     */
    fun load(
        config: () -> KeyboardConfig,
        geometry: () -> KeyboardGeometry?,
        wordPending: () -> Boolean,
        onStale: () -> Unit,
        onReady: (WordPredictor) -> Unit,
    ) {
        val lang = config().language
        // Auto-detect is pairwise: one resident secondaryPredictor, so with 3+ enabled
        // languages only the first non-active one participates (ADDING_A_LANGUAGE.md).
        // Lifting it costs a resident predictor per language and an N-way vote in WordComposer.
        // Same script only: another script's words cannot be drawn on this board, and its
        // codes would read this board's keys as its own letters.
        val sameScript = config().enabledLanguages.filter { it != lang && Alphabet.forLanguage(it) == Alphabet.forLanguage(lang) }
        val mode = config().languageMode
        val detectLang = if (mode != LanguageMode.ONE) sameScript.firstOrNull() else null
        // With no primary language, a third resident: the next enabled one in the same script.
        val extraLang = if (mode == LanguageMode.FOLLOW && KineticaConstants.MAX_RESIDENT_LANGUAGES > 2) sameScript.getOrNull(1) else null
        // The rows are read on the database thread, behind every learn already queued there; a
        // learn from now on goes into the journal, which the install replays over these rows.
        val journal = learnJournal.open()
        val phrases = config().learnPhrases
        // A change of the switch asks a new load, so the flags are set before any decode reads them.
        val strokes = config().apostropheStrokes
        val enabled = config().enabledLanguages
        val british = config().britishSpelling
        val rowsRead = FutureTask {
            listOfNotNull(lang, detectLang, extraLang).associateWith { readUserRows(it, phrases) }
        }
        try {
            dbExecutor.execute(rowsRead)
        } catch (e: RejectedExecutionException) {
            // The service is shutting down: nothing will install.
            learnJournal.take(journal)
            return
        }
        Thread({
            try {
                val read = rowsRead.get()
                // Learned words merge into the trie at load, gated and scaled by
                // PERSONAL_MERGE_MIN_COUNT and USER_FREQ_SCALE (rationale in KineticaConstants).
                val userRows = read.getValue(lang).words
                val pairRows = read.getValue(lang).pairs
                val allBlocked = allBlockedWords()
                // The other enabled language stays resident so swipe decodes consult both
                // dictionaries, with its own personal counts: both lists rank together, and
                // one-sided weighting favoured the active language by up to 1.83x on device.
                val altRows: List<UserWord> = detectLang?.let { read.getValue(it).words }.orEmpty()
                val altPairRows: List<UserBigram> = detectLang?.let { read.getValue(it).pairs }.orEmpty()
                val extraRows: List<UserWord> = extraLang?.let { read.getValue(it).words }.orEmpty()
                val extraPairRows: List<UserBigram> = extraLang?.let { read.getValue(it).pairs }.orEmpty()
                // An import is opened only while it is not marked failed and within the cap; a load
                // that runs out of memory with one open marks it and builds on the bundled lists.
                val imports = listOfNotNull(lang, detectLang, extraLang).filterTo(HashSet()) { importInUse(it) }
                // Any of these changed rebuilds every resident; otherwise only those whose inputs did.
                val scope = ResidentReuse.Scope(
                    language = lang,
                    mode = mode.name,
                    enabled = enabled,
                    phrases = phrases,
                    strokes = strokes,
                    british = british,
                    lists = listOfNotNull(lang, detectLang, extraLang).associateWith { listStamp(it, it in imports) },
                )
                val mainInputs = inputsFor(lang, userRows, config())
                val altInputs = detectLang?.let { inputsFor(it, altRows, config()) }
                val extraInputs = extraLang?.let { inputsFor(it, extraRows, config()) }
                val guarded = ImportGuard.withFallback(imports, ::markImportFailed) { open ->
                    // An import replaces the bundled list its tail was cut against: no tail under one.
                    // Tails first: a learned word only a tail holds merges into its list in the tail's spelling.
                    val lists = listOfNotNull(mainInputs, altInputs, extraInputs)
                    val tails = lists.filter { it.lang !in open }.mapNotNull(::loadTail)
                    val tailBy = tails.associate { it.inputs.lang to it.built }
                    val main = mainInputs.copy(opened = lang in open)
                    val untailed = lists.map { it.lang }.filter { it in open && "$it$TAIL_SUFFIX" in shippedTails }
                    Built(
                        checkNotNull(reuse.take(scope, main) { buildResident(main, open, tailBy) }),
                        altInputs?.let { loadResident(scope, it.copy(opened = it.lang in open), open, tailBy, "secondary") },
                        extraInputs?.let { loadResident(scope, it.copy(opened = it.lang in open), open, tailBy, "third") },
                        tails,
                        untailed,
                    )
                }
                if (guarded.fellBack.isNotEmpty()) {
                    DecodeTrace.log { "  userdict load oom fallback=bundled langs=${guarded.fellBack.sorted().joinToString(",")}" }
                }
                val built = guarded.value
                if (built == null) {
                    DecodeTrace.log { "  userdict load oom lang=$lang no fallback" }
                    Log.e(KineticaIME.TAG, "dictionary load ran out of memory for $lang", guarded.error)
                    return@Thread
                }
                val (dict, bigrams) = built.main.built
                val alt = built.alt?.built
                val extra = built.extra?.built
                val tailBy = built.tails.associate { it.inputs.lang to it.built }
                mainHandler.post {
                    // Two parses race to the main thread: an older one landing after a newer one
                    // would put back older rows, an older trie and an older blocked set.
                    if (!learnJournal.supersede(journal)) {
                        DecodeTrace.log { "  userdict install dropped lang=$lang superseded" }
                        return@post
                    }
                    blockedSpellings = allBlocked
                    // [l]'s tail ranks with its list's live counts and pairs, flags as its list's.
                    fun tailOf(l: String?, counts: Map<String, Int>, pairs: Map<String, Int>): WordPredictor? =
                        tailBy[l]?.let { d ->
                            WordPredictor(
                                d.trie, BigramTable.EMPTY, geometry(), d.forms, counts, pairs, language = l ?: "",
                                blockedSlips = d.blockedSlips,
                            )
                                .also {
                                    strokeApostrophes(it, strokes)
                                    it.tapOnly = config().tapTolerance
                                }
                        }
                    val held = heldInstall.offer(wordPending()) install@{
                        val learns = learnJournal.take(journal) ?: return@install
                        // The user may have toggled languages again mid-parse, or while it was held.
                        if (lang != config().language) return@install
                        val stale = ArrayList<String>()
                        val counts = ConcurrentHashMap<String, Int>(userRows.size * 2)
                        for (row in userRows) counts[row.word] = row.frequency
                        personalCounts = counts
                        learnedCases[lang] = ConcurrentHashMap(casesOf(userRows))
                        detectLang?.let { learnedCases[it] = ConcurrentHashMap(casesOf(altRows)) }
                        extraLang?.let { learnedCases[it] = ConcurrentHashMap(casesOf(extraRows)) }
                        val pairs = pairMap(pairRows)
                        personalPairs = pairs
                        // One map for every resident: a pass is about the words, the language only
                        // says whose reset takes it. Two languages' rows for one pair keep the larger.
                        val passMap = ConcurrentHashMap<String, Int>()
                        for (r in read.values.flatMap { it.passes }) {
                            passMap.merge(WordPredictor.pairKey(r.prev, r.next), r.passes, ::maxOf)
                        }
                        nextPasses = passMap
                        val p = WordPredictor(
                            dict.trie, bigrams, geometry(), dict.forms, counts, pairs, lang, dict.learned,
                            tail = tailOf(lang, counts, pairs),
                            blockedSlips = dict.blockedSlips,
                            nextPasses = passMap,
                        ).also {
                            strokeApostrophes(it, strokes)
                            it.tapOnly = config().tapTolerance
                        }
                        // Before any decode reads them: no composer holds these predictors yet. By
                        // spelling, as askUserDictReload: a new accented form of a held key is not merged.
                        stale += replayLearns(counts, lang, learns, p::holdsSpelling)
                        predictor = p
                        val altCounts = ConcurrentHashMap<String, Int>(altRows.size * 2)
                        for (row in altRows) altCounts[row.word] = row.frequency
                        secondaryCounts = altCounts
                        val altPairs = pairMap(altPairRows)
                        secondaryPairs = altPairs
                        secondaryLanguage = detectLang
                        // WordComposer.merge tells the two lists apart by the language stamp.
                        secondaryPredictor = alt?.let { (d, b) ->
                            WordPredictor(
                                d.trie, b, geometry(), d.forms, altCounts, altPairs,
                                language = detectLang ?: "", learnedOnly = d.learned,
                                tail = tailOf(detectLang, altCounts, altPairs),
                                blockedSlips = d.blockedSlips,
                                nextPasses = passMap,
                            ).also { s ->
                                strokeApostrophes(s, strokes)
                                s.tapOnly = config().tapTolerance
                                stale += replayLearns(altCounts, s.language, learns, s::holdsSpelling)
                            }
                        }
                        val xCounts = ConcurrentHashMap<String, Int>(extraRows.size * 2)
                        for (row in extraRows) xCounts[row.word] = row.frequency
                        extraCounts = xCounts
                        val xPairs = pairMap(extraPairRows)
                        extraPairs = xPairs
                        extraLanguage = if (extra != null) extraLang else null
                        extraPredictor = extra?.let { (d, b) ->
                            WordPredictor(
                                d.trie, b, geometry(), d.forms, xCounts, xPairs,
                                language = extraLang ?: "", learnedOnly = d.learned,
                                tail = tailOf(extraLang, xCounts, xPairs),
                                blockedSlips = d.blockedSlips,
                                nextPasses = passMap,
                            ).also { x ->
                                    strokeApostrophes(x, strokes)
                                    x.tapOnly = config().tapTolerance
                                    stale += replayLearns(xCounts, x.language, learns, x::holdsSpelling)
                                }
                        }
                        val residents = listOfNotNull(built.main, built.alt, built.extra)
                        reuse.installed(scope, residents)
                        tails.installed(ResidentReuse.TAIL_SCOPE, built.tails)
                        learnJournal.installed(journal)
                        onReady(p)
                        DecodeTrace.log {
                            "  userdict reuse kept=${residents.filter { it.kept }.joinToString(",") { it.inputs.lang }}" +
                                " built=${residents.filterNot { it.kept }.joinToString(",") { it.inputs.lang }}"
                        }
                        DecodeTrace.log {
                            "  userdict tails kept=${built.tails.filter { it.kept }.joinToString(",") { it.inputs.lang }}" +
                                " built=${built.tails.filterNot { it.kept }.joinToString(",") { it.inputs.lang }}" +
                                // A shipped tail left out under an import: the gate read a German import as a missing tail.
                                (if (built.untailed.isEmpty()) "" else " import=${built.untailed.joinToString(",")}")
                        }
                        for ((l, r) in read) DecodeTrace.log { "  userdict rows lang=$l ${r.tally}" }
                        for (l in read.keys) DecodeTrace.log { capitalTally(l, lang) }
                        if (learns.isNotEmpty()) DecodeTrace.log { "  userdict install replay learns=${learns.size}" }
                        if (stale.isNotEmpty()) {
                            DecodeTrace.log { "  userdict stale words=${stale.joinToString(",")} src=install" }
                            onStale()
                        }
                        Log.i(
                            KineticaIME.TAG,
                            "dictionary ready [$lang]: ${dict.trie.wordCount} words, " +
                                "${bigrams.size} bigrams, ${dict.forms.size} display forms" +
                                (tailBy[lang]?.let { t -> ", tail ${t.trie.wordCount} words" } ?: "") +
                                (detectLang?.let { d -> ", auto-detect vs $d" } ?: "") +
                                (extraLanguage?.let { x -> " and $x" } ?: "") +
                                (if (config().languageMode == LanguageMode.FOLLOW) ", no primary" else ""),
                        )
                    }
                    if (held) DecodeTrace.log { "  userdict install held lang=$lang" }
                }
            } catch (e: IOException) {
                Log.e(KineticaIME.TAG, "dictionary load failed for $lang", e)
            } catch (e: ExecutionException) {
                Log.e(KineticaIME.TAG, "dictionary load failed for $lang", e)
            } catch (e: InterruptedException) {
                Log.e(KineticaIME.TAG, "dictionary load interrupted for $lang", e)
            } catch (e: RuntimeException) {
                // On its own thread an exception kills the keyboard; the dictionary already
                // loaded keeps serving instead.
                Log.e(KineticaIME.TAG, "dictionary load failed for $lang", e)
            } catch (e: OutOfMemoryError) {
                // Past the guarded build (the rows, the install's maps): the same rule, the
                // dictionary already loaded keeps serving.
                Log.e(KineticaIME.TAG, "dictionary load ran out of memory for $lang", e)
            }
        }, "kinetica-dict-load").start()
    }

    /** Runs the held install once no word is [wordPending]. */
    fun releaseInstall(wordPending: Boolean) {
        if (heldInstall.release(wordPending)) DecodeTrace.log { "  userdict install run" }
    }

    /** Every resident predictor reads taps with Tap tolerance as set; a tail takes it at each decode. */
    fun setTapOnly(on: Boolean) {
        predictor?.tapOnly = on
        secondaryPredictor?.tapOnly = on
        extraPredictor?.tapOnly = on
    }

    /** Every resident predictor follows the board on screen. */
    fun setGeometry(geometry: KeyboardGeometry) {
        predictor?.geometry = geometry
        secondaryPredictor?.geometry = geometry
        extraPredictor?.geometry = geometry
    }

    /** The resident languages in load order: [active], second, third. */
    fun languages(active: String): List<String> =
        listOfNotNull(active, secondaryLanguage?.takeIf { secondaryPredictor != null }, extraLanguage)

    /** The predictor serving [lang]: the active one, the second or the third. */
    fun predictorFor(lang: String, active: String): WordPredictor? = when {
        lang == secondaryLanguage && lang != active -> secondaryPredictor
        lang == extraLanguage && lang != active -> extraPredictor
        else -> predictor
    }

    /** The resident predictors the decode reads: the active one, the second and the third. */
    fun lists(): List<WordPredictor> = listOfNotNull(predictor, secondaryPredictor, extraPredictor)

    /** Whether a resident list, not a tail, holds [word] as a slip row. */
    fun spellsSlipRow(word: String): Boolean =
        listOfNotNull(predictor, secondaryPredictor, extraPredictor).any { it.isSlipRow(word) }

    /** Live count map backing [lang]'s predictor; the active one by default. */
    fun countsFor(lang: String, active: String): ConcurrentHashMap<String, Int> = when {
        lang == secondaryLanguage && lang != active -> secondaryCounts
        lang == extraLanguage && lang != active -> extraCounts
        else -> personalCounts
    }

    /** Live pair map backing [lang]'s predictor; the active one by default. */
    fun pairsFor(lang: String, active: String): ConcurrentHashMap<String, Int> = when {
        lang == secondaryLanguage && lang != active -> secondaryPairs
        lang == extraLanguage && lang != active -> extraPairs
        else -> personalPairs
    }

    fun casesFor(lang: String): ConcurrentHashMap<String, DictionaryLoader.LearnedCase> =
        learnedCases.getOrPut(lang) { ConcurrentHashMap() }

    /**
     * The resident languages whose lexicon holds [word], each with its frequency byte there.
     * Empty with one language resident, which leaves every filing to provenance. [listsOnly]
     * leaves out a spelling only the user's learning put in a trie, and asks the tails when no
     * list holds it.
     */
    fun heldBy(word: String, active: String, listsOnly: Boolean = false): Map<String, Int> {
        val second = secondaryPredictor ?: return emptyMap()
        val secondLang = secondaryLanguage ?: return emptyMap()
        val residents = ArrayList<Pair<WordPredictor, String>>(3)
        predictor?.let { residents.add(it to active) }
        residents.add(second to secondLang)
        val third = extraPredictor
        val thirdLang = extraLanguage
        if (third != null && thirdLang != null) residents.add(third to thirdLang)
        return heldByResidents(word, residents, listsOnly)
    }

    /**
     * Spelling pairs to exchange for [lang], empty unless the user asked for British spelling
     * and this is English. Both spellings are already in the trie, so only the two counts
     * trade places.
     */
    private fun spellingSwaps(lang: String, config: KeyboardConfig): Map<String, String> {
        if (lang != "en" || !config.britishSpelling) return emptyMap()
        return try {
            context.assets.open("dictionaries/en_gb_variants.txt").bufferedReader().use {
                DictionaryLoader.loadSpellingSwaps(it)
            }
        } catch (e: java.io.IOException) {
            Log.w(KineticaIME.TAG, "British spelling variants asset unavailable", e)
            emptyMap()
        }
    }

    private fun allBlockedWords(): Set<String> = try {
        KineticaDb.get(context).blockedWords().allWords().mapTo(HashSet()) { it.lowercase() }
    } catch (e: RuntimeException) {
        Log.w(KineticaIME.TAG, "blocked words unavailable", e)
        emptySet()
    }

    /**
     * Blocked spellings for [lang], lower-cased to match the loader's test. An unavailable
     * table is an empty block list, not a failed load: the keyboard has to come up either way.
     */
    private fun blockedWords(lang: String): Set<String> = try {
        KineticaDb.get(context).blockedWords().wordsForLanguage(lang)
            .mapTo(HashSet()) { it.lowercase() }
    } catch (e: RuntimeException) {
        Log.w(KineticaIME.TAG, "blocked words unavailable for $lang", e)
        emptySet()
    }

    /** One load's lists and pairs: the active language's, then the second and third, if any; their tails. */
    private class Built(
        val main: ResidentReuse.Taken<Pair<LoadedDictionary, BigramTable>>,
        val alt: ResidentReuse.Taken<Pair<LoadedDictionary, BigramTable>>?,
        val extra: ResidentReuse.Taken<Pair<LoadedDictionary, BigramTable>>?,
        val tails: List<ResidentReuse.Taken<LoadedDictionary>>,
        /** The languages whose shipped tail an opened import left out. */
        val untailed: List<String>,
    )

    /**
     * What [lang]'s list is built from. Learned words merge into the trie, gated and scaled by
     * PERSONAL_MERGE_MIN_COUNT and USER_FREQ_SCALE; blocked words never reach it, so they cannot be
     * decoded, completed or suggested. Whether the import opens is set inside the guard.
     */
    private fun inputsFor(lang: String, rows: List<UserWord>, config: KeyboardConfig) = ResidentReuse.Inputs(
        lang = lang,
        opened = false,
        extraWords = DictionaryLoader.userWordsForMerge(rows.map { it.word to it.frequency }),
        blocked = blockedWords(lang),
        swaps = spellingSwaps(lang, config),
        cases = casesOf(rows),
    )

    /**
     * One resident's list and pairs from [inputs]: the import when it is among [imports]. Its tail in
     * [tails] spells the learned words only it holds; a tail is built from the same blocked set, so the
     * inputs still say when the list must be rebuilt.
     */
    private fun buildResident(
        inputs: ResidentReuse.Inputs,
        imports: Set<String>,
        tails: Map<String, LoadedDictionary>,
    ): Pair<LoadedDictionary, BigramTable> {
        val lang = inputs.lang
        val d = openWordlist(lang, imports).bufferedReader().use {
            DictionaryLoader.load(it, inputs.extraWords, inputs.blocked, inputs.swaps, Alphabet.forLanguage(lang), inputs.cases, tails[lang])
        }
        val b = context.assets.open(bigramsAsset(lang)).bufferedReader().use {
            DictionaryLoader.loadBigrams(it, d.trie)
        }
        return d to b
    }

    /** A resident beside the active one, reused or built, or null when its list cannot be read. */
    private fun loadResident(
        scope: ResidentReuse.Scope,
        inputs: ResidentReuse.Inputs,
        imports: Set<String>,
        tails: Map<String, LoadedDictionary>,
        role: String,
    ): ResidentReuse.Taken<Pair<LoadedDictionary, BigramTable>>? = try {
        reuse.take(scope, inputs) { buildResident(inputs, imports, tails) }
    } catch (e: IOException) {
        Log.w(KineticaIME.TAG, "$role dictionary load failed for ${inputs.lang}", e)
        null
    }

    /**
     * The tail of [list]'s language, reused or built, or null where none ships or it cannot be read.
     * Built from the blocked set alone: learned words merge into the list, never the tail.
     */
    private fun loadTail(list: ResidentReuse.Inputs): ResidentReuse.Taken<LoadedDictionary>? {
        val lang = list.lang
        val name = "${lang}$TAIL_SUFFIX"
        if (name !in shippedTails) return null
        val inputs = ResidentReuse.tailInputs(list)
        return try {
            tails.take(ResidentReuse.TAIL_SCOPE, inputs) {
                context.assets.open("dictionaries/$name").bufferedReader().use {
                    DictionaryLoader.load(it, blocked = inputs.blocked, alphabet = Alphabet.forLanguage(lang))
                }
            }
        } catch (e: IOException) {
            Log.w(KineticaIME.TAG, "tail load failed for $lang", e)
            null
        }
    }

    /** [lang]'s list as the scope sees it: the bundled asset, or the import by its size and time. */
    private fun listStamp(lang: String, imported: Boolean): String {
        if (!imported) return "bundled"
        val f = DictionaryStore.wordlistOverride(context, lang)
        return "import:${f.length()}:${f.lastModified()}"
    }

    /**
     * Whether [lang]'s imported list is opened. An import over the cap, made before it, is marked
     * once here and never opened: opening it ran the keyboard out of memory at every start.
     */
    private fun importInUse(lang: String): Boolean {
        if (!DictionaryStore.wordlistOverride(context, lang).exists()) return false
        val failure = DictionaryStore.failure(context, lang)
        val added = DictionaryStore.readInfo(context, lang)?.added
        if (ImportGuard.opensImport(true, failure, added, KineticaConstants.IMPORT_MAX_ADDED_ROWS)) return true
        if (failure == null) markImportFailed(lang, ImportGuard.Failure.SIZE)
        return false
    }

    private fun markImportFailed(lang: String, failure: ImportGuard.Failure) {
        try {
            DictionaryStore.markFailed(context, lang, failure)
        } catch (e: IOException) {
            Log.w(KineticaIME.TAG, "import mark failed for $lang", e)
        }
        DecodeTrace.log { "  userdict import failed lang=$lang reason=${failure.name.lowercase()}" }
        Log.w(KineticaIME.TAG, "imported list for $lang not used: ${failure.name.lowercase()}")
    }

    /** The imported (AOSP-merged) list when [lang] is among [imports], else the bundled asset. */
    private fun openWordlist(lang: String, imports: Set<String>): java.io.InputStream =
        if (lang in imports) {
            DictionaryStore.wordlistOverride(context, lang).inputStream()
        } else {
            context.assets.open(wordlistAsset(lang))
        }

    private fun wordlistAsset(lang: String) = "dictionaries/${lang}_wordlist.txt"
    private fun bigramsAsset(lang: String) = "dictionaries/${lang}_bigrams.txt"

    /** Learned pairs for [lang], or none when the store is unavailable. */
    private fun userBigramRows(lang: String): List<UserBigram> = try {
        KineticaDb.get(context).userBigrams().topN(lang, USER_PAIR_LIMIT)
    } catch (e: RuntimeException) {
        Log.w(KineticaIME.TAG, "phrase store unavailable for $lang", e)
        emptyList()
    }

    /** Next-word passes for [lang], the most recent first, or none when the store is unavailable. */
    private fun nextPassRows(lang: String): List<NextPass> = try {
        KineticaDb.get(context).nextPasses().recent(lang, USER_PAIR_LIMIT)
    } catch (e: RuntimeException) {
        Log.w(KineticaIME.TAG, "pass store unavailable for $lang", e)
        emptyList()
    }

    private fun pairMap(rows: List<UserBigram>): ConcurrentHashMap<String, Int> {
        val out = ConcurrentHashMap<String, Int>(rows.size * 2 + 1)
        // Folded keys, so two spellings of one pair add up instead of overwriting.
        for (r in rows) out.merge(WordPredictor.pairKey(r.prev, r.next), r.count, Int::plus)
        return out
    }

    private fun userRowsFor(lang: String): UserRows {
        val dao = KineticaDb.get(context).userWords()
        val top = dao.topN(lang, USER_DICT_LIMIT)
        // Under the limit the top rows are the whole list.
        if (top.size < USER_DICT_LIMIT) return UserRows(top, emptyList(), "loaded=${top.size}")
        val capitals = dao.withCapitals(lang, USER_DICT_LIMIT)
        val mergeable = dao.mergeable(lang, KineticaConstants.PERSONAL_MERGE_MIN_COUNT, USER_MERGE_LIMIT)
        val words = loadedUserRows(top, capitals, mergeable)
        return UserRows(
            words, emptyList(),
            "loaded=${words.size} top=${top.size} mergeable=${mergeable.size} capitals=${capitals.size}",
        )
    }

    /** One list's rows, and [tally], how many each read returned, for the trace. */
    private class UserRows(
        val words: List<UserWord>,
        val pairs: List<UserBigram>,
        val tally: String,
        val passes: List<NextPass> = emptyList(),
    )

    /** [lang]'s learned words and, with [phrases], pairs. An unavailable store is no rows. */
    private fun readUserRows(lang: String, phrases: Boolean): UserRows {
        val read = try {
            userRowsFor(lang)
        } catch (e: RuntimeException) {
            Log.w(KineticaIME.TAG, "user dictionary unavailable for $lang", e)
            UserRows(emptyList(), emptyList(), "unavailable")
        }
        return UserRows(
            read.words,
            if (phrases) userBigramRows(lang) else emptyList(),
            read.tally,
            if (phrases) nextPassRows(lang) else emptyList(),
        )
    }

    /** The DEV line on [lang]'s learned capitals as the load placed them: leading, second, set by hand. */
    private fun capitalTally(lang: String, active: String): String {
        val p = predictorFor(lang, active)
        var lead = 0
        var second = 0
        var locked = 0
        for ((w, c) in casesFor(lang)) {
            when (c.tier(p?.listHoldsLowercase(w) == true)) {
                DictionaryLoader.CapitalTier.LEADS -> lead++
                DictionaryLoader.CapitalTier.SECOND -> second++
                DictionaryLoader.CapitalTier.NONE -> Unit
            }
            if (c.locked) locked++
        }
        return "  userdict capitals lang=$lang lead=$lead second=$second locked=$locked"
    }

    private fun casesOf(rows: List<UserWord>): Map<String, DictionaryLoader.LearnedCase> =
        DictionaryLoader.learnedCases(rows.map { Triple(it.word, it.display, it.caseVotes) })

    private companion object {
        const val TAIL_SUFFIX = "_tail.txt"

        /** The most used rows a load reads, for their counts; the reads below add what it drops. */
        const val USER_DICT_LIMIT = 5000
        const val USER_PAIR_LIMIT = 5000

        /**
         * The rows over the merge floor a load reads past [USER_DICT_LIMIT]. 20 000 new words parse
         * in the time of none on the JVM, 0.9 MB more trie; 50 000 take 60% longer. Bundled words
         * are skipped at the merge, so only a word the lists lack grows the trie.
         */
        const val USER_MERGE_LIMIT = 20_000
    }
}

/**
 * [ResidentDictionaries.heldBy] over [residents], each predictor with its language. Held means this
 * exact spelling: `è` is Italian's, not English's through its `e`. With no primary language
 * ([listsOnly]) a word no list holds files by the tail that holds it, a German compound German, not
 * by the last single-list word.
 */
internal fun heldByResidents(word: String, residents: List<Pair<WordPredictor, String>>, listsOnly: Boolean): Map<String, Int> {
    val out = HashMap<String, Int>(3)
    for ((p, lang) in residents) {
        val holds = if (listsOnly) p.holdsListSpelling(word) else p.holdsSpelling(word)
        if (holds) p.frequencyByte(word).takeIf { it >= 0 }?.let { out[lang] = it }
    }
    if (listsOnly && out.isEmpty()) {
        for ((p, lang) in residents) p.tailFrequencyByte(word).takeIf { it >= 0 }?.let { out[lang] = it }
    }
    return out
}

/**
 * The user rows a load reads: the [top] counts, then every row with a learned capital, then every
 * row over the merge floor ([mergeable]) they miss.
 *
 * The install rebuilds the capital mirror and the live counts from these rows. Past the limit, a
 * word learned this week sits behind thousands of older ones at its count: its settled capital was
 * dropped, and a word over the floor never reached the trie, its count read as none.
 */
internal fun loadedUserRows(
    top: List<UserWord>,
    capitals: List<UserWord>,
    mergeable: List<UserWord> = emptyList(),
): List<UserWord> {
    if (capitals.isEmpty() && mergeable.isEmpty()) return top
    val have = top.mapTo(HashSet()) { it.word }
    val out = ArrayList<UserWord>(top.size + capitals.size + mergeable.size)
    out.addAll(top)
    for (r in capitals) if (have.add(r.word)) out.add(r)
    for (r in mergeable) if (have.add(r.word)) out.add(r)
    return out
}
