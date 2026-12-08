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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every delete in the calibration field starts its word again (at a gate, a held backspace left a
 * deleted word's taps in the run, and `dozen` was refused for taps it never had).
 *
 * The delete paths need a live keyboard, so the guard is a source scan, read off disk
 * ([ImeSources]): a fail-first check here needs `--rerun-tasks`.
 */
class CalibrationDeleteSourceTest {

    private fun body(src: String, head: String): String {
        val start = src.indexOf(head)
        assertTrue("$head not found", start >= 0)
        val end = src.indexOf("\n        }\n", start)
        return src.substring(start, if (end > 0) end else src.length)
    }

    @Test
    fun aTapARepeatAndTheSlideEachResetTheWord() {
        val src = ImeSources.declaring("private fun calibrationDelete()").text
        val helper = body(src, "private fun calibrationDelete()")
        assertTrue("the helper never resets the run's word", helper.contains("tapCalibrator.runReset()"))
        assertEquals("runReset outside the helper", 1, Regex("""tapCalibrator\.runReset\(\)""").findAll(src).count())
        for (head in listOf("KeyType.BACKSPACE ->", "override fun onDeleteChar(", "override fun onCommitStagedDelete(")) {
            assertTrue("$head deletes without resetting the word", body(src, head).contains("calibrationDelete()"))
        }
    }
}
