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

package com.kinetica.keyboard.settings

import com.kinetica.keyboard.data.Expansion
import com.kinetica.keyboard.engine.AccentFolder
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.keys.KeyCombo

/**
 * Ordering, filtering and validation for the expansion list.
 *
 * Pure so the rules are testable; the screen around it is Android-only. Modelled on
 * [PersonalWordRows], not [ChordRows], because the list can reach hundreds or thousands of rows.
 */
object ExpansionRows {

    /**
     * Alphabetical by trigger, unlike the personal-dictionary list beside it.
     *
     * That list sorts by influence because the row being hunted is the one distorting the
     * ranking. Here nothing competes, so the user only needs to find the row they wrote, and the
     * alphabet does that. Case is ignored so `Today` and `today` sit together.
     */
    fun sortedForDisplay(rows: List<Expansion>): List<Expansion> =
        rows.sortedWith(compareBy({ it.trigger.lowercase() }, { it.trigger }, { it.position }))

    /**
     * Rows whose trigger or target contains [query], in the order [rows] already has.
     *
     * Folded through [AccentFolder] like the personal list's filter, so a search agrees with the
     * keyboard about what a letter is. The target is searched as well as the trigger: a user
     * hunting an expansion usually remembers what it produces, not the shorthand they chose.
     */
    fun filtered(rows: List<Expansion>, query: String): List<Expansion> {
        val q = AccentFolder.foldText(query.trim().lowercase())
        if (q.isEmpty()) return rows
        return rows.filter {
            AccentFolder.foldText(it.trigger.lowercase()).contains(q) ||
                AccentFolder.foldText(it.target.lowercase()).contains(q)
        }
    }

    /**
     * Why a trigger cannot be saved, in the order the editor reports them.
     *
     * Whitespace is the boundary the cursor walk uses, so a trigger containing any would be
     * unreachable: no typing puts it at the cursor as one token. Blank is refused for the same
     * reason, and the length bound matches the walk's own.
     */
    enum class TriggerProblem { BLANK, SPACES, TOO_LONG }

    /**
     * What is wrong with [raw] once [savedTrigger] has trimmed it, or null if it can be saved.
     *
     * Spaces come before length: removing them may be all a long trigger needs.
     */
    fun triggerProblem(raw: String, maxLen: Int): TriggerProblem? {
        val t = savedTrigger(raw)
        return when {
            t.isEmpty() -> TriggerProblem.BLANK
            t.any { it.isWhitespace() } -> TriggerProblem.SPACES
            t.length > maxLen -> TriggerProblem.TOO_LONG
            else -> null
        }
    }

    /**
     * A trigger as it is saved: whitespace at either end trimmed.
     *
     * The usual trailing space is another keyboard's automatic one after the word (#19), and
     * trimming it surprises no one. A space inside is refused with an error instead: removed
     * silently, it made a trigger the user did not type.
     */
    fun savedTrigger(raw: String): String = raw.trim()

    /**
     * The trigger a new expansion starts from: [text] when it would save as one, so a filter that
     * found nothing, or a missed expand, becomes the trigger; else null, a blank field.
     */
    fun addPrefill(text: String, maxLen: Int): String? =
        savedTrigger(text).takeIf { triggerProblem(it, maxLen) == null }

    /** The editor's remove-spaces button: every whitespace character removed, nothing saved. */
    fun cleanTrigger(raw: String): String = raw.filterNot { it.isWhitespace() }

    /**
     * One line of a row, with the target's newlines shown as a symbol: a five-line block laid
     * out as itself would push every other row off the screen.
     */
    fun preview(target: String, maxChars: Int): String {
        val flat = target.replace("\n", " ⏎ ").replace("\r", "")
        return if (flat.length <= maxChars) flat else flat.take(maxChars - 1) + "…"
    }

    /**
     * What a row shows for [target]: a combination or an action by its name, text by its
     * [preview], never the stored `action:paste` string.
     */
    fun shown(target: String, maxChars: Int, labelOf: (EditorAction) -> String): String {
        KeyCombo.parse(target)?.let { return it.label() }
        val action = EditorAction.of(target) ?: return preview(target, maxChars)
        return labelOf(action)
    }

    /** [trigger]'s targets in position order. */
    fun targetsOf(rows: List<Expansion>, trigger: String): List<String> =
        rows.filter { it.trigger == trigger }.sortedBy { it.position }.map { it.target }

    /**
     * The target lists a save writes, by trigger (#19). A new row on a trigger that
     * already has targets adds one at the end, so a trigger can hold several; an edit replaces
     * its own position; an edit to another trigger moves that one target there.
     */
    fun afterSave(rows: List<Expansion>, existing: Expansion?, trigger: String, target: String): Map<String, List<String>> {
        if (existing == null) {
            val list = targetsOf(rows, trigger)
            return mapOf(trigger to if (target in list) list else list + target)
        }
        val own = rows.filter { it.trigger == existing.trigger }.sortedBy { it.position }
        if (existing.trigger == trigger) {
            return mapOf(trigger to own.map { if (it.position == existing.position) target else it.target })
        }
        val left = own.filter { it.position != existing.position }.map { it.target }
        val moved = targetsOf(rows, trigger).let { if (target in it) it else it + target }
        return mapOf(existing.trigger to left, trigger to moved)
    }

    /** What [row]'s trigger keeps when that one row is deleted; empty deletes the trigger. */
    fun afterDelete(rows: List<Expansion>, row: Expansion): List<String> =
        rows.filter { it.trigger == row.trigger && it.position != row.position }.sortedBy { it.position }.map { it.target }

    /**
     * [labels] made distinct for the bar, a repeat marked with its place, so a tap names one
     * target even when two previews read the same (two signatures cut at the same letter).
     */
    fun distinctLabels(labels: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return labels.map { l ->
            val n = (seen[l] ?: 0) + 1
            seen[l] = n
            if (n == 1) l else "$l ($n)"
        }
    }
}
