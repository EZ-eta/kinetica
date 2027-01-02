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
 * The files speech input runs on. tinyasr's models are not in the APK and the app has no network
 * permission, so the user downloads each file in a browser and picks it (SpeechFiles). A speech
 * model serves a group of languages; the speech detector (Silero VAD) is needed with any of them.
 * The models come gzipped; a file picked already unpacked is taken as it is.
 */
object SpeechPacks {

    /** tinyasr_version() of the library in native/tinyasr: it reads the models of this version. */
    const val LIBRARY_VERSION = 10

    /** Where the models are listed (tinyasr's models.json), for the download page row. */
    const val PAGE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/tree/main/models"

    private const val FILE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"

    /** One downloadable file. [code] is the language passed to tinyasr; null for the detector. */
    enum class Pack(val stored: String, val download: String, val code: String?, val sizeMb: Int) {
        DETECTOR("silero_vad.onnx", "silero_vad.onnx.gz", null, 2),
        ENGLISH("en-ru-uk.tzf", "en-ru-uk.tzf.gz", "en", 33),
        HINDI("hi-mr-ur.tzf", "hi-mr-ur.tzf.gz", "hi", 32),
        ;

        /** The direct link: the browser downloads the file. */
        val url: String get() = FILE_URL + download
    }

    /** The speech models, in the order the language setting lists them. */
    val LANGUAGES = listOf(Pack.ENGLISH, Pack.HINDI)

    /** The stored value of the language setting: the language code, English when unset. */
    fun languagePack(stored: String?): Pack = LANGUAGES.firstOrNull { it.code == stored } ?: Pack.ENGLISH

    /** Why the voice key cannot listen yet, or null when it can. The first missing piece is named. */
    enum class Missing { LIBRARY, DETECTOR, MODEL, MICROPHONE }

    fun missing(library: Boolean, installed: Set<Pack>, language: Pack, microphone: Boolean): Missing? = when {
        !library -> Missing.LIBRARY
        Pack.DETECTOR !in installed -> Missing.DETECTOR
        language !in installed -> Missing.MODEL
        !microphone -> Missing.MICROPHONE
        else -> null
    }

    /** A gzip stream starts with these two bytes. */
    fun isGzip(head: ByteArray): Boolean =
        head.size >= 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()

    /**
     * Whether the first bytes of an unpacked file are [pack]'s kind: a tinyasr model starts with
     * `TZF` and its format digit; the detector is an ONNX model, a protobuf whose first field is
     * ir_version (tag 0x08). A wrong file picked is refused before it is kept.
     */
    fun looksLike(pack: Pack, head: ByteArray): Boolean = when (pack) {
        Pack.DETECTOR -> head.isNotEmpty() && head[0] == 0x08.toByte()
        else -> head.size >= 4 && head[0] == 'T'.code.toByte() && head[1] == 'Z'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] in '1'.code.toByte()..'9'.code.toByte()
    }
}
