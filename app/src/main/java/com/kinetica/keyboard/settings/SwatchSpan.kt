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

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan
import kotlin.math.roundToInt

/**
 * A row of colour blocks in place of one character, for the theme preset list: each palette shown
 * as its colours, not described. A faint outline in the text's own colour keeps a light block
 * visible on a light dialog and a dark one on a dark dialog.
 */
class SwatchSpan(private val colors: IntArray, private val density: Float) : ReplacementSpan() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.let {
            val own = paint.fontMetricsInt
            it.ascent = own.ascent
            it.descent = own.descent
            it.top = own.top
            it.bottom = own.bottom
        }
        return (colors.size * (BLOCK_DP + GAP_DP) * density).roundToInt()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val h = (bottom - top) * HEIGHT_SHARE
        val y0 = top + (bottom - top - h) / 2f
        val w = BLOCK_DP * density
        val r = CORNER_DP * density
        outline.strokeWidth = density
        outline.color = (paint.color and 0x00FFFFFF) or (OUTLINE_ALPHA shl 24)
        for ((i, c) in colors.withIndex()) {
            val left = x + i * (BLOCK_DP + GAP_DP) * density
            rect.set(left, y0, left + w, y0 + h)
            fill.color = c
            canvas.drawRoundRect(rect, r, r, fill)
            canvas.drawRoundRect(rect, r, r, outline)
        }
    }

    companion object {
        /** The one character the span stands in for. */
        const val PLACEHOLDER = " "

        private const val BLOCK_DP = 22f
        private const val GAP_DP = 4f
        private const val CORNER_DP = 3f
        private const val HEIGHT_SHARE = 0.75f

        /** About a quarter: there to edge a block, never read as a border colour. */
        private const val OUTLINE_ALPHA = 64
    }
}
