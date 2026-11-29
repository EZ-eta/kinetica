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

package com.kinetica.keyboard

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The build script's lines the published APK depends on: what it bundles is attributed, and
 * nothing in it moves between two builds of one commit.
 */
class BuildScriptSourceTest {

    private fun read(vararg rels: String): String {
        val p: Path? = rels.map { Paths.get(it) }.firstOrNull { Files.exists(it) }
        assumeTrue("${rels.first()} not found", p != null)
        return String(Files.readAllBytes(p!!))
    }

    private fun gradle(): String = read("build.gradle", "app/build.gradle")

    private fun implementations(script: String): List<String> =
        Regex("""^\s*implementation '([^']+)'""", RegexOption.MULTILINE).findAll(script).map { it.groupValues[1] }.toList()

    /** A newer autofill asks a newer compileSdk, and compileSdk 34 is part of the reproducible build. */
    @Test
    fun autofillIsPinnedToItsCompileSdk34Release() {
        assertTrue(implementations(gradle()).contains("androidx.autofill:autofill:1.1.0"))
    }

    /** AGP's dependency block in the signing block is opaque and does not reproduce (RELEASING). */
    @Test
    fun theDependencyMetadataStaysOutOfTheApk() {
        val script = gradle()
        assertTrue(script.contains("includeInApk false"))
        assertTrue(script.contains("includeInBundle false"))
    }

    /** Apache-2.0 asks that a binary carry the notice of every library in it. */
    @Test
    fun everyBundledLibraryIsInTheNotices() {
        val notices = read("../THIRD_PARTY_NOTICES", "THIRD_PARTY_NOTICES")
        val libs = implementations(gradle())
        assertTrue(libs.size >= 6)
        for (lib in libs) assertTrue("$lib not in THIRD_PARTY_NOTICES", notices.contains(lib))
    }
}
