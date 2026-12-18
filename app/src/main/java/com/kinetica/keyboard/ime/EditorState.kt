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

/**
 * What a field holds, as far as its keys go: an email address or a web address wants a key the
 * comma can give up and domain endings on the period, and a number field may want the number pad.
 */
enum class FieldKind {
    TEXT, EMAIL, URL, NUMERIC,

    /**
     * Input class 0 (`TYPE_NULL`): the app reads key events, not committed text, so nothing it
     * cannot take back as keys is written there.
     */
    RAW;

    /** The character the comma key types in this kind of field, or null for the comma. */
    val commaChar: String?
        get() = when (this) {
            EMAIL -> "@"
            URL -> "/"
            else -> null
        }

    /**
     * Endings the period key's menu opens on in this kind of field. An address ends in one, and
     * there is no autospace in either kind, so a cell writes straight onto the name before it.
     */
    val domainEndings: List<String>
        get() = when (this) {
            EMAIL, URL -> DOMAIN_ENDINGS
            else -> emptyList()
        }

    private companion object {
        val DOMAIN_ENDINGS = listOf(".com", ".net", ".org")
    }
}

/**
 * Per-field editor facts derived once in onStartInput.
 *
 * [privateMode] and [noLearning] are separate because the two requests are: a password
 * field wants nothing offered and nothing kept, while a no-learning field wants an ordinary
 * keyboard that forgets. [teachesNothing] is the guard for anything that persists.
 */
data class EditorState(
    val privateMode: Boolean,
    val noLearning: Boolean,
    val multiline: Boolean,
    val actionId: Int,
    val capSentences: Boolean,
    val addressField: Boolean,
    /** IME_FLAG_NO_ENTER_ACTION: the app wants enter to write a newline, whatever its action. */
    val noEnterAction: Boolean = false,
    /** The app's own name for its enter action, or null. */
    val actionLabel: String? = null,
    /** The action id that goes with [actionLabel]. */
    val customActionId: Int = 0,
    val fieldKind: FieldKind = FieldKind.TEXT,
    /** The try field under Kinetica's own settings: the settings are already open behind it. */
    val ownTryField: Boolean = false,
    /** Kinetica's own calibration screen: the word this field's taps are meant as, or null. */
    val calibrationWord: String? = null,
) {
    /** A class-0 field: keys only, no word in hand, no rewrite, no autospace, no bar. */
    val raw: Boolean get() = fieldKind == FieldKind.RAW

    /**
     * True when nothing about this field may be persisted. A raw field counts: its text is
     * never read back, so a learned word would be one the field may not hold.
     */
    val teachesNothing: Boolean get() = privateMode || noLearning || raw

    /**
     * True when a kept trail may stay up until the word ends. It spells the word longer than the
     * 250 ms fade, so a field that teaches nothing fades it. The settings try field is ours and is
     * where the switch is tried, so it keeps one unless it is private.
     */
    val keepsTrail: Boolean get() = !teachesNothing || (ownTryField && !privateMode && !raw)

    /**
     * True when a correction may be offered after a commit.
     *
     * [privateMode] alone: the strip records nothing, it names the word on screen and the
     * alternatives it beat, and every learning call behind a pick refuses the field itself.
     * Gating it on [teachesNothing] lost the strip in every app that sets
     * IME_FLAG_NO_PERSONALIZED_LEARNING on an ordinary field. A password field still gets
     * nothing, because the strip would put the password back on screen.
     */
    val offersCorrections: Boolean get() = !privateMode && !raw

    companion object {
        /**
         * The private option Kinetica's own settings put on a field that holds one token, an
         * expansion trigger. Read as [addressField], the same promise: no automatic space is
         * right there. Other keyboards ignore it.
         */
        const val ONE_TOKEN_OPTION = "com.kinetica.keyboard.oneToken"

        internal fun asksForOneToken(privateImeOptions: String?): Boolean =
            hasOption(privateImeOptions, ONE_TOKEN_OPTION)

        /**
         * The private option on the try field under every settings screen. Only read with the
         * field's package equal to the keyboard's own, so another app cannot claim it.
         */
        const val TRY_FIELD_OPTION = "com.kinetica.keyboard.tryField"

        internal fun isOwnTryField(privateImeOptions: String?, fieldPackage: String?, ownPackage: String?): Boolean =
            ownPackage != null && fieldPackage == ownPackage && hasOption(privateImeOptions, TRY_FIELD_OPTION)

        /**
         * The private option the tap calibration screen puts on its field, the word to tap after
         * the `=`. Read from the keyboard's own package only, as [TRY_FIELD_OPTION]; letters only.
         */
        const val CALIBRATE_OPTION = "com.kinetica.keyboard.calibrate="

        internal fun calibrationWord(privateImeOptions: String?, fieldPackage: String?, ownPackage: String?): String? {
            if (ownPackage == null || fieldPackage != ownPackage) return null
            val option = privateImeOptions?.split(',')?.map { it.trim() }?.firstOrNull { it.startsWith(CALIBRATE_OPTION) }
            return option?.removePrefix(CALIBRATE_OPTION)?.takeIf { w -> w.isNotEmpty() && w.all { it.isLetter() } }
        }

        /** The calibration field's options: a try field, so it learns nothing, with its word. */
        fun calibrationField(word: String): String = "$TRY_FIELD_OPTION,$CALIBRATE_OPTION$word"

        private fun hasOption(privateImeOptions: String?, option: String): Boolean =
            privateImeOptions?.split(',')?.any { it.trim() == option } == true

        val DEFAULT = EditorState(
            privateMode = false, noLearning = false, multiline = false,
            actionId = EditorInfo.IME_ACTION_NONE, capSentences = false,
            addressField = false,
        )

        /** [ownPackage] is the keyboard's package at runtime, `.dev` included. */
        fun from(info: EditorInfo?, ownPackage: String? = null): EditorState {
            if (info == null) return DEFAULT
            val inputType = info.inputType
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION

            val password = (
                cls == InputType.TYPE_CLASS_TEXT && (
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    )
                ) || (
                cls == InputType.TYPE_CLASS_NUMBER &&
                    variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                )
            // IME_FLAG_NO_PERSONALIZED_LEARNING asks only that nothing be learned. Apps such as
            // DuckDuckGo and Molly set it on ordinary text fields; folded into privateMode it
            // cost them suggestions, autocorrect and autospace.
            val noLearning =
                info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0

            // A field whose whole value is one token: an email address or a URL. An automatic
            // space there lands before the '@', deleting it re-arms the timer, and the address
            // cannot be finished. Read once here, not at each arming site.
            val address = cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_URI
                ) || asksForOneToken(info.privateImeOptions)

            val kind = when {
                cls == InputType.TYPE_CLASS_TEXT && (
                    variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                    ) -> FieldKind.EMAIL
                cls == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URL
                !password && (
                    cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
                        cls == InputType.TYPE_CLASS_DATETIME
                    ) -> FieldKind.NUMERIC
                // Class 0 asks for key events: a field that ignores commitText took no typing.
                cls == 0 -> FieldKind.RAW
                else -> FieldKind.TEXT
            }

            return EditorState(
                privateMode = password,
                noLearning = noLearning,
                multiline = cls == InputType.TYPE_CLASS_TEXT &&
                    inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
                actionId = info.imeOptions and EditorInfo.IME_MASK_ACTION,
                // Never in an address, whatever the app asks: `Name@` is no address.
                capSentences = cls == InputType.TYPE_CLASS_TEXT &&
                    inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0 &&
                    kind != FieldKind.EMAIL && kind != FieldKind.URL,
                addressField = address,
                noEnterAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0,
                actionLabel = info.actionLabel?.toString()?.takeIf { it.isNotBlank() },
                customActionId = info.actionId,
                fieldKind = kind,
                ownTryField = isOwnTryField(info.privateImeOptions, info.packageName, ownPackage),
                calibrationWord = calibrationWord(info.privateImeOptions, info.packageName, ownPackage),
            )
        }
    }
}
