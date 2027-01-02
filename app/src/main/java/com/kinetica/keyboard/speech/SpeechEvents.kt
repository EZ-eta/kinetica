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
 * What tinyasr has heard so far in one recording, built from the JSON events its live session
 * returns (tinyasr.h): `commit` appends final words, `partial` replaces the words not final yet,
 * `replace` replaces every final word, `eou` says whether a sentence ended at a pause.
 *
 * Pure: the IME writes [text] into the field and rewrites only what changed (TentativeEdit).
 */
class SpeechEvents {

    /** One recognised word. [join]: no space before it. */
    data class Word(val text: String, val join: Boolean = false)

    private val committed = ArrayList<Word>()
    private var open: List<Word> = emptyList()

    /** The probability, at the last pause, that the sentence ended there; -1 before any pause. */
    var endOfTurn: Double = -1.0
        private set

    /** Reads one array of events. A malformed one changes nothing and returns false. */
    fun apply(json: String?): Boolean {
        if (json.isNullOrEmpty()) return true
        val events = try {
            Json(json).parse() as? List<*>
        } catch (e: IllegalArgumentException) {
            null
        } ?: return false
        for (e in events) {
            val event = e as? Map<*, *> ?: continue
            when (event["type"]) {
                "commit" -> {
                    committed += words(event["words"])
                    open = emptyList()
                }
                "replace" -> {
                    committed.clear()
                    committed += words(event["words"])
                    open = emptyList()
                }
                "partial" -> open = words(event["open"]) + words(event["tail"])
                "eou" -> endOfTurn = (event["p"] as? Double) ?: endOfTurn
            }
        }
        return true
    }

    /** The final words, then the ones still open, spaced as tinyasr asks. */
    val text: String get() = join(committed + open)

    /** Whether anything was heard. */
    val isEmpty: Boolean get() = committed.isEmpty() && open.isEmpty()

    private fun words(value: Any?): List<Word> = (value as? List<*>).orEmpty().mapNotNull { w ->
        val word = w as? Map<*, *> ?: return@mapNotNull null
        val text = word["text"] as? String ?: return@mapNotNull null
        Word(text, word["join"] == true)
    }

    companion object {
        /**
         * Words with a space between them unless the later one joins. A line break tinyasr writes
         * as a word of its own joins on both sides.
         */
        fun join(words: List<Word>): String {
            val out = StringBuilder()
            var previous: Word? = null
            for (w in words) {
                if (w.text.isEmpty()) continue
                val breaksLine = w.text.startsWith("\n")
                val afterBreak = previous?.text?.endsWith("\n") == true
                if (out.isNotEmpty() && !w.join && !breaksLine && !afterBreak) out.append(' ')
                out.append(w.text)
                previous = w
            }
            return out.toString()
        }
    }
}

/**
 * The little JSON tinyasr's events use: objects, arrays, strings, numbers (as Double), true,
 * false, null. android.jar's org.json is a stub under the JVM tests, so this reads it itself.
 */
internal class Json(private val s: String) {
    private var i = 0

    fun parse(): Any? {
        val v = value()
        space()
        require(i == s.length) { "trailing text at $i" }
        return v
    }

    private fun value(): Any? {
        space()
        require(i < s.length) { "unexpected end" }
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> word("true", true)
            'f' -> word("false", false)
            'n' -> word("null", null)
            else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("bad value at $i")
        }
    }

    private fun obj(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        i++
        space()
        if (peek('}')) return out.also { i++ }
        while (true) {
            space()
            require(peek('"')) { "key expected at $i" }
            val key = str()
            space()
            require(peek(':')) { "colon expected at $i" }
            i++
            out[key] = value()
            space()
            if (peek(',')) { i++; continue }
            require(peek('}')) { "end of object expected at $i" }
            i++
            return out
        }
    }

    private fun arr(): List<Any?> {
        val out = ArrayList<Any?>()
        i++
        space()
        if (peek(']')) return out.also { i++ }
        while (true) {
            out += value()
            space()
            if (peek(',')) { i++; continue }
            require(peek(']')) { "end of array expected at $i" }
            i++
            return out
        }
    }

    private fun str(): String {
        val out = StringBuilder()
        i++
        while (true) {
            require(i < s.length) { "unterminated string" }
            val c = s[i++]
            when (c) {
                '"' -> return out.toString()
                '\\' -> {
                    require(i < s.length) { "unterminated escape" }
                    when (val e = s[i++]) {
                        '"', '\\', '/' -> out.append(e)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            require(i + 4 <= s.length) { "short unicode escape" }
                            out.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> throw IllegalArgumentException("bad escape at $i")
                    }
                }
                else -> out.append(c)
            }
        }
    }

    private fun num(): Double {
        val start = i
        if (peek('-')) i++
        while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
        return s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException("bad number at $start")
    }

    private fun word(w: String, v: Any?): Any? {
        require(s.startsWith(w, i)) { "bad literal at $i" }
        i += w.length
        return v
    }

    private fun peek(c: Char) = i < s.length && s[i] == c

    private fun space() {
        while (i < s.length && s[i].isWhitespace()) i++
    }
}
