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

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which fields take an automatic space.
 *
 * `EditorInfo` is a plain data holder with no framework behind it, so the derivation is
 * testable on the JVM although the service around it is not, the same reason
 * [autospacesTappedWord] is a free function.
 */
class EditorStateTest {

    private fun stateFor(inputType: Int): EditorState =
        EditorState.from(EditorInfo().also { it.inputType = inputType })

    /** A field carrying an imeOptions flag instead of an inputType variation. */
    private fun stateForOptions(inputType: Int, imeOptions: Int): EditorState =
        EditorState.from(
            EditorInfo().also {
                it.inputType = inputType
                it.imeOptions = imeOptions
            },
        )

    @Test
    fun anEmailFieldIsAnAddress() {
        assertTrue(
            stateFor(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            ).addressField,
        )
    }

    @Test
    fun aWebEmailFieldIsAnAddress() {
        // The variation browsers report, which is not the same constant.
        assertTrue(
            stateFor(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            ).addressField,
        )
    }

    @Test
    fun aUrlFieldIsAnAddress() {
        assertTrue(
            stateFor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI).addressField,
        )
    }

    @Test
    fun ordinaryProseIsNot() {
        assertFalse(
            stateFor(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ).addressField,
        )
    }

    @Test
    fun anEmailSubjectIsNot() {
        // Prose that happens to live in a mail client. Only the address line is a
        // single token.
        assertFalse(
            stateFor(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            ).addressField,
        )
    }

    @Test
    fun aFieldWithNoEditorInfoIsNot() {
        assertFalse(EditorState.from(null).addressField)
        assertFalse(EditorState.DEFAULT.addressField)
    }

    // ------------------------------------------------- private versus no-learning
    //
    // DuckDuckGo and Molly set IME_FLAG_NO_PERSONALIZED_LEARNING on ordinary text fields.
    // Folded into privateMode, which switches off the whole suggestion pipeline, it made the
    // keyboard look stuck in password mode. The flag asks the keyboard to forget, not to stop.

    @Test
    fun aNoLearningFieldStillOffersSuggestions() {
        val s = stateForOptions(
            InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
        )
        assertFalse(s.privateMode)
    }

    @Test
    fun aNoLearningFieldDoesNotLearn() {
        val s = stateForOptions(
            InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
        )
        assertTrue(s.noLearning)
        assertTrue(s.teachesNothing)
    }

    @Test
    fun aPasswordFieldIsBothPrivateAndTeachesNothing() {
        val s = stateFor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertTrue(s.privateMode)
        assertTrue(s.teachesNothing)
    }

    @Test
    fun aVisiblePasswordFieldIsStillPrivate() {
        // The variation a "show password" toggle switches to. Visible to the user is not
        // the same as safe to keep.
        val s = stateFor(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        )
        assertTrue(s.privateMode)
    }

    @Test
    fun aNumericPinIsPrivate() {
        val s = stateFor(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )
        assertTrue(s.privateMode)
    }

    @Test
    fun ordinaryProseIsNeither() {
        val s = stateFor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        assertFalse(s.privateMode)
        assertFalse(s.noLearning)
        assertFalse(s.teachesNothing)
    }

    @Test
    fun aNoLearningPasswordFieldIsBoth() {
        // Nothing stops an app setting both, and the password half must win the display
        // decisions.
        val s = stateForOptions(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
        )
        assertTrue(s.privateMode)
        assertTrue(s.noLearning)
    }

    private fun stateForPrivate(options: String?): EditorState =
        EditorState.from(
            EditorInfo().also {
                it.inputType = InputType.TYPE_CLASS_TEXT
                it.privateImeOptions = options
            },
        )

    @Test
    fun kineticasOwnTriggerFieldTakesNoAutomaticSpace() {
        // The expansion trigger field (#19): one token, like an address.
        assertTrue(stateForPrivate(EditorState.ONE_TOKEN_OPTION).addressField)
        assertTrue(stateForPrivate("other.app.flag, ${EditorState.ONE_TOKEN_OPTION}").addressField)
    }

    @Test
    fun anOrdinaryFieldHasNoOneTokenOption() {
        assertFalse(stateForPrivate(null).addressField)
        assertFalse(stateForPrivate("other.app.flag").addressField)
        assertFalse(stateForPrivate("${EditorState.ONE_TOKEN_OPTION}Extra").addressField)
    }

    @Test
    fun aPickWritesNoSpaceInAOneTokenField() {
        assertFalse(spacesAfterPick(addressField = true))
        assertTrue(spacesAfterPick(addressField = false))
    }

    @Test
    fun eachFieldSaysWhatKindOfKeysItWants() {
        val text = InputType.TYPE_CLASS_TEXT
        assertEquals(FieldKind.EMAIL, stateFor(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).fieldKind)
        assertEquals(FieldKind.EMAIL, stateFor(text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS).fieldKind)
        assertEquals(FieldKind.URL, stateFor(text or InputType.TYPE_TEXT_VARIATION_URI).fieldKind)
        assertEquals(FieldKind.NUMERIC, stateFor(InputType.TYPE_CLASS_NUMBER).fieldKind)
        assertEquals(FieldKind.NUMERIC, stateFor(InputType.TYPE_CLASS_PHONE).fieldKind)
        assertEquals(FieldKind.NUMERIC, stateFor(InputType.TYPE_CLASS_DATETIME).fieldKind)
        assertEquals(FieldKind.TEXT, stateFor(text).fieldKind)
        // A PIN is a password first: nothing about it is offered or switched.
        assertEquals(
            FieldKind.TEXT,
            stateFor(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD).fieldKind,
        )
    }

    @Test
    fun anAddressNeverStartsWithACapital() {
        val caps = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        assertFalse(stateFor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or caps).capSentences)
        assertFalse(stateFor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or caps).capSentences)
        assertTrue(stateFor(InputType.TYPE_CLASS_TEXT or caps).capSentences)
    }

    private fun stateForField(options: String?, fieldPackage: String?, own: String?): EditorState =
        EditorState.from(
            EditorInfo().also {
                it.inputType = InputType.TYPE_CLASS_TEXT
                it.privateImeOptions = options
                it.packageName = fieldPackage
            },
            own,
        )

    @Test
    fun theSettingsTryFieldIsKnownByItsOptionAndTheKeyboardsOwnPackage() {
        val own = "com.kinetica.keyboard"
        val dev = "$own.dev"
        assertTrue(stateForField(EditorState.TRY_FIELD_OPTION, own, own).ownTryField)
        // The DEV build compares its own runtime package, suffix included.
        assertTrue(stateForField("other.flag,${EditorState.TRY_FIELD_OPTION}", dev, dev).ownTryField)
        // Another app cannot claim it, nor can the release keyboard read the DEV settings' field.
        assertFalse(stateForField(EditorState.TRY_FIELD_OPTION, "org.other.app", own).ownTryField)
        assertFalse(stateForField(EditorState.TRY_FIELD_OPTION, dev, own).ownTryField)
        // The package alone is not the field: the Tutor and the dialogs still open settings.
        assertFalse(stateForField(null, own, own).ownTryField)
        assertFalse(stateForField(EditorState.ONE_TOKEN_OPTION, own, own).ownTryField)
        assertFalse(stateForField(EditorState.TRY_FIELD_OPTION, own, null).ownTryField)
    }

    /**
     * The try field asks for no learning, as the settings' own field, so the kept trail faded there
     * and its switch could not be tried. Another app's no-learning field, a forged option and a
     * password field still fade it.
     */
    @Test
    fun theTryFieldKeepsTheTrailOtherNoLearningFieldsDoNot() {
        val own = "com.kinetica.keyboard.dev"
        fun field(options: String?, pkg: String, inputType: Int = InputType.TYPE_CLASS_TEXT) = EditorState.from(
            EditorInfo().also {
                it.inputType = inputType
                it.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                it.privateImeOptions = options
                it.packageName = pkg
            },
            own,
        )
        val tryField = field(EditorState.TRY_FIELD_OPTION, own)
        assertTrue(tryField.teachesNothing)
        assertTrue(tryField.keepsTrail)
        assertFalse(field(null, "org.other.app").keepsTrail)
        assertFalse(field(EditorState.TRY_FIELD_OPTION, "org.other.app").keepsTrail)
        assertFalse(field(null, own).keepsTrail)
        val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertFalse(field(EditorState.TRY_FIELD_OPTION, own, password).keepsTrail)
        assertTrue(stateFor(InputType.TYPE_CLASS_TEXT).keepsTrail)
    }

    @Test
    fun theCalibrationFieldNamesItsWordFromTheKeyboardsOwnPackageOnly() {
        val own = "com.kinetica.keyboard"
        val option = EditorState.calibrationField("quick")
        val field = stateForField(option, own, own)
        assertEquals("quick", field.calibrationWord)
        assertTrue(field.ownTryField)
        assertEquals("jugs", stateForField("${EditorState.CALIBRATE_OPTION}jugs", "$own.dev", "$own.dev").calibrationWord)
        // Another app cannot ask for one, and a word must be letters.
        assertNull(stateForField(option, "org.other.app", own).calibrationWord)
        assertNull(stateForField(option, own, null).calibrationWord)
        assertNull(stateForField("${EditorState.CALIBRATE_OPTION}", own, own).calibrationWord)
        assertNull(stateForField("${EditorState.CALIBRATE_OPTION}two words", own, own).calibrationWord)
        assertNull(stateForField("${EditorState.CALIBRATE_OPTION}x1", own, own).calibrationWord)
        assertNull(stateForField(EditorState.TRY_FIELD_OPTION, own, own).calibrationWord)
    }

    @Test
    fun aClassZeroFieldIsRaw() {
        // TYPE_NULL: the app reads key events. Reported from a bank app that took no typing.
        val raw = stateFor(InputType.TYPE_NULL)
        assertEquals(FieldKind.RAW, raw.fieldKind)
        assertTrue(raw.raw)
        assertTrue(raw.teachesNothing)
        assertFalse(raw.offersCorrections)
        // Nothing about class 0 says secret: the trail and the clipboard pane stay.
        assertFalse(raw.privateMode)
        assertFalse(raw.capSentences)
        assertFalse(raw.multiline)
        // An action on a raw field is still the field's action.
        val done = stateForOptions(InputType.TYPE_NULL, EditorInfo.IME_ACTION_DONE)
        assertEquals(FieldKind.RAW, done.fieldKind)
        assertEquals(EditorInfo.IME_ACTION_DONE, done.actionId)
    }

    @Test
    fun noOtherClassIsRaw() {
        val text = InputType.TYPE_CLASS_TEXT
        val number = InputType.TYPE_CLASS_NUMBER
        val kinds = mapOf(
            text to FieldKind.TEXT,
            text or InputType.TYPE_TEXT_FLAG_MULTI_LINE to FieldKind.TEXT,
            text or InputType.TYPE_TEXT_VARIATION_PASSWORD to FieldKind.TEXT,
            text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD to FieldKind.TEXT,
            text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD to FieldKind.TEXT,
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT to FieldKind.TEXT,
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS to FieldKind.EMAIL,
            text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS to FieldKind.EMAIL,
            text or InputType.TYPE_TEXT_VARIATION_URI to FieldKind.URL,
            number to FieldKind.NUMERIC,
            number or InputType.TYPE_NUMBER_FLAG_DECIMAL to FieldKind.NUMERIC,
            number or InputType.TYPE_NUMBER_VARIATION_PASSWORD to FieldKind.TEXT,
            InputType.TYPE_CLASS_PHONE to FieldKind.NUMERIC,
            InputType.TYPE_CLASS_DATETIME to FieldKind.NUMERIC,
            InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME to FieldKind.NUMERIC,
        )
        for ((type, kind) in kinds) {
            val state = stateFor(type)
            assertEquals("inputType 0x${Integer.toHexString(type)}", kind, state.fieldKind)
            assertFalse("inputType 0x${Integer.toHexString(type)}", state.raw)
        }
        // No EditorInfo at all is not a raw field: nothing asked for key events.
        assertFalse(EditorState.from(null).raw)
    }
}
