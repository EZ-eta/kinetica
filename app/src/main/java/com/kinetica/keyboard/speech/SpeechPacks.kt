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
 * model serves a group of languages; the speech detector (Silero VAD) is needed with any of them,
 * and the language detector (tinylid) lets a recording find its language among those chosen.
 * The files come gzipped; one picked already unpacked is taken as it is.
 */
object SpeechPacks {

    /** tinyasr_version() of the library in native/tinyasr: it reads the models of this version. */
    const val LIBRARY_VERSION = 10

    /** Where the files are listed, for the download page row. */
    const val PAGE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/tree/main/models"

    private const val FILE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"

    /** One downloadable file, kept unpacked as [stored]. */
    data class File(val stored: String, val sizeMb: Int) {
        val download: String get() = "$stored.gz"

        /** The direct link: the browser downloads the file. */
        val url: String get() = FILE_URL + download
    }

    /** A speech model: its file and the language codes it recognises, as tinyasr names them. */
    data class Model(val stored: String, val sizeMb: Int, val codes: List<String>) {
        val file: File get() = File(stored, sizeMb)
    }

    /** The speech detector, needed with every model. */
    val DETECTOR = File("silero_vad.onnx", 2)

    /** The language detector, for Detect automatically. */
    val LANGUAGE_ID = File("tinylid.bin", 4)

    /**
     * Every model of tinyasr's models.json at library version 10, in its order. A code is served
     * by the first model that lists it (en-es-it-pt lists es, it and pt; English is en-ru-uk's).
     */
    val MODELS = listOf(
        Model("en-ru-uk.tzf", 32, listOf("en", "ru", "uk")),
        Model("en-es-it-pt.tzf", 31, listOf("es", "it", "pt")),
        Model("fr-de.tzf", 31, listOf("fr", "de")),
        Model("pl-cs-sk.tzf", 30, listOf("pl", "cs", "sk")),
        Model("nl-sv-no-da-is-af.tzf", 37, listOf("nl", "sv", "no-Bokmål", "no-Nynorsk", "da", "is", "af")),
        Model("ro-sq.tzf", 35, listOf("ro", "sq")),
        Model("hu-fi-et.tzf", 36, listOf("hu", "fi", "et")),
        Model("el.tzf", 34, listOf("el")),
        Model("bg-sr-hr-bs-sl-mk.tzf", 35, listOf("bg", "sr", "sr-Latn", "hr", "bs", "sl", "mk")),
        Model("be.tzf", 35, listOf("be")),
        Model("lt-lv.tzf", 35, listOf("lt", "lv")),
        Model("hi-mr-ur.tzf", 30, listOf("hi", "hi-Deva", "mr", "mr-Deva", "ur")),
        Model("bn.tzf", 34, listOf("bn")),
        Model("gu-bn-pa-si-or-as.tzf", 37, listOf("gu", "pa", "si", "or", "as")),
        Model("ta-te-kn-ml.tzf", 37, listOf("ta", "te", "kn", "ml")),
        Model("zh.tzf", 36, listOf("zh-Hans", "zh-Hant")),
        Model("ja.tzf", 37, listOf("ja", "ja-Hira", "ja-Kana")),
        Model("yue.tzf", 38, listOf("yue")),
        Model("ko.tzf", 36, listOf("ko")),
        Model("ar.tzf", 30, listOf("ar", "ar-EG", "ar-Levantine", "ar-Gulf", "ar-IQ", "ar-MA", "ar-DZ", "ar-TN", "ar-LY", "ar-SD", "ar-YE", "ar-MR")),
        Model("fa.tzf", 34, listOf("fa")),
        Model("am.tzf", 35, listOf("am")),
        Model("ku.tzf", 35, listOf("ku-Kurmanji", "ku-Sorani")),
        Model("he.tzf", 36, listOf("he")),
        Model("id-ms.tzf", 30, listOf("id", "ms")),
        Model("vi.tzf", 35, listOf("vi")),
        Model("th-lo.tzf", 35, listOf("th", "lo")),
        Model("my.tzf", 34, listOf("my")),
        Model("en-km.tzf", 29, listOf("km")),
        Model("tr-az.tzf", 30, listOf("tr", "az")),
        Model("uz.tzf", 33, listOf("uz-Latn", "uz-Latin-Russian", "uz-Cyrl")),
        Model("kk-ky.tzf", 36, listOf("kk", "ky")),
        Model("tg.tzf", 35, listOf("tg")),
        Model("tk.tzf", 35, listOf("tk")),
        Model("mn.tzf", 35, listOf("mn")),
        Model("tt-ba.tzf", 36, listOf("tt", "ba")),
        Model("ka-hy.tzf", 35, listOf("ka", "hy")),
    )

    /** One language the user can add: tinyasr's code and the model that recognises it. */
    data class Language(val code: String, val model: Model) {
        /** The part before the script or variant: what names it and what the learned words are filed under. */
        val base: String get() = code.substringBefore('-')
    }

    /**
     * One language per base, its first code (the default variant, tinyasr's INTEGRATION.md): the
     * list Add a language offers. uz-Latn, not uz-Cyrl; zh-Hans, not zh-Hant.
     */
    val LANGUAGES: List<Language> = run {
        val seen = HashSet<String>()
        MODELS.flatMap { m -> m.codes.map { Language(it, m) } }.filter { seen.add(it.base) }
    }

    fun language(code: String?): Language? = LANGUAGES.firstOrNull { it.code.equals(code, ignoreCase = true) }

    /** Chosen when the user has chosen none: English. */
    const val DEFAULT_LANGUAGE = "en"

    /** The languages chosen, read from the stored codes, in the catalogue's order; English when none. */
    fun chosen(stored: Set<String>?): List<Language> {
        val codes = stored?.takeIf { it.isNotEmpty() } ?: setOf(DEFAULT_LANGUAGE)
        return LANGUAGES.filter { l -> codes.any { it.equals(l.code, ignoreCase = true) } }
    }

    /** The language setting's value that leaves the choice to tinylid, among the languages ready. */
    const val AUTO = "auto"

    /**
     * How one recording runs: the language it starts in, the ones the strip's language key
     * switches between, and whether tinylid may switch by itself.
     */
    data class Plan(val start: Language, val choices: List<Language>, val detect: Boolean)

    /**
     * The recording's plan among the [chosen] languages whose model is [kept], or null when none
     * is ready. A fixed [choice] starts in it; [AUTO] starts in the [last] one used, and detects
     * only with two languages ready and the language detector kept.
     */
    fun plan(choice: String?, chosen: List<Language>, kept: Set<String>, languageId: Boolean, last: String?): Plan? {
        val ready = chosen.filter { it.model.stored in kept }
        if (ready.isEmpty()) return null
        if (choice != null && choice != AUTO) {
            val fixed = ready.firstOrNull { it.code.equals(choice, ignoreCase = true) } ?: return null
            return Plan(fixed, ready, detect = false)
        }
        val start = ready.firstOrNull { it.code.equals(last, ignoreCase = true) } ?: ready.first()
        return Plan(start, ready, detect = ready.size > 1 && languageId)
    }

    /** The language the strip's language key switches to from [current]: the next ready one. */
    fun other(current: Language, choices: List<Language>): Language? =
        choices.getOrNull((choices.indexOf(current) + 1) % choices.size)?.takeIf { it != current }

    /** Why the voice key cannot listen yet, or null when it can. The first missing piece is named. */
    enum class Missing { LIBRARY, DETECTOR, MODEL, MICROPHONE }

    fun missing(library: Boolean, detector: Boolean, plan: Plan?, microphone: Boolean): Missing? = when {
        !library -> Missing.LIBRARY
        !detector -> Missing.DETECTOR
        plan == null -> Missing.MODEL
        !microphone -> Missing.MICROPHONE
        else -> null
    }

    /** Seconds of audio at which tinylid is asked again: later answers are better. */
    val DETECT_AT_S = listOf(1, 2, 5, 10, 20)

    /**
     * Whether tinylid's answer after [seconds] of audio is sure enough to switch on: the less it
     * heard, the surer it must be (tinyasr's own web demo: 0.85 at 1 s, 0.75 at 2 s, 0.6 from 5 s).
     */
    fun sure(seconds: Int, p: Double): Boolean = when {
        seconds < 1 -> false
        seconds < 2 -> p >= 0.85
        seconds < 5 -> p >= 0.75
        else -> p >= 0.6
    }

    /** tinylid's candidates: one code per language, Kurdish as plain ku, which tinylid tells apart itself. */
    fun candidates(choices: List<Language>): String =
        choices.joinToString(",") { if (it.base == "ku") "ku" else it.code }

    /** tinylid's answer, "code p", read against [choices]; null when it heard no speech. */
    fun detected(answer: String?, choices: List<Language>): Pair<Language, Double>? {
        val parts = answer?.trim()?.split(' ') ?: return null
        if (parts.size != 2) return null
        val code = parts[0]
        val language = choices.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: choices.firstOrNull { it.base.equals(code.substringBefore('-'), ignoreCase = true) }
            ?: return null
        val p = parts[1].toDoubleOrNull() ?: return null
        return language to p
    }

    /** A gzip stream starts with these two bytes. */
    fun isGzip(head: ByteArray): Boolean =
        head.size >= 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()

    /** What a file is, by its first bytes. */
    enum class Kind { MODEL, DETECTOR, LANGUAGE_ID }

    fun kind(file: File): Kind = when (file) {
        DETECTOR -> Kind.DETECTOR
        LANGUAGE_ID -> Kind.LANGUAGE_ID
        else -> Kind.MODEL
    }

    /**
     * Whether the first bytes of an unpacked file are [kind]: a tinyasr model starts with `TZF` and
     * its format digit, the language detector with `TLID`; the speech detector is an ONNX model, a
     * protobuf whose first field is ir_version (tag 0x08). A wrong file picked is refused before it
     * is kept.
     */
    fun looksLike(kind: Kind, head: ByteArray): Boolean = when (kind) {
        Kind.DETECTOR -> head.isNotEmpty() && head[0] == 0x08.toByte()
        Kind.LANGUAGE_ID -> head.size >= 4 && String(head, 0, 4, Charsets.US_ASCII) == "TLID"
        Kind.MODEL -> head.size >= 4 && head[0] == 'T'.code.toByte() && head[1] == 'Z'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] in '1'.code.toByte()..'9'.code.toByte()
    }
}
