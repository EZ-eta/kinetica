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

import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.PrefsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The RGB split: the copies part with speed, each keeps one channel, the switch is a look. */
class ChannelSplitTest {

    @Test
    fun theCopiesPartWithSpeed() {
        assertEquals(0f, ChannelSplit.offsetPx(0f, 10f), 0f)
        assertEquals(0f, ChannelSplit.offsetPx(ChannelSplit.SLOW_KW_S, 10f), 0f)
        assertEquals(10f * ChannelSplit.MAX_SHARE, ChannelSplit.offsetPx(ChannelSplit.FAST_KW_S, 10f), 1e-6f)
        assertEquals("capped", ChannelSplit.widestPx(10f), ChannelSplit.offsetPx(500f, 10f), 1e-6f)
        assertTrue(ChannelSplit.offsetPx(12f, 10f) > ChannelSplit.offsetPx(8f, 10f))
        // A careful stroke draws no copies: the split is for fast ones.
        assertTrue(ChannelSplit.offsetPx(ChannelSplit.SLOW_KW_S + 0.05f, 10f) < ChannelSplit.MIN_PX)
    }

    @Test
    fun eachCopyKeepsOneChannelAndTheAlpha() {
        val c = 0x80FF8020.toInt()
        assertEquals(0x80FF0000.toInt(), ChannelSplit.channel(c, ChannelSplit.RED))
        assertEquals(0x80008000.toInt(), ChannelSplit.channel(c, ChannelSplit.GREEN))
        assertEquals("a faint channel is lifted to the floor", 0x80000000.toInt() or ChannelSplit.FLOOR, ChannelSplit.channel(c, ChannelSplit.BLUE))
        assertEquals(0xFF000000.toInt() or (ChannelSplit.FLOOR shl 16), ChannelSplit.channel(0xFF26B7FF.toInt(), ChannelSplit.RED))
    }

    @Test
    fun theSplitIsALookOffByDefault() {
        assertFalse(KeyboardConfig.from(MapPrefs(emptyMap())).trailSplit)
        assertTrue(KeyboardConfig.from(MapPrefs(mapOf(Prefs.TRAIL_SPLIT to true))).trailSplit)
        assertTrue(Prefs.TRAIL_SPLIT in Prefs.NIGHT_TWINS)
        val xml = PrefsXml.read()
        for (key in listOf(Prefs.TRAIL_SPLIT, Prefs.nightTwin(Prefs.TRAIL_SPLIT))) {
            assertTrue(key, PrefsXml.openTag(xml, key).contains("android:defaultValue=\"${Prefs.DEFAULT_TRAIL_SPLIT}\""))
        }
    }

    @Test
    fun aCopyStaysWholeThroughABend() {
        // Each piece moved along its own normal, so a sharp bend opened a gap.
        val first = FloatArray(6)
        val second = FloatArray(6)
        // Right along x, then a quarter turn down along y at (10, 0).
        TrailPath.quadInto(first, 0f, 0f, 10f, 0f, 10f, 10f, isFirst = false, isLast = false)
        TrailPath.quadInto(second, 10f, 0f, 10f, 10f, 10f, 20f, isFirst = false, isLast = false)
        ChannelSplit.shiftQuad(first, 0f, 0f, 10f, 0f, 10f, 10f, 2f)
        ChannelSplit.shiftQuad(second, 10f, 0f, 10f, 10f, 10f, 20f, 2f)
        assertEquals(first[4], second[0], 1e-5f)
        assertEquals(first[5], second[1], 1e-5f)
    }

    @Test
    fun aStraightCopyMovesAlongTheNormal() {
        val q = floatArrayOf(0f, 0f, 5f, 0f, 10f, 0f)
        ChannelSplit.shiftQuad(q, 0f, 0f, 5f, 0f, 10f, 0f, 2f)
        assertEquals(listOf(0f, 2f, 5f, 2f, 10f, 2f), q.toList())
    }
}
