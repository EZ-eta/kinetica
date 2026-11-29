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

/**
 * The long-press menu opened at the lift, under its switch: a hold past the long-press time arms
 * it, a slide past the hold slop disarms it, and the lift opens it. Dwelling opens nothing, so the
 * long-press time can be short without a slow tap landing in a menu.
 *
 * One hold at a time, as the hold timer. No Android imports, so the rule is testable without a device.
 */
class LiftMenu {

    /** The pointer whose lift opens the menu, or -1. */
    var armedPid = -1
        private set

    private var armedKey = -1
    private var downX = 0f
    private var downY = 0f

    fun arm(pid: Int, keyIdx: Int, x: Float, y: Float) {
        armedPid = pid
        armedKey = keyIdx
        downX = x
        downY = y
    }

    /** True when this sample disarms the hold: the thumb slid past [slopPx] from where it went down. */
    fun onMove(pid: Int, x: Float, y: Float, slopPx: Float): Boolean {
        if (pid != armedPid) return false
        val dx = x - downX
        val dy = y - downY
        if (dx * dx + dy * dy <= slopPx * slopPx) return false
        clear()
        return true
    }

    /** The key [pid]'s lift opens the menu of, or -1; the arm ends either way. */
    fun takeAtLift(pid: Int): Int {
        if (pid != armedPid) return -1
        val key = armedKey
        clear()
        return key
    }

    fun clear() {
        armedPid = -1
        armedKey = -1
    }
}
