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
 * Whether an own text colour is too faint on the keys to read. 3:1 is WCAG's floor for large
 * text, which a key label is; under it the settings row says so, and the colour is still kept.
 *
 * No Android imports, so the rule is testable without a device.
 */
object TextContrast {

    const val MIN_RATIO = 3.0

    /** The contrast of [text] on [key] when it is under [MIN_RATIO], else null. */
    fun low(text: Int, key: Int): Double? = Hsv.contrast(text, key).takeIf { it < MIN_RATIO }
}
