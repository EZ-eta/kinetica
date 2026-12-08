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

import com.kinetica.keyboard.R
import com.kinetica.keyboard.keys.EdgeSwipeBindings
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.keys.KeyCombo

/** What a shortcut does, as an editor's dropdown offers it. */
sealed class ShortcutKind {
    /** Types the field's text. */
    object Text : ShortcutKind()

    /** Presses the key typed in the field with Ctrl, Alt or Shift held, any of them. */
    object Combo : ShortcutKind()

    /** Opens the emoji picker; edge swipes only. */
    object Emoji : ShortcutKind()

    /**
     * Presses Tab with Shift held: back a field, or a list item outdented. A [Combo] offered on its
     * own, beside Tab, since it is the one most bindings want.
     */
    object ShiftTab : ShortcutKind()

    data class Action(val action: EditorAction) : ShortcutKind()
}

/**
 * The dropdown of the chord, edge-swipe (spacebar swipes too), expansion and editing page editors,
 * in one place so all of them offer the same kinds, key combinations included.
 */
object ShortcutKinds {

    /** The actions [keep] lets through, Shift+Tab beside Tab's own. */
    private fun actions(keep: (EditorAction) -> Boolean = { true }): List<ShortcutKind> =
        EditorAction.entries.filter(keep).flatMap {
            if (it == EditorAction.TAB) listOf(ShortcutKind.Action(it), ShortcutKind.ShiftTab) else listOf(ShortcutKind.Action(it))
        }

    val chords: List<ShortcutKind> = listOf(ShortcutKind.Text, ShortcutKind.Combo) + actions()

    val edgeSwipes: List<ShortcutKind> =
        listOf(ShortcutKind.Text, ShortcutKind.Combo, ShortcutKind.Emoji) + actions()

    val expansions: List<ShortcutKind> = listOf(ShortcutKind.Text, ShortcutKind.Combo) +
        actions { it !in EditorAction.NOT_EXPANSION_TARGETS }

    /** An editing page key's: no emoji picker, and not the page's own action, which would only close it. */
    val editPage: List<ShortcutKind> = listOf(ShortcutKind.Text, ShortcutKind.Combo) +
        actions { it != EditorAction.EDIT_PAGE }

    /** What [ShortcutKind.ShiftTab] stores. */
    val SHIFT_TAB: String = KeyCombo(ctrl = false, shift = true, alt = false, key = "tab").encode()

    /** Whether [kind] reads the editor's text field. */
    fun usesField(kind: ShortcutKind): Boolean = kind == ShortcutKind.Text || kind == ShortcutKind.Combo

    /** The stored output for [kind] with the field's [text], or null when the field makes none. */
    fun encode(kind: ShortcutKind, text: String): String? = when (kind) {
        ShortcutKind.Text -> text.takeIf { it.isNotEmpty() }
        ShortcutKind.Combo -> KeyCombo.typed(text)?.encode()
        ShortcutKind.Emoji -> EdgeSwipeBindings.ACTION_EMOJI
        ShortcutKind.ShiftTab -> SHIFT_TAB
        is ShortcutKind.Action -> kind.action.output
    }

    /** The kind and field text an editor shows for a stored [output]; null is a new shortcut. */
    fun decode(output: String?): Pair<ShortcutKind, String> {
        if (output == null) return ShortcutKind.Text to ""
        if (output == SHIFT_TAB) return ShortcutKind.ShiftTab to ""
        KeyCombo.parse(output)?.let { return ShortcutKind.Combo to KeyCombo.typedOf(it) }
        if (output == EdgeSwipeBindings.ACTION_EMOJI) return ShortcutKind.Emoji to ""
        EditorAction.of(output)?.let { return ShortcutKind.Action(it) to "" }
        return ShortcutKind.Text to output
    }

    /**
     * The place in [kinds] an editor opens on for a stored [output], and its field's text. A kind
     * the list lacks never opens on Text, whose save would overwrite the binding: a combination
     * opens as [ShortcutKind.Combo] with its name typed, anything else as its text.
     */
    fun decodeIn(kinds: List<ShortcutKind>, output: String?): Pair<Int, String> {
        val (kind, field) = decode(output)
        kinds.indexOf(kind).takeIf { it >= 0 }?.let { return it to field }
        val combo = output?.let { KeyCombo.parse(it) }
        if (combo != null && ShortcutKind.Combo in kinds) return kinds.indexOf(ShortcutKind.Combo) to KeyCombo.typedOf(combo)
        return kinds.indexOf(ShortcutKind.Text).coerceAtLeast(0) to output.orEmpty()
    }

    /** The name the dropdown shows for [kind]. */
    fun labelRes(kind: ShortcutKind): Int = when (kind) {
        ShortcutKind.Text -> R.string.chord_kind_text
        ShortcutKind.Combo -> R.string.chord_kind_combo
        ShortcutKind.Emoji -> R.string.edge_swipe_action_emoji
        ShortcutKind.ShiftTab -> R.string.chord_kind_shift_tab
        is ShortcutKind.Action -> ActionLabels.labelRes(kind.action)
    }

    /** The field's hint for [kind]: text to type, or the combination to press. */
    fun hintRes(kind: ShortcutKind, textHint: Int): Int =
        if (kind == ShortcutKind.Combo) R.string.combo_key_hint else textHint
}
