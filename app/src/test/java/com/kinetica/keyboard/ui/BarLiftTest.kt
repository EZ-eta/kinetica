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

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The DEV `bar tap` line: where a bar lift fell, in key widths of the board below, and how soon after
 * the last key down. A guard against letters landing on the bar is priced from it, so its fields hold.
 */
class BarLiftTest {

    private val lift = BarLift(
        out = "recent", why = "-", zone = "recent", cell = 2, back = 1,
        downX = 341f, downY = 82f, upX = 344f, upY = 85f, width = 1000, height = 95,
        downTime = 31_221_801L, upTime = 31_221_862L,
    )

    @Test
    fun aPickReadsInKeyWidthsAgainstTheLastKey() {
        assertEquals(
            "  bar tap out=recent zone=recent cell=2 back=1 down=3.41,0.82 up=3.44,0.85 w=10.00 h=0.95 dur=61 " +
                "since=143 last=e word=1 t=31221801",
            BarLift.line(lift, 100f, since = 143L, last = "e", wordInHand = true),
        )
    }

    @Test
    fun aRefusalNamesWhyAndNoKeyDownReadsAsNone() {
        val refused = lift.copy(out = "refuse", why = "off", zone = "word", cell = -1, back = -1)
        assertEquals(
            "  bar tap out=refuse why=off zone=word cell=-1 back=-1 down=3.41,0.82 up=3.44,0.85 w=10.00 h=0.95 " +
                "dur=61 since=- last=- word=0 t=31221801",
            BarLift.line(refused, 100f, since = null, last = null, wordInHand = false),
        )
    }

    @Test
    fun noBoardYetReadsInPixels() {
        assertEquals(true, BarLift.line(lift, 0f, 1L, "e", true).contains(" down=341.00,82.00 "))
    }
}
