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

import com.kinetica.keyboard.layout.LayoutMutations
import com.kinetica.keyboard.layout.SymbolRows
import com.kinetica.keyboard.settings.Prefs

/**
 * Whether the language preferences need writing at all.
 *
 * Beside [languageOnInputStart] and pure for the same reason: it is asked on every input
 * start, and the answer is no every time nothing has moved.
 */
internal fun languageSyncNeedsWrite(
    storedLanguage: String?,
    syncedLanguage: String?,
    language: String,
): Boolean = storedLanguage != language || syncedLanguage != language

/**
 * Choose the initial language without losing Settings edits made while the
 * service was absent. An existing preference also wins on the first sync;
 * once acknowledged, Android can select a different subtype on a cold start.
 *
 * [followSystem] off is the opt-out. Android gives the system locale's subtype to a user who never
 * forced one in its picker, so with stored and synced agreeing an English phone went back to
 * English at every cold start. Off, a stored choice always wins, and only a first run with
 * nothing stored takes the subtype.
 */
internal fun languageOnInputStart(
    storedLanguage: String?,
    syncedLanguage: String?,
    subtypeLanguage: String?,
    followSystem: Boolean = true,
): String {
    if (storedLanguage != null && storedLanguage != syncedLanguage) return storedLanguage
    if (!followSystem) return storedLanguage ?: subtypeLanguage ?: Prefs.DEFAULT_LANGUAGE
    return subtypeLanguage ?: storedLanguage ?: Prefs.DEFAULT_LANGUAGE
}

/**
 * The Kinetica language code an Android subtype locale names (`pt_PT`, `nb_NO`, `en`), or null.
 *
 * Norwegian needs folding: `method.xml` declares `nb_NO`, the correct Bokmal locale, while
 * the asset and [Prefs.ALL_LANGUAGES] use `no`. Unfolded, Norwegian falls out of the sync and
 * Android's picker stores a code with no dictionary behind it. Portugal is the one region with
 * its own list: `pt_PT` is `pt_pt`, every other Portuguese is the Brazilian `pt`.
 */
internal fun kineticaLanguageOf(locale: String?): String? {
    if (locale == null) return null
    val base = locale.substringBefore('_').substringBefore('-')
    val region = locale.drop(base.length + 1).substringBefore('_').substringBefore('-')
    return when {
        base == "pt" && region.equals("PT", ignoreCase = true) -> "pt_pt"
        base == "nb" || base == "nn" -> "no"
        // Android still names Hebrew by its legacy code.
        base == "iw" -> "he"
        else -> base
    }
}

/** The code the spacebar shows: `PT-PT` for `pt_pt`, so it never reads as the Brazilian `PT`. */
internal fun spacebarCode(language: String): String = language.replace('_', '-').uppercase()

/**
 * Which of the declared subtypes, by their [locales] in declaration order, belong to the
 * [languages] enabled here: the set Android should offer in its picker.
 */
internal fun subtypesFor(locales: List<String?>, languages: Collection<String>): List<Int> =
    locales.indices.filter { kineticaLanguageOf(locales[it]) in languages }

/**
 * What the active language does to the letter arrangement, and whether the value left in
 * the preference is this keyboard's or the user's.
 *
 * [arrangement] is null to leave the preference alone.
 */
internal data class ArrangementChange(val arrangement: String?, val autoApplied: Boolean)

/**
 * French is typed on AZERTY, its own layout file, so selecting the language moves the
 * arrangement setting to match.
 *
 * The setting is global while the file is per language: a value left behind by French would
 * show "AZERTY" in Settings beside a German QWERTZ board, since [AlphaLayouts.name] finds no
 * azerty_de.json and falls through. So the write is recorded and leaving French hands it back.
 * An arrangement the user chose is never touched: [autoApplied] marks this keyboard's write,
 * and a stale marker is dropped once the stored value is no longer the one written.
 *
 * QWERTY is the default, so a user who picked it reads as one who picked nothing (#70): with
 * [keep] on nothing is written and the marker goes, so what shows is the user's.
 */
internal fun arrangementOnLanguageChange(
    stored: String,
    autoApplied: Boolean,
    language: String,
    keep: Boolean,
): ArrangementChange {
    if (keep) return ArrangementChange(null, false)
    val azerty = LayoutMutations.ARRANGEMENT_AZERTY
    val plain = Prefs.DEFAULT_KEY_ARRANGEMENT
    if (language == "fr") {
        if (stored == plain) return ArrangementChange(azerty, true)
        return ArrangementChange(null, autoApplied && stored == azerty)
    }
    if (autoApplied && stored == azerty) return ArrangementChange(plain, false)
    return ArrangementChange(null, false)
}

/**
 * Whether a field opening should bring the number pad up: a number field, the setting on, and
 * not a restart. Off by default, since some type words into number fields and expand them.
 */
internal fun opensOnNumpad(restarting: Boolean, enabled: Boolean, numeric: Boolean): Boolean =
    enabled && !restarting && numeric

/**
 * Whether a field opening should bring the letters back. Not on a restart: an app restarting its
 * own field mid-edit keeps the page the user chose there.
 */
internal fun opensOnLetters(restarting: Boolean, enabled: Boolean, onLetters: Boolean): Boolean =
    enabled && !restarting && !onLetters

/**
 * Whether a field opening ends caps lock: the same switch as the letters page, so a new field
 * starts as the keyboard does (#60). A restart is the same field, and keeps the lock.
 */
internal fun endsCapsLockOnStart(restarting: Boolean, enabled: Boolean, capsLock: Boolean): Boolean =
    enabled && !restarting && capsLock

/**
 * Whether a space typed on [board] brings the letters back: the setting on and a symbol page
 * (#53). The number pad and the editing page stay, as numbers and moves run on past a space.
 */
internal fun lettersAfterSpace(enabled: Boolean, board: String?): Boolean =
    enabled && board in SymbolRows.PAGES
