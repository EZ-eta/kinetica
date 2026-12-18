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

import android.util.Log
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.ui.EmojiCatalog
import com.kinetica.keyboard.ui.EmojiForWord
import java.io.IOException
import java.util.concurrent.Executor

/**
 * The bar's emoji for a word ([EmojiForWord]), indexed off the main thread for the enabled
 * languages. Until the index is built the bar offers none, so a lift never waits for it.
 */
internal class BarEmoji(private val ime: KineticaIME, private val worker: Executor) {

    private class Built(val langs: List<String>, val index: Map<String, List<EmojiCatalog.Entry>>)

    @Volatile
    private var built: Built? = null

    // Main thread only: the set a build is running for, so a second request does not queue another.
    private var building: List<String>? = null

    /** Starts a build when the switch is on and the enabled languages changed since the last one. */
    fun prepare() {
        if (!ime.config.barEmoji) return
        val langs = ime.config.enabledLanguages
        if (built?.langs == langs || building == langs) return
        building = langs
        worker.execute {
            // Its own parse, every line kept: the font check runs on the main thread, at offer,
            // since the panes' Paint is not shared across threads.
            val entries = read("emoji/emoji.tsv") { EmojiCatalog.parse(it).entries }.orEmpty()
            val words = langs.map { lang -> read("emoji/kw_$lang.tsv") { EmojiCatalog.parseWords(it) }.orEmpty() }
            val stop = HashSet<String>()
            for (lang in langs) read("dictionaries/${lang}_wordlist.txt") { stop.addAll(EmojiForWord.stopWords(it)) }
            val index = EmojiForWord.build(entries, words, stop)
            ime.mainHandler.post {
                built = Built(langs, index)
                if (building == langs) building = null
                DecodeTrace.log { "  bar emoji index langs=${langs.joinToString(",")} words=${index.size}" }
            }
        }
    }

    /**
     * Up to [EmojiForWord.MAX] emoji for [word], in the set skin tone, or none: switch off, a field
     * that [offers] nothing, or the index not built yet.
     */
    fun offer(word: String?, offers: Boolean): List<String> {
        if (word.isNullOrEmpty() || !offers) return emptyList()
        prepare()
        val b = built ?: return emptyList()
        if (b.langs != ime.config.enabledLanguages) return emptyList()
        val assets = ime.views.emojiAssets
        return EmojiForWord.lookup(b.index, word, Int.MAX_VALUE).asSequence()
            .filter { assets.canDraw(it.ch) }
            .take(EmojiForWord.MAX)
            .map { assets.shown(it, ime.config.emojiTone) }
            .toList()
    }

    private fun <T> read(path: String, parse: (Sequence<String>) -> T): T? = try {
        ime.assets.open(path).bufferedReader().useLines(parse)
    } catch (e: IOException) {
        Log.w(TAG, "bar emoji asset unreadable: $path", e)
        null
    }

    private companion object {
        const val TAG = "BarEmoji"
    }
}
