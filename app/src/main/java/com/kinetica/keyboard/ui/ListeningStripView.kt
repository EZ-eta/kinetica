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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.kinetica.keyboard.R

/**
 * Takes the suggestion bar's place while speech input listens: the mic in the middle with rings
 * that swell with the voice (ListeningPulse), the language on the left, "tap to stop" on the
 * right. With more than one language ready, a tap on the left third switches language; a tap
 * anywhere else stops listening. With animations off on the phone the rings follow the voice
 * without the breath.
 */
class ListeningStripView(context: Context) : View(context) {

    var theme: KeyboardTheme = KeyboardTheme.fromResources(context)
        set(value) {
            field = value
            invalidate()
        }

    /** What the strip says on its left, the language listened in. */
    var label: String = ""
        set(value) {
            field = value
            invalidate()
        }

    /** How loud the voice is now, 0..1, set about ten times a second while listening. */
    var level: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    /** Whether the breath runs: false when the phone's animations are off. */
    var moving: Boolean = true

    /** Whether the left third switches language: more than one is ready. */
    var switches: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onStop: (() -> Unit)? = null
    var onSwitch: (() -> Unit)? = null

    /** Where the last touch went down: the lift acts on the side it began on. */
    private var downX = 0f

    private var shown = 0f
    private val mic = ContextCompat.getDrawable(context, R.drawable.ic_action_mic)?.mutate()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val stopText = context.getString(R.string.speech_tap_to_stop)

    init {
        contentDescription = context.getString(R.string.speech_tap_to_stop)
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        val t = theme
        canvas.drawColor(t.suggestionBg)
        val h = height.toFloat()
        val cx = width / 2f
        val cy = h / 2f
        val r = h * MIC_SHARE
        shown = ListeningPulse.follow(shown, level)
        val breath = if (moving) ListeningPulse.breath(SystemClock.uptimeMillis()) else 0f
        fill.color = ColorUtils.setAlphaComponent(t.accent, OUTER_ALPHA)
        canvas.drawCircle(cx, cy, minOf(cy, r * ListeningPulse.outer(shown, breath)), fill)
        fill.color = ColorUtils.setAlphaComponent(t.accent, INNER_ALPHA)
        canvas.drawCircle(cx, cy, minOf(cy, r * ListeningPulse.inner(shown)), fill)
        fill.color = t.accent
        canvas.drawCircle(cx, cy, r, fill)
        mic?.let {
            val icon = (r * ICON_SHARE).toInt()
            it.setBounds((cx - icon).toInt(), (cy - icon).toInt(), (cx + icon).toInt(), (cy + icon).toInt())
            it.colorFilter = PorterDuffColorFilter(onAccent(t.accent), PorterDuff.Mode.SRC_IN)
            it.draw(canvas)
        }
        text.color = t.suggestionText
        text.textSize = h * TEXT_SHARE
        val pad = h * 0.4f
        val room = cx - r * ListeningPulse.OUTER_LOUD - pad * 1.5f
        if (room > 0) {
            val baseline = cy - (text.descent() + text.ascent()) / 2
            text.textAlign = Paint.Align.LEFT
            val shown = if (switches) context.getString(R.string.speech_switch_label, label) else label
            canvas.drawText(TextUtils.ellipsize(shown, text, room, TextUtils.TruncateAt.END).toString(), pad, baseline, text)
            text.textAlign = Paint.Align.RIGHT
            canvas.drawText(TextUtils.ellipsize(stopText, text, room, TextUtils.TruncateAt.END).toString(), width - pad, baseline, text)
        }
        if (isAttachedToWindow && (moving || shown != level)) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility") // performClick is called on the lift.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> downX = event.x
            MotionEvent.ACTION_UP -> {
                if (switches && ListeningPulse.switchSide(downX, width.toFloat())) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    onSwitch?.invoke()
                } else {
                    performClick()
                }
            }
        }
        return true
    }

    /** A click (or an accessibility action) stops listening. */
    override fun performClick(): Boolean {
        super.performClick()
        onStop?.invoke()
        return true
    }

    private fun onAccent(accent: Int): Int =
        if (ColorUtils.calculateLuminance(accent) > 0.5) Color.BLACK else Color.WHITE

    private companion object {
        /** The mic's circle, as a share of the strip's height (its radius). */
        const val MIC_SHARE = 0.26f

        /** The mic glyph's half-size within that circle. */
        const val ICON_SHARE = 0.6f

        const val TEXT_SHARE = 0.3f
        const val OUTER_ALPHA = 0x40
        const val INNER_ALPHA = 0x70
    }
}
