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

import android.content.SharedPreferences
import android.content.res.Configuration
import android.database.ContentObserver
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodSubtype
import androidx.annotation.RequiresApi
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.engine.DictionaryLoader
import com.kinetica.keyboard.engine.GestureEngine
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.engine.LanguageMomentum
import com.kinetica.keyboard.engine.SharedWordFiling
import com.kinetica.keyboard.engine.WordComposer
import com.kinetica.keyboard.engine.WordPredictor
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import com.kinetica.keyboard.engine.models.WordCandidate
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.AutoCapitalization
import com.kinetica.keyboard.keys.ChordKey
import com.kinetica.keyboard.keys.ChordLabels
import com.kinetica.keyboard.keys.ChordTrigger
import com.kinetica.keyboard.keys.DeleteSpan
import com.kinetica.keyboard.keys.EditPage
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.keys.ShiftState
import com.kinetica.keyboard.keys.SlideSelect
import com.kinetica.keyboard.keys.WordCase
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.settings.ColorPrefs
import com.kinetica.keyboard.settings.DailyBackupRunner
import com.kinetica.keyboard.settings.EdgeSwipeDefaults
import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.LanguageMode
import com.kinetica.keyboard.settings.LookSets
import com.kinetica.keyboard.settings.OrientationPrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.ScreenOrientation
import com.kinetica.keyboard.settings.SettingsSynonyms
import com.kinetica.keyboard.settings.ShiftSlide
import com.kinetica.keyboard.settings.WordSlideStops
import com.kinetica.keyboard.speech.SpeechInput
import com.kinetica.keyboard.ui.BarAdjust
import com.kinetica.keyboard.ui.BarEdgeKey
import com.kinetica.keyboard.ui.BarLift
import com.kinetica.keyboard.ui.EmojiPickerView
import com.kinetica.keyboard.ui.InputContainerView
import com.kinetica.keyboard.ui.KeyboardView
import com.kinetica.keyboard.ui.SuggestionBarView
import com.kinetica.keyboard.ui.WordChips
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Kinetica input method service.
 *
 * Text model: commit-only, no composing region. Tap letters commit
 * immediately; the word in progress is tracked as [WordState.tentativeLength] committed
 * chars, and swipe decodes replace that span in a single batch edit. This
 * avoids the composing-region state machine and its OEM quirks entirely.
 *
 * The service owns the lifecycle, the touch and key entry points and the editor bookkeeping;
 * each concern it dispatches to is a collaborator over the shared [WordState]: [CommitPath],
 * [Autospace], [BarContents], [Backspace], [WordReopen], [WordEdits], [Expansions],
 * [EditorCommands], [KeyboardViews], with [Learner] and [ResidentDictionaries] beneath them.
 */
class KineticaIME : InputMethodService(), GestureEngine.Listener, WordComposer.Callbacks {

    internal val mainHandler = Handler(Looper.getMainLooper())

    private val mainExecutor = Executor { mainHandler.post(it) }
    private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kinetica-decode").apply { priority = Thread.NORM_PRIORITY + 1 }
    }

    /**
     * Runs [work] on the decode thread, the one the predictor is confined to, and hands its
     * result to [done] on the main thread. Dropped once the service has shut the thread down.
     */
    internal fun <T> onDecodeThread(work: () -> T, done: (T) -> Unit) {
        try {
            decodeExecutor.execute {
                val result = try { work() } catch (e: RuntimeException) { return@execute }
                mainHandler.post { done(result) }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    // The second language's decode runs here, beside the first.
    private val alternateDecodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kinetica-decode-alt").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    // A third language's decode, with no primary language: its own thread, its own predictor.
    private val extraDecodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kinetica-decode-extra").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    // Each language's tail decodes beside its list, one thread per decode thread.
    private val tailExecutors = WordComposer.TailExecutors(
        tailThread("kinetica-tail"), tailThread("kinetica-tail-alt"), tailThread("kinetica-tail-extra"),
    )

    private fun tailThread(name: String) = Executors.newSingleThreadExecutor { r ->
        Thread(r, name).apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    internal val dbExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kinetica-db")
    }

    internal val ich = InputConnectionHelper({ currentInputConnection }, raw = { editorState.raw })
    internal val engine = GestureEngine(this)
    internal val shift = ShiftState()
    internal val residents = ResidentDictionaries(this, mainHandler, dbExecutor)
    // The last commits by place, each with what it taught.
    internal val commitMarks = CommitMarks()
    internal val learner = Learner(
        this, mainHandler, dbExecutor, residents, commitMarks,
        config = { config },
        editorState = { editorState },
        languageOf = ::languageOf,
        wordPending = { composer?.hasPendingWord == true },
        reload = { loadDictionaryAsync() },
    )
    internal var composer: WordComposer? = null
        private set
    internal val wordState = WordState()

    // The concerns the service dispatches to, each over the word state above.
    internal val autospace = Autospace(this)
    private val spaceRun = SpaceRun()
    internal val barContents = BarContents(this)
    internal val barEmoji by lazy { BarEmoji(this, dbExecutor) }
    internal val expansions = Expansions(this)
    internal val commands = EditorCommands(this)
    internal val speech = SpeechInput(this)
    internal val backspace = Backspace(this)
    internal val views = KeyboardViews(this)
    internal val emojiSearch = EmojiSearchMode(this)
    internal val clips = ClipKeeper(this)
    internal val tapCalibrator = TapCalibrator(this)
    // Inline autofill exists from Android 11; below it nothing asks.
    internal val autofill = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) AutofillPills(this) else null
    internal val edits = WordEdits(this)
    internal val commit = CommitPath(this)
    internal val provisional = ProvisionalLead(this)
    internal val reopen = WordReopen(this)
    internal val languageSync = LanguageSync(this) { config }

    /** Which resident language is being typed, with no primary language. Main thread. */
    internal val momentum = LanguageMomentum()

    /** The language the spacebar names under Follow. Main thread. */
    internal val followCue = FollowCue()

    internal var keyboardView: KeyboardView? = null
        private set
    internal var suggestionBar: SuggestionBarView? = null

    /** The DEV build's latency line per word buffer; null without a trace sink, so a release build marks nothing. */
    internal var latency: BufferLatency? = null
        private set
    internal var containerView: InputContainerView? = null
        private set
    internal var emojiPicker: EmojiPickerView? = null
    /** The kaomoji and symbols pane, under Keys > Kaomoji and symbols > Own pane. */
    internal var kaomojiPicker: EmojiPickerView? = null
    internal var currentGeometry: KeyboardGeometry? = null
        private set

    /** The letters of the board on screen: a tap's code is a code of this alphabet. */
    internal val boardAlphabet: Alphabet get() = currentGeometry?.alphabet ?: Alphabet.LATIN
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    internal var editorState = EditorState.DEFAULT
        private set

    internal lateinit var config: KeyboardConfig
        private set

    /** The posture [config] was read for: the height drag and the one-handed toggle write its keys. */
    internal var posture: Posture = Posture.OUTER_UPRIGHT
        private set

    internal val selectionLedger = SelectionLedger()
    /** This field's commits and their bars' words, for an offer inside one of them. */
    internal val commitHistory = CommitHistory()

    // The word in progress before each of its gestures, for a backspace that takes one back.
    internal val gestureUndo = GestureUndo()

    // The editor's selection, normalized so start <= end; equal means a plain cursor.
    // Insertions do not need it, since commitText replaces a selection itself. Backspace does:
    // deleteSurroundingText works relative to the selection and leaves it standing, so it
    // would delete a character beside the selection.
    internal var selStart = 0
        private set
    internal var selEnd = 0
        private set

    private val sharedFiling = SharedWordFiling()
    internal val lastCommit = CommitMemory()

    // Developer options > Animator duration scale, watched: a change reaches the open keyboard at once.
    private val animatorScaleObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            views.applyAnimatorScale()
        }
    }

    override fun onCreate() {
        super.onCreate()
        contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, animatorScaleObserver,
        )
        // Decode tracing, debug build only. Two-thumb gestures cannot be reproduced on
        // the JVM, so a capture of the real token buffer is the evidence for them. The
        // release source set's TraceRecorder is a stub that installs nothing.
        TraceRecorder.install(this)
        if (DecodeTrace.enabled) latency = BufferLatency { line -> DecodeTrace.log { line } }
        learner.unlearned = tapCalibrator::unlearned
        // Lengths and flags only, never text: what a crash line records about the word in hand.
        TraceRecorder.crashState = {
            "tentative=${wordState.tentativeLength} tokens=${composer?.tokenCount} offer=${wordState.midWordOffer != null} " +
                "kept=${wordState.keptBar != null} sel=$selStart,$selEnd field=${editorState.fieldKind}"
        }
        engine.maxPointers = 2
        @Suppress("DEPRECATION")
        views.vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        EdgeSwipeDefaults.applyTo(prefs)
        LanguageMode.migrate(prefs)
        WordSlideStops.migrate(prefs)
        ShiftSlide.migrate(prefs)
        ColorPrefs.migrate(prefs)
        OrientationPrefs.migrate(prefs)
        ScreenOrientation.enter(resources.configuration, prefs)
        config = readConfig(prefs)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            val previous = config
            config = readConfig(p)
            // What decides the automatic space, whenever any of it changes and from wherever.
            if (config.autospace != previous.autospace || config.tidySpaces != previous.tidySpaces ||
                config.wordEndsOnSpace != previous.wordEndsOnSpace ||
                config.doubleSpacePeriod != previous.doubleSpacePeriod
            ) {
                DecodeTrace.log {
                    "config autospace=${config.autospace} tidy=${config.tidySpaces} " +
                        "wordEnds=${config.wordEndsOnSpace} doubleSpace=${config.doubleSpacePeriod}"
                }
            }
            views.applyViewConfig()
            if (config.kaomoji != previous.kaomoji) views.warmSymbols()
            if (config.enabledLanguages != previous.enabledLanguages) languageSync.syncEnabledSubtypes()
            // Its own branch: an expansion edit touches no dictionary or layout, and folding
            // it into the chain below would rebuild one.
            if (config.expansionGeneration != previous.expansionGeneration) {
                expansions.reloadExpansions()
            }
            if (config.clipHistory != previous.clipHistory || config.clipShort != previous.clipShort) {
                clips.configure(if (config.clipHistory) "pref" else "off")
            }
            if (config.autofillPills != previous.autofillPills) autofill?.configure()
            if (config.barRareFirstPage != previous.barRareFirstPage) composer?.tailsByScore = config.barRareFirstPage
            if (config.tapTolerance != previous.tapTolerance) residents.setTapOnly(config.tapTolerance)
            if (config.tapCalibration != previous.tapCalibration) tapCalibrator.apply("switch")
            if (config.peckMode != previous.peckMode) {
                // Entering or leaving literal mode mid-word would leave a
                // half-tracked tentative; settle it as plain text first.
                commit.abandonWord()
            }
            if (config.language != previous.language || config.languageMode != previous.languageMode) {
                // A switch by hand names its language until the typing leans away again.
                followCue.reset()
            }
            if (config.language != previous.language) {
                // Before the layout is built, so the board comes out of the arrangement
                // the language asked for, not the one it replaces.
                languageSync.applyArrangementForLanguage(p, config.language)
                // Swap layout immediately; predictions swap when the new
                // dictionary finishes parsing (the old one keeps serving).
                commit.abandonWord()
                keyboardView?.setKeyboardLayout(views.alphaLayout())
                loadDictionaryAsync()
                languageSync.requestLanguageSubtype(config.language)
            } else if (config.dictionaryGeneration != previous.dictionaryGeneration ||
                config.languageMode != previous.languageMode ||
                config.enabledLanguages != previous.enabledLanguages ||
                config.learnPhrases != previous.learnPhrases ||
                // The predictors' apostrophe flags are set at load.
                config.apostropheStrokes != previous.apostropheStrokes ||
                // British spelling is applied while the trie is built, so it
                // needs the same reload a stored-data change needs.
                config.britishSpelling != previous.britishSpelling
            ) {
                // Stored dictionary data changed, or the secondary-language
                // predictor must be loaded or dropped: reload in place.
                loadDictionaryAsync()
                // The long-press lists follow the enabled languages (LanguageAccents).
                if (config.enabledLanguages != previous.enabledLanguages && keyboardView?.showsLetters == true) {
                    keyboardView?.setKeyboardLayout(views.alphaLayout())
                }

            } else if (config.keyArrangement != previous.keyArrangement ||
                config.homeRowSpreadPct != previous.homeRowSpreadPct ||
                // The apostrophe key reshapes the home row too.
                config.apostropheKey != previous.apostropheKey ||
                config.letterAlternates != previous.letterAlternates ||
                config.emojiKey != previous.emojiKey ||
                config.numberPriority != previous.numberPriority ||
                config.numberRow != previous.numberRow ||
                config.plainLetterAlternates != previous.plainLetterAlternates ||
                config.commaMode != previous.commaMode ||
                config.commaCustom != previous.commaCustom ||
                config.fieldKeys != previous.fieldKeys ||
                config.periodMode != previous.periodMode ||
                config.periodCustom != previous.periodCustom ||
                config.periodAlternates != previous.periodAlternates ||
                config.commaAlternates != previous.commaAlternates ||
                // Off turns a `kaomoji` key back into the comma or the period.
                config.kaomoji != previous.kaomoji
            ) {
                views.closeEmojiPicker()
                keyboardView?.setKeyboardLayout(views.alphaLayout())
            } else if (config.symbolRowLines != previous.symbolRowLines || config.symbolAlternates != previous.symbolAlternates) {
                // An edit made with a symbol page up shows at once; otherwise the next page switch reads it.
                val shown = keyboardView?.shownBoard
                if (shown == KeyboardViews.SYMBOLS || shown == KeyboardViews.SYMBOLS2) {
                    keyboardView?.setKeyboardLayout(views.symbolLayout(shown))
                }
            } else if (config.editPage != previous.editPage && keyboardView?.shownBoard == EditPage.NAME) {
                keyboardView?.setKeyboardLayout(views.editPageLayout())
            }
        }
        prefListener = listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
        clips.configure("create")
        loadDictionaryAsync()
        expansions.reloadExpansions()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(animatorScaleObserver)
        prefListener?.let {
            PreferenceManager.getDefaultSharedPreferences(this)
                .unregisterOnSharedPreferenceChangeListener(it)
        }
        learner.cancelUserDictReload()
        clips.stop()
        speech.release()
        // Every posted callback goes before the executors shut: one running after would hand
        // work to a closed executor and throw on the main thread.
        mainHandler.removeCallbacksAndMessages(null)
        decodeExecutor.shutdown()
        alternateDecodeExecutor.shutdown()
        extraDecodeExecutor.shutdown()
        tailExecutors.active.shutdown()
        tailExecutors.alternate.shutdown()
        tailExecutors.extra.shutdown()
        dbExecutor.shutdown()
        views.backdrop.shutdown()
        super.onDestroy()
    }

    internal fun loadDictionaryAsync() {
        residents.load({ config }, { currentGeometry }, ::installWaits, learner::scheduleUserDictReload) { p ->
            // A language that left (a switch from Polish) must not keep its standing.
            momentum.retain(residentLanguages())
            followCue.retain(residentLanguages())
            composer = WordComposer(
                p, decodeExecutor, mainExecutor, this, alternateDecodeExecutor, extraDecodeExecutor, tailExecutors,
            ).also {
                it.alternatePredictor = residents.secondaryPredictor
                it.extraPredictor = residents.extraPredictor
                it.languageWeights = equalWeights()
                it.tailsByScore = config.barRareFirstPage
                latency?.let { l -> it.latencySink = l::delivered }
            }
        }
    }

    private fun installWaits(): Boolean =
        holdsDictionaryInstall(wordState.tentativeLength, composer?.hasPendingWord == true)

    /**
     * A word has ended: a dictionary held under it installs. Posted, since the path that ended it
     * still uses the composer, and a gesture queued before the post may start the next word.
     * [beat] is false for a word dropped unwritten (a field change, a delete): the meter keeps time
     * with words typed, not with words thrown away. [written] is the word committed, its keys glow.
     */
    internal fun wordEnded(beat: Boolean = true, written: String = "") {
        keyboardView?.releaseTrail()
        keyboardView?.flightWordEnded()
        if (beat) keyboardView?.meterBeat()
        if (beat) keyboardView?.glowWord(written)
        if (residents.holdsInstall) mainHandler.post { residents.releaseInstall(installWaits()) }
    }

    // ------------------------------------------------------------------ views

    override fun onCreateInputView(): View {
        val bar = SuggestionBarView(this)
        latency?.let { l -> bar.drawProbe = SuggestionBarView.DrawProbe(l::barDrawn) }
        bar.listener = suggestionListener
        bar.flickEnabled = true

        val kv = KeyboardView(this)
        kv.engine = engine
        kv.listener = keyboardListener
        kv.setKeyboardLayout(views.alphaLayout())
        kv.setShiftUppercase(shift.isShifted)

        suggestionBar = bar
        keyboardView = kv
        emojiPicker = null
        kaomojiPicker = null
        emojiSearch.reset()
        clips.reset()
        autofill?.reset()

        val container = InputContainerView(
            this, bar, kv,
            barHeightPx = views.dpToPx(views.barHeightDp()),
            keyboardHeightPx = views.keyboardHeightPx(),
            minKeyboardPx = views.minKeyboardPx(),
            maxKeyboardPx = views.maxKeyboardPx(),
            onHeightCommitted = { px -> views.persistHeightPct(px) },
            handleHeightPx = views.dpToPx(config.dragHandleDp.toFloat()),
            bottomGapPx = views.dpToPx(config.bottomPadDp.toFloat()),
        )
        containerView = container
        views.applyViewConfig()
        autofill?.reattach()
        return container
    }

    // ------------------------------------------------------------- autofill

    /** A password manager asks how to draw its pills; null leaves it its own dropdown. */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? =
        autofill?.request(uiExtras)

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean =
        autofill?.onResponse(response) ?: false

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Each posture has its own layout and sizes: a fold, unfold or turn reads its set before
        // the views rebuild, a large screen's first visit filled first. The phone's dark theme
        // turning on or off arrives here too, and picks the look.
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        ScreenOrientation.enter(newConfig, prefs)
        config = readConfig(prefs, newConfig)
        if (keyboardView != null) {
            setInputView(onCreateInputView())
        }
    }

    /** The settings for the posture the keyboard is shown in, and the look for the phone's theme. */
    private fun readConfig(
        prefs: SharedPreferences,
        screen: Configuration = resources.configuration,
    ): KeyboardConfig {
        posture = ScreenOrientation.posture(screen)
        return KeyboardConfig.from(
            prefs,
            posture,
            ScreenOrientation.landscape(screen, prefs),
            LookSets.systemNight(screen.uiMode),
        )
    }

    // ------------------------------------------------------------- lifecycle

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // Ctrl held for the next key, and Select, belong to the field they were set in.
        if (!restarting) {
            // A recording belongs to its field: another field gets none of its words. A restart
            // of the same field (a search box that refreshes its suggestions) keeps it going.
            speech.cancel()
            commands.ctrlPending = false
            commands.setSelecting(false)
            commands.clearLineEdge()
        }
        // Read before the field's state is reset below.
        val pending = wordState.tentativeLength > 0 || composer?.hasPendingWord == true
        languageSync.synchronizeLanguageOnStart()
        editorState = EditorState.from(attribute, packageName)
        // An app's restartInput lands here too and clears the bar with it. The package names the
        // editor engine behind a field-specific report, a WebView rich editor for one; the input
        // type and options say what the field asked for (class 0 is a raw field).
        DecodeTrace.log {
            "  start restarting=$restarting pending=$pending pkg=${attribute?.packageName}" +
                " inputType=0x${Integer.toHexString(attribute?.inputType ?: 0)}" +
                " imeOptions=0x${Integer.toHexString(attribute?.imeOptions ?: 0)} kind=${editorState.fieldKind}"
        }
        backspace.target = null
        commit.abandonWord()
        composer?.reset()
        barContents.recentWords.clear()
        commit.clearTypingSpeed()
        selectionLedger.clear()
        commitHistory.clear()
        spaceRun.end()
        // A space moved past a mark belongs to the field it was written in.
        autospace.afterMark = false
        autospace.forgetHeld()
        forgetCommitMarks()
        wordState.reopenedContext = null
        backspace.autocorrectUndo = null
        // A field can open with text already selected, so seed from the editor. Either offset
        // is -1 when the editor did not report one, which means no selection.
        val s = attribute?.initialSelStart ?: -1
        val e = attribute?.initialSelEnd ?: -1
        setSelectionCache(s, e)
        // Reset the keyboard in every new field: caps lock ends with the field it was set in (#60).
        // Off, caps lock is the user's and stays.
        if (endsCapsLockOnStart(restarting, config.lettersOnNewField, shift.state == ShiftState.State.CAPS_LOCK)) {
            shift.endCapsLock()
            keyboardView?.setShiftUppercase(shift.isShifted)
            DecodeTrace.log { "  caps lock ended src=field" }
        }
        // A field that asks for no sentence caps, an address above all, must not inherit the
        // capital the last field armed.
        if (!editorState.capSentences && shift.state == ShiftState.State.SHIFT) {
            shift.autoShift(false)
            keyboardView?.setShiftUppercase(shift.isShifted)
        }
        updateAutoShift()
        expansions.reloadChords()
        learner.reloadEmojiUses()
        // Expired clips go at each field's start, read or not; off, a file left behind goes too.
        clips.configure("start")
        // The calibration field reads taps raw; every other field reads them through the fit.
        tapCalibrator.onStart()
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        // Off the main thread, so the bar's first word in this field rarely finds it missing.
        barEmoji.prepare()
        views.warmSymbols()
        // A day after the last run, on the database thread; a pref read when not due.
        DailyBackupRunner.maybeRun(this, dbExecutor)
        suggestionBar?.endShortcuts()
        suggestionBar?.clearSuggestions()

        barContents.updateBarWordPending()
        keyboardView?.setShiftUppercase(shift.isShifted)
        views.closeEmojiPicker()
        emojiSearch.close("field")
        clips.close("field")
        val onLetters = keyboardView?.showsLetters ?: true
        // Left by hand in the meantime, the pad is no longer the field's to take down.
        if (onLetters) views.numpadAuto = false
        when {
            opensOnNumpad(restarting, config.numpadForNumbers, editorState.fieldKind == FieldKind.NUMERIC) -> {
                keyboardView?.setKeyboardLayout(views.layoutFor("numpad"))
                views.numpadAuto = true
            }
            // A pad a number field put up goes with it, whatever the letters setting, and so does
            // the editing page: it is for the field it was opened in.
            opensOnLetters(
                restarting,
                config.lettersOnNewField || views.numpadAuto || keyboardView?.shownBoard == EditPage.NAME,
                onLetters,
            ) -> {
                keyboardView?.setKeyboardLayout(views.alphaLayout())
                views.numpadAuto = false
            }
            onLetters && !restarting && editorState.fieldKind != views.layoutFieldKind ->
                keyboardView?.setKeyboardLayout(views.alphaLayout())
        }
        views.applyViewConfig()
        // A field opened on text already written offers its last words as chips at once.
        barContents.pushRecent()
    }

    override fun onWindowHidden() {
        // The keyboard is gone from the screen: the microphone stops with it.
        speech.stop()
        super.onWindowHidden()
    }

    override fun onFinishInput() {
        provisional.stop()
        commit.abandonWord()
        composer?.reset()
        // A notice belongs to the field it was shown in, not to the next one.
        commands.clearSpacebarNotice()
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd,
        )
        // Recorded on every update, including the ones this service caused: after
        // its own edit the cursor is where the editor says it is, and the delete
        // paths read these offsets.
        setSelectionCache(newSelStart, newSelEnd)
        // A report is the keyboard's own only when it lands where one of its edits put the
        // cursor; counting reports drifted and swallowed the user's moves.
        val verdict = selectionLedger.judge(newSelStart, newSelEnd, SystemClock.uptimeMillis())
        // While dictating, the field is speech input's: it checks its own text before each write,
        // and the word logic below would otherwise reopen a dictated word under the cursor.
        if (speech.listening) return
        if (verdict == SelectionLedger.Verdict.USER) {
            spaceRun.end()
            // The space a mark moved is no longer the one before the cursor.
            autospace.afterMark = false
            autospace.forgetHeld()
            backspace.autocorrectUndo = null
            gestureUndo.forgetCommitted()
            commands.onUserMove(SystemClock.uptimeMillis())
        }
        if (verdict != SelectionLedger.Verdict.USER) {
            DecodeTrace.log {
                val kind = if (verdict == SelectionLedger.Verdict.OWN) "own" else "mismatch"
                "  selection $kind old=$oldSelStart,$oldSelEnd new=$newSelStart,$newSelEnd left=${selectionLedger.pending}"
            }
            if (contextMayLag(verdict, oldSelEnd, newSelEnd)) reopen.followText()
            return
        }
        // The user moved the cursor themselves: the pending word is no longer under
        // the cursor, abandon it.
        if (wordState.tentativeLength > 0 || composer?.hasPendingWord == true) {
            // Printed because it clears a live bar: an editor that reports a move the user
            // never made shows up here.
            DecodeTrace.log {
                "  selection user old=$oldSelStart,$oldSelEnd new=$newSelStart,$newSelEnd abandon len=${wordState.tentativeLength}"
            }
            // A reopened commit the cursor leaves standing is the word before the next one again.
            wordState.reopenedContext?.let { w -> if (commitMarks.newest?.word == w) composer?.restoreLastCommit(w) }
            wordState.reopenedContext = null
            commit.abandonWord()
        }
        // ...and if they parked it at the end of a word, reopen that one so it can be extended
        // and the bar offers alternatives for it. reloadWordUnderCursor refuses when a letter
        // follows the cursor, and re-seeds the word as tap anchors: WordComposer.seed decodes,
        // so the alternatives arrive through the ordinary candidates path.
        // The word comes back as letters, not as its gesture, so the alternatives are spelling
        // neighbours of what is written, not the original decode's list.
        if (reopensWordUnderCursor(selectionLength(), newSelStart, newSelEnd)) {
            // Inside a word, the whole word is offered; only at its end is it reopened. The
            // reload alone would have reopened `don` out of `don|'t`, whose guard asks for a
            // letter after the cursor and an apostrophe is none.
            if (!reopen.offerMidWord()) reopen.reloadWordUnderCursor()
        }
        reopen.followText()
        // The correction strip names the text before the cursor, which a selection is not. A
        // pick would delete text beside the selection and replace the selection too. Only the
        // selection case: a plain cursor move already clears the strip through abandonWord,
        // and widening this would lose the strip in any editor the ledger misjudges.
        if (selectionLength() > 0) barContents.clearCorrection()
        // The shift was decided for the old cursor position: after a period, a cursor moved back
        // into the sentence would capitalize the next letter.
        if (selectionLength() == 0) updateAutoShift()
        barContents.refreshPredictions()
    }

    /**
     * Any delete in the calibration field starts its word again: a tap, a held repeat or the slide.
     * Only the tap did once, and a held backspace left the deleted word's taps in the run.
     */
    private fun calibrationDelete() {
        if (editorState.calibrationWord != null) tapCalibrator.runReset()
    }

    /** Normalized selection; -1 from the editor means "unknown", i.e. none. */
    private fun setSelectionCache(start: Int, end: Int) {
        if (start < 0 || end < 0) {
            selStart = 0
            selEnd = 0
            return
        }
        selStart = minOf(start, end)
        selEnd = maxOf(start, end)
    }

    internal fun selectionLength(): Int = selEnd - selStart

    // -------------------------------------------------- engine listener (UI)

    override fun onTokenFinalized(token: InputToken) {
        // The lift's handling begins: its token's own time is the lift, on the uptime clock.
        val handleNs = if (latency != null) System.nanoTime() else 0L
        val handleUptime = if (latency != null) SystemClock.uptimeMillis() else 0L
        // A stroke's own decode takes the bar from its words before the lift.
        if (token is SwipeToken) provisional.onLift()
        // Spent by this gesture, whatever it is.
        val shiftAt = autospace.takeShiftAt()
        gestureUndo.forgetCommitted()
        shift.onOtherKey()
        backspace.autocorrectUndo = null
        autospace.cancel()
        // The search panel's query takes the gesture: nothing below may touch the field.
        if (emojiSearch.active) {
            emojiSearch.onToken(token)
            return
        }
        if (editorState.calibrationWord != null) tapCalibrator.runToken(token)
        barContents.clearCorrection()
        // A tapped letter under the one-shot Ctrl is a key combination, not a letter; a swipe
        // is a word and lets Ctrl go.
        if (commands.ctrlPending) {
            if (token is TapToken && commands.consumeCtrl(boardAlphabet.charOf(token.code).toString())) return
            if (token is SwipeToken) {
                commands.ctrlPending = false
                DecodeTrace.log { "  ctrl dropped src=swipe" }
            }
        }
        // After the stale pause a guess is replaced, not added to: the gesture starts the word again.
        if (wordState.guessOpen) backspace.dropGuess("gesture")
        // A new gesture starts a new word; a kept bar belongs to the one before it.
        wordState.keptBar = null
        commit.noteTouch(token)
        // Peck-type mode: pure literal insertion. Taps commit their letter
        // (shift-aware) and never feed the composer, so there is no pending
        // word, no suggestions, no autocorrect, and no learning; swipes are
        // ignored outright. For out-of-dictionary text the engine mangles.
        // A raw field types this way too: a word in hand is rewritten, and a field that reads
        // key events cannot take a rewrite back.
        if (config.peckMode || editorState.raw) {
            if (token is TapToken) {
                val ch = shift.apply(boardAlphabet.charOf(token.code))
                commitTracked(ch.toString())
                if (shift.state == ShiftState.State.SHIFT) {
                    shift.onLetterCommitted()
                    keyboardView?.setShiftUppercase(shift.isShifted)
                }
            }
            return
        }
        val comp = composer
        // A stroke read alone whose `'` is not back yet: this gesture's decode sees both.
        wordState.riding?.takeIf { it.after }?.let { ride ->
            ride.after = false
            comp?.onToken(ride.token)
        }
        when (token) {
            is TapToken -> {
                // Down before the `'` and lifted after it: the letter goes first, then the `'`.
                val ride = wordState.riding?.takeIf { typedBeforeRide(it, wordState.tentativeWord, token.tStart) }
                if (ride != null) {
                    replaceTentative("")
                    commit.abandonWord()
                }
                // Long presses never reach here: the view's hold timer cancels the engine
                // pointer and opens the alternates popup.
                //
                // Before anything is committed, because commitTracked clears the flag this
                // reads: a letter straight after a tapped word's autospace says the word was
                // not over, so the space goes and the word comes back. An early space costs
                // no backspace.
                // A word held against a closing quote: its space goes in first when this starts the next word.
                autospace.spaceAfterHold(boardAlphabet.charOf(token.code), token.tStart, shiftAt)
                autospace.retractBeforeLetter(boardAlphabet.charOf(token.code), token.tStart, shiftAt)
                rememberWordBeforeGesture()
                if (wordState.tentativeLength == 0) wordState.wordShift = shift.state
                val ch = shift.apply(boardAlphabet.charOf(token.code))
                commitTracked(ch.toString())
                wordState.tentativeLength += 1
                wordState.tentativeWord += ch
                if (shift.state == ShiftState.State.SHIFT) {
                    shift.onLetterCommitted()
                    keyboardView?.setShiftUppercase(shift.isShifted)
                }
                // Cleared here, not at the top of this method: the retract above reloads
                // the word inside this call, so an earlier clear would be undone by the
                // reload and the token's decode would stay suppressed.
                wordState.seededWithoutTokens = false
                tapCalibrator.noteTap(token)
                comp?.onToken(token)
                if (comp != null) latency?.lift(token, handleNs, handleUptime, comp.currentGeneration, comp.tokenCount)
                if (ride != null) typeAfterThumb(ride)
            }
            is SwipeToken -> {
                if (comp == null) {
                    Log.w(TAG, "swipe before dictionary ready, dropped")
                    return
                }
                // A new contraction's apostrophe went on as a letter for the tap after it; a stroke
                // there would decode nothing, so the tapped word ends as written (`o'` then `clock`).
                if (comp.hasPendingWord && !comp.hasSwipeToken() && contractionOpenInHand(wordState.tentativeWord)) {
                    DecodeTrace.log { "  apostrophe open ends before swipe word=${wordState.tentativeWord}" }
                    commit.finalizePendingWord()
                }
                autospace.spaceAfterHold(null, token.tStart, shiftAt)
                rememberWordBeforeGesture()
                if (wordState.tentativeLength == 0) wordState.wordShift = shift.state
                wordState.seededWithoutTokens = false
                comp.onToken(token)
                latency?.lift(token, handleNs, handleUptime, comp.currentGeneration, comp.tokenCount)
                views.traceSwipeTicks()
                if (shift.state == ShiftState.State.SHIFT) {
                    shift.onLetterCommitted()
                    keyboardView?.setShiftUppercase(shift.isShifted)
                }
            }
        }
    }

    /** The word as it stands before the gesture about to join it; see Backspace.undoLastGesture. */
    private fun rememberWordBeforeGesture() {
        val comp = composer ?: return
        gestureUndo.push(
            GestureUndo.State(wordState.tentativeWord, comp.tokenCount, shift.state, wordState.wordShift, wordState.swipeDecodeEmpty),
        )
    }

    override fun onKeyTransition(streamId: StreamId, code: Int) {
        keyboardView?.onEngineKeyTransition(streamId, code)
        provisional.onStrokeMoved()
    }

    override fun onAllPointersUp() = Unit

    // -------------------------------------------------- composer callbacks

    override fun onCandidates(
        candidates: List<WordCandidate>,
        tentative: WordCandidate?,
        literal: String,
        generation: Int,
        literalScore: Float,
    ) {
        // A swipe into the search panel: its word is the query's, not the field's.
        if (emojiSearch.active) {
            emojiSearch.onDecoded((tentative ?: candidates.firstOrNull())?.word)
            return
        }
        val rejected = edits.retypeRejected
        barRejected = rejected
        val ranked = demoteRejected(candidates, rejected)
        // Spent on the first decode that has anything to say, so an empty one in between
        // does not waste it.
        if (candidates.isNotEmpty()) edits.retypeRejected = null
        if (ranked !== candidates) DecodeTrace.log { "  retype demote word=$rejected" }
        // The tentative is what reaches the editor, so demoting the list alone would leave
        // a swiped word still committing the rejected one.
        val lead = if (
            rejected != null && tentative != null && tentative.word.equals(rejected, true)
        ) {
            ranked.firstOrNull()
        } else {
            tentative
        }
        onCandidatesRanked(ranked, lead, literal, literalScore)
    }

    override fun onProvisional(candidates: List<WordCandidate>, generation: Int) {
        if (emojiSearch.active) return
        provisional.onList(demoteRejected(candidates, edits.retypeRejected))
    }

    /** The retyped word [onCandidates] last demoted, so the same list with its tail joined demotes it too. */
    private var barRejected: String? = null

    /**
     * The active tail joined behind a list already shown: the bar alone takes it. The first page and the word in
     * hand are the list's, so nothing is written and the automatic space keeps its time.
     */
    override fun onTailJoined(candidates: List<WordCandidate>, generation: Int) {
        // An older list's tail: the bar shows the stroke still down.
        if (emojiSearch.active || provisional.shown) return
        val ranked = demoteRejected(candidates, barRejected)
        val blocked = residents.blockedSpellings
        val shown = if (blocked.isEmpty()) ranked else ranked.filter { it.word.lowercase() !in blocked }
        wordState.lastCandidates = shown
        wordState.candidateLanguages = provenanceOf(shown)
        if (!editorState.privateMode) barContents.pushSuggestions()
    }

    private fun onCandidatesRanked(
        decoded: List<WordCandidate>,
        decodedLead: WordCandidate?,
        literal: String,
        literalScore: Float,
    ) {
        provisional.onLiftShown()
        // A word blocked a moment ago is still in the trie until the reload: it must not be
        // written or offered meanwhile.
        val blocked = residents.blockedSpellings
        val candidates = if (blocked.isEmpty()) decoded else decoded.filter { it.word.lowercase() !in blocked }
        // A blocked lead leaves the word pick-only: the next head may be a word the merge refused
        // to lead with, another language's.
        val tentative = if (decodedLead != null && decodedLead.word.lowercase() in blocked) null else decodedLead
        wordState.lastCandidates = candidates
        wordState.lastTentative = tentative
        wordState.lastLiteral = literal
        wordState.lastLiteralScore = literalScore
        wordState.candidateLanguages = provenanceOf(candidates)
        if (!editorState.privateMode) {
            barContents.pushSuggestions()
        }
        val comp = composer ?: return
        // Swipe-bearing words are tentative: the editor shows the candidate the
        // merge cleared for auto-commit. All-tap words keep the literal text.
        if (!comp.hasSwipeToken()) {
            autospace.armForTappedWord(literal)
            return
        }
        if (comp.hasSwipeToken()) {
            wordState.guessOpen = false
            // The next decode is the stroke's own; its `'` follows it.
            if (strokeAloneForRide(comp, tentative)) return
            if (tentative != null) {
                wordState.swipeDecodeEmpty = false
                wordState.literalGuess = null
                val writeFrom = if (latency != null) System.nanoTime() else 0L
                replaceTentative(displayWord(tentative.word))
                latency?.written(writeFrom, System.nanoTime())
                autospace.armForSwipedWord()
                // After the text and the bar: the motion only shows where the word went.
                if (!editorState.privateMode) containerView?.flyWord(displayWord(tentative.word))
            } else {
                // Nothing has earned the editor: the full buffer has no decode (the visible
                // tentative is a stale partial one), or only a non-active language explains
                // it, which WordComposer.merge reads as undecodable. Flag the word so a
                // delimiter neither autospaces nor learns it. The bar keeps whatever
                // candidates exist, still pickable.
                wordState.swipeDecodeEmpty = true
                autospace.cancel()
                // A joined `'` waits for its `s`: the word is read once it comes.
                val waits = waitsForApostropheS(config.apostropheStrokes, comp.endsOnTappedApostrophe)
                // With no candidate at all the keys touched go in as the word: a delimiter keeps
                // and learns them. Otherwise the text on screen is stale, an older guess too.
                val guess = comp.guessLiteral()
                if (writesGuess(candidates.size, guess, engine.hasActivePointers(), waits)) {
                    val writeFrom = if (latency != null) System.nanoTime() else 0L
                    replaceTentative(displayWord(guess))
                    latency?.written(writeFrom, System.nanoTime())
                    wordState.literalGuess = guess
                    DecodeTrace.log { "  literal guess word=$guess tokens=${comp.tokenCount}" }
                } else {
                    wordState.literalGuess = null
                }
                if (!engine.hasActivePointers() && !waits) autospace.scheduleStaleTimeout()
            }
            val ride = wordState.riding
            wordState.riding = null
            if (ride?.after == true) typeAfterThumb(ride)
        }
    }

    /**
     * The stroke a `'` rode has no word with it that fits ([lead], [rideFits]): `hello'`, `don'` before its `t`. It is
     * decoded again without it, or the `'` alone would stand for the word. False when no `'` rides or other letters
     * stand with it.
     */
    private fun strokeAloneForRide(comp: WordComposer, lead: WordCandidate?): Boolean {
        val ride = wordState.riding ?: return false
        if (ride.after || wordState.tentativeWord != ride.text) return false
        val alone = residentLexicons().mapNotNull { (_, p) -> p.strokeAlone?.takeIf { it.apostropheAt == ride.token.tStart }?.fit }
        if (lead != null && rideFits(lead.dtwDistance, alone) || !comp.decodeWithoutApostrophe()) return false
        ride.after = true
        wordState.swipeDecodeEmpty = true
        // One gesture to take back, as if the `'` had not been typed yet.
        gestureUndo.oldest()?.let { gestureUndo.restore(listOf(it)) }
        DecodeTrace.log { "  apostrophe after stroke t=${ride.token.tStart}" }
        return true
    }

    /** Types [ride]'s `'` again, now that the letter or the stroke down before it has its place. */
    private fun typeAfterThumb(ride: RidingApostrophe) {
        keyDownAt[ride.key.id] = maxOf(ride.token.tStart, (composer?.lastTokenEnd ?: 0L) + 1)
        onPunctuation(ride.text, ride.key)
    }

    // -------------------------------------------------------- key handling

    private val keyboardListener = object : KeyboardView.Listener {
        override fun onKeyTap(key: Key, repeat: Boolean) {
            if (key.type != KeyType.SHIFT) shift.onOtherKey()
            if (emojiSearch.onKeyTap(key)) return
            when (key.type) {
                KeyType.CHAR -> {
                    // An editing page key says what it did, as a chord does; a held repeat says
                    // nothing. Decided before the key runs: a toggle's line names what it leaves.
                    val notice = if (!repeat && keyboardView?.shownBoard == EditPage.NAME) {
                        commands.pageKeyNoticeText(key.output)
                    } else {
                        null
                    }
                    onPunctuation(key.output, key)
                    notice?.let { commands.showSpacebarNotice(it) }
                }
                KeyType.SPACE -> {
                    if (editorState.calibrationWord != null) tapCalibrator.runWordEnd()
                    onSpace()
                    if (lettersAfterSpace(config.lettersAfterSpace, keyboardView?.shownBoard)) {
                        keyboardView?.setKeyboardLayout(views.alphaLayout())
                    }
                }
                KeyType.BACKSPACE -> {
                    calibrationDelete()
                    backspace.onKey(tap = true)
                }
                KeyType.ENTER -> onEnter()
                KeyType.SHIFT -> {
                    autospace.stopRetractClockAtShift()
                    // Under its switch, a tap in a word or on a selection re-cases it instead.
                    if (config.shiftTapRecases && edits.recaseOnShiftTap()) return
                    shift.onShiftKey()
                    keyboardView?.setShiftUppercase(shift.isShifted)
                }
                // ?123 always lands on page 1, so leaving and re-entering the
                // symbols layer resets any page-2 state.
                KeyType.MODE_SYMBOLS -> keyboardView?.setKeyboardLayout(views.symbolLayout(KeyboardViews.SYMBOLS))
                KeyType.MODE_SYMBOLS2 -> keyboardView?.setKeyboardLayout(views.symbolLayout(KeyboardViews.SYMBOLS2))
                KeyType.MODE_ALPHA -> keyboardView?.setKeyboardLayout(views.alphaLayout())
                KeyType.MODE_NUMPAD -> keyboardView?.setKeyboardLayout(views.layoutFor("numpad"))
                KeyType.EMOJI -> views.openEmojiPicker()
            }
        }

        override fun onGeometryChanged(geometry: KeyboardGeometry) {
            currentGeometry = geometry
            residents.setGeometry(geometry)
            tapCalibrator.apply("board")
        }

        override fun onCursorMove(direction: Int, byWord: Boolean, select: Boolean) {
            // The query has no cursor, and the field's must not move under the search.
            if (emojiSearch.active) return
            // One tick per step, as the backspace slide ticks per unit, under the same setting.
            views.vibrateForKeyPress()
            if (select) {
                selectStep(direction, byWord)
                return
            }
            slideAnchor = -1
            // The ledger does not expect the resulting selection change, so onUpdateSelection
            // abandons the pending word.
            if (byWord) {
                // The letter step below moves visually; the word step moves in text order, so
                // in right-to-left text it has to be turned round to go the same way.
                val dir = wordStepDirection(
                    direction,
                    ich.textBeforeCursor(WORD_STEP_LOOK_CHARS) ?: "",
                    ich.textAfterCursor(WORD_STEP_LOOK_CHARS) ?: "",
                )
                if (moveCursorByWord(dir)) return
            }
            if (slideArrowLeavesField(direction)) return
            sendDownUpKeyEvents(
                if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT,
            )
        }

        override fun onDeleteChar(tap: Boolean) {
            calibrationDelete()
            if (emojiSearch.active) emojiSearch.delete() else backspace.onKey(tap)
        }

        // The slide selects the field's text to show what it will delete: not while searching,
        // where its steps are only counted.
        override fun onStageDelete(forward: Boolean, unit: DeleteSpan.Granularity): DeleteSpan.Granularity? =
            backspace.step(forward, unit, shown = !emojiSearch.active)

        override fun onStageDeleteCleared() = backspace.clearStaged()

        override fun onCommitStagedDelete() {
            calibrationDelete()
            if (!emojiSearch.active) {
                backspace.commitStaged()
                return
            }
            if (backspace.stagedDepth > 0) emojiSearch.delete()
            backspace.clearStaged()
        }

        override fun onKeepStagedSelected() {
            // The search's steps are only counted: there is nothing in the field to keep.
            if (emojiSearch.active) backspace.clearStaged() else backspace.keepStagedSelected()
        }

        override fun onEdgeSwipe(output: String) {
            autospace.cancel()
            if (emojiSearch.active && output != "emoji") return
            if (output == "emoji") {
                emojiSearch.close("emoji")
                // Always available: the secondary trigger independent of the
                // comma long-press opt-in.
                views.openEmojiPicker()
                return
            }
            // The binding editor is a free text field, so a reserved output can be typed into
            // it. It runs here as it does on the chord path, instead of being inserted.
            if (commands.performIfAction(output)) return
            // A shortcut placed first in a letter's list is also its up-swipe.
            ActionRow.actionForGlyph(output)?.let {
                commands.performShortcut(it)
                return
            }
            finalizeThenCommitText(output)
            updateAutoShift()
        }

        override fun onKeyAlternate(key: Key, text: String) {
            if (key.type != KeyType.SHIFT) shift.onOtherKey()
            autospace.cancel()
            if (text.isEmpty()) return
            if (emojiSearch.onAlternate(text)) return
            // Shift's cells are labels, not text: the key is the command and the cell its
            // argument. So they need no reserved prefix, and this branch must come before
            // every commit path below.
            if (key.type == KeyType.SHIFT) {
                edits.recaseWordInHand(text)
                return
            }
            if (text == LayoutMutations.EMOJI_ALTERNATE) {
                views.openEmojiPicker()
                return
            }
            // Enter's hold where a tap writes the newline: the field's action.
            if (key.type == KeyType.ENTER && text == LayoutMutations.ACTION_ALTERNATE) {
                EnterBehavior.holdAction(editorState, config.enterHoldSends)?.let {
                    commit.finalizePendingWord(EnterKind.ACTION)
                    DecodeTrace.log { "  enter action=${it.id} src=hold" }
                    ich.performEditorAction(it.id)
                    updateAutoShift()
                    return
                }
            }
            // Enter's hold, where enter runs the app's action: the one way left to a newline.
            if (key.type == KeyType.ENTER && text == LayoutMutations.NEWLINE_ALTERNATE) {
                commit.finalizePendingWord(EnterKind.NEWLINE)
                commitTracked("\n")
                updateAutoShift()
                return
            }
            // A shortcut's symbol in any key's list runs the shortcut; a key combination or a
            // target written out (`combo:ctrl+a`) runs as it would from a chord.
            ActionRow.actionForGlyph(text)?.let {
                commands.performShortcut(it)
                return
            }
            if (commands.performIfAction(text)) return
            // A repurposed key's own cell is its label, `⎘` or `ALL`: it does what a tap does.
            if (!key.isLetter && text == key.label && key.output != text && commands.performIfAction(key.output)) {
                return
            }
            // A held letter's accent reaches the composer folded, so without this line a capture
            // cannot tell a long-press from a tap.
            DecodeTrace.log { "  alternate key=${key.output} out=$text" }
            if (!composeAccentedLetter(text) && !joinApostrophe(text, key)) finalizeThenCommitText(text)
            if (shift.state == ShiftState.State.SHIFT) {
                shift.onLetterCommitted()
                keyboardView?.setShiftUppercase(shift.isShifted)
            }
            updateAutoShift()
        }

        override fun onModeSlide(target: KeyType) {
            when (target) {
                KeyType.MODE_NUMPAD -> keyboardView?.setKeyboardLayout(views.layoutFor("numpad"))
                KeyType.MODE_ALPHA -> keyboardView?.setKeyboardLayout(views.alphaLayout())
                else -> Unit
            }
        }

        override fun onSettingsRequested() = commands.openSettings()

        override fun onEditAlternates(letter: Char) {
            views.vibrateForKeyPress()
            commands.openSettings(SettingsSynonyms.LONGPRESS_GROUP, Prefs.letterAlternatesKey(letter))
        }

        override fun onEditSymbolAlternates(symbol: String) {
            views.vibrateForKeyPress()
            commands.openSettings(SettingsSynonyms.SYMBOL_PAGES_GROUP, Prefs.symbolAlternatesKey(symbol))
        }

        // Select is the editing page's: any other board ends it.
        override fun onBoardShown(name: String) {
            if (name != EditPage.NAME) commands.setSelecting(false)
        }

        override fun onMenuAction(index: Int) = commands.performMenuAction(index)

        override fun onRestingFingerDropped() {
            if (!engine.hasActivePointers()) composer?.redecode()
        }

        override fun hasChord(trigger: ChordTrigger, key: Char): Boolean =
            expansions.chordMap.containsKey(ChordKey(trigger, key))

        override fun chordLabel(trigger: ChordTrigger, key: Char): String? =
            expansions.chordMap[ChordKey(trigger, key)]?.let { ChordLabels.of(it) }

        override fun onChordTriggered(trigger: ChordTrigger, key: Char, heldMs: Long) {
            val expansion = expansions.chordMap[ChordKey(trigger, key)] ?: return
            DecodeTrace.log { "  chord fired trigger=${trigger.name.lowercase()} key=$key held=${heldMs}ms" }
            autospace.cancel()
            // A command goes the shortcut row's way, so it says what it did on the spacebar;
            // anything else inserts as before. A misspelt `action:` is swallowed, never typed.
            val action = EditorAction.of(expansion)
            when {
                action != null -> commands.performShortcut(action)
                // A chord's text has no place in a query.
                emojiSearch.active -> return
                !commands.performIfAction(expansion) -> finalizeThenCommitText(expansion)
            }
            updateAutoShift()
        }

        override fun onChordMissed(trigger: ChordTrigger, key: Char, reason: String) {
            // The rollover measurement: a chord candidate that typed instead, and why.
            DecodeTrace.log { "  chord missed trigger=${trigger.name.lowercase()} key=$key reason=$reason" }
        }

        override fun onSwipeKeyCrossed() {
            views.tickForSwipeKey(SystemClock.uptimeMillis())
        }

        override fun onKeyPressFeedback(key: Key) {
            keyDownAt[key.id] = SystemClock.uptimeMillis()
            lastKeyDown = keyDownAt[key.id] ?: 0L
            lastKeyLabel = if (key.type == KeyType.CHAR) key.output else key.type.name.lowercase()
            // Any key but the spacebar ends a run of space taps.
            if (key.type != KeyType.SPACE) spaceRun.end()
            autospace.cancelAtKeyDown()
            commands.onKeyDown(key.output)
            // Typing resumed: a shortcut row the bar's button brought up gives the words back.
            suggestionBar?.endShortcuts()
            emojiSearch.cancelWordEnd()
            // A key types into the field: the clips give the bar back.
            clips.close("key")
            // Only a backspace tap may still take back the word the automatic space committed.
            if (key.type != KeyType.BACKSPACE) gestureUndo.forgetCommitted()
            // Any key ends the offer before it acts: the word around the cursor was never in
            // progress, and a letter, a delete or a space at the cursor is not a pick.
            if (wordState.midWordOffer != null) {
                DecodeTrace.log { "  midword drop src=key" }
                commit.abandonWord()
            }
            views.vibrateForKeyPress()
        }

        override fun onDoubleSpace() {
            // This lift stands for the second space; in a query it is a space, never a period.
            if (emojiSearch.active) emojiSearch.space() else this@KineticaIME.onDoubleSpace()
        }

        override fun onSpacelessSpace() {
            if (emojiSearch.active) emojiSearch.space() else this@KineticaIME.onSpacelessSpace()
        }
    }

    private val suggestionListener = object : SuggestionBarView.Listener {
        // Every bar pick and swap leaves a line, so a capture tells a stray bar touch from a decode.
        override fun onSuggestionPicked(word: String) {
            DecodeTrace.log { "  bar pick kind=word word=$word" }
            provisional.liftForPick(word)
            commit.onSuggestionPicked(word)
        }

        override fun onCorrectionPicked(replacement: String) {
            DecodeTrace.log { "  bar pick kind=correction word=$replacement" }
            commit.onCorrectionPicked(replacement)
        }

        override fun onEmojiForWord(emoji: String) {
            views.vibrateForKeyPress()
            commit.onEmojiForWord(emoji)
        }

        override fun onSuggestionReinforced(word: String, delta: Int) =
            barContents.onSuggestionReinforced(word, delta)

        override fun onReinforceStep() {
            if (!barContents.expansionsOnBar()) views.vibrateForKeyPress()
        }

        override fun onSuggestionBlocked(word: String, source: BarAdjust.BlockSource) =
            barContents.onSuggestionBlocked(word, source)

        override fun onRetype() {
            DecodeTrace.log { "  bar pick kind=retype" }
            views.vibrateForKeyPress()
            // Through the shared action: the bar button and a ?123 chord are two triggers for
            // one implementation.
            commands.performIfAction(EditorAction.RETYPE.output)
        }

        override fun onShortcutsButton() = views.vibrateForKeyPress()

        override fun onBarAction(index: Int) {
            DecodeTrace.log { "  bar pick kind=action index=$index" }
            commands.performBarAction(index)
        }

        override fun onRecentPicked(back: Int, word: String) {
            DecodeTrace.log { "  bar swap back=$back word=$word" }
            views.vibrateForKeyPress()
            barContents.onRecentPicked(back, word)
        }

        // Where and when the lift fell, against the last key down: a letter aimed at the top row
        // can land on the bar, and only this line tells it from a pick meant.
        override fun onBarLift(lift: BarLift) {
            val since = lastKeyDown.takeIf { it > 0L }?.let { lift.downTime - it }
            val inHand = wordState.tentativeLength > 0 || composer?.hasPendingWord == true
            DecodeTrace.log {
                BarLift.line(lift, currentGeometry?.keyWidthPx ?: 0f, since, lastKeyLabel, inHand)
            }
        }

        // A letter aimed at the top row that came down on the bar's bottom edge mid-word (the captured slips came
        // 57-108 ms after a key, each swapping the word before and losing an `e`): typed on the key below at its own times.
        override fun onBarEdgeTap(lift: BarLift): Boolean {
            val kw = currentGeometry?.keyWidthPx?.takeIf { it > 0f } ?: return false
            val since = lastKeyDown.takeIf { it > 0L }?.let { lift.downTime - it }
            val inHand = wordState.tentativeLength > 0 || composer?.hasPendingWord == true
            val travelKw = kotlin.math.hypot(lift.upX - lift.downX, lift.upY - lift.downY) / kw
            if (!BarEdgeKey.takesKey(lift.downY, lift.height.toFloat(), travelKw, since, inHand)) return false
            val keys = keyboardView ?: return false
            val bar = suggestionBar ?: return false
            // No letter below, a digit or a gap: the bar keeps the touch.
            val key = keys.letterBelow(bar, lift.downX)
            if (key == -1) return false
            DecodeTrace.log { BarLift.line(lift, kw, since, lastKeyLabel, inHand) }
            keys.tapFromBar(bar, lift.downX, key, lift.downTime, lift.upTime)
            return true
        }

        override fun onChipRetype(back: Int) {
            DecodeTrace.log { "  bar chip retype back=$back" }
            views.vibrateForKeyPress()
            // The word in hand, or the newest commit with nothing in hand, is the retype
            // action's own, which needs no cursor move; any other word is taken out where it
            // stands, since the action would take the word in hand.
            if (WordChips.retypesAsAction(back, wordState.tentativeLength > 0)) {
                commands.performIfAction(EditorAction.RETYPE.output)
            } else {
                barContents.retypeRecent(back)
            }
        }

        override fun onChipCased(back: Int, word: String, case: WordCase) {
            DecodeTrace.log { "  bar chip case back=$back word=$word to=$case" }
            views.vibrateForKeyPress()
            if (back >= 0) {
                barContents.onRecentCased(back, word, case)
                return
            }
            // The word in hand, or a prediction: written first when it is not the word in hand,
            // then re-cased where it landed, as shift's popup would.
            val inHand = wordState.tentativeLength > 0 && wordState.tentativeWord.equals(word, ignoreCase = true)
            if (!inHand) commit.onSuggestionPicked(word)
            edits.recaseWordInHand(case)
        }

        override fun onWordUnlearned(word: String) = barContents.onWordUnlearned(word)
    }

    private fun finalizeThenCommitText(text: String) {
        val owned = autospace.ownsSpace()
        autospace.eatBefore(text)
        commit.finalizePendingWord()
        commitTracked(text)
        spaceAfterMark(text, owned)
        // A held top-row digit or an edge output can end a sum; the bar was never refreshed here,
        // so only the calculator asks for it, and nothing else changes with it off.
        if (config.barCalculator) barContents.refreshPredictions()
    }

    /**
     * The keyboard's space moved past a mark that took it back: swiped `hello`, `.` reads
     * `hello. `. It stays the keyboard's, so a second mark takes it on again (`hello?! `).
     */
    private fun spaceAfterMark(mark: String, owned: Boolean) {
        if (editorState.raw) return
        if (!spaceFollowsMark(config.spaceAfterMark, owned, mark, ich.textAfterCursor(2), config.noSpaceBefore)) return
        commitTracked(" ")
        // commitTracked clears the flags, so they are set after it.
        autospace.inserted = true
        autospace.afterMark = true
        DecodeTrace.log { "  autospace after punct=$mark" }
    }

    /**
     * An accented letter chosen from a long-press popup extends the word being written
     * instead of ending it. Returns false when [text] is not one, so the caller falls back
     * to commit-then-insert.
     *
     * Long presses never reach onTokenFinalized (the hold timer cancels the engine pointer),
     * so this is the only way in. A digit, symbol or emoji ends a word; an accent is a letter
     * of it, so tap-typing "matadór" must not commit "matad" at the accent. The apostrophe
     * key still breaks the word, since "nell'immagine" is no dictionary word.
     *
     * The tokens carry the folded base keys the trie is keyed on, one per letter (`ß` is two
     * taps on `s`), while the editor and [tentativeWord] carry the glyph once, as
     * reloadWordUnderCursor does: the decode keeps composing and the user's accent stays on screen.
     */
    private fun composeAccentedLetter(text: String): Boolean {
        if (config.peckMode || editorState.privateMode || editorState.raw) return false
        val comp = composer ?: return false
        val g = currentGeometry ?: return false
        val taps = accentTaps(text, g, SystemClock.uptimeMillis()) ?: return false
        if (comp.tokenCount + taps.size > KineticaConstants.MAX_WORD_LEN) return false
        barContents.clearCorrection()
        rememberWordBeforeGesture()
        if (wordState.tentativeLength == 0) wordState.wordShift = shift.state
        // The popup already applied the layout's case to its cells, so the glyph goes in
        // as chosen, not through shift.apply again.
        commitTracked(text)
        wordState.tentativeLength += text.length
        wordState.tentativeWord += text
        // One gesture: a backspace takes both of `ß`'s taps back with its glyph.
        taps.forEach(comp::onToken)
        return true
    }


    /** When each key last went down, by id: a tapped apostrophe takes its place in the word by its touch. */
    private val keyDownAt = HashMap<String, Long>()

    // The last key down on the keyboard, for the bar's lift line.
    private var lastKeyDown = 0L
    private var lastKeyLabel: String? = null

    /** [word] as the lexicons, the learner and the context spell it ([lexicalForm]). */
    internal fun lexical(word: String): String = lexicalForm(word, config.apostropheStrokes)

    /** The resident lexicons by language, as the apostrophe rules ask them. */
    private fun residentLexicons(): List<Pair<String, WordPredictor>> =
        residentLanguages().mapNotNull { lang -> predictorFor(lang)?.let { lang to it } }

    /**
     * Whether a tapped apostrophe joins [word], asked of every resident lexicon: a word it can still
     * become ([apostropheJoins]), or a new contraction's start ([opensContraction]). The tap, the
     * autospace retract and the reload all ask this, so a word joined at the tap reopens whole.
     */
    internal fun joinsAtApostrophe(word: String): Boolean =
        joinsKnownAtApostrophe(word) || opensContractionAt(word)

    /** [apostropheJoins] alone: the join a word with a swipe in it may make. */
    private fun joinsKnownAtApostrophe(word: String): Boolean {
        val g = currentGeometry ?: return false
        val languages = config.enabledLanguages + config.language
        return apostropheJoins(lexical(word), residentLexicons(), g.alphabet, elidingEnabled(languages), elisionHeadsFor(languages))
    }

    private fun opensContractionAt(word: String): Boolean {
        val g = currentGeometry ?: return false
        return opensContraction(lexical(word), residentLexicons(), g.alphabet, elisionHeadsFor(config.enabledLanguages + config.language))
    }

    /** Whether the word in hand holds an apostrophe only a new contraction took; see [contractionOpen]. */
    internal fun contractionOpenInHand(word: String): Boolean {
        val g = currentGeometry ?: return false
        return contractionOpen(lexical(word), residentLexicons(), g.alphabet)
    }

    /**
     * A tapped or held `'` joins the tapped word in hand when the two can still become a word
     * ([joinsAtApostrophe]): `I` `'` `d` is `I'd`, learned as one word. False otherwise, and the caller
     * ends the word as before, so `l'altro` stays two words.
     *
     * With the apostrophe in strokes on, a word with a swipe in it joins too: `[swipe, ']` decodes to nothing
     * until the next letter (`peter` `'` `s`), so the stale timeout waits for it. Off, it ends the word.
     * A `’` from the symbols page joins too, on only, and the word keeps it.
     */
    private fun joinApostrophe(text: String, key: Key): Boolean {
        if (!takesApostrophe(text, config.apostropheStrokes) || config.peckMode || editorState.privateMode || editorState.raw) return false
        val comp = composer ?: return false
        val g = currentGeometry ?: return false
        if (g.alphabet.apostrophe < 0) return false
        // The touch, not the lift: a letter the other thumb pressed while this key was down sorts after it.
        val t = keyDownAt[key.id] ?: SystemClock.uptimeMillis()
        // A tapped word's automatic space is still provisional: the apostrophe takes it back as a letter does.
        if (!comp.hasPendingWord) autospace.retractBeforeApostrophe(t)
        // The other thumb is drawing: the `'` is that stroke's word's, wherever it falls in it (`c'era` tapped
        // between `r` and `a`). Written ahead as text it read `'c'era`.
        if (apostropheRides(config.apostropheStrokes, comp.hasPendingWord, engine.trackedSince(t))) {
            DecodeTrace.log { "  apostrophe held t=$t" }
            barContents.clearCorrection()
            rememberWordBeforeGesture()
            if (wordState.tentativeLength == 0) wordState.wordShift = shift.state
            commitTracked(text)
            wordState.apostrophe = text[0]
            wordState.tentativeLength += 1
            wordState.tentativeWord += text
            wordState.seededWithoutTokens = false
            val token = TapToken.apostrophe(sideOf(key), g.alphabet.apostrophe, t)
            wordState.riding = RidingApostrophe(text, key, token)
            comp.onToken(token)
            return true
        }
        val word = wordState.tentativeWord
        if (!comp.hasPendingWord || word.isEmpty()) return false
        // A tapped word may open a new contraction (`y'all`); one with a swipe joins only a word there is.
        val known = joinsKnownAtApostrophe(word)
        val joins = swipedWordMayJoin(config.apostropheStrokes, comp.hasSwipeToken()) &&
            comp.tokenCount < KineticaConstants.MAX_WORD_LEN && if (comp.hasSwipeToken()) known else joinsAtApostrophe(word)
        DecodeTrace.log { "  apostrophe ${if (joins) "join" else "break"} word=$word${if (joins && !known) " new=true" else ""}" }
        if (!joins) return false
        barContents.clearCorrection()
        rememberWordBeforeGesture()
        commitTracked(text)
        wordState.apostrophe = text[0]
        wordState.tentativeLength += 1
        wordState.tentativeWord += text
        wordState.seededWithoutTokens = false
        comp.onToken(TapToken.apostrophe(sideOf(key), g.alphabet.apostrophe, t))
        return true
    }

    private fun sideOf(key: Key): StreamId = if (key.x + key.w / 2f < 0.5f) StreamId.LEFT else StreamId.RIGHT

    /**
     * Moves the cursor one word in [direction], returning false when the editor's text does
     * not allow it; the caller then falls back to the arrow key.
     *
     * Uses the backspace slide's walk (`DeleteSpan.words` and its forward mirror), so "one
     * word" means the same on both gestures: punctuation and whitespace go with the word, and
     * `word,` is one step. Word slide stops switch both to pieces or marks. The read is bounded, so a word longer than the window falls back
     * instead of jumping somewhere wrong. A selection collapses to the edge the movement heads for.
     */
    // The spacebar's selecting slide: the end that stays and the end that moves, absolute offsets,
    // -1 before the first step. The editor reports a selection sorted, so which end moves is kept here.
    private var slideAnchor = -1
    private var slideFocus = -1

    /**
     * One step of the spacebar slide under a selecting shift: the focus moves, the anchor stays
     * (SlideSelect). Steps move in text order, turned round in right-to-left text as the word step
     * is. Where the editor gives no offsets or no selected text, Shift and an arrow instead.
     */
    private fun selectStep(direction: Int, byWord: Boolean) {
        val live = if (editorState.raw) null else ich.liveSelection()
        val selected = live?.let {
            if (it.first == it.second) "" else ich.selectedText()?.toString()?.takeIf { t -> t.length == it.second - it.first }
        }
        if (live == null || selected == null) {
            slideAnchor = -1
            if (slideArrowLeavesField(direction)) return
            DecodeTrace.log { "  cursor select arrow dir=$direction" }
            ich.sendKey(
                if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
            )
            return
        }
        val (anchor, focus) = SlideSelect.resume(slideAnchor, slideFocus, live.first, live.second)
        val (before, after) = SlideSelect.aroundFocus(
            focusAtEnd = focus == live.second,
            beforeSelection = ich.textBeforeCursor(CURSOR_WORD_WINDOW) ?: "",
            selected = selected,
            afterSelection = ich.textAfterCursor(CURSOR_WORD_WINDOW) ?: "",
        )
        val dir = wordStepDirection(direction, before, after)
        val n = SlideSelect.stepLength(dir, byWord, before, after, config.wordSlideStops.granularity, reopen::holdsHyphenated)
        if (n <= 0) return
        val to = (focus + dir * n).coerceAtLeast(0)
        slideAnchor = anchor
        slideFocus = to
        DecodeTrace.log { "  cursor select anchor=$anchor focus=$to n=${dir * n}" }
        ich.setSelection(anchor, to)
    }

    /**
     * True when the arrow a slide step would send has no text on its side (CursorEdge): unhandled
     * there, it moves focus to the next field of a form. A raw field keeps its arrows, a
     * terminal reads them as keys.
     */
    private fun slideArrowLeavesField(direction: Int): Boolean {
        if (editorState.raw) return false
        val before = ich.textBeforeCursor(WORD_STEP_LOOK_CHARS)
        val after = ich.textAfterCursor(WORD_STEP_LOOK_CHARS)
        if (!CursorEdge.holds(direction, before, after)) return false
        DecodeTrace.log { "  cursor edge held dir=$direction" }
        return true
    }

    private fun moveCursorByWord(direction: Int): Boolean {
        // Measured from where the editor's cursor is now. The cached offsets lag a tap in the
        // text, and a step from them landed inside a word; no read, no jump, the arrow instead.
        val live = ich.liveSelection() ?: return false
        if (direction > 0) {
            val after = ich.textAfterCursor(CURSOR_WORD_WINDOW) ?: return false
            if (after.isEmpty()) return false
            val n = DeleteSpan.forward(after, config.wordSlideStops.granularity, reopen::holdsHyphenated)
            if (n <= 0) return false
            val to = live.second + n
            DecodeTrace.log { "  cursor move word n=$n" }
            ich.setSelection(to, to)
        } else {
            val before = ich.textBeforeCursor(CURSOR_WORD_WINDOW) ?: return false
            if (before.isEmpty()) return false
            val n = DeleteSpan.back(before, config.wordSlideStops.granularity, reopen::holdsHyphenated)
            if (n <= 0) return false
            val to = (live.first - n).coerceAtLeast(0)
            DecodeTrace.log { "  cursor move word n=-$n" }
            ich.setSelection(to, to)
        }
        return true
    }

    private fun onSpace() {
        if (commands.consumeCtrl("space")) return
        // A raw field gets the space key, nothing read back: tidy spaces and the full stop need
        // the text before the cursor, which such a field may not give.
        if (editorState.raw) {
            commitTracked(" ")
            updateAutoShift()
            return
        }
        // The space a mark moved past it takes one tap, tidy spaces or not: `hello.`, a tap,
        // gives `hello. `, as it did before the space moved. The tap makes it the user's.
        if (autospace.afterMark && composer?.hasPendingWord != true && ich.textBeforeCursor(1)?.lastOrNull() == ' ') {
            autospace.cancel()
            autospace.forget()
            spaceRun.record(SpaceTap.SWALLOW, null, cursorExpected())
            DecodeTrace.log { "  space swallowed after punct" }
            updateAutoShift()
            barContents.refreshPredictions()
            return
        }
        // A space tapped after the automatic one says the word was over.
        val keyboardSpace = autospace.inserted
        if (keyboardSpace) commitMarks.unspaceAt(cursorExpected() - 1)
        var swallowed: SpaceTap? = null
        if (config.tidySpaces && composer?.hasPendingWord != true) {
            val before = ich.textBeforeCursor(2) ?: ""
            // A tap with no space before it opens a run, whatever an earlier one at this cursor did.
            if (before.lastOrNull() == ' ') swallowed = spaceRun.swallowed(cursorExpected())
            when (tidySpaceTap(before, config.doubleSpacePeriod, keyboardSpace, swallowed)) {
                SpaceTap.SENTENCE_END -> {
                    onDoubleSpace()
                    return
                }
                SpaceTap.SWALLOW -> {
                    // Never two spaces in a row: the one there already is the space.
                    // A pending word that finishes now still gets its own.
                    autospace.cancel()
                    if (commit.finalizePendingWord() && ich.textBeforeCursor(1)?.lastOrNull() != ' ') {
                        commitTracked(" ")
                        spaceRun.record(SpaceTap.WRITE, swallowed, cursorExpected())
                    } else {
                        spaceRun.record(SpaceTap.SWALLOW, swallowed, cursorExpected())
                        // The tap confirms the keyboard's space: from here it is the user's, so
                        // punctuation leaves it, a backspace takes it alone, and the next tap ends
                        // the sentence.
                        if (keyboardSpace) {
                            autospace.forget()
                            gestureUndo.forgetCommitted()
                        }
                        DecodeTrace.log { "  space swallowed adopted=$keyboardSpace" }
                    }
                    updateAutoShift()
                    barContents.refreshPredictions()
                    return
                }
                SpaceTap.WRITE -> Unit
            }
        }
        autospace.cancel()
        commit.finalizePendingWord()
        commitTracked(" ")
        // Every tap after the run's dropped one is written, so a run of spaces can be typed.
        spaceRun.record(SpaceTap.WRITE, swallowed, cursorExpected())
        swallowed?.let { DecodeTrace.log { "  space kept after=${it.name.lowercase()}" } }
        updateAutoShift()
        barContents.refreshPredictions()
    }

    /**
     * Second spacebar tap of a double: the space it wrote becomes a sentence end.
     *
     * [doubleSpaceEndsSentence] refuses more than it accepts: at the start of a field, after a
     * run of spaces and after punctuation there is no word for a period to close, and `e.g.. `
     * is worse than nothing. A refusal falls through to an ordinary space. The trailing space
     * is the keyboard's own, like an autospace, so punctuation can still take it back.
     */
    private fun onDoubleSpace() {
        if (editorState.raw) {
            onSpace()
            return
        }
        val before = ich.textBeforeCursor(2) ?: ""
        // A full stop takes two spaces the user tapped: the keyboard's own space is not the first.
        if (autospace.inserted || !doubleSpaceEndsSentence(before)) {
            onSpace()
            return
        }
        autospace.cancel()
        ich.deleteBeforeCursor(1)
        expectAfter(1, 0)
        commitMarks.unspaceAt(cursorExpected())
        commitTracked(". ")
        autospace.inserted = true
        // The pair is the run's dropped tap: the next tap writes its space.
        spaceRun.record(SpaceTap.SENTENCE_END, null, cursorExpected())
        updateAutoShift()
    }

    /**
     * Spacebar tapped in its spaceless zone: end the word, write no space.
     *
     * [onSpace] without its space, except that an autospace already on screen comes back off,
     * before the commit clears the flags it reads. The word is committed, not abandoned, so
     * the next word's autospace is decided by joinedTokenIsWord: `key` + `board` spaces after
     * `keyboard` because that is a word, and an invented compound does not.
     */
    private fun onSpacelessSpace() {
        // No word is in hand in a raw field and no space of the keyboard's to take back.
        if (editorState.raw) return
        autospace.cancel()
        autospace.eatSpaceless()
        commit.finalizePendingWord()
        updateAutoShift()
    }

    private fun onPunctuation(text: String, key: Key) {
        // A comma or period key set to the picker: its output is the picker's own cell, one
        // character, so it goes before Ctrl could take it.
        if (text == LayoutMutations.EMOJI_ALTERNATE) {
            DecodeTrace.log { "  emoji picker src=key key=${key.id}" }
            views.openEmojiPicker()
            return
        }
        if (text == LayoutMutations.ACTION_KAOMOJI) {
            views.openKaomojiPane("key")
            return
        }
        if (text.length == 1 && commands.consumeCtrl(text.lowercase())) return
        autospace.cancel()
        // Reserved action outputs never reach the editor as text.
        if (commands.performIfAction(text)) return
        if (joinApostrophe(text, key)) return
        if (text == "'") {
            val down = keyDownAt[key.id]
            DecodeTrace.log { "  apostrophe text t=$down held=${down != null && engine.trackedSince(down)}" }
        }
        // Read before eatBefore clears it: whether the word had the keyboard's space.
        val owned = autospace.ownsSpace()
        // "Hi" + autospace + "!" should read "Hi!", not "Hi !".
        autospace.eatBefore(text)
        commit.finalizePendingWord()
        commitTracked(text)
        spaceAfterMark(text, owned)
        updateAutoShift()
        // No pair is read across punctuation: next words offered before it go, and beside the
        // correction the whole strip comes back.
        barContents.refreshPredictions()
    }

    /** The editing page, or back to the letters when it is up: one action opens and closes it. */
    internal fun toggleEditPage() {
        if (keyboardView?.shownBoard == EditPage.NAME) {
            keyboardView?.setKeyboardLayout(views.alphaLayout())
            return
        }
        emojiSearch.close("edit")
        clips.close("edit")
        views.closeEmojiPicker()
        autospace.cancel()
        commit.finalizePendingWord()
        keyboardView?.setKeyboardLayout(views.editPageLayout())
    }

    internal fun onEnter() {
        if (commands.consumeCtrl("enter")) return
        autospace.cancel()
        // The symbol pages and the numpad have no enter hold, so their tap keeps the action.
        val holdSends = config.enterHoldSends && keyboardView?.showsLetters != false
        // Read before the commit: whether the word may be corrected depends on what Enter does.
        val r = EnterBehavior.tap(editorState, config.enterAction, holdSends)
        commit.finalizePendingWord(if (r is EnterBehavior.Result.Action) EnterKind.ACTION else EnterKind.NEWLINE)
        when (r) {
            EnterBehavior.Result.Newline -> commitTracked("\n")
            is EnterBehavior.Result.Action -> {
                DecodeTrace.log { "  enter action=${r.id}" }
                ich.performEditorAction(r.id)
            }
        }
        updateAutoShift()
    }

    /** The resident languages in load order: active, second, third. */
    internal fun residentLanguages(): List<String> = residents.languages(config.language)

    /** Weights for the composer with no primary language, or null for the pairwise merge. */
    private fun equalWeights(): Map<String, Float>? =
        if (config.languageMode == LanguageMode.FOLLOW && residents.secondaryPredictor != null) momentum.weightsFor(residentLanguages()) else null

    // ---------------------------------------------------------- word state

    /**
     * A path that rewrote or unlearned a written word has settled what it taught, so no reload may
     * take that lesson back again and no backspace may undo the word; an edit the marks cannot
     * follow (`expectAt`, `expectAny`, a replaced selection) forgets them the same way.
     */
    internal fun forgetCommitMarks() {
        commitMarks.clear()
        gestureUndo.forgetCommitted()
    }

    /** The predictor serving [lang]: the active one, the second or the third. */
    internal fun predictorFor(lang: String): WordPredictor? = residents.predictorFor(lang, config.language)

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) =
        languageSync.onSubtypeChanged(newSubtype)

    /**
     * The language a commit of [word] is learned into ([SharedWordFiling]); [provenance] is the list
     * the decode drew it from. With no primary language the bundled lists say which hold the word,
     * since the active language says nothing about the text and a learned copy can be a misfiling.
     * A [seeded] commit, a word reloaded from the editor, is filed there but leads nothing after it.
     */
    internal fun filedLanguage(word: String, provenance: String, seeded: Boolean = false): String {
        val follow = config.languageMode == LanguageMode.FOLLOW
        val held = residents.heldBy(lexical(word), config.language, listsOnly = follow)
        val residentsIfFollow = if (follow) residentLanguages() else emptyList()
        return sharedFiling.languageFor(held, provenance, residentsIfFollow, anchors = !(follow && seeded))
    }

    /**
     * The dictionary a word on offer came from, defaulting to the active language for anything
     * not in the current candidate list (a typed literal, a correction never a candidate).
     */
    internal fun languageOf(word: String): String {
        val w = lexical(word).lowercase()
        return wordState.candidateLanguages[w] ?: wordState.correctionLanguages[w] ?: config.language
    }

    internal fun casesFor(lang: String): ConcurrentHashMap<String, DictionaryLoader.LearnedCase> = residents.casesFor(lang)

    /** Live count map backing [lang]'s predictor; the active one by default. */
    internal fun countsFor(lang: String): ConcurrentHashMap<String, Int> = residents.countsFor(lang, config.language)

    /**
     * Records where an own edit leaves the cursor: [deleted] characters before it (or before the
     * selection, which a write replaces) gone and [inserted] written. Chained edits start from the
     * last position expected, since the editor's reports lag behind them.
     */
    internal fun expectAfter(deleted: Int, inserted: Int, rewritesWord: Boolean = false) {
        val start = cursorExpected()
        // A rewrite of a recorded word updates its record itself; any other edit moves the records
        // after it and drops one it cuts into.
        if (!rewritesWord) commitHistory.onEdit(start, deleted, inserted)
        commitMarks.onEdit(start, deleted, inserted)
        expectAt((start - deleted).coerceAtLeast(0) + inserted)
    }

    /** Where the cursor is once the edits made so far land. */
    internal fun cursorExpected(): Int = selectionLedger.lastExpected()?.first ?: selStart

    internal fun expectAt(start: Int, end: Int = start) {
        selectionLedger.expect(start, end, SystemClock.uptimeMillis())
    }

    internal fun replaceTentative(word: String) {
        // Only the changed tail is written; see TentativeEdit. A word whose text and length
        // disagree is rewritten whole, as the length is what the editor holds.
        val edit = if (wordState.tentativeWord.length == wordState.tentativeLength) {
            TentativeEdit.between(wordState.tentativeWord, word)
        } else {
            TentativeEdit.Edit(wordState.tentativeLength, word)
        }
        if (!edit.writesNothing) {
            ich.replaceBeforeCursor(edit.drop, edit.add)
            expectAfter(edit.drop, edit.add.length)
        }
        wordState.tentativeLength = word.length
        wordState.tentativeWord = word
    }

    /**
     * True in a raw field, traced: [action] reads the field's text and rewrites it, and a field
     * that reads key events gives no text and takes no rewrite.
     */
    internal fun refusedRaw(action: String): Boolean {
        if (!editorState.raw) return false
        DecodeTrace.log { "  $action refused raw" }
        return true
    }

    internal fun commitTracked(text: String) {
        // Text over a selection replaces it, which expectAfter does not count.
        if (selectionLength() > 0) forgetCommitMarks()
        ich.commitText(text)
        expectAfter(0, text.length)
        // Cleared here so the flags only describe the space written last. The callers that
        // write an automatic space set them again right after.
        autospace.inserted = false
        autospace.fromTaps = false
        autospace.afterMark = false
        autospace.forgetHeld()
        gestureUndo.forgetCommitted()
    }

    /** The language a lone `i` asks: every shown or written word reads this one source. */
    internal fun pronounLanguage(): String {
        val follow = config.languageMode == LanguageMode.FOLLOW
        return pronounLanguage(
            config.languageMode, config.language, followCue.shown, learner.lastLearnedWordLang,
            learner.lastPronounAnchorLang, iShared = follow && residentsHoldLoneI(),
        )
    }

    /** Whether a resident list besides English holds lowercase `i` as a word of its own. */
    private fun residentsHoldLoneI(): Boolean =
        residentLanguages().any { lang -> lang != "en" && predictorFor(lang)?.let(::holdsLoneI) == true }

    /** Records [word]'s filing as the lone `i`'s anchor unless it is a short word two lists hold. */
    internal fun notePronounAnchor(word: String, filed: String) {
        val holders = residents.heldBy(word, config.language, listsOnly = true).size
        if (anchorsPronoun(word, holders)) {
            learner.lastPronounAnchorLang = filed
        } else {
            DecodeTrace.log { "  pronoun anchor skip word=$word holders=$holders kept=${learner.lastPronounAnchorLang}" }
        }
    }

    /**
     * A decoded word as it should appear: the captured shift state applied,
     * then any language-mandated capitalization on top (idempotent, so a word
     * already upper-cased by SHIFT or CAPS_LOCK is unaffected), then the apostrophe
     * the user tapped.
     */
    internal fun displayWord(word: String): String {
        val shifted = when (wordState.wordShift) {
            ShiftState.State.NONE -> word
            ShiftState.State.SHIFT -> word.replaceFirstChar { it.uppercaseChar() }
            ShiftState.State.CAPS_LOCK -> word.uppercase()
        }
        return wordState.written(AutoCapitalization.forWord(shifted, pronounLanguage(), languageOf(word), config.capitalizeI))
    }

    internal fun updateAutoShift() {
        if (!config.autoCapitalize) {
            // Drop out of any auto-shift already applied, or turning the setting
            // off mid-sentence leaves the keyboard stuck in the shifted state it
            // happened to be in.
            if (shift.state == ShiftState.State.SHIFT) {
                shift.autoShift(false)
                keyboardView?.setShiftUppercase(shift.isShifted)
            }
            return
        }
        if (!editorState.capSentences) return
        // Decided from the text, not asked of the editor: see startsNewSentence. A null read
        // is a connection that cannot answer, not an empty field, so the shift state stays.
        val before = ich.textBeforeCursor(CAPS_LOOKBACK_CHARS) ?: return
        shift.autoShift(startsNewSentence(before))
        keyboardView?.setShiftUppercase(shift.isShifted)
    }

    internal companion object {
        const val TAG = "KineticaIME"

        // Spacebar word slide: how far to read for one word boundary. Smaller than the staging
        // window because it is one step, not a span, and the walk falls back to the arrow key
        // when the window holds no boundary.
        const val CURSOR_WORD_WINDOW = 64
        // Sentence caps: enough tail to skip closing punctuation and walk one
        // word back for the abbreviation check.
        const val CAPS_LOOKBACK_CHARS = 48
        // How far past a committed word [commitSpan] looks for the marks the editor put after
        // it. Nothing the keyboard writes after a word is longer, and `going...` needs three;
        // past this the word is not where the caller thinks, and the span is refused.
        const val COMMIT_TAIL_CHARS = 8
    }
}
