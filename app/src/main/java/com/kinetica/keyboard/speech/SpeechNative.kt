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

/**
 * tinyasr through its JNI bridge (native/jni/kinetica_asr.c). Handles are the C pointers as
 * longs, 0 for none; every call accepts 0 and then does nothing. Strings come back as UTF-8
 * bytes. The calls block: make them on the speech thread only.
 */
object SpeechNative {

    /** Whether this APK carries the library: a build without cargo or the NDK has none. */
    val available: Boolean by lazy {
        try {
            System.loadLibrary("kinetica_asr")
            version() == SpeechPacks.LIBRARY_VERSION
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    /** The reason the last load or session on this thread failed. */
    fun error(): String = text(lastError())

    fun languageList(models: Long): List<String> = text(languages(models)).split(',').filter { it.isNotEmpty() }

    fun text(bytes: ByteArray?): String = bytes?.toString(Charsets.UTF_8).orEmpty()

    @JvmStatic external fun version(): Int

    @JvmStatic external fun lastError(): ByteArray?

    /** Pins the calling thread to the fastest cores and returns how many; 0 when unknown. */
    @JvmStatic external fun pinBigCores(): Int

    /** Loads an unpacked model and the speech detector from their paths; 0 on failure. */
    @JvmStatic external fun load(asrPath: String, vadPath: String): Long

    @JvmStatic external fun setThreads(models: Long, threads: Int)

    @JvmStatic external fun languages(models: Long): ByteArray?

    /** A live session in exactly one of the model's languages; 0 on failure. */
    @JvmStatic external fun sessionNew(models: Long, lang: String): Long

    /** Biases the session towards the rare words in [text], UTF-8; null or empty clears it. */
    @JvmStatic external fun setContext(session: Long, text: ByteArray?)

    /** Feeds the first [n] samples, 16 kHz mono in [-1, 1]; returns the JSON events. */
    @JvmStatic external fun push(session: Long, pcm: FloatArray, n: Int): ByteArray?

    /** Ends the recording; returns its last JSON events. */
    @JvmStatic external fun finish(session: Long): ByteArray?

    @JvmStatic external fun sessionFree(session: Long)

    @JvmStatic external fun free(models: Long)

    /** The language detector with the speech detector, on [threads] threads; 0 on failure. */
    @JvmStatic external fun lidLoad(lidPath: String, vadPath: String, threads: Int): Long

    /** Which of [candidates] (comma-separated) is spoken in the first [n] samples: "code p", or null. */
    @JvmStatic external fun lidDetect(lid: Long, pcm: FloatArray, n: Int, candidates: String): ByteArray?

    @JvmStatic external fun lidFree(lid: Long)
}
