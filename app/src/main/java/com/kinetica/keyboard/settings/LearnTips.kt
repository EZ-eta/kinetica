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

/**
 * Where a Learn Kinetica tip leads: the screen that holds the setting it names, null
 * for the top level, and the row to flash there. A tip with no entry is text only.
 */
object LearnTips {

    data class Target(val screenKey: String?, val key: String)

    val TARGETS: Map<String, Target> = mapOf(
        "tip_cursor" to Target("pref_group_gestures_more", "pref_spacebar_word_slide"),
        "tip_accents" to Target("pref_group_keys", "pref_group_longpress"),
        "tip_case" to Target("pref_group_gestures", "pref_edge_swipes_screen"),
        "tip_delete_words" to Target("pref_group_gestures_more", "pref_backspace_char_slide"),
        "tip_digits" to Target("pref_group_gestures_more", "pref_alternate_swipes"),
        "tip_resize" to Target("pref_group_size", "pref_keyboard_height_pct"),
        "tip_next_word" to Target("pref_group_typing", "pref_next_word"),
        "tip_recent" to Target("pref_group_bar", "pref_recent_words"),
        "tip_retype" to Target("pref_group_bar", "pref_retype_button"),
        "tip_autospace" to Target("pref_group_spacing", "pref_autospace"),
        "tip_double_space" to Target("pref_group_spacing", "pref_double_space_period"),
        "tip_enter" to Target("pref_group_typing", "pref_enter_action"),
        "tip_languages" to Target("pref_group_languages", "pref_enabled_languages"),
        "tip_follow_language" to Target("pref_group_languages", "pref_language_mode"),
        "tip_peck" to Target("pref_group_typing", "pref_peck_mode"),
        "tip_rank" to Target("pref_group_learning", "pref_reinforce_step_dp"),
        "tip_chords" to Target("pref_group_gestures", "pref_chords"),
        "tip_edge_swipes" to Target("pref_group_gestures", "pref_edge_swipes_screen"),
        "tip_expansions" to Target("pref_group_gestures", "pref_expansions_screen"),
        "tip_letter_lists" to Target("pref_group_longpress", "pref_edit_from_menu"),
        "tip_shortcut_row" to Target("pref_group_bar", "pref_bar_actions"),
        "tip_ctrl" to Target("pref_group_gestures", "pref_chords"),
        "tip_backup" to Target(null, "pref_backup_screen"),
        "tip_learned" to Target(null, "pref_dictionary_screen"),
        "tip_bigger_dictionary" to Target(null, "pref_dictionary_screen"),
        "tip_layouts" to Target("pref_group_size", "pref_layout_mode"),
        "tip_edit_page" to Target("pref_group_keys", "pref_edit_page"),
        "tip_clipboard" to Target("pref_group_clips", "pref_clip_history"),
        "tip_autofill" to Target("pref_group_bar", "pref_autofill_pills"),
        "tip_space_after_mark" to Target("pref_group_spacing", "pref_space_after_mark"),
        "tip_tap_tolerance" to Target("pref_group_typing", "pref_tap_tolerance"),
        "tip_shift_slide" to Target("pref_group_gestures_more", "pref_shift_swaps_slides"),
        "tip_spacebar_swipes" to Target("pref_group_gestures", "pref_edge_swipes_screen"),
        "tip_shift_recase" to Target("pref_group_keys", "pref_shift_tap_recases"),
        "tip_menu_on_lift" to Target("pref_group_keys", "pref_hold_menu_on_lift"),
        "tip_emoji_key" to Target("pref_group_keys", "pref_comma_mode"),
        "tip_add_word" to Target(null, "pref_dictionary_screen"),
        "tip_rare_words" to Target("pref_group_bar", "pref_bar_rare_first_page"),
    )
}
