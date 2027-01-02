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

package com.kinetica.keyboard.speech

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.data.KineticaDb
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.ime.KineticaIME
import com.kinetica.keyboard.ime.TentativeEdit
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.speech.SpeechPacks.Language
import com.kinetica.keyboard.ui.ListeningStripView
import java.util.Locale

/**
 * Speech input on this phone: with Settings > Voice input > Type what you say on, the voice key
 * records and tinyasr types what it hears, live, into the field. While it listens a strip with a
 * pulsing mic takes the bar's place: its left side switches language, the rest stops. A long
 * silence, the field closing or the cursor moving away ends it too.
 *
 * The recording, tinylid and tinyasr run on one speech thread; the field is written on the main
 * thread, as the whole recording so far rewritten from where it changed (TentativeEdit), so a word
 * tinyasr corrects is corrected in place. A switch of language, by tinylid or by hand, hears the
 * recording again from the start in the new language, up to [REPLAY_MS]; past that it keeps what
 * is written and goes on from there. Nothing is kept: the audio goes to tinyasr and is gone. The
 * loaded model (about 120 MB) stays for [IDLE_FREE_MS] after a recording, for the next one.
 */
class SpeechInput(private val ime: KineticaIME) {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    /**
     * The recording that may run: its generation, -1 for none. Set from the main thread; a
     * recording whose generation this no longer is ends, so a new one never runs beside it.
     */
    @Volatile private var live = -1

    /** A language asked for from the strip, for the speech thread to switch to. */
    @Volatile private var askedLanguage: Language? = null

    /** Speech thread only: the loaded model and which file it is, and the language detector. */
    private var models = 0L
    private var modelsFile: String? = null
    private var lid = 0L
    private val freeModels = Runnable { releaseModels() }

    /** Main thread: the recording whose text may still be written, and what it wrote so far. */
    private var generation = 0
    private var writing = -1
    private var written = ""
    private var lead = ""
    private var choices: List<Language> = emptyList()
    private var current: Language? = null
    private var strip: ListeningStripView? = null

    /** Main thread: a recording is on. */
    var listening = false
        private set

    /** Whether the voice key uses speech input here rather than handing off to a voice keyboard. */
    fun wanted(): Boolean =
        PreferenceManager.getDefaultSharedPreferences(ime).getBoolean(Prefs.SPEECH_ON_DEVICE, false)

    /**
     * The voice key: starts listening, or stops when listening. Returns what is missing when it
     * cannot listen yet (the caller opens the settings that supply it), else null.
     */
    fun toggle(): SpeechPacks.Missing? {
        if (listening) {
            stop()
            return null
        }
        val plan = plan(ime)
        val missing = SpeechPacks.missing(
            SpeechNative.available, SpeechFiles.has(ime, SpeechPacks.DETECTOR), plan, microphoneGranted(ime),
        )
        if (missing == null && plan != null) start(plan)
        return missing
    }

    private fun start(plan: SpeechPacks.Plan) {
        lead = SpeechText.lead(ime.ich.textBeforeCursor(1))
        written = ""
        generation++
        writing = generation
        listening = true
        live = generation
        askedLanguage = null
        choices = plan.choices
        showStrip(plan.start)
        DecodeTrace.log { "  speech start lang=${plan.start.code} detect=${plan.detect}" }
        val gen = generation
        val learned = PreferenceManager.getDefaultSharedPreferences(ime).getBoolean(Prefs.SPEECH_LEARNED_WORDS, true)
        speechHandler().post { record(plan, gen, learned) }
    }

    /** Ends the recording; its last words are still written. */
    fun stop() {
        if (!listening) return
        live = -1
        listening = false
        DecodeTrace.log { "  speech stop" }
    }

    /** Ends the recording and writes nothing more: the field or the cursor is no longer its own. */
    fun cancel() {
        if (!listening && writing < 0) return
        live = -1
        listening = false
        writing = -1
        hideStrip()
        DecodeTrace.log { "  speech cancel" }
    }

    /** The service is going: the recording ends and the models are freed. */
    fun release() {
        cancel()
        val h = handler ?: return
        h.removeCallbacks(freeModels)
        h.post { releaseModels() }
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun speechHandler(): Handler = handler ?: HandlerThread("speech").let { t ->
        t.start()
        thread = t
        Handler(t.looper).also { handler = it }
    }

    // ------------------------------------------------------------------ speech thread

    /** One live tinyasr session in one language, and the text it has heard. */
    private inner class Pass(val language: Language, val session: Long) {
        val heard = SpeechEvents()

        fun push(pcm: FloatArray, n: Int) {
            heard.apply(SpeechNative.text(SpeechNative.push(session, pcm, n)))
        }

        fun finish(): String {
            heard.apply(SpeechNative.text(SpeechNative.finish(session)))
            SpeechNative.sessionFree(session)
            return heard.text
        }

        fun drop() = SpeechNative.sessionFree(session)
    }

    /**
     * Records while [live] is [gen], until a long silence or [MAX_MS]; posts the text as it grows.
     * tinylid is asked at [SpeechPacks.DETECT_AT_S] while [SpeechPacks.Plan.detect] holds and no
     * language was picked by hand.
     */
    @SuppressLint("MissingPermission") // microphoneGranted is checked just before, here and in toggle.
    private fun record(plan: SpeechPacks.Plan, gen: Int, learned: Boolean) {
        handler?.removeCallbacks(freeModels)
        if (!microphoneGranted(ime)) return fail(gen, ime.getString(R.string.speech_error_microphone))
        var pass = open(plan.start, learned) ?: return fail(gen, SpeechNative.error())
        val recorder = try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            // Seconds of room, so a model loaded on a switch loses no speech meanwhile.
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, RATE * 4 * RECORDER_SECONDS),
            )
        } catch (e: RuntimeException) {
            null
        }
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            pass.drop()
            return fail(gen, ime.getString(R.string.speech_error_microphone))
        }
        var detect = plan.detect && openLanguageId()
        var asked = 0
        // What earlier passes wrote, when a switch came too late to hear it all again.
        var kept = ""
        val audio = FloatArray(RATE * (REPLAY_MS / 1000).toInt())
        var heardSamples = 0
        var text = ""
        try {
            recorder.startRecording()
            val chunk = FloatArray(RATE / 10)
            val started = SystemClock.uptimeMillis()
            var changed = started
            while (live == gen) {
                val n = recorder.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (n < 0) break
                if (n == 0) continue
                if (heardSamples + n <= audio.size) System.arraycopy(chunk, 0, audio, heardSamples, n)
                heardSamples += n
                pass.push(chunk, n)
                val level = SpeechContext.level(chunk, n)
                ime.mainHandler.post { strip?.level = level }

                var next: Language? = askedLanguage?.also { askedLanguage = null; detect = false }
                if (next == null && detect && asked < SpeechPacks.DETECT_AT_S.size &&
                    heardSamples >= SpeechPacks.DETECT_AT_S[asked] * RATE
                ) {
                    val seconds = SpeechPacks.DETECT_AT_S[asked++]
                    val answer = SpeechPacks.detected(
                        SpeechNative.text(SpeechNative.lidDetect(lid, audio, minOf(heardSamples, audio.size), SpeechPacks.candidates(plan.choices))),
                        plan.choices,
                    )
                    DecodeTrace.log { "  speech lid ${seconds}s ${answer?.first?.code} ${answer?.second}" }
                    if (answer != null && SpeechPacks.sure(seconds, answer.second)) {
                        remember(answer.first)
                        if (answer.first != pass.language) next = answer.first
                    }
                    if (asked >= SpeechPacks.DETECT_AT_S.size) detect = false
                }
                val to = next
                if (to != null && to != pass.language) {
                    if (heardSamples > audio.size) kept = join(kept, pass.heard.text)
                    pass.drop()
                    pass = open(to, learned) ?: break
                    ime.mainHandler.post { showLanguage(gen, to) }
                    DecodeTrace.log { "  speech switch lang=${to.code}" }
                    if (heardSamples <= audio.size) {
                        var off = 0
                        while (off < heardSamples) {
                            val m = minOf(chunk.size, heardSamples - off)
                            System.arraycopy(audio, off, chunk, 0, m)
                            pass.push(chunk, m)
                            off += m
                        }
                    } else {
                        heardSamples = 0
                    }
                }

                val now = SystemClock.uptimeMillis()
                val latest = join(kept, pass.heard.text)
                if (latest != text) {
                    text = latest
                    changed = now
                    ime.mainHandler.post { write(gen, latest) }
                }
                if (now - changed > SILENCE_STOP_MS || now - started > MAX_MS) break
            }
        } catch (e: IllegalStateException) {
            DecodeTrace.log { "  speech recorder ${e.javaClass.simpleName}" }
        } finally {
            try {
                recorder.stop()
            } catch (e: IllegalStateException) {
                // Never started: nothing to stop.
            }
            recorder.release()
        }
        val final = join(kept, pass.finish())
        ime.mainHandler.post { finished(gen, final) }
        handler?.postDelayed(freeModels, IDLE_FREE_MS)
    }

    private fun join(a: String, b: String): String = when {
        a.isEmpty() -> b
        b.isEmpty() -> a
        else -> "$a $b"
    }

    /** A session in [language], its model loaded (the one before freed first), biased to the learned words. */
    private fun open(language: Language, learned: Boolean): Pass? {
        if (!loadModel(language)) return null
        val session = SpeechNative.sessionNew(models, language.code)
        if (session == 0L) return null
        if (learned) {
            val words = learnedWords(language)
            if (words.isNotEmpty()) SpeechNative.setContext(session, words.toByteArray(Charsets.UTF_8))
        }
        return Pass(language, session)
    }

    private fun loadModel(language: Language): Boolean {
        val stored = language.model.stored
        if (models != 0L && modelsFile == stored) return true
        if (models != 0L) SpeechNative.free(models)
        models = 0L
        modelsFile = null
        val big = SpeechNative.pinBigCores()
        val loaded = SpeechNative.load(
            SpeechFiles.file(ime, language.model.file).path, SpeechFiles.file(ime, SpeechPacks.DETECTOR).path,
        )
        if (loaded == 0L) return false
        SpeechNative.setThreads(loaded, if (big > 0) big else 1)
        models = loaded
        modelsFile = stored
        return true
    }

    private fun openLanguageId(): Boolean {
        if (lid != 0L) return true
        val big = SpeechNative.pinBigCores()
        lid = SpeechNative.lidLoad(
            SpeechFiles.file(ime, SpeechPacks.LANGUAGE_ID).path, SpeechFiles.file(ime, SpeechPacks.DETECTOR).path,
            if (big > 0) big else 1,
        )
        return lid != 0L
    }

    /** The learned words of [language]'s keyboard language, most used first; empty when it has none. */
    private fun learnedWords(language: Language): String = try {
        val rows = KineticaDb.get(ime).userWords().topN(language.base, SpeechContext.MAX_WORDS)
        SpeechContext.words(rows.map { it.word to it.display })
    } catch (e: RuntimeException) {
        ""
    }

    /** Detect automatically starts next time in the language tinylid was sure of, or the user picked. */
    private fun remember(language: Language) {
        PreferenceManager.getDefaultSharedPreferences(ime).edit()
            .putString(Prefs.SPEECH_LAST_LANGUAGE, language.code).apply()
    }

    private fun releaseModels() {
        if (models != 0L) SpeechNative.free(models)
        models = 0L
        modelsFile = null
        if (lid != 0L) SpeechNative.lidFree(lid)
        lid = 0L
    }

    private fun fail(gen: Int, reason: String) {
        DecodeTrace.log { "  speech failed" }
        ime.mainHandler.post {
            if (gen != writing) return@post
            listening = false
            live = -1
            writing = -1
            hideStrip()
            ime.commands.showSpacebarNotice(ime.getString(R.string.speech_error, reason))
        }
    }

    // ------------------------------------------------------------------ main thread

    /**
     * The recording's text so far, written over what it wrote before. The text before the cursor
     * must still be what it wrote; an editor that only changed its case (a search box) is followed.
     * When it is something else (the user typed or moved the cursor), the recording is cancelled
     * rather than writing into the wrong place. Cursor reports alone do not stop it: some fields
     * move the selection around their own suggestions while the text stays.
     */
    private fun write(gen: Int, heard: String) {
        if (gen != writing) return
        val text = SpeechText.written(lead, heard)
        if (written.isNotEmpty()) {
            val before = ime.ich.textBeforeCursor(written.length)?.toString()
            when (SpeechText.stillOurs(before, written)) {
                SpeechText.Check.SAME -> Unit
                SpeechText.Check.RECASED -> written = before.orEmpty()
                SpeechText.Check.GONE -> {
                    DecodeTrace.log { "  speech field changed under it" }
                    cancel()
                    return
                }
            }
        }
        val edit = TentativeEdit.between(written, text)
        if (!edit.writesNothing) {
            ime.ich.replaceBeforeCursor(edit.drop, edit.add)
            ime.expectAfter(edit.drop, edit.add.length)
            written = text
        }
    }

    private fun finished(gen: Int, heard: String) {
        if (gen != writing) return
        write(gen, heard)
        if (gen != writing) return
        writing = -1
        listening = false
        hideStrip()
        ime.autospace.inserted = false
        ime.autospace.fromTaps = false
        ime.updateAutoShift()
        DecodeTrace.log { "  speech done len=${written.length}" }
    }

    private fun showStrip(language: Language) {
        val container = ime.containerView ?: return
        val view = strip ?: ListeningStripView(ime).also { strip = it }
        view.theme = ime.suggestionBar?.theme ?: view.theme
        view.moving = (ime.keyboardView?.animatorScale ?: 1f) > 0f
        view.level = 0f
        current = language
        view.label = displayName(language)
        view.switches = choices.size > 1
        view.onStop = { stop() }
        view.onSwitch = { switchLanguage() }
        container.showListening(view)
    }

    private fun hideStrip() {
        strip?.let { ime.containerView?.hideListening(it) }
    }

    /** The strip's language key: the next language ready, heard again from the start. */
    private fun switchLanguage() {
        if (!listening) return
        val next = current?.let { SpeechPacks.other(it, choices) } ?: return
        askedLanguage = next
        current = next
        strip?.label = displayName(next)
        PreferenceManager.getDefaultSharedPreferences(ime).edit().putString(Prefs.SPEECH_LAST_LANGUAGE, next.code).apply()
    }

    /** tinylid moved the recording to [language]: the strip says so. */
    private fun showLanguage(gen: Int, language: Language) {
        if (gen != writing) return
        current = language
        strip?.label = displayName(language)
    }

    companion object {
        /** The settings screen of speech input: its languages and files. */
        const val SCREEN = "pref_group_speech"

        /** tinyasr hears 16 kHz mono. */
        const val RATE = 16_000

        /** No new word for this long ends the recording, so a forgotten one does not run on. */
        const val SILENCE_STOP_MS = 8_000L

        /** The longest one recording runs. */
        const val MAX_MS = 5 * 60_000L

        /** How much of a recording a switch of language hears again. */
        const val REPLAY_MS = 30_000L

        /** The recorder's own buffer, seconds: a model loads on a switch while it fills. */
        const val RECORDER_SECONDS = 8

        /** How long the models stay loaded after a recording, for the next one. */
        const val IDLE_FREE_MS = 2 * 60_000L

        fun microphoneGranted(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** The languages the user added, the files kept and the setting: the next recording's plan. */
        fun plan(context: Context): SpeechPacks.Plan? {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            return SpeechPacks.plan(
                prefs.getString(Prefs.SPEECH_LANGUAGE, SpeechPacks.AUTO),
                SpeechPacks.chosen(prefs.getStringSet(Prefs.SPEECH_LANGUAGES, null)),
                SpeechFiles.kept(context),
                SpeechFiles.has(context, SpeechPacks.LANGUAGE_ID),
                prefs.getString(Prefs.SPEECH_LAST_LANGUAGE, null),
            )
        }

        /** A language by the phone's own name for it: Hindi, Deutsch shown in German, and so on. */
        fun displayName(language: Language): String {
            val locale = Locale.forLanguageTag(language.base)
            val name = locale.getDisplayLanguage(Locale.getDefault())
            return if (name.isNullOrEmpty() || name == language.base) language.code else
                name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        }
    }
}
