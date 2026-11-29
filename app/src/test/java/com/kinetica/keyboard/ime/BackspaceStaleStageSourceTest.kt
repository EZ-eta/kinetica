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

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A slide whose highlight the editor no longer reports as selected deletes nothing and puts the
 * cursor back: in OnePlus Notes the highlight stayed on screen after the lift.
 *
 * `Backspace.commitStaged` needs a live editor, so this is a source scan ([ImeSources]); a
 * fail-first check here needs `--rerun-tasks`.
 */
class BackspaceStaleStageSourceTest {

    @Test
    fun aStaleStageCollapsesItsHighlight() {
        val src = ImeSources.declaring("fun commitStaged()").text
        val start = src.indexOf("fun commitStaged()")
        val body = src.substring(start, src.indexOf("\n    }\n", start))
        val stale = body.indexOf("backspace stage stale")
        assertTrue("the stale branch is gone", stale >= 0)
        val branchStart = body.lastIndexOf("if (!stagedStillSelected(", stale)
        val branchEnd = body.indexOf("return", stale)
        val branch = body.substring(branchStart, branchEnd)
        assertTrue("a stale stage leaves its highlight up", branch.contains("setSelection(anchor, anchor)"))
        assertTrue("the cursor put back is not expected", branch.contains("expectAt(anchor)"))
    }
}
