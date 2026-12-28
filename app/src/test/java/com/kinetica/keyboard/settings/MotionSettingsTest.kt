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

package com.kinetica.keyboard.settings

import com.kinetica.keyboard.ui.Motion
import com.kinetica.keyboard.ui.Ripples
import com.kinetica.keyboard.ui.SurfaceRises
import com.kinetica.keyboard.ui.Wind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Look > Motion: every effect a switch, off by default, its own settings under it, read into [Motion]. */
class MotionSettingsTest {

    private val xml = PrefsXml.read()

    private fun screen(): String =
        xml.substringAfter("android:key=\"pref_group_motion\"").substringBefore("</PreferenceScreen>")

    @Test
    fun everyMotionRowIsASwitchOffByDefault() {
        val screen = screen()
        for (key in Prefs.MOTION_KEYS) {
            val tag = PrefsXml.openTag(xml, key)
            assertTrue("$key is a switch", tag.startsWith("<SwitchPreferenceCompat"))
            assertTrue("$key off in XML", tag.contains("android:defaultValue=\"${Prefs.DEFAULT_MOTION}\""))
            assertTrue("$key on the Motion screen", screen.contains("android:key=\"$key\""))
        }
        assertEquals(false, Prefs.DEFAULT_MOTION)
    }

    @Test
    fun theMotionScreenHoldsItsSwitchesAndTheNote() {
        val keys = PrefsXml.keysIn(screen())
        assertEquals(Prefs.MOTION_ROWS + "pref_motion_note", keys)
        assertEquals(Prefs.MOTION_KEYS, Prefs.MOTION_ROWS.filter { it in Prefs.MOTION_KEYS })
        assertTrue("no dependency on a nested screen", !screen().contains("android:dependency"))
    }

    @Test
    fun theTapCircleCentreIsAChoiceWhereTheThumbIsByDefault() {
        // The gate: a circle tied to the key's centre read as off the thumb; where the thumb is ships.
        val tag = PrefsXml.openTag(xml, Prefs.MOTION_RINGS_AT)
        assertTrue(tag, tag.startsWith("<ListPreference"))
        assertTrue(tag, tag.contains("android:defaultValue=\"${Prefs.DEFAULT_MOTION_RINGS_AT}\""))
        assertEquals("touch", Prefs.DEFAULT_MOTION_RINGS_AT)
        assertEquals(false, KeyboardConfig.from(MapPrefs(emptyMap())).motion.ringsOnKey)
        val onKey = MapPrefs(mapOf(Prefs.MOTION_RINGS to true, Prefs.MOTION_RINGS_AT to Motion.RINGS_ON_KEY))
        assertEquals(Motion(rings = true, ringsOnKey = true), KeyboardConfig.from(onKey).motion)
        assertEquals(false, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_RINGS_AT to "touch"))).motion.ringsOnKey)
    }

    @Test
    fun theWindStrengthIsASliderAtTwiceTheOldGust() {
        val tag = PrefsXml.openTag(xml, Prefs.MOTION_WIND_STRENGTH)
        assertTrue(tag, tag.startsWith("<SeekBarPreference"))
        assertTrue(tag, tag.contains("android:defaultValue=\"${Wind.DEFAULT_STRENGTH}\""))
        assertTrue(tag, tag.contains("android:max=\"${Wind.MAX_STRENGTH}\""))
        assertTrue(tag, tag.contains("app:min=\"${Wind.MIN_STRENGTH}\""))
        assertEquals(Wind.DEFAULT_STRENGTH, KeyboardConfig.from(MapPrefs(emptyMap())).motion.windStrength)
        assertEquals(80, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_WIND_STRENGTH to 80))).motion.windStrength)
        assertEquals(Wind.MAX_STRENGTH, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_WIND_STRENGTH to 900))).motion.windStrength)
    }

    @Test
    fun theRippleStrengthIsASliderUnderItsSwitch() {
        val tag = PrefsXml.openTag(xml, Prefs.MOTION_RIPPLE_STRENGTH)
        assertTrue(tag, tag.startsWith("<SeekBarPreference"))
        assertTrue(tag, tag.contains("android:defaultValue=\"${Ripples.DEFAULT_STRENGTH}\""))
        assertTrue(tag, tag.contains("android:max=\"${Ripples.MAX_STRENGTH}\""))
        assertTrue(tag, tag.contains("app:min=\"${Ripples.MIN_STRENGTH}\""))
        assertEquals(Prefs.MOTION_RIPPLE_STRENGTH, Prefs.MOTION_ROWS[Prefs.MOTION_ROWS.indexOf(Prefs.MOTION_RIPPLE) + 1])
        assertEquals(100, KeyboardConfig.from(MapPrefs(emptyMap())).motion.rippleStrength)
        assertEquals(150, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_RIPPLE_STRENGTH to 150))).motion.rippleStrength)
        assertEquals(Ripples.MIN_STRENGTH, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_RIPPLE_STRENGTH to 0))).motion.rippleStrength)
    }

    @Test
    fun theSurfaceSpeedIsASliderUnderItsSwitch() {
        val tag = PrefsXml.openTag(xml, Prefs.MOTION_SURFACE_SPEED)
        assertTrue(tag, tag.startsWith("<SeekBarPreference"))
        assertTrue(tag, tag.contains("android:defaultValue=\"${SurfaceRises.DEFAULT_SPEED}\""))
        assertTrue(tag, tag.contains("android:max=\"${SurfaceRises.MAX_SPEED}\""))
        assertTrue(tag, tag.contains("app:min=\"${SurfaceRises.MIN_SPEED}\""))
        assertEquals(Prefs.MOTION_SURFACE_SPEED, Prefs.MOTION_ROWS[Prefs.MOTION_ROWS.indexOf(Prefs.MOTION_SURFACE) + 1])
        assertTrue("in no feel, as its switch", Prefs.MOTION_SURFACE_SPEED !in Prefs.FEEL_MOTION_KEYS)
        assertEquals(100, KeyboardConfig.from(MapPrefs(emptyMap())).motion.surfaceSpeed)
        assertEquals(250, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_SURFACE_SPEED to 250))).motion.surfaceSpeed)
        assertEquals(SurfaceRises.MAX_SPEED, KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_SURFACE_SPEED to 900))).motion.surfaceSpeed)
    }

    @Test
    fun anUpgradeReadsEveryEffectOff() {
        assertEquals(Motion(), KeyboardConfig.from(MapPrefs(emptyMap())).motion)
    }

    @Test
    fun eachSwitchTurnsItsEffectOn() {
        assertEquals(Motion(rings = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_RINGS to true))).motion)
        assertEquals(Motion(ripple = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_RIPPLE to true))).motion)
        assertEquals(Motion(spring = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_SPRING to true))).motion)
        assertEquals(Motion(pill = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_PILL to true))).motion)
        assertEquals(Motion(wind = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_WIND to true))).motion)
        assertEquals(Motion(flight = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_FLIGHT to true))).motion)
        assertEquals(Motion(flash = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_FLASH to true))).motion)
        assertEquals(Motion(meter = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_METER to true))).motion)
        assertEquals(Motion(surface = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_SURFACE to true))).motion)
        assertEquals(Motion(drift = true), KeyboardConfig.from(MapPrefs(mapOf(Prefs.MOTION_DRIFT to true))).motion)
    }
}
