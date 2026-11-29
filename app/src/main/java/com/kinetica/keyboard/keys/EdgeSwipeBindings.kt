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

package com.kinetica.keyboard.keys

import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.SymbolRows
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One user-configurable edge-swipe shortcut: key + direction -> action. */
data class EdgeSwipeBinding(
    val keyId: String,
    val direction: Direction,
    /** Text to insert, an action or combination, or [EdgeSwipeBindings.ACTION_EMOJI] for the picker. */
    val output: String,
) {
    enum class Direction { UP, DOWN, LEFT, RIGHT }
}

/**
 * The active edge-swipe binding set, persisted as one JSON preference and
 * consulted by [EdgeSwipeDetector] at pointer lift. Bindings are keyed on the
 * layout key id, which is stable across languages and layout modes.
 */
class EdgeSwipeBindings(
    val bindings: List<EdgeSwipeBinding>,
    /** Keys whose up binding is a letter's own corner hint, not one the user set. */
    private val implicitUpKeys: Set<String> = emptySet(),
) {

    private val byKeyAndDir = HashMap<String, String>(bindings.size * 2)

    init {
        for (b in bindings) {
            byKeyAndDir["${b.keyId}/${b.direction}"] = b.output
        }
    }

    fun outputFor(keyId: String, direction: EdgeSwipeBinding.Direction): String? =
        byKeyAndDir["$keyId/$direction"]

    /**
     * By the key's id first, so every stored binding keeps working; then by the character it
     * types, which is what a typed trigger names. So `1` fires on the symbols page, the number
     * pad and the number row alike, and `,` on the comma key.
     */
    fun outputFor(key: Key, direction: EdgeSwipeBinding.Direction): String? =
        outputFor(key.id, direction) ?: key.chordChar?.let { outputFor(it.toString(), direction) }

    /**
     * Whether [key]'s up binding is the implicit corner hint. A binding the user set stays
     * theirs even with the same output, so a guard that yields to a word never takes it.
     */
    fun isImplicitUp(key: Key): Boolean = key.id in implicitUpKeys

    fun serialize(): String {
        val arr = JSONArray()
        for (b in bindings) {
            arr.put(
                JSONObject()
                    .put("key", b.keyId)
                    .put("dir", b.direction.name)
                    .put("out", b.output),
            )
        }
        return arr.toString()
    }

    companion object {
        /** Reserved output value: opens the emoji picker. */
        const val ACTION_EMOJI = "emoji"

        // Letter rows are the letters' own highest and lowest y, not fixed bands: the numbers row
        // moves them to 0.2 and 0.6, where fixed bands gave the home row the down-flicks and the
        // top row none. The tolerance absorbs layout rounding, far below a row's 0.2.
        private const val SAME_ROW_Y = 0.01f

        /**
         * Which built-in gesture a binding on [keyId] in [direction] would shadow, or null when it
         * is safe. Pure so the settings screen and the tests share one rule.
         *
         * The collisions are silent at runtime and the shipped defaults avoid them all, so only
         * someone who customises meets one, and the settings screen is where they can learn of it.
         *
         * Returns an identifier for the shadowed gesture, not a message: the strings live with
         * the screen that shows them.
         */
        fun shadowedGesture(keyId: String, direction: EdgeSwipeBinding.Direction): String? {
            val horizontal = direction == EdgeSwipeBinding.Direction.LEFT ||
                direction == EdgeSwipeBinding.Direction.RIGHT
            return when {
                // The spacebar slides to move the cursor; a horizontal binding on it competes
                // with every cursor move.
                keyId == "space" && horizontal -> SHADOWS_CURSOR_SLIDE
                // Backspace slides left to stage a deletion, the gesture most likely to be
                // triggered by accident.
                keyId == "backspace" && horizontal -> SHADOWS_STAGED_DELETE
                // ?123 slides sideways to reach the numpad and back. The key's id is "mode"; its
                // type is mode_symbols.
                keyId == "mode" && horizontal -> SHADOWS_LAYER_SLIDE
                // Enter slides left for its alternates popup. Up is not flagged: the shipped
                // default binds enter-up to "?", the popup's own primary, so the two agree.
                keyId == "enter" && horizontal -> SHADOWS_ENTER_POPUP
                // A horizontal binding on a letter key, in any script, competes with short typing
                // swipes, which is how the engine reads a two-letter word.
                keyId.length == 1 && keyId[0].isLetter() && horizontal ->
                    SHADOWS_TYPING_SWIPE
                else -> null
            }
        }

        /**
         * Whether the editor refuses a binding on [keyId] in [direction]. The spacebar's sideways
         * swipe is its cursor slide, armed at 8dp, so a sideways binding there could never fire.
         */
        fun refused(keyId: String, direction: EdgeSwipeBinding.Direction): Boolean =
            keyId == "space" && (direction == EdgeSwipeBinding.Direction.LEFT ||
                direction == EdgeSwipeBinding.Direction.RIGHT)

        /** The keys a typed trigger cannot name, offered as buttons: they type no character. */
        val SPECIAL_KEY_IDS = listOf("enter", "backspace", "shift", "mode")

        /**
         * What the typed field shows for a stored [keyId]: its character, or null for a key
         * that types none. `comma` and `period` were the ids a list could pick.
         */
        fun typedKeyFor(keyId: String): String? = when {
            keyId == "comma" -> ","
            keyId == "period" -> "."
            keyId in SPECIAL_KEY_IDS || keyId == "space" -> null
            keyId.length == 1 -> keyId
            else -> null
        }

        /**
         * The id a typed [key] is stored under. An edited binding keeps the id it had when its
         * key is unchanged, so `comma` stays `comma` and never moves to another key.
         */
        fun keyIdFor(key: Char, existing: String?): String =
            if (existing != null && typedKeyFor(existing) == key.toString()) existing else key.toString()

        const val SHADOWS_CURSOR_SLIDE = "cursor_slide"
        const val SHADOWS_STAGED_DELETE = "staged_delete"
        const val SHADOWS_LAYER_SLIDE = "layer_slide"
        const val SHADOWS_ENTER_POPUP = "enter_popup"
        const val SHADOWS_TYPING_SWIPE = "typing_swipe"

        /**
         * Synthesizes the implicit alternate-swipe layer from [layout] and layers [explicit] on
         * top so user bindings win: a swipe up on a top-row letter key, or down on a bottom-row
         * one, inserts the glyph that key draws in its corner. Home-row and non-letter keys get
         * nothing.
         *
         * Each of [symbolPages] gives the same: up on its top row, down on its lowest symbol row.
         * Their ids are their own, so no letter or number pad key shares one. A user binding on a
         * symbol's character wins too: [outputFor] reads the id first, so the implicit row is
         * left out, not left to be overwritten.
         *
         * The output is [Key.hintChar], so what a key shows is what it types under every
         * combination of the long-press settings. The first non-letter alternate would disagree
         * with the hint whenever a key lists an accent first: qwerty "z" draws `ž`.
         *
         * Precedence comes from ordering, not a second lookup: the implicit entries come first,
         * so an explicit "keyId/direction" appended after overwrites it in [byKeyAndDir]. The
         * result is runtime-only, so the implicit rows never reach the persisted preference.
         */
        fun withImplicitAlternates(
            layout: KeyboardLayout,
            explicit: EdgeSwipeBindings,
            symbolPages: List<KeyboardLayout> = emptyList(),
        ): EdgeSwipeBindings {
            val implicit = ArrayList<EdgeSwipeBinding>()
            val letters = layout.keys.filter { it.isLetter }
            val topY = letters.minOfOrNull { it.y }
            if (topY != null) {
                val bottomY = letters.maxOf { it.y }
                for (k in letters) {
                    val direction = when {
                        kotlin.math.abs(k.y - topY) < SAME_ROW_Y -> EdgeSwipeBinding.Direction.UP
                        bottomY - topY > SAME_ROW_Y && kotlin.math.abs(k.y - bottomY) < SAME_ROW_Y ->
                            EdgeSwipeBinding.Direction.DOWN
                        else -> continue
                    }
                    val symbol = k.hintChar ?: continue
                    implicit.add(EdgeSwipeBinding(k.id, direction, symbol))
                }
            }
            for (page in symbolPages) {
                val (top, lowest) = SymbolRows.edgeRows(page)
                for ((row, direction) in listOf(top to EdgeSwipeBinding.Direction.UP, lowest to EdgeSwipeBinding.Direction.DOWN)) {
                    for (k in row) {
                        val symbol = k.hintChar ?: continue
                        if (k.chordChar?.let { explicit.outputFor(it.toString(), direction) } != null) continue
                        implicit.add(EdgeSwipeBinding(k.id, direction, symbol))
                    }
                }
            }
            if (implicit.isEmpty()) return explicit
            val explicitUp = explicit.bindings
                .filter { it.direction == EdgeSwipeBinding.Direction.UP }
                .mapTo(HashSet()) { it.keyId }
            val implicitUp = implicit
                .filter { it.direction == EdgeSwipeBinding.Direction.UP && it.keyId !in explicitUp }
                .mapTo(HashSet()) { it.keyId }
            return EdgeSwipeBindings(implicit + explicit.bindings, implicitUp)
        }

        /**
         * Shift's swipes re-case the word in hand: up `ABC`, right `Abc`, down `abc`. Up for more
         * capitals, down for none; right is the reading direction, a capital at the start.
         */
        val SHIFT_CASE = listOf(
            EdgeSwipeBinding("shift", EdgeSwipeBinding.Direction.UP, EditorAction.CASE_UPPER.output),
            EdgeSwipeBinding("shift", EdgeSwipeBinding.Direction.RIGHT, EditorAction.CASE_TITLE.output),
            EdgeSwipeBinding("shift", EdgeSwipeBinding.Direction.DOWN, EditorAction.CASE_LOWER.output),
        )

        /**
         * The editing page by a slide up on `?123`: sideways is the numpad's, and down runs off the
         * keyboard into the navigation bar. The page's own `ABC` carries the same id, so the same
         * slide closes it.
         */
        val EDIT_PAGE = EdgeSwipeBinding("mode", EdgeSwipeBinding.Direction.UP, EditorAction.EDIT_PAGE.output)

        /** The slide the editing page was first seeded on, moved to [EDIT_PAGE] by [withEditPageUp]. */
        private val EDIT_PAGE_DOWN = EDIT_PAGE.copy(direction = EdgeSwipeBinding.Direction.DOWN)

        /**
         * The built-in shortcuts, on keys that draw no corner hint to contradict: `!` and `?` on
         * backspace and enter, [SHIFT_CASE] and [EDIT_PAGE]. Every letter's swipe types its own hint
         * ([withImplicitAlternates]); the emoji picker is on the comma key's long-press.
         */
        val DEFAULTS = EdgeSwipeBindings(
            listOf(
                EdgeSwipeBinding("backspace", EdgeSwipeBinding.Direction.UP, "!"),
                EdgeSwipeBinding("enter", EdgeSwipeBinding.Direction.UP, "?"),
            ) + SHIFT_CASE + EDIT_PAGE,
        )

        /**
         * [stored] with each [SHIFT_CASE] swipe added where shift's direction is still free. For a
         * set saved before those defaults existed, applied once: a swipe the user bound keeps its
         * output, and a default deleted later stays deleted.
         */
        fun withShiftCase(stored: List<EdgeSwipeBinding>): List<EdgeSwipeBinding> = withFree(stored, SHIFT_CASE)

        /** [stored] with [EDIT_PAGE] added where `?123`'s slide up is still free; applied once, as [withShiftCase]. */
        fun withEditPage(stored: List<EdgeSwipeBinding>): List<EdgeSwipeBinding> = withFree(stored, listOf(EDIT_PAGE))

        /**
         * [stored] with the editing page's slide down, as first seeded, moved up; applied once. Only
         * where up is free and down still opens the page: a slide the user changed stays theirs.
         */
        fun withEditPageUp(stored: List<EdgeSwipeBinding>): List<EdgeSwipeBinding> {
            if (EDIT_PAGE_DOWN !in stored) return stored
            if (stored.any { it.keyId == EDIT_PAGE.keyId && it.direction == EDIT_PAGE.direction }) return stored
            return stored.map { if (it == EDIT_PAGE_DOWN) EDIT_PAGE else it }
        }

        private fun withFree(stored: List<EdgeSwipeBinding>, defaults: List<EdgeSwipeBinding>): List<EdgeSwipeBinding> =
            stored + defaults.filter { d ->
                stored.none { it.keyId == d.keyId && it.direction == d.direction }
            }

        /** Parses the persisted JSON; null or malformed input -> defaults. */
        fun parse(json: String?): EdgeSwipeBindings {
            if (json == null) return DEFAULTS
            return try {
                val arr = JSONArray(json)
                val out = ArrayList<EdgeSwipeBinding>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val dir = try {
                        EdgeSwipeBinding.Direction.valueOf(o.getString("dir"))
                    } catch (e: IllegalArgumentException) {
                        continue
                    }
                    val output = o.getString("out")
                    if (output.isEmpty()) continue
                    out.add(EdgeSwipeBinding(o.getString("key"), dir, output))
                }
                EdgeSwipeBindings(out)
            } catch (e: JSONException) {
                DEFAULTS
            }
        }
    }
}
