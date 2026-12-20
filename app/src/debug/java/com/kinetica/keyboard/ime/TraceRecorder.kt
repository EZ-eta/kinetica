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

import android.content.Context
import com.kinetica.keyboard.BuildConfig
import com.kinetica.keyboard.capture.CaptureStore
import com.kinetica.keyboard.capture.LiveCaptureSession
import java.io.File
import java.io.IOException

/** Keep the most recent crash separate from gesture exports. Never send input to logcat. */
object TraceRecorder {
    internal val captures = CaptureStore()

    internal fun createSession() = LiveCaptureSession(
        BuildConfig.VERSION_NAME, "${BuildConfig.VERSION_NAME}:${BuildConfig.VERSION_CODE}", captures,
    )

    @Volatile var crashState: (() -> String)? = null
    private var crash: File? = null

    @Synchronized
    fun install(context: Context) {
        if (crash != null) return
        val file = File(context.filesDir, "trace/kinetica_crash.log")
        crash = file
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.parentFile?.mkdirs()
                val state = try { crashState?.invoke() } catch (_: RuntimeException) { null }
                file.bufferedWriter().use { out ->
                    out.appendLine("${error.javaClass.name} at ${System.currentTimeMillis()}")
                    if (state != null) out.appendLine(state)
                    error.stackTrace.forEach { out.appendLine(it.toString()) }
                }
            } catch (_: IOException) {
                // Android's handler below must still receive the original failure.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    fun lastCrash(context: Context): String? = try {
        File(context.filesDir, "trace/kinetica_crash.log").takeIf { it.isFile }?.readText()
    } catch (_: IOException) {
        null
    }

    fun clear(context: Context) {
        // Include pre-upgrade traces when the user requests deletion.
        for (name in listOf("kinetica_crash.log", "kinetica_trace.log", "kinetica_trace.log.1")) {
            File(context.filesDir, "trace/$name").delete()
        }
    }
}
