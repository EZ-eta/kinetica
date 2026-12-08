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
 * Tap tolerance reaches every predictor that decodes: each resident at install, read from the settings
 * then, and the live ones when the switch changes. A tail takes it from its list at each decode
 * (`TapToleranceTest`). No reload: the flag is read per decode.
 */
class TapToleranceSourceTest {

    private val residents by lazy { ImeSources.declaring("internal class ResidentDictionaries(").text }

    @Test
    fun everyInstalledPredictorReadsTheSwitchAtInstall() {
        // The tail, the active list, the second and the third.
        assertEquals(4, Regex("""\b(it|s|x)\.tapOnly = config\(\)\.tapTolerance""").findAll(residents).count())
        assertEquals(4, Regex("""WordPredictor\(""").findAll(residents).count())
    }

    @Test
    fun aChangeReachesTheLivePredictorsWithoutAReload() {
        val set = residents.substringAfter("fun setTapOnly(on: Boolean) {").substringBefore("}")
        for (p in listOf("predictor", "secondaryPredictor", "extraPredictor")) {
            assertTrue("$p in $set", Regex("""\b$p\?\.tapOnly = on""").containsMatchIn(set))
        }
        val ime = ImeSources.declaring("class KineticaIME :").text
        assertTrue(ime.contains("if (config.tapTolerance != previous.tapTolerance) residents.setTapOnly(config.tapTolerance)"))
        // Not a load input: a reload would rebuild every list for a flag read per decode.
        val reload = ime.substringAfter("} else if (config.dictionaryGeneration != previous.dictionaryGeneration ||")
            .substringBefore(") {")
        assertTrue(reload, "apostropheStrokes" in reload && "tapTolerance" !in reload)
    }
}
