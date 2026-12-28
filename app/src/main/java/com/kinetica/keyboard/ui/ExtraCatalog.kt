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

package com.kinetica.keyboard.ui

/**
 * Where the second set (kaomoji and text symbols) shows, by Keys > Kaomoji and symbols. Pure, so
 * the three choices' routing is JVM-tested; the panes themselves have no JVM reach.
 *
 * Off is the default: the emoji pane stays as it was, and the action and the key mode are hidden.
 */
object ExtraCatalog {

    const val OFF = "off"
    const val TABS = "tabs"
    const val PANE = "pane"

    val MODES = listOf(OFF, TABS, PANE)

    /** A stored value from an older or newer build reads as off. */
    fun mode(stored: String?): String = stored?.takeIf { it in MODES } ?: OFF

    /** Whether the action and the `kaomoji` key mode are offered at all. */
    fun offered(mode: String): Boolean = mode != OFF

    enum class Opens { NOTHING, EMOJI_PANE_TAB, OWN_PANE }

    /** What the action and the key open: under tabs, the emoji pane on its Kaomoji tab. */
    fun opens(mode: String): Opens = when (mode) {
        TABS -> Opens.EMOJI_PANE_TAB
        PANE -> Opens.OWN_PANE
        else -> Opens.NOTHING
    }

    enum class Pane { EMOJI, OWN }

    /** What a search from [pane] reads: the emoji, both sets, or the second set alone. */
    enum class Scope(val emoji: Boolean, val extra: Boolean) {
        EMOJI(true, false),
        BOTH(true, true),
        EXTRA(false, true),
    }

    fun scope(pane: Pane, mode: String): Scope = when {
        pane == Pane.OWN -> Scope.EXTRA
        mode == TABS -> Scope.BOTH
        else -> Scope.EMOJI
    }

    /**
     * The emoji pane's tabs after Flags: under tabs, the user's [own] if there are any, then each
     * set folded into one tab, so the strip does not grow by a tab a block. A set with nothing the font draws adds no tab. Each is asked
     * for under tabs only: reading the sets costs an emoji pane that shows none of them.
     */
    fun emojiPaneTabs(
        mode: String,
        own: List<EmojiCatalog.Group>,
        kaomoji: () -> EmojiCatalog.Group?,
        symbols: () -> EmojiCatalog.Group?,
    ): List<EmojiCatalog.Group> = if (mode == TABS) own + listOfNotNull(kaomoji(), symbols()) else emptyList()

    /**
     * A pane's frequently used tab, split by set from the one picks table: the own pane shows the
     * second set's picks, the emoji pane the emoji, both under tabs. Off never brings back a
     * kaomoji picked before.
     *
     * [canDraw] is the font check of an emoji, one glyph or none. It answers a run of characters
     * false, so asked of a kaomoji it hid every one picked; [isExtra]'s set passed its own check
     * when it was read. Under off [isExtra] is never asked: it would read a set nothing shows.
     */
    fun recents(
        uses: Collection<EmojiRecents.Use>,
        mode: String,
        pane: Pane,
        isEmoji: (String) -> Boolean,
        isExtra: (String) -> Boolean,
        canDraw: (String) -> Boolean,
        limit: Int = EmojiRecents.MAX,
    ): List<String> {
        val emoji = pane == Pane.EMOJI
        val extra = pane == Pane.OWN || mode == TABS
        val kept = uses.filter { u ->
            // An emoji the user keeps as an entry of their own is of both sets.
            if (emoji && isEmoji(u.emoji)) canDraw(u.emoji) else extra && isExtra(u.emoji)
        }
        return EmojiRecents.ordered(kept, limit)
    }
}
