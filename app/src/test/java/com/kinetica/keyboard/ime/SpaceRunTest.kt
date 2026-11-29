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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tidy spaces drop one tap per run of spaces and write every tap after it, after the keyboard's
 * space and the user's alike; with the double-space full stop the pair is that tap. Reported as
 * a third space after the automatic one swallowed too.
 *
 * The editor is modelled as `onSpace` and `onDoubleSpace` drive it: the text, the keyboard's space
 * flag, and the [SpaceRun] at the cursor. The wiring has no JVM reach and is a source scan.
 */
class SpaceRunTest {

    private class Field(var text: String, var keyboardSpace: Boolean, val fullStop: Boolean) {
        val run = SpaceRun()

        fun tap() {
            val before = text.takeLast(2)
            val swallowed = if (before.lastOrNull() == ' ') run.swallowed(text.length) else null
            when (tidySpaceTap(before, fullStop, keyboardSpace, swallowed)) {
                SpaceTap.WRITE -> {
                    text += " "
                    keyboardSpace = false
                    run.record(SpaceTap.WRITE, swallowed, text.length)
                }
                SpaceTap.SWALLOW -> {
                    keyboardSpace = false
                    run.record(SpaceTap.SWALLOW, swallowed, text.length)
                }
                SpaceTap.SENTENCE_END -> {
                    text = text.dropLast(1) + ". "
                    keyboardSpace = true
                    run.record(SpaceTap.SENTENCE_END, null, text.length)
                }
            }
        }

        fun taps(n: Int): String {
            repeat(n) { tap() }
            return text
        }
    }

    // A swiped word with its automatic space, and a word the user ends with a tapped space.
    private fun afterAutospace(fullStop: Boolean) = Field("we said ", keyboardSpace = true, fullStop = fullStop)
    private fun afterOwnSpace(fullStop: Boolean) = Field("we said", keyboardSpace = false, fullStop = fullStop).also { it.tap() }

    @Test
    fun aThirdSpaceAfterTheAutospaceIsKept() {
        assertEquals("we said ", afterAutospace(fullStop = false).taps(1))
        assertEquals("we said  ", afterAutospace(fullStop = false).taps(2))
        assertEquals("we said   ", afterAutospace(fullStop = false).taps(3))
    }

    @Test
    fun theUsersOwnSpaceDropsOneTapAndWritesTheRest() {
        assertEquals("we said ", afterOwnSpace(fullStop = false).text)
        assertEquals("we said ", afterOwnSpace(fullStop = false).taps(1))
        assertEquals("we said  ", afterOwnSpace(fullStop = false).taps(2))
    }

    @Test
    fun withTheFullStopTwoTappedSpacesEndTheSentenceThenEveryTapWrites() {
        // After the keyboard's space the first tap adopts it, the second is the pair.
        assertEquals("we said ", afterAutospace(fullStop = true).taps(1))
        assertEquals("we said. ", afterAutospace(fullStop = true).taps(2))
        assertEquals("we said.  ", afterAutospace(fullStop = true).taps(3))
        // The user's own space: the next tap is the pair.
        assertEquals("we said. ", afterOwnSpace(fullStop = true).taps(1))
        assertEquals("we said.  ", afterOwnSpace(fullStop = true).taps(2))
    }

    @Test
    fun afterPunctuationTheFullStopDropsOneTapToo() {
        // No word to close: the run drops a tap as with the full stop off.
        val f = Field("done.", keyboardSpace = false, fullStop = true).also { it.tap() }
        assertEquals("done. ", f.taps(1))
        assertEquals("done.  ", f.taps(1))
    }

    @Test
    fun anotherKeyOrAMovedCursorStartsANewRun() {
        val f = afterOwnSpace(fullStop = false)
        f.taps(1)
        f.run.end()
        assertEquals("we said ", f.taps(1))
        assertEquals("we said  ", f.taps(1))
        // The run is read at the cursor it left: anywhere else it is new.
        assertNull(f.run.swallowed(f.text.length - 1))
    }

    @Test
    fun theTimedDoubleTapsFullStopIsTheRunsPair() {
        val run = SpaceRun()
        run.record(SpaceTap.SENTENCE_END, null, 9)
        assertEquals(SpaceTap.SENTENCE_END, run.swallowed(9))
        assertEquals(SpaceTap.WRITE, tidySpaceTap(". ", doubleSpacePeriod = true, keyboardSpace = true, swallowed = SpaceTap.SENTENCE_END))
        run.record(SpaceTap.WRITE, SpaceTap.SENTENCE_END, 10)
        assertEquals(SpaceTap.SENTENCE_END, run.swallowed(10))
    }

    @Test
    fun backspaceStillCollapsesTheRunFirst() {
        assertEquals(2, backspaceSpan(afterAutospace(fullStop = false).taps(3)))
        assertEquals(1, backspaceSpan(afterAutospace(fullStop = false).taps(2)))
        assertEquals(1, backspaceSpan(afterAutospace(fullStop = false).taps(1)))
    }

    @Test
    fun theServiceReadsAndRecordsTheRun() {
        val ime = ImeSources.declaring("private fun onSpace()").text
        val onSpace = ime.substringAfter("private fun onSpace()").substringBefore("private fun onDoubleSpace()")
        assertTrue("onSpace never reads the run", onSpace.contains("swallowed = spaceRun.swallowed(cursorExpected())"))
        assertTrue(onSpace.contains("config.doubleSpacePeriod, keyboardSpace, swallowed)"))
        val swallow = onSpace.substringAfter("SpaceTap.SWALLOW ->").substringBefore("SpaceTap.WRITE ->")
        assertTrue("a swallowed tap is not recorded", swallow.contains("spaceRun.record(SpaceTap.SWALLOW, swallowed,"))
        val tail = onSpace.substringAfter("SpaceTap.WRITE ->")
        assertTrue("a written tap is not recorded", tail.contains("spaceRun.record(SpaceTap.WRITE, swallowed,"))
        val onDouble = ime.substringAfter("private fun onDoubleSpace()").substringBefore("private fun onSpacelessSpace()")
        assertTrue("the full stop is not the run's pair", onDouble.contains("spaceRun.record(SpaceTap.SENTENCE_END, null,"))
        val keyDown = ime.substringAfter("override fun onKeyPressFeedback(key: Key)").substringBefore("override fun onDoubleSpace()")
        assertTrue("a key does not end the run", keyDown.contains("if (key.type != KeyType.SPACE) spaceRun.end()"))
    }
}
