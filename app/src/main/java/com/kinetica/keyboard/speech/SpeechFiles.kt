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

package com.kinetica.keyboard.speech

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * The speech model files, kept unpacked in the app's no-backup folder: 30 to 40 MB each, and
 * downloaded again in a minute, so they stay out of backups. A file comes in only by [import]
 * from one the user picked; the app never downloads anything itself.
 */
object SpeechFiles {

    enum class Result { KEPT, NOT_THAT_FILE, FAILED }

    private fun dir(context: Context) = File(context.noBackupFilesDir, "speech")

    fun file(context: Context, f: SpeechPacks.File) = File(dir(context), f.stored)

    fun has(context: Context, f: SpeechPacks.File): Boolean = file(context, f).isFile

    /** The names of the files kept, as [SpeechPacks.File.stored]. */
    fun kept(context: Context): Set<String> = dir(context).list()?.filterNotTo(HashSet()) { it.endsWith(PART) }.orEmpty()

    fun remove(context: Context, f: SpeechPacks.File) {
        file(context, f).delete()
    }

    /**
     * Copies the picked file in as [f], unpacking it when it is gzipped, and keeps it only when its
     * first bytes are that kind of file and, once the library and what it loads with are here,
     * tinyasr loads it (a model must also speak its first language). Blocks: call off the main thread.
     */
    fun import(context: Context, uri: Uri, f: SpeechPacks.File): Result {
        val target = file(context, f)
        val temp = File(target.parentFile, target.name + PART)
        try {
            target.parentFile?.mkdirs()
            val input = context.contentResolver.openInputStream(uri) ?: return Result.FAILED
            val ok = input.use { raw -> copyUnpacked(BufferedInputStream(raw), temp, SpeechPacks.kind(f)) }
            if (!ok || !loads(context, temp, f)) {
                temp.delete()
                return Result.NOT_THAT_FILE
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return Result.FAILED
            }
            return Result.KEPT
        } catch (e: IOException) {
            temp.delete()
            return Result.FAILED
        } catch (e: SecurityException) {
            temp.delete()
            return Result.FAILED
        }
    }

    private fun copyUnpacked(stream: BufferedInputStream, out: File, kind: SpeechPacks.Kind): Boolean {
        stream.mark(HEAD)
        val gz = SpeechPacks.isGzip(peek(stream))
        stream.reset()
        val data: InputStream = if (gz) BufferedInputStream(GZIPInputStream(stream, BUFFER)) else stream
        data.mark(HEAD)
        if (!SpeechPacks.looksLike(kind, peek(data))) return false
        data.reset()
        out.outputStream().use { data.copyTo(it, BUFFER) }
        return true
    }

    private fun peek(stream: InputStream): ByteArray {
        val head = ByteArray(HEAD)
        var n = 0
        while (n < HEAD) {
            val r = stream.read(head, n, HEAD - n)
            if (r < 0) break
            n += r
        }
        return head.copyOf(n)
    }

    /**
     * The file is tried with what it loads with, when that is here: a file the first bytes let
     * through can still be another version or cut short.
     */
    private fun loads(context: Context, candidate: File, f: SpeechPacks.File): Boolean {
        if (!SpeechNative.available) return true
        val detector = file(context, SpeechPacks.DETECTOR)
        return when (SpeechPacks.kind(f)) {
            SpeechPacks.Kind.LANGUAGE_ID -> {
                if (!detector.isFile) return true
                val lid = SpeechNative.lidLoad(candidate.path, detector.path, 1)
                SpeechNative.lidFree(lid)
                lid != 0L
            }
            SpeechPacks.Kind.DETECTOR -> {
                val model = SpeechPacks.MODELS.map { file(context, it.file) }.firstOrNull { it.isFile } ?: return true
                tryModel(model, candidate, null)
            }
            SpeechPacks.Kind.MODEL -> {
                if (!detector.isFile) return true
                val code = SpeechPacks.MODELS.firstOrNull { it.stored == f.stored }?.codes?.firstOrNull()
                tryModel(candidate, detector, code)
            }
        }
    }

    private fun tryModel(asr: File, vad: File, code: String?): Boolean {
        val models = SpeechNative.load(asr.path, vad.path)
        if (models == 0L) return false
        try {
            if (code == null) return true
            return SpeechNative.languageList(models).any { it.equals(code, ignoreCase = true) }
        } finally {
            SpeechNative.free(models)
        }
    }

    private const val PART = ".part"
    private const val HEAD = 8
    private const val BUFFER = 64 * 1024
}
