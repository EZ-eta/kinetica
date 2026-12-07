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

import com.kinetica.keyboard.ime.VoiceTap.Step
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The voice key can press a button in its keyboard and come back when dictation stops. */
class VoiceTapTest {

    private val idle = VoiceTap.signature("Voice typing", null, false, false, true, null)
    private val listening = VoiceTap.signature("Stop voice typing", null, false, false, true, null)

    @Test
    fun aButtonIsItsBareName() {
        for (typed in listOf(
            "key_pos_header_power_key", " key_pos_header_power_key ", "id/key_pos_header_power_key",
            "com.google.android.inputmethod.latin:id/key_pos_header_power_key",
        )) {
            assertEquals(typed, "key_pos_header_power_key", VoiceTap.button(typed))
        }
        for (bad in listOf(null, "", "  ", "id/", "1abc", "key pos", "a/b")) {
            assertNull("'$bad' must not be a button", VoiceTap.button(bad))
        }
    }

    @Test
    fun aViewMatchesInAnyResourcePackage() {
        val b = "key_pos_header_power_key"
        assertTrue(VoiceTap.matches("dev.jason.com.google.android.inputmethod.latin:id/$b", b))
        assertTrue(VoiceTap.matches("com.google.android.inputmethod.latin:id/$b", b))
        assertTrue(VoiceTap.matches(b, b))
        assertFalse(VoiceTap.matches("x:id/other_$b", b))
        assertFalse(VoiceTap.matches("x:id/${b}_2", b))
        assertFalse(VoiceTap.matches(null, b))
    }

    @Test
    fun aPressIsTakenOnceAndOnlyWhileFresh() {
        VoiceTap.arm("k", "mic", 1_000)
        assertEquals("mic", VoiceTap.take(1_500)?.button)
        assertNull(VoiceTap.take(1_600))
        VoiceTap.arm("k", "mic", 1_000)
        assertNull(VoiceTap.take(1_000 + VoiceTap.ARM_MS + 1))
    }

    @Test
    fun theButtonChangingAndComingBackEndsDictation() {
        val w = VoiceTap.Watch(idle, 0)
        assertEquals(Step.WAIT, w.seen(idle, 100))
        assertEquals(Step.WAIT, w.seen(listening, 1_000))
        assertEquals(Step.WAIT, w.seen(listening, 5_000))
        assertEquals(Step.DONE, w.seen(idle, 9_000))
    }

    @Test
    fun theButtonHiddenWhileListeningCountsAsAChange() {
        val w = VoiceTap.Watch(idle, 0)
        assertEquals(Step.WAIT, w.seen(null, 1_000))
        assertEquals(Step.DONE, w.seen(idle, 2_000))
    }

    @Test
    fun aSecondPressStopsEvenWhenTheButtonLooksTheSame() {
        val w = VoiceTap.Watch(idle, 0)
        assertEquals("the press itself", Step.WAIT, w.clicked(100))
        assertEquals(Step.WAIT, w.tick(VoiceTap.STOP_WAIT_MS + 200))
        assertEquals(Step.WAIT, w.clicked(4_000))
        assertEquals(Step.WAIT, w.seen(idle, 4_000 + VoiceTap.STOP_WAIT_MS - 1))
        assertEquals(Step.DONE, w.tick(4_000 + VoiceTap.STOP_WAIT_MS))
    }

    @Test
    fun anotherKeyboardOrALongWaitEndsWithoutSwitching() {
        assertEquals(Step.ABORT, VoiceTap.Watch(idle, 0).gone())
        val w = VoiceTap.Watch(idle, 0)
        assertEquals(Step.ABORT, w.seen(listening, VoiceTap.WATCH_MS + 1))
    }

    @Test
    fun theVoiceKeyArmsBeforeItSwitches() {
        val src = read("app/src/main/java/com/kinetica/keyboard/ime/EditorCommands.kt")
        val body = src.substringAfter("private fun startDictation()").substringBefore("\n    }\n")
        val arm = body.indexOf("VoiceTap.arm(")
        assertTrue("the voice key must arm the press", arm >= 0)
        assertTrue("arming comes before the switch", arm < body.indexOf("languageSync.switchTo("))
    }

    @Test
    fun choosingAKeyboardAsksForItsButtonAndThePresserShowsOnlyThen() {
        val src = read("app/src/main/java/com/kinetica/keyboard/settings/KeyboardPrefsFragment.kt")
        val pick = src.substringAfter("private fun pickDictationKeyboard()").substringBefore("\n    }\n")
        assertTrue("a chosen keyboard asks for its button", pick.contains("pickVoiceTapButton("))
        assertTrue("the automatic keyboard presses nothing", pick.contains("VoiceTap.save(ctx, null)"))
        val status = src.substringAfter("private fun refreshDictationStatus()").substringBefore("\n    }\n")
        assertTrue(status.contains("isVisible = chosen != null && button != null"))
        val rows = read("app/src/main/res/xml/keyboard_prefs.xml")
        assertFalse("the button is asked inside the keyboard choice", rows.contains("android:key=\"pref_voice_tap_button\""))
        assertTrue(rows.contains("android:key=\"pref_voice_tap_service\""))
    }

    @Test
    fun theServiceIsBoundOnlyByTheSystemAndAsksForNothingElse() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        val service = manifest.substringAfter("android:name=\".ime.VoiceTapService\"").substringBefore("</service>")
        assertTrue(service.contains("android:permission=\"android.permission.BIND_ACCESSIBILITY_SERVICE\""))
        assertTrue(service.contains("@xml/voice_tap_service"))
        assertFalse(manifest.contains("android.permission.INTERNET"))
        assertFalse(manifest.contains("android.permission.RECORD_AUDIO"))
    }

    @Test
    fun theServiceListensToOneKeyboardAtATime() {
        val src = read("app/src/main/java/com/kinetica/keyboard/ime/VoiceTapService.kt")
        assertTrue(src.contains("info.packageNames = arrayOf(packageName ?: this.packageName)"))
        val connected = src.substringAfter("override fun onServiceConnected()").substringBefore("\n    }\n")
        assertTrue("idle, it listens to this app alone", connected.contains("listen(null)"))
    }

    private fun read(rel: String): String {
        val direct = Paths.get(rel.removePrefix("app/"))
        val p: Path = if (Files.exists(direct)) direct else Paths.get(rel)
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }
}
