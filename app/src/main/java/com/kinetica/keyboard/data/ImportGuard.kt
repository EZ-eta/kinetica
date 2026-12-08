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

/**
 * Whether a load opens an imported list, and the fallback when it runs out of memory.
 *
 * An uncapped import ran the keyboard out of memory at every start: the load died on its thread and
 * the file stayed. Pure, so the decision and the fallback are tested on the JVM.
 */
object ImportGuard {

    /** Why an import is no longer opened. */
    enum class Failure {
        /** A load with it ran out of memory. */
        MEMORY,

        /** It adds more words than the cap, made before the cap existed. */
        SIZE,
    }

    /**
     * Whether a load opens the import: [hasFile], no [failure] marked, and its [added] words within
     * [cap]. An import with no info is opened; the memory fallback still covers it.
     */
    fun opensImport(hasFile: Boolean, failure: Failure?, added: Int?, cap: Int): Boolean =
        hasFile && failure == null && (added == null || added <= cap)

    /** A guarded load's result, null when it failed; [fellBack] the imports it marked. */
    class Guarded<T>(val value: T?, val fellBack: Set<String>, val error: OutOfMemoryError?)

    /**
     * Runs [loadAll] with [imports] open. On `OutOfMemoryError` every one of them is marked
     * [Failure.MEMORY] and [loadAll] runs once more on the bundled lists. All of them, since which
     * list ran out cannot be told: a bundled third load fails behind a large first one. With no
     * import open, or a second failure, the result is a failed load, never a thrown error.
     */
    fun <T> withFallback(
        imports: Set<String>,
        markFailed: (String, Failure) -> Unit,
        loadAll: (Set<String>) -> T,
    ): Guarded<T> {
        try {
            return Guarded(loadAll(imports), emptySet(), null)
        } catch (e: OutOfMemoryError) {
            if (imports.isEmpty()) return Guarded(null, emptySet(), e)
        }
        // Outside the catch: the first attempt's partial build is unreachable before the retry.
        for (lang in imports) markFailed(lang, Failure.MEMORY)
        return try {
            Guarded(loadAll(emptySet()), imports, null)
        } catch (e: OutOfMemoryError) {
            Guarded(null, imports, e)
        }
    }
}
