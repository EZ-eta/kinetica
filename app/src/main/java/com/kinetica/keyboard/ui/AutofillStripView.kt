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
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.kinetica.keyboard.settings.KeyboardHeights

/**
 * A password manager's autofill pills in the bar's place: its suggestions in a scrolling row, its
 * pinned pills (its own icon, an action) fixed at the end, where a long list cannot push them off.
 * The keyboard holds the views only; what they show and what a tap fills are the manager's.
 */
class AutofillStripView(context: Context) : LinearLayout(context) {

    private val gapPx = (KeyboardHeights.AUTOFILL_PILL_GAP_DP * resources.displayMetrics.density).toInt()

    private val row = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val pinnedRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val clip = Rect()
    private val clipToScroll = ViewTreeObserver.OnDrawListener { clipScrolling() }

    /** Resolved colour roles, pushed from the service like [EmojiSearchView.theme]. */
    var theme: KeyboardTheme = KeyboardTheme.fromResources(context)
        set(value) {
            field = value
            applyTheme()
        }

    /** Under a background image the strip leaves its own fill off, as the bar does. */
    var overBackdrop = false
        set(value) {
            field = value
            applyTheme()
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        scroll.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(scroll, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(pinnedRow, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applyTheme()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnDrawListener(clipToScroll)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnDrawListener(clipToScroll)
        super.onDetachedFromWindow()
    }

    /**
     * Each scrolling pill cut to the scroll's bounds. A pill is the manager's surface over the
     * window, which no parent's clip reaches; AOSP's sample keyboard cuts its pills the same way.
     * The window sits at the scroll offset: `offsetRectIntoDescendantCoords` never applies the
     * caller's own scroll, so a window at 0 kept every pill cut as unscrolled.
     */
    private fun clipScrolling() {
        for (i in 0 until row.childCount) {
            val pill = row.getChildAt(i)
            clip.set(scroll.scrollX, scroll.scrollY, scroll.scrollX + scroll.width, scroll.scrollY + scroll.height)
            scroll.offsetRectIntoDescendantCoords(pill, clip)
            if (clip != pill.clipBounds) pill.clipBounds = clip
        }
    }

    /** The pills in order. A pill kept from a rebuilt keyboard leaves its old strip first. */
    fun setPills(scrolling: List<View>, pinned: List<View>) {
        row.removeAllViews()
        pinnedRow.removeAllViews()
        scrolling.forEach { add(row, it) }
        pinned.forEach { add(pinnedRow, it) }
        scroll.scrollTo(0, 0)
    }

    private fun add(into: LinearLayout, pill: View) {
        (pill.parent as? ViewGroup)?.removeView(pill)
        // The framework sizes a pill to the manager's rendering and the view has no measure of its
        // own: at wrap size a scrolling pill measures 0 wide and a pinned one the whole bar.
        val size = pill.layoutParams
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val lp = LayoutParams(size?.width ?: wrap, size?.height ?: wrap).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginStart = gapPx
            marginEnd = gapPx
        }
        into.addView(pill, lp)
    }

    private fun applyTheme() {
        if (overBackdrop) background = null else setBackgroundColor(theme.suggestionBg)
    }
}
