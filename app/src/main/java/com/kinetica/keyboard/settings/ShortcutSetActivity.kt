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

import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.setPadding
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.keys.EditorAction
import com.kinetica.keyboard.keys.ShortcutSet
import com.kinetica.keyboard.ui.GlyphIcons

/**
 * One shortcut set, the bar's or the ?123 menu's: a checkbox per shortcut and up/down to
 * order the chosen ones. Replaces two multi-select lists that could choose but not order.
 *
 * Writes the selection and the order on every change, so there is no save step to forget and
 * the keyboard follows at once through its preference listener.
 */
class ShortcutSetActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var set: ShortcutSet
    private lateinit var selectionKey: String
    private lateinit var orderKey: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val menu = intent.getStringExtra(EXTRA_SET) == SET_MENU
        selectionKey = if (menu) Prefs.MENU_ACTIONS else Prefs.BAR_ACTIONS
        orderKey = if (menu) Prefs.MENU_ACTIONS_ORDER else Prefs.BAR_ACTIONS_ORDER
        title = getString(if (menu) R.string.pref_menu_actions_title else R.string.pref_bar_actions_title)

        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        set = ShortcutSet.from(
            prefs.getStringSet(selectionKey, null) ?: ActionRow.DEFAULT,
            prefs.getString(orderKey, null),
        )

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
        }
        root.addView(
            TextView(this).apply {
                text = getString(R.string.shortcut_set_intro)
                textSize = 13f
                setPadding(0, 0, 0, pad)
            },
        )
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })
        render()
    }

    private fun render() {
        list.removeAllViews()
        val mode = KaomojiOffer.mode(PreferenceManager.getDefaultSharedPreferences(this))
        for ((action, on) in set.rows()) {
            if (KaomojiOffer.listed(action, mode, on)) list.addView(row(action, on))
        }
    }

    private fun row(action: EditorAction, on: Boolean): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                CheckBox(context).apply {
                    val icon = GlyphIcons.resOf(action)?.let { ContextCompat.getDrawable(context, it)?.mutate() }
                    if (icon == null) {
                        text = getString(R.string.shortcut_row, ActionRow.glyph(action), getString(ActionLabels.labelRes(action)))
                    } else {
                        // The bar's icon beside the name, at the text's height and in its colour.
                        text = getString(ActionLabels.labelRes(action))
                        val side = (textSize * GlyphIcons.SIZE_OVER_TEXT).toInt()
                        icon.setBounds(0, 0, side, side)
                        icon.setTint(currentTextColor)
                        setCompoundDrawablesRelative(icon, null, null, null)
                        compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()
                    }
                    isChecked = on
                    setOnClickListener { change { set.toggle(action) } }
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(moveButton(action, -1, "↑", R.string.shortcut_move_up))
            addView(moveButton(action, +1, "↓", R.string.shortcut_move_down))
        }

    private fun moveButton(action: EditorAction, delta: Int, glyph: String, description: Int): Button =
        Button(this).apply {
            text = glyph
            contentDescription = getString(description)
            isEnabled = set.canMove(action, delta)
            minWidth = 0
            minimumWidth = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener { change { set.move(action, delta) } }
        }

    private fun change(edit: () -> Unit) {
        edit()
        PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putStringSet(selectionKey, set.selection())
            .putString(orderKey, set.order())
            .apply()
        render()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    companion object {
        const val EXTRA_SET = "set"
        const val SET_BAR = "bar"
        const val SET_MENU = "menu"
    }
}
