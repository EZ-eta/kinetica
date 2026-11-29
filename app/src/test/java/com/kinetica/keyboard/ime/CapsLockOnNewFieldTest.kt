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

import com.kinetica.keyboard.keys.ShiftState
import com.kinetica.keyboard.keys.ShiftState.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #60: with the reset switch on, caps lock ends with the field it was set in. A restart is the same
 * field. `onStartInput` needs a live editor, so its call is a source scan ([ImeSources]): a
 * fail-first check there needs `--rerun-tasks`.
 */
class CapsLockOnNewFieldTest {

    private var now = 10_000L
    private val shift = ShiftState { now }

    private fun lockCaps() {
        shift.onShiftKey()
        now += 120
        shift.onShiftKey()
        assertEquals(State.CAPS_LOCK, shift.state)
    }

    @Test
    fun capsLockEndsInANewFieldWithTheResetOn() {
        lockCaps()
        assertTrue(endsCapsLockOnStart(restarting = false, enabled = true, capsLock = true))
        shift.endCapsLock()
        assertEquals(State.NONE, shift.state)
    }

    @Test
    fun aRestartedFieldKeepsCapsLock() {
        assertFalse(endsCapsLockOnStart(restarting = true, enabled = true, capsLock = true))
    }

    @Test
    fun theResetOffKeepsCapsLock() {
        assertFalse(endsCapsLockOnStart(restarting = false, enabled = false, capsLock = true))
    }

    @Test
    fun aSentenceShiftIsNotCapsLock() {
        // The shift a sentence start armed is auto-shift's to decide, read right after.
        assertFalse(endsCapsLockOnStart(restarting = false, enabled = true, capsLock = false))
        shift.autoShift(true)
        shift.endCapsLock()
        assertEquals(State.SHIFT, shift.state)
    }

    @Test
    fun aShiftTapAfterTheResetIsASingleTap() {
        // The lock's last tap must not pair with the first tap in the new field.
        shift.onShiftKey()
        now += 120
        shift.onShiftKey()
        shift.endCapsLock()
        now += 100
        shift.onShiftKey()
        assertEquals(State.SHIFT, shift.state)
    }

    @Test
    fun onStartInputEndsCapsLockBeforeAutoShift() {
        val src = ImeSources.declaring("override fun onStartInput(").text
        val start = src.indexOf("override fun onStartInput(")
        val body = src.substring(start, src.indexOf("\n    }\n", start))
        val call = body.indexOf("endsCapsLockOnStart(restarting, config.lettersOnNewField,")
        assertTrue("onStartInput never asks endsCapsLockOnStart with the switch", call >= 0)
        val end = body.indexOf("shift.endCapsLock()", call)
        assertTrue("onStartInput never ends caps lock", end > call)
        // Before auto-shift, so a sentence start after the lock still gets its capital.
        assertTrue("caps lock ended after auto-shift", end < body.indexOf("updateAutoShift()"))
    }
}
