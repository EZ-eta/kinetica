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

import com.kinetica.keyboard.settings.KeyboardConfig
import com.kinetica.keyboard.settings.MapPrefs
import com.kinetica.keyboard.settings.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A weight slide in a field that asks for no learning showed its new weight, then reverted on lift
 * (#59): both the bar and the learner refused it. The switch lets the slide alone through; a
 * password field stays closed.
 */
class WeightSlideRuleTest {

    @Test
    fun anOrdinaryFieldAlwaysLearnsTheSlide() {
        assertTrue(weightSlideLearns(teachesNothing = false, privateMode = false, allowed = false))
        assertTrue(weightSlideLearns(teachesNothing = false, privateMode = false, allowed = true))
    }

    @Test
    fun aNoLearningFieldLearnsTheSlideOnlyWithTheSwitch() {
        assertFalse(weightSlideLearns(teachesNothing = true, privateMode = false, allowed = false))
        assertTrue(weightSlideLearns(teachesNothing = true, privateMode = false, allowed = true))
    }

    @Test
    fun aPasswordFieldNeverLearnsTheSlide() {
        assertFalse(weightSlideLearns(teachesNothing = true, privateMode = true, allowed = false))
        assertFalse(weightSlideLearns(teachesNothing = true, privateMode = true, allowed = true))
    }

    @Test
    fun theSwitchIsOffByDefault() {
        assertFalse(Prefs.DEFAULT_PRIVATE_WEIGHT_SLIDE)
        assertFalse(KeyboardConfig.from(MapPrefs(emptyMap())).privateWeightSlide)
        assertTrue(KeyboardConfig.from(MapPrefs(mapOf(Prefs.PRIVATE_WEIGHT_SLIDE to true))).privateWeightSlide)
    }

    @Test
    fun theBarAndTheLearnerBothAskTheRule() {
        val bar = ImeSources.declaring("fun onSuggestionReinforced(word: String, delta: Int) {").text
        val slide = bar.substringAfter("fun onSuggestionReinforced(word: String, delta: Int) {").substringBefore("\n    }\n")
        assertTrue(slide.contains("weightSlideLearns(field.teachesNothing, field.privateMode, ime.config.privateWeightSlide)"))
        assertTrue(slide.contains("learnWord(word, delta, lang, slide = true)"))
        assertFalse(slide.contains("if (ime.editorState.teachesNothing"))
        val learner = ImeSources.declaring("fun learnWord(").text
        val learn = learner.substringAfter("fun learnWord(").substringBefore("val w = word.lowercase()")
        assertTrue(learn.contains("field.teachesNothing && !(slide && weightSlideLearns(true, field.privateMode, config().privateWeightSlide))"))
        // Every other learn refuses a no-learning field as before: only the slide passes `slide = true`.
        val callers = ImeSources.all().sumOf { s -> Regex("slide = true").findAll(s.text).count() }
        assertEquals(1, callers)
    }
}
