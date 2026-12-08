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

package com.kinetica.keyboard.layout

import android.graphics.RectF
import com.kinetica.keyboard.engine.KineticaConstants

/**
 * The five layout modes are pure transforms of one normalized layout: only the pixel projection
 * changes. Hit testing and engine geometry both read the transformed rects, so no mode needs a
 * special case downstream.
 */
object LayoutTransforms {

    private const val SIDE_SCALE = 0.85f
    private const val ONE_HANDED_SCALE = 0.85f
    private const val SPLIT_HALF = 0.42f
    private const val SPLIT_RIGHT_START = 0.58f

    /** Widest side inset the setting offers, per side. */
    const val MAX_SIDE_PAD_DP = 48

    /** Tallest bottom gap the setting offers. */
    const val MAX_BOTTOM_PAD_DP = 48

    /** Ceiling on the side inset as a fraction of the view, per side: a narrow phone keeps its keys. */
    private const val MAX_SIDE_PAD_FRACTION = 0.15f

    /** [dp] of side inset in pixels, bounded by both the dp cap and the view. */
    fun sidePadPx(dp: Int, density: Float, viewW: Float): Float =
        (dp.coerceIn(0, MAX_SIDE_PAD_DP) * density)
            .coerceAtMost(viewW * MAX_SIDE_PAD_FRACTION)
            .coerceAtLeast(0f)

    /** Outer share of the width, per side, where a cutout counts as on that edge. */
    private const val CUTOUT_EDGE_FRACTION = 0.25f

    /**
     * Side inset in pixels that keeps the keys off a display cutout, the same on both sides so the
     * block stays centred. [cutouts] holds left, top, right, bottom per cutout in the view's own
     * pixels. One that misses the view's height, or sits away from both edges, costs nothing: a
     * side inset cannot clear a hole in the middle.
     */
    fun cutoutPadPx(cutouts: FloatArray, viewW: Float, viewH: Float): Float {
        if (viewW <= 0f || viewH <= 0f) return 0f
        var pad = 0f
        val edge = viewW * CUTOUT_EDGE_FRACTION
        for (i in 0 until cutouts.size / 4) {
            val l = cutouts[4 * i]
            val t = cutouts[4 * i + 1]
            val r = cutouts[4 * i + 2]
            val b = cutouts[4 * i + 3]
            if (b <= 0f || t >= viewH || r <= 0f || l >= viewW) continue
            if (r <= edge) pad = maxOf(pad, r)
            if (l >= viewW - edge) pad = maxOf(pad, viewW - l)
        }
        return pad.coerceAtMost(viewW * MAX_SIDE_PAD_FRACTION)
    }

    /**
     * Uniform scale the key block takes so a side inset preserves its aspect ratio.
     *
     * Shrinking width alone would move row pitch in kw, which was measured to make a
     * board less forgiving. Scaling both axes divides every rect and touch sample by the same
     * smaller `keyWidthPx`, so every kw distance matches the unpadded board and the freed
     * height becomes bottom gap.
     */
    fun blockScale(sidePadPx: Float, viewW: Float): Float {
        if (viewW <= 0f) return 1f
        return ((viewW - 2f * sidePadPx) / viewW).coerceIn(0.5f, 1f)
    }

    /**
     * The inset applied to one x coordinate, in pixels. Exposed as floats because RectF is
     * stubbed in JVM unit tests, like org.json, and the padding arithmetic needs a test.
     */
    fun padX(x: Float, sidePadPx: Float, viewW: Float): Float =
        if (sidePadPx <= 0f) x else sidePadPx + x * blockScale(sidePadPx, viewW)

    /**
     * The inset applied to one y coordinate. The block is anchored to the top, so the height
     * the scale frees appears below the keyboard.
     */
    fun padY(y: Float, sidePadPx: Float, viewW: Float): Float =
        if (sidePadPx <= 0f) y else y * blockScale(sidePadPx, viewW)

    /**
     * Narrowest a landscape letter key may be, in dp: twice the drift a tap may carry, the same
     * floor [com.kinetica.keyboard.settings.KeyboardHeights.MIN_KEYBOARD_DP] puts on a row.
     */
    const val LANDSCAPE_MIN_KEY_DP = 2f * KineticaConstants.TAP_MAX_DISP_DP

    /** Layout x at or left of which a key belongs to the left half of a split board. */
    private const val MIDLINE_X = 0.5f + 1e-4f

    /**
     * Width in pixels of the landscape letter block, for a view of [viewW] x [viewH] whose
     * letter key is [keyW] x [keyH] in layout units.
     *
     * The centred arrangement's block: as wide as holds pitch at
     * [KineticaConstants.LANDSCAPE_ROW_PITCH_KW], widened only to keep a key at [minKeyPx], and
     * never wider than the view less its insets. Its keys are small, 29 dp on a Pixel 7, and
     * small keys were measured as the cost; the split is sized by [splitBlockPx].
     */
    fun landscapeBlockPx(
        viewW: Float,
        viewH: Float,
        sidePadPx: Float,
        keyW: Float,
        keyH: Float,
        minKeyPx: Float,
    ): Float {
        val room = (viewW - 2f * sidePadPx).coerceAtLeast(0f)
        if (keyW <= 0f || keyH <= 0f) return room
        val locked = keyH * viewH / (KineticaConstants.LANDSCAPE_ROW_PITCH_KW * keyW)
        return maxOf(locked, minKeyPx / keyW).coerceAtMost(room)
    }

    /**
     * Width in pixels of the split block: the view less its insets and a gap of [gapFraction]
     * of the view between the halves, never so wide the halves overlap and never so narrow a
     * letter key of [keyW] layout units falls under [minKeyPx]. The gap sets key size, the only
     * landscape factor that was measured to move decoding.
     */
    fun splitBlockPx(
        viewW: Float,
        sidePadPx: Float,
        gapFraction: Float,
        keyW: Float,
        minKeyPx: Float,
    ): Float {
        val room = (viewW - 2f * sidePadPx).coerceAtLeast(0f)
        val floor = if (keyW > 0f) minKeyPx / keyW else 0f
        return (room - viewW * gapFraction.coerceAtLeast(0f)).coerceAtLeast(floor).coerceAtMost(room)
    }

    /**
     * One layout x projected into a landscape block of [blockPx]. SPLIT tears the block at its
     * midline and moves the right half to the right edge, so every distance inside a half is the
     * centred block's; [leftHalf] says which side [x] belongs to.
     */
    fun landscapeX(
        x: Float,
        leftHalf: Boolean,
        arrangement: LandscapeArrangement,
        viewW: Float,
        blockPx: Float,
        sidePadPx: Float,
    ): Float = when (arrangement) {
        LandscapeArrangement.CENTERED -> (viewW - blockPx) / 2f + x * blockPx
        LandscapeArrangement.SPLIT ->
            if (leftHalf) sidePadPx + x * blockPx else viewW - sidePadPx - blockPx + x * blockPx
        LandscapeArrangement.STRETCH -> x * viewW
    }

    /** Whether [key] belongs to the left half of a split board, judged by its centre. */
    fun inLeftHalf(key: Key): Boolean = key.x + key.w / 2f <= MIDLINE_X

    /**
     * Pixel rect for [key] in a landscape block. The spacebar bridges a split: its left edge
     * stays with the left half and its right edge with the right one. A twinned pad's spacebars
     * stay in their own half ([bridge] false).
     */
    fun applyLandscape(
        key: Key,
        viewW: Float,
        viewH: Float,
        sidePadPx: Float,
        arrangement: LandscapeArrangement,
        blockPx: Float,
        bridge: Boolean = true,
    ): RectF {
        val span = landscapeSpan(key, viewW, sidePadPx, arrangement, blockPx, bridge)
        return RectF(span[0], key.y * viewH, span[1], (key.y + key.h) * viewH)
    }

    /** [applyLandscape]'s left and right edge in pixels, without the Android rect. */
    fun landscapeSpan(
        key: Key,
        viewW: Float,
        sidePadPx: Float,
        arrangement: LandscapeArrangement,
        blockPx: Float,
        bridge: Boolean = true,
    ): FloatArray {
        val left = inLeftHalf(key)
        val space = bridge && key.type == KeyType.SPACE
        return floatArrayOf(
            landscapeX(key.x, left || space, arrangement, viewW, blockPx, sidePadPx),
            landscapeX(key.x + key.w, left && !space, arrangement, viewW, blockPx, sidePadPx),
        )
    }

    /** Pixel rect for [key], inset by [sidePadPx] on each side. */
    fun apply(
        mode: LayoutMode,
        key: Key,
        viewW: Float,
        viewH: Float,
        sidePadPx: Float,
    ): RectF {
        val r = apply(mode, key, viewW, viewH)
        if (sidePadPx <= 0f) return r
        return RectF(
            padX(r.left, sidePadPx, viewW), padY(r.top, sidePadPx, viewW),
            padX(r.right, sidePadPx, viewW), padY(r.bottom, sidePadPx, viewW),
        )
    }

    /** The page every other page's arrangement leaves whole in split mode. */
    const val NUMPAD = "numpad"

    /** The editing page ([com.kinetica.keyboard.keys.EditPage.NAME]), whole in split mode too. */
    const val EDIT_PAGE = "edit"

    /**
     * The arrangement page [layoutName] is drawn in. Split mode leaves the numpad whole: its digit
     * columns centre on the middle, where the split's gap falls. The editing page's D-pad sits in the
     * middle as well. The landscape split twins both instead ([twinsPad]).
     */
    fun modeFor(mode: LayoutMode, layoutName: String): LayoutMode =
        if (mode == LayoutMode.SPLIT && (layoutName == NUMPAD || layoutName == EDIT_PAGE)) LayoutMode.FULL else mode

    /**
     * Whether the numpad or the editing page is drawn twice, a whole page in each half, so each thumb
     * reaches every key. Only under the landscape split arrangement: torn by column, the pad's middle
     * column and the page's D-pad fell on one side. Portrait split mode keeps both whole ([modeFor]).
     */
    fun twinsPad(layoutName: String, mode: LayoutMode, arrangement: LandscapeArrangement?): Boolean =
        (layoutName == NUMPAD || layoutName == EDIT_PAGE) && mode == LayoutMode.FULL &&
            arrangement == LandscapeArrangement.SPLIT

    /** [layout] with every key twice: a copy in the left half and one in the right, each half as wide. */
    fun twinPad(layout: KeyboardLayout): KeyboardLayout = layout.copy(
        keys = layout.keys.map { it.copy(x = it.x / 2f, w = it.w / 2f) } +
            layout.keys.map { it.copy(x = 0.5f + it.x / 2f, w = it.w / 2f) },
    )

    /**
     * The key the landscape block is sized from: a letter, else the page's first character key, so
     * the symbol pages take the letters' block instead of the full width. None on the editing page
     * or the numpad unless twinned: whole, both keep the full width.
     */
    fun blockReference(layout: KeyboardLayout, twinned: Boolean): Key? =
        layout.keys.firstOrNull { it.isLetter } ?: when {
            (layout.name == EDIT_PAGE || layout.name == NUMPAD) && !twinned -> null
            else -> layout.keys.firstOrNull { it.type == KeyType.CHAR } ?: layout.keys.firstOrNull()
        }

    fun apply(mode: LayoutMode, key: Key, viewW: Float, viewH: Float): RectF {
        val x0 = key.x
        val x1 = key.x + key.w
        val y0 = key.y
        val y1 = key.y + key.h
        return when (mode) {
            LayoutMode.FULL -> RectF(x0 * viewW, y0 * viewH, x1 * viewW, y1 * viewH)
            LayoutMode.RIGHT_ALIGNED -> RectF(
                (1f - SIDE_SCALE + x0 * SIDE_SCALE) * viewW, y0 * viewH,
                (1f - SIDE_SCALE + x1 * SIDE_SCALE) * viewW, y1 * viewH,
            )
            LayoutMode.LEFT_ALIGNED -> RectF(
                x0 * SIDE_SCALE * viewW, y0 * viewH,
                x1 * SIDE_SCALE * viewW, y1 * viewH,
            )
            LayoutMode.SPLIT -> RectF(
                splitX(x0, key) * viewW, y0 * viewH,
                splitX(x1, key) * viewW, y1 * viewH,
            )
            LayoutMode.ONE_HANDED, LayoutMode.ONE_HANDED_LEFT -> {
                val left = mode == LayoutMode.ONE_HANDED_LEFT
                RectF(
                    oneHandedX(x0, left) * viewW, oneHandedY(y0) * viewH,
                    oneHandedX(x1, left) * viewW, oneHandedY(y1) * viewH,
                )
            }
        }
    }

    /**
     * One-handed, x: the board scaled on both axes and anchored to the bottom corner of the hand
     * that holds the phone. Both axes alike, so every distance in key widths is unchanged.
     */
    fun oneHandedX(x: Float, left: Boolean): Float =
        if (left) x * ONE_HANDED_SCALE else 1f - ONE_HANDED_SCALE + x * ONE_HANDED_SCALE

    /** One-handed, y: anchored to the bottom, whichever the hand. */
    fun oneHandedY(y: Float): Float = 1f - ONE_HANDED_SCALE + y * ONE_HANDED_SCALE

    /**
     * Split: left-half keys compress into [0, 0.42], right-half keys into
     * [0.58, 1], leaving a 16% gap. The spacebar bridges the gap unchanged.
     */
    private fun splitX(x: Float, key: Key): Float {
        if (key.type == KeyType.SPACE) return x
        val centerX = key.x + key.w / 2f
        return if (centerX < 0.5f) {
            x * (SPLIT_HALF / 0.5f)
        } else {
            SPLIT_RIGHT_START + (x - 0.5f) * ((1f - SPLIT_RIGHT_START) / 0.5f)
        }
    }
}
