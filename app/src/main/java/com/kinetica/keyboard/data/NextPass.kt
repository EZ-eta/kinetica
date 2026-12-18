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

package com.kinetica.keyboard.data

import androidx.room.Entity

/**
 * How often the idle bar offered [next] first after [prev] and the user wrote another word.
 *
 * A bundled pair is ranked by a table the user never chose, so one they never type kept rank 1
 * forever; each pass fades the offer, and typing the pair clears it. [lang] is the offered word's,
 * so a language's phrase reset takes its passes too. Written only with phrase learning on, as
 * [UserBigram], and left out of backups: a pass is a weak, local signal that rebuilds in use.
 */
@Entity(tableName = "next_passes", primaryKeys = ["prev", "next", "lang"])
data class NextPass(
    val prev: String,
    val next: String,
    val lang: String,
    val passes: Int,
    val updatedAt: Long,
)
