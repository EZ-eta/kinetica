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

import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.LayoutTransforms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The key gap narrows with the keys and never passes its 2.5 dp. */
class KeyGapTest {

    private val density = 2.625f

    /** Ten letter keys across, as the top row of every Latin board. */
    private val row = KeyboardLayout("qwerty", "", (0 until 10).map { Key("k$it", KeyType.CHAR, "q", "q", it * 0.1f, 0f, 0.1f, 0.25f) })

    private fun gapDp(mode: LayoutMode, arrangement: LandscapeArrangement?, wPx: Float, hPx: Float): Float {
        val p = LayoutTransforms.project(row, mode, arrangement, wPx, hPx, 0f, 30, density)
        return KeyGlyphs.gapPx(density, p.unitPx) / density
    }

    /** Regression: a fixed 2.5 dp took 8% of a centred landscape key, against 6% of a Pixel 7's upright key. */
    @Test
    fun smallKeysKeepThePhonesShareOfGap() {
        // A Pixel 7 upright keeps its gap exactly.
        assertEquals(KeyGlyphs.GAP_DP, gapDp(LayoutMode.FULL, null, 1080f, 840f), 1e-4f)
        // One-handed, 35 dp keys: the same share, so a narrower gap.
        val held = gapDp(LayoutMode.ONE_HANDED, null, 1080f, 840f)
        assertEquals(KeyGlyphs.GAP_OVER_KEY * 1080f * 0.085f / density, held, 1e-3f)
        assertTrue("held $held", held < 2.2f)
        // The centred landscape block on a phone held sideways, about 31 dp keys.
        val centred = gapDp(LayoutMode.FULL, LandscapeArrangement.CENTERED, 2400f, 486f)
        assertTrue("centred $centred", centred < 2f)
    }

    @Test
    fun bigKeysKeepTheGapTheyHad() {
        // A tablet upright, 80 dp keys; the default landscape split on a Pixel 7, 64 dp keys.
        assertEquals(KeyGlyphs.GAP_DP, gapDp(LayoutMode.FULL, null, 1600f, 896f), 1e-4f)
        assertEquals(KeyGlyphs.GAP_DP, gapDp(LayoutMode.FULL, LandscapeArrangement.SPLIT, 2400f, 486f), 1e-4f)
        assertEquals(0f, KeyGlyphs.gapPx(density, -5f), 0f)
    }
}
