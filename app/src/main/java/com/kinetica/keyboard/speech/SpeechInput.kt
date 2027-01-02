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
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.ime.KineticaIME
import com.kinetica.keyboard.ime.TentativeEdit
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.speech.SpeechPacks.Pack

/**
 * Speech input on this phone: with Settings > Voice input > Type what you say on, the voice key
 * records and tinyasr types what it hears, live, into the field. A second press, a long silence,
 * the field closing or the cursor moving away ends it.
 *
 * The recording and the recogniser run on one speech thread; the field is written on the main
 * thread, as the whole recording so far rewritten from where it changed (TentativeEdit), so a word
 * tinyasr corrects is corrected in place. Nothing is kept: the audio goes to tinyasr and is gone.
 * The loaded model (about 120 MB) stays for [IDLE_FREE_MS] after a recording, for the next one.
 */
class SpeechInput(private val ime: KineticaIME) {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    /**
     * The recording that may run: its generation, -1 for none. Set from the main thread; a
     * recording whose generation this no longer is ends, so a new one never runs beside it.
     */
    @Volatile private var live = -1

    /** Speech thread only: the loaded model and which pack it is. */
    private var models = 0L
    private var modelsPack: Pack? = null
    private val freeModels = Runnable { releaseModels() }

    /** Main thread: the recording whose text may still be written, and what it wrote so far. */
    private var generation = 0
    private var writing = -1
    private var written = ""
    private var lead = ""
    private var languageName = ""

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
        val prefs = PreferenceManager.getDefaultSharedPreferences(ime)
        val language = SpeechPacks.languagePack(prefs.getString(Prefs.SPEECH_LANGUAGE, null))
        val missing = SpeechPacks.missing(
            SpeechNative.available, SpeechFiles.installed(ime), language, microphoneGranted(ime),
        )
        if (missing == null) start(language)
        return missing
    }

    private fun start(language: Pack) {
        lead = SpeechText.lead(ime.ich.textBeforeCursor(1))
        written = ""
        generation++
        writing = generation
        listening = true
        live = generation
        languageName = ime.getString(if (language == Pack.HINDI) R.string.speech_language_hi else R.string.speech_language_en)
        showNotice(ime.getString(R.string.speech_listening, languageName))
        DecodeTrace.log { "  speech start lang=${language.code}" }
        val gen = generation
        speechHandler().post { record(language, gen) }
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
        ime.keyboardView?.spacebarNotice = null
        DecodeTrace.log { "  speech cancel" }
    }

    /** The service is going: the recording ends and the model is freed. */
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

    /** Records while [live] is [gen], until a long silence or [MAX_MS]; posts the text as it grows. */
    @SuppressLint("MissingPermission") // microphoneGranted is checked just before, here and in toggle.
    private fun record(language: Pack, gen: Int) {
        handler?.removeCallbacks(freeModels)
        val code = language.code ?: return
        if (!microphoneGranted(ime)) return fail(gen, ime.getString(R.string.speech_error_microphone))
        if (!loadModels(language)) return fail(gen, SpeechNative.error())
        val session = SpeechNative.sessionNew(models, code)
        if (session == 0L) return fail(gen, SpeechNative.error())
        val recorder = try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, RATE * 4),
            )
        } catch (e: RuntimeException) {
            null
        }
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            SpeechNative.sessionFree(session)
            return fail(gen, ime.getString(R.string.speech_error_microphone))
        }
        val heard = SpeechEvents()
        try {
            recorder.startRecording()
            val chunk = FloatArray(RATE / 10)
            val started = SystemClock.uptimeMillis()
            var changed = started
            while (live == gen) {
                val n = recorder.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (n < 0) break
                if (n == 0) continue
                val before = heard.text
                heard.apply(SpeechNative.text(SpeechNative.push(session, chunk, n)))
                val now = SystemClock.uptimeMillis()
                val text = heard.text
                if (text != before) {
                    changed = now
                    ime.mainHandler.post { write(gen, text) }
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
        heard.apply(SpeechNative.text(SpeechNative.finish(session)))
        SpeechNative.sessionFree(session)
        val text = heard.text
        ime.mainHandler.post { finished(gen, text) }
        handler?.postDelayed(freeModels, IDLE_FREE_MS)
    }

    private fun loadModels(language: Pack): Boolean {
        if (models != 0L && modelsPack == language) return true
        releaseModels()
        val big = SpeechNative.pinBigCores()
        val loaded = SpeechNative.load(
            SpeechFiles.file(ime, language).path, SpeechFiles.file(ime, Pack.DETECTOR).path,
        )
        if (loaded == 0L) return false
        SpeechNative.setThreads(loaded, if (big > 0) big else 1)
        models = loaded
        modelsPack = language
        return true
    }

    private fun releaseModels() {
        if (models != 0L) SpeechNative.free(models)
        models = 0L
        modelsPack = null
    }

    private fun fail(gen: Int, reason: String) {
        DecodeTrace.log { "  speech failed" }
        ime.mainHandler.post {
            if (gen != writing) return@post
            listening = false
            live = -1
            writing = -1
            showNotice(ime.getString(R.string.speech_error, reason))
        }
    }

    // ------------------------------------------------------------------ main thread

    /**
     * The recording's text so far, written over what it wrote before. The cursor must still stand
     * right after that text; when it does not (the user typed or moved), the recording is cancelled
     * rather than writing into the wrong place.
     */
    private fun write(gen: Int, heard: String) {
        if (gen != writing) return
        val text = SpeechText.written(lead, heard)
        if (written.isNotEmpty() && ime.ich.textBeforeCursor(written.length)?.toString() != written) {
            cancel()
            return
        }
        val edit = TentativeEdit.between(written, text)
        if (!edit.writesNothing) {
            ime.ich.replaceBeforeCursor(edit.drop, edit.add)
            ime.expectAfter(edit.drop, edit.add.length)
            written = text
        }
        if (listening) showNotice(ime.getString(R.string.speech_listening, languageName))
    }

    private fun finished(gen: Int, heard: String) {
        if (gen != writing) return
        write(gen, heard)
        if (gen != writing) return
        writing = -1
        listening = false
        ime.keyboardView?.spacebarNotice = null
        ime.autospace.inserted = false
        ime.autospace.fromTaps = false
        ime.updateAutoShift()
        DecodeTrace.log { "  speech done len=${written.length}" }
    }

    private fun showNotice(text: String) {
        ime.keyboardView?.spacebarNotice = text
    }

    companion object {
        /** tinyasr hears 16 kHz mono. */
        const val RATE = 16_000

        /** No new word for this long ends the recording, so a forgotten one does not run on. */
        const val SILENCE_STOP_MS = 8_000L

        /** The longest one recording runs. */
        const val MAX_MS = 5 * 60_000L

        /** How long the model stays loaded after a recording, for the next one. */
        const val IDLE_FREE_MS = 2 * 60_000L

        fun microphoneGranted(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}
