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

import android.content.Context
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.kinetica.keyboard.R

/**
 * Basic emoji picker: category tabs over a scrollable grid, from a bundled set in [EmojiAssets]
 * (no network, ever). Swapped in place of the KeyboardView by InputContainerView while open. The
 * emoji pane and the kaomoji pane are two of these, on [groups] of their own set.
 */
class EmojiPickerView(
    context: Context,
    private val assets: EmojiAssets,
    groups: List<EmojiCatalog.Group>,
    private val onEmoji: (String) -> Unit,
    private val onBackspace: () -> Unit,
    private val onClose: () -> Unit,
    private val onSearch: () -> Unit,
) : LinearLayout(context) {

    private val categories: List<EmojiCatalog.Group> = groups

    /**
     * One grid for every tab, its cells recycled: the symbols tab holds thousands, and a view
     * for each would stall the keyboard on opening. No selector: a cell answers its own tap.
     */
    private val grid = GridView(context).apply { setSelector(android.R.color.transparent) }
    private val density = resources.displayMetrics.density
    private val tabs = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val tabViews = ArrayList<TextView>()
    private val footerViews = ArrayList<TextView>()
    private var shownCategory = 0

    /** The set's own entries by character, so a recorded emoji keeps its name. */
    private val byChar = HashMap<String, EmojiCatalog.Entry>()
    private var recentEntries: List<EmojiCatalog.Entry> = emptyList()
    private var recentGroup: EmojiCatalog.Group? = null

    /** Each entry's grid width, so a recent kaomoji keeps its wide cell. */
    private val columnsOf = HashMap<String, Int>()

    /**
     * Tabs after the set's own: the kaomoji and symbols tabs under Keys > Kaomoji and symbols >
     * Tabs. Pushed when the pane opens, as [recents].
     */
    var extras: List<EmojiCatalog.Group> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            index(value)
            rebuildTabs()
            if (panels().isNotEmpty()) showCategory(shownCategory.coerceIn(0, panels().size - 1))
        }

    /** Tabs before the set's own: the user's entries, first in the kaomoji pane. Pushed as [extras]. */
    var leading: List<EmojiCatalog.Group> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            index(value)
            rebuildTabs()
            if (panels().isNotEmpty()) showCategory(shownCategory.coerceIn(0, panels().size - 1))
        }

    /**
     * The emoji this user picks most, best first, from [EmojiAssets.recents].
     *
     * Pushed when the panel opens, not after every tap, so the first tab never reorders under
     * a finger still tapping. The tab is absent until it has contents, so a fresh install sees
     * the plain panel.
     */
    var recents: List<String> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            rebuildRecents()
        }

    /**
     * The skin tone ([EmojiTone]) every emoji that takes one is shown and typed in. Pushed from the
     * service; a change draws the cells again.
     */
    var tone: Int = EmojiTone.NONE
        set(value) {
            if (field == value) return
            field = value
            rebuildRecents()
        }

    private fun rebuildRecents() {
        // One cell per emoji as shown: a plain pick from before the tone and a toned one are the
        // same cell. What the font cannot draw is already out ([EmojiAssets.recents]).
        recentEntries = recents
            .map { byChar[it] ?: EmojiCatalog.Entry(it, "", -1) }
            .distinctBy { assets.shown(it, tone) }
        recentColumns = recentEntries.minOfOrNull { columnsOf[it.ch] ?: EmojiCatalog.COLUMNS }
            ?.coerceAtLeast(EmojiCatalog.WIDE_COLUMNS) ?: EmojiCatalog.COLUMNS
        recentGroup = null
        rebuildTabs()
        if (panels().isNotEmpty()) showCategory(shownCategory.coerceIn(0, panels().size - 1))
    }

    /**
     * Resolved color roles, pushed from the service like [SuggestionBarView.theme] and
     * [KeyboardView.theme]. Everything the panel draws comes from here, so it follows a custom
     * hue and the light theme.
     */
    var theme: KeyboardTheme = KeyboardTheme.fromResources(context)
        set(value) {
            field = value
            applyTheme()
            invalidate()
        }

    private var recentColumns = EmojiCatalog.COLUMNS

    private fun index(groups: List<EmojiCatalog.Group>) {
        for (g in groups) for (e in g.entries) {
            byChar.putIfAbsent(e.ch, e)
            columnsOf.putIfAbsent(e.ch, g.columns)
        }
    }

    init {
        orientation = VERTICAL
        index(categories)

        rebuildTabs()
        addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(tabs)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )

        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(context).apply { orientation = HORIZONTAL }
        // TextViews, not Buttons: a platform Button takes its colours from the app theme and
        // came out light inside a dark keyboard. These are painted from the palette.
        bottom.addView(
            footerControl(context.getString(R.string.emoji_back_to_letters)) { onClose() },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        bottom.addView(
            footerControl(context.getString(R.string.emoji_search)) { onSearch() },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        bottom.addView(
            footerControl("\u232b") { onBackspace() },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        applyTheme()
        if (panels().isNotEmpty()) showCategory(0)
    }

    /**
     * What the tab strip addresses: the frequently-used panel when it has contents, then the
     * asset's categories. Recomputed, not stored, so the tab index and the list always agree.
     */
    private fun panels(): List<EmojiCatalog.Group> {
        if (recentEntries.isEmpty()) return leading + categories + extras
        val recent = recentGroup
            ?: EmojiCatalog.Group(context.getString(R.string.emoji_recent), RECENT_ICON, recentEntries, recentColumns)
                .also { recentGroup = it }
        return listOf(recent) + leading + categories + extras
    }

    /** Shows the tab named [name], if there is one: the action lands on the Kaomoji tab. */
    fun showTab(name: String) {
        val i = panels().indexOfFirst { it.name == name }
        if (i >= 0) showCategory(i)
    }

    private fun rebuildTabs() {
        tabs.removeAllViews()
        tabViews.clear()
        for ((i, cat) in panels().withIndex()) {
            val tab = TextView(context).apply {
                text = cat.icon
                contentDescription = cat.name
                // A kaomoji icon runs five characters wide: smaller, so the strip still shows several.
                textSize = if (cat.wide) 14f else 22f
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setTextColor(theme.keyText)
                setOnClickListener { showCategory(i) }
            }
            tabViews.add(tab)
            tabs.addView(tab)
        }
    }

    private fun footerControl(label: String, onTap: () -> Unit): TextView {
        val v = TextView(context).apply {
            text = label
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            isClickable = true
            setOnClickListener { onTap() }
        }
        footerViews.add(v)
        return v
    }

    /** Stains every surface the panel owns from the resolved roles. */
    private fun applyTheme() {
        setBackgroundColor(theme.background)
        for (t in tabViews) t.setTextColor(theme.keyText)
        for (f in footerViews) {
            f.setTextColor(theme.keyText)
            f.setBackgroundColor(theme.keySpecial)
        }
        if (panels().isNotEmpty()) showCategory(shownCategory)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun showCategory(index: Int) {
        val shown = panels().getOrNull(index) ?: return
        shownCategory = index
        grid.numColumns = shown.columns
        grid.isFastScrollEnabled = shown.entries.size > FAST_SCROLL_FROM
        // A new adapter starts at the top and takes the colours and the tone in use.
        grid.adapter = Cells(shown)
    }

    private inner class Cells(private val group: EmojiCatalog.Group) : BaseAdapter() {

        // Kaomoji run wide: three to a row, in text a size a row of them fits.
        private val size = if (group.wide) 18f else 26f

        override fun getCount(): Int = group.entries.size

        override fun getItem(position: Int): EmojiCatalog.Entry = group.entries[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as? TextView ?: newCell()
            val entry = getItem(position)
            val ch = assets.shown(entry, tone)
            cell.text = ch
            cell.setOnClickListener { onEmoji(ch) }
            return cell
        }

        /** Every cell one height: the grid measures a row by one cell, and scripts differ in theirs. */
        private fun newCell(): TextView = TextView(context).apply {
            textSize = size
            maxLines = 1
            // An entry of the user's own can be longer than its cell.
            if (group.wide) ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
            setTextColor(theme.keyText)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isFallbackLineSpacing = false
            val line = paint.fontMetricsInt.let { it.bottom - it.top }
            layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, line + dp(12))
        }
    }

    private companion object {
        /** Marks the frequently-used tab. A star, not a clock: it is ordered by
         *  how often an emoji is used, not by when it last was. */
        const val RECENT_ICON = "\u2605"

        /** Cells past which the grid shows a handle to drag: more than any emoji tab holds. */
        const val FAST_SCROLL_FROM = 1000
    }
}
