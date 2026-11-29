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

import android.annotation.SuppressLint
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestionInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.kinetica.keyboard.R
import com.kinetica.keyboard.engine.DecodeTrace
import com.kinetica.keyboard.settings.KeyboardHeights
import com.kinetica.keyboard.ui.AutofillStripView
import com.kinetica.keyboard.ui.KeyboardTheme
import java.util.concurrent.Executor

/**
 * A password manager's inline autofill pills, Android 11 and later. The keyboard asks for them in
 * its theme, holds the views the framework inflates, and shows them in the bar's place; what a pill
 * says and what its tap fills stay in the manager's process. Pills show in password and private
 * fields too: the keyboard's own words stay off there, and it never sees what a pill holds.
 *
 * Every Android 11 type is inside a method marked for it, so the service only calls in and a class
 * verifier on 8.0 to 10 never meets one in its code. The trace gets counts and flags, never text.
 */
internal class AutofillPills(private val ime: KineticaIME) {

    private var strip: AutofillStripView? = null
    private var scrolling: List<View> = emptyList()
    private var pinned: List<View> = emptyList()

    // Bumped by every response and every hide: an inflation that answers late, for pills already
    // replaced or taken down, is dropped.
    private var generation = 0

    private val onMain = Executor { ime.mainHandler.post(it) }

    private val showing: Boolean get() = scrolling.isNotEmpty() || pinned.isNotEmpty()

    /** The framework asks how pills should look. Null with the switch off: the manager falls back. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun request(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (!ime.config.autofillPills) {
            DecodeTrace.log { "  autofill request refused why=off" }
            return null
        }
        val metrics = ime.resources.displayMetrics
        val size = KeyboardHeights.autofillPillPx(ime.config.suggestionBarDp, metrics.widthPixels, metrics.density)
        val spec = InlinePresentationSpec.Builder(Size(size.minWidth, size.height), Size(size.maxWidth, size.height))
            .setStyle(styles())
            .build()
        // Read for the trace only: a renderer that lists no version still draws the pills.
        val versions = UiVersions.getVersions(uiExtras).size
        DecodeTrace.log { "  autofill request versions=$versions" }
        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(InlineSuggestionsRequest.SUGGESTION_COUNT_UNLIMITED)
            .build()
    }

    /**
     * The pills, in the theme's chip colour with the bar's text colours. Built at each request, so
     * a theme or look change reaches the next field's pills.
     *
     * The setters are `ViewStyle.Builder`'s documented API, inherited from a base class that 1.1.0
     * marks library-only; lint reads the base's mark, and no other path sets a pill's background.
     */
    @SuppressLint("RestrictedApi")
    @RequiresApi(Build.VERSION_CODES.R)
    private fun styles(): Bundle {
        val theme = theme()
        val chip = Icon.createWithResource(ime, R.drawable.autofill_pill).setTint(theme.chip)
        val pad = px(PILL_PAD_DP)
        val gap = px(PILL_ICON_GAP_DP)
        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(ViewStyle.Builder().setBackground(chip).setPadding(pad, 0, pad, 0).build())
            .setSingleIconChipStyle(ViewStyle.Builder().setBackground(chip).setPadding(gap, 0, gap, 0).build())
            .setStartIconStyle(ImageViewStyle.Builder().setLayoutMargin(0, 0, gap, 0).build())
            .setTitleStyle(TextViewStyle.Builder().setTextColor(theme.suggestionText).setTextSize(TITLE_SP).build())
            .setSubtitleStyle(
                TextViewStyle.Builder().setLayoutMargin(gap, 0, 0, 0).setTextColor(theme.keyHint).setTextSize(SUBTITLE_SP).build(),
            )
            .setEndIconStyle(ImageViewStyle.Builder().setLayoutMargin(gap, 0, 0, 0).build())
            .build()
        return UiVersions.newStylesBuilder().addStyle(style).build()
    }

    /**
     * The manager's pills for this field, or none: an empty response takes them down (the framework
     * sends one at every new field). True when the keyboard will show them.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun onResponse(response: InlineSuggestionsResponse): Boolean {
        val list = response.inlineSuggestions
        if (list.isEmpty()) {
            hide("empty")
            return false
        }
        if (!ime.config.autofillPills) {
            hide("off")
            return false
        }
        val infos = list.map { it.info }
        val batch = PillBatch<View>(infos.map { it.isPinned })
        DecodeTrace.log {
            "  autofill response n=${list.size} pinned=${infos.count { it.isPinned }} " +
                "actions=${infos.count { it.type == InlineSuggestionInfo.TYPE_ACTION }} private=${ime.editorState.privateMode}"
        }
        val gen = ++generation
        val wrap = Size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        batch.order.forEachIndexed { slot, i ->
            try {
                list[i].inflate(ime, wrap, onMain) { view -> answer(gen, batch, slot, view) }
            } catch (e: IllegalArgumentException) {
                // A size outside the manager's own spec: that pill is left out, the rest show.
                Log.w(KineticaIME.TAG, "autofill pill not inflated", e)
                answer(gen, batch, slot, null)
            }
        }
        return true
    }

    private fun answer(gen: Int, batch: PillBatch<View>, slot: Int, view: View?) {
        if (gen != generation || !batch.answer(slot, view)) return
        scrolling = batch.scrolling()
        pinned = batch.pinned()
        if (!showing) {
            DecodeTrace.log { "  autofill strip failed n=${batch.failed}" }
            hide("failed")
            return
        }
        DecodeTrace.log { "  autofill strip shown n=${scrolling.size + pinned.size} pinned=${pinned.size} failed=${batch.failed}" }
        place()
    }

    /** Into the bar's place; with no view yet they wait for [reattach]. */
    private fun place() {
        val container = ime.containerView ?: return
        val s = strip ?: AutofillStripView(ime).also { strip = it }
        s.theme = theme()
        s.overBackdrop = ime.views.backdrop.bitmap != null
        s.setPills(scrolling, pinned)
        container.showAutofill(s)
    }

    /** The pills go and the bar comes back; a late inflation for them is dropped. */
    fun hide(why: String) {
        generation++
        val had = showing
        scrolling = emptyList()
        pinned = emptyList()
        strip?.setPills(emptyList(), emptyList())
        ime.containerView?.hideAutofill()
        if (had) DecodeTrace.log { "  autofill strip hidden why=$why" }
    }

    /** The switch changed: off takes the pills down now; on waits for the next field's request. */
    fun configure() {
        if (!ime.config.autofillPills) hide("off")
    }

    /** The views were rebuilt: the strip went with the old container, the pills did not. */
    fun reset() {
        strip = null
    }

    /** After a rebuild, a turn of the phone: pills still offered go into the new bar's place. */
    fun reattach() {
        if (!showing) return
        DecodeTrace.log { "  autofill strip kept n=${scrolling.size + pinned.size}" }
        place()
    }

    /** The strip follows the theme and the background image, as the bar does. */
    fun restyle() {
        val s = strip ?: return
        s.theme = theme()
        s.overBackdrop = ime.views.backdrop.bitmap != null
    }

    private fun theme(): KeyboardTheme =
        KeyboardTheme.resolve(ime, ime.config.themeMode, ime.config.themeColor, ime.config.themeBrightness)

    private fun px(dp: Float): Int = ime.views.dpToPx(dp)

    private companion object {
        /** A chip's side padding, the Material chip's. */
        const val PILL_PAD_DP = 12f

        /** Between a pill's icon and its text, and around an icon alone. */
        const val PILL_ICON_GAP_DP = 6f

        /** A Material chip's label, and a smaller second line under the manager's own name. */
        const val TITLE_SP = 14f
        const val SUBTITLE_SP = 12f
    }
}
