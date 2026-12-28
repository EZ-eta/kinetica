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

import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.KeyType
import com.kinetica.keyboard.layout.KeyboardLayout
import com.kinetica.keyboard.layout.LayoutMode
import com.kinetica.keyboard.layout.LayoutTransforms
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar-edge rule on the DEV `bar tap` lines it was priced on. */
class BarEdgeKeyTest {

    private fun takes(line: String): Boolean {
        val f = Regex("""(\w+)=(\S+)""").findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
        val (dx, dy) = f.getValue("down").split(",").map { it.toFloat() }
        val (ux, uy) = f.getValue("up").split(",").map { it.toFloat() }
        return BarEdgeKey.takesKey(
            dy, f.getValue("h").toFloat(), hypot(ux - dx, uy - dy), f.getValue("since").toLongOrNull(),
            f.getValue("word") == "1",
        )
    }

    /** Each landed on the bar's last tenth mid-word, 57-108 ms after a key, and lost the `e` below. */
    @Test
    fun theFourCapturedSlipsGoToTheKeyBelow() {
        val slips = listOf(
            // `chiederanno` written `chideranno`.
            "out=refuse why=empty zone=recent cell=2 back=-1 down=2.49,1.26 up=2.49,1.26 w=10.00 h=1.27 dur=53 since=57 last=i word=1",
            // `così` swapped for `cosí`.
            "out=recent zone=recent cell=2 back=1 down=2.37,1.12 up=2.37,1.12 w=10.00 h=1.17 dur=60 since=100 last=i word=1",
            // `power` swapped for `powerful` twice, `route` short of its `e`.
            "out=recent zone=recent cell=2 back=1 down=2.30,1.15 up=2.29,1.12 w=10.00 h=1.17 dur=129 since=98 last=t word=1",
            "out=recent zone=recent cell=2 back=1 down=2.41,1.16 up=2.41,1.16 w=10.00 h=1.17 dur=130 since=108 last=t word=1",
        )
        for (s in slips) assertTrue(s, takes(s))
    }

    /** The deliberate touches nearest the rule, in time, height or word in hand, stay on the bar. */
    @Test
    fun theNearestDeliberateTouchesStayOnTheBar() {
        val kept = listOf(
            // The fastest pick with a word in hand, high on the bar.
            "out=pick zone=word cell=-1 back=-1 down=7.90,0.45 up=7.90,0.45 w=10.00 h=1.27 dur=91 since=573 last=g word=1",
            // The lowest pick with a word in hand.
            "out=pick zone=word cell=-1 back=-1 down=6.47,1.02 up=6.47,1.02 w=10.00 h=1.17 dur=81 since=983 last=h word=1",
            // On the edge, fast, but nothing in hand.
            "out=recent zone=recent cell=2 back=1 down=2.33,1.12 up=2.33,1.12 w=10.00 h=1.17 dur=93 since=531 last=d word=0",
            "out=refuse why=off zone=recent cell=5 back=-1 down=2.88,1.10 up=4.19,1.74 w=10.00 h=1.17 dur=426 since=216 last=h word=0",
            // A recent column slid up from its top cell.
            "out=swap zone=recent cell=0 back=1 down=1.83,0.28 up=1.79,1.79 w=10.00 h=1.17 dur=132 since=690 last=e word=0",
            // Down before its key's own down was logged, at 88% of the bar, slid away.
            "out=swap zone=recent cell=2 back=1 down=2.35,1.12 up=2.66,1.61 w=10.00 h=1.27 dur=774 since=-487 last=u word=1",
        )
        for (s in kept) assertFalse(s, takes(s))
    }

    /**
     * The tap is typed on the key's top edge. Above the letters, where the thumb was, the board takes no touch: the
     * bar claimed the tap and its letter was lost.
     */
    @Test
    fun theTapLandsOnTheLetterBelowTheBar() {
        val letters = "qwertyuiop".mapIndexed { i, c -> Key("$c", KeyType.CHAR, "$c", "$c", i * 0.1f, 0f, 0.1f, 0.25f) } +
            "asdfghjkl".mapIndexed { i, c -> Key("$c", KeyType.CHAR, "$c", "$c", 0.05f + i * 0.1f, 0.25f, 0.1f, 0.25f) }
        val space = Key("space", KeyType.SPACE, "", " ", 0.15f, 0.75f, 0.6f, 0.25f)
        for ((w, h) in listOf(1080f to 504f, 1079f to 497f, 2400f to 486f)) {
            val e = LayoutTransforms.project(
                KeyboardLayout("qwerty", "", letters + space), LayoutMode.FULL, null, w, h, 0f, 30, 2.625f,
            ).edges
            val rects = (letters + space).indices.map { i -> floatArrayOf(e[4 * i], e[4 * i + 1], e[4 * i + 2], e[4 * i + 3]) }
            val g = KeyboardGeometry.fromPx(
                rects[0][2] - rects[0][0], w / 2f, rects.dropLast(1), letters.map { it.letterCode }.toIntArray(),
            )
            val kw = g.keyWidthPx
            for (i in 0 until 10) {
                val x = (rects[i][0] + rects[i][2]) / 2f
                assertEquals("$w ${letters[i].id}", i, BarEdgeKey.keyBelow(x, rects))
                assertEquals("above the board", -1, g.letterNear(x / kw, (rects[i][1] - 5f) / kw))
                assertEquals("$w ${letters[i].id}", letters[i].letterCode, g.keyAt(x / kw, rects[i][1] / kw))
            }
        }
    }

    @Test
    fun aGapOrALowerRowIsNoKeyBelowTheBar() {
        // A split board's first row, and the spacebar running under the gap.
        val keys = listOf(floatArrayOf(0f, 0f, 100f, 50f), floatArrayOf(300f, 0f, 400f, 50f), floatArrayOf(0f, 150f, 400f, 200f))
        assertEquals(0, BarEdgeKey.keyBelow(99f, keys))
        assertEquals(-1, BarEdgeKey.keyBelow(100f, keys))
        assertEquals(-1, BarEdgeKey.keyBelow(200f, keys))
        assertEquals(1, BarEdgeKey.keyBelow(300f, keys))
        assertEquals(-1, BarEdgeKey.keyBelow(400f, keys))
        assertEquals(-1, BarEdgeKey.keyBelow(10f, emptyList()))
    }

    @Test
    fun eachBoundHoldsAlone() {
        val h = 1.17f
        assertTrue(BarEdgeKey.takesKey(1.16f, h, 0f, 200, true))
        assertFalse(BarEdgeKey.takesKey(1.16f, h, 0f, 201, true))
        assertFalse(BarEdgeKey.takesKey(1.16f, h, 0f, 100, false))
        assertFalse(BarEdgeKey.takesKey(1.16f, h, 0f, null, true))
        assertFalse(BarEdgeKey.takesKey(1.16f, h, 0.6f, 100, true))
        assertTrue(BarEdgeKey.takesKey(1.16f, h, 0.5f, 100, true))
        assertTrue(BarEdgeKey.takesKey(h * 0.9f, h, 0f, 100, true))
        assertFalse(BarEdgeKey.takesKey(h * 0.89f, h, 0f, 100, true))
        assertEquals(false, BarEdgeKey.takesKey(0.5f, 0f, 0f, 100, true))
    }
}
