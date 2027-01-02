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

import com.kinetica.keyboard.ime.TentativeEdit
import com.kinetica.keyboard.speech.SpeechPacks.Missing
import com.kinetica.keyboard.speech.SpeechPacks.Pack
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SpeechPacksTest {

    @Test
    fun eachPackDownloadsFromTinyasrsOwnListing() {
        // The links of tinyasr's models.json at library version 10.
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz", Pack.ENGLISH.url)
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/hi-mr-ur.tzf.gz", Pack.HINDI.url)
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/silero_vad.onnx.gz", Pack.DETECTOR.url)
        assertEquals("en", Pack.ENGLISH.code)
        assertEquals("hi", Pack.HINDI.code)
        assertNull(Pack.DETECTOR.code)
    }

    @Test
    fun theLanguageSettingFallsBackToEnglish() {
        assertEquals(Pack.HINDI, SpeechPacks.languagePack("hi"))
        assertEquals(Pack.ENGLISH, SpeechPacks.languagePack("en"))
        assertEquals(Pack.ENGLISH, SpeechPacks.languagePack(null))
        assertEquals(Pack.ENGLISH, SpeechPacks.languagePack("fr"))
    }

    @Test
    fun theFirstMissingPieceIsNamed() {
        val all = setOf(Pack.DETECTOR, Pack.ENGLISH)
        assertEquals(Missing.LIBRARY, SpeechPacks.missing(false, all, Pack.ENGLISH, true))
        assertEquals(Missing.DETECTOR, SpeechPacks.missing(true, setOf(Pack.ENGLISH), Pack.ENGLISH, true))
        assertEquals(Missing.MODEL, SpeechPacks.missing(true, all, Pack.HINDI, true))
        assertEquals(Missing.MICROPHONE, SpeechPacks.missing(true, all, Pack.ENGLISH, false))
        assertNull(SpeechPacks.missing(true, all, Pack.ENGLISH, true))
    }

    @Test
    fun aWrongFileIsToldApartByItsFirstBytes() {
        val model = "TZF7....".toByteArray()
        val onnx = byteArrayOf(0x08, 0x07, 0x12, 0x07)
        assertTrue(SpeechPacks.looksLike(Pack.ENGLISH, model))
        assertTrue(SpeechPacks.looksLike(Pack.HINDI, model))
        assertFalse(SpeechPacks.looksLike(Pack.ENGLISH, onnx))
        assertTrue(SpeechPacks.looksLike(Pack.DETECTOR, onnx))
        assertFalse(SpeechPacks.looksLike(Pack.DETECTOR, model))
        assertFalse(SpeechPacks.looksLike(Pack.ENGLISH, "<html>".toByteArray()))
        assertFalse(SpeechPacks.looksLike(Pack.ENGLISH, ByteArray(0)))
    }

    @Test
    fun gzipIsToldByItsMagic() {
        assertTrue(SpeechPacks.isGzip(byteArrayOf(0x1f, 0x8b.toByte(), 0x08)))
        assertFalse(SpeechPacks.isGzip("TZF7".toByteArray()))
        assertFalse(SpeechPacks.isGzip(byteArrayOf(0x1f)))
    }

    @Test
    fun dictatedTextStandsApartFromTheTextBeforeIt() {
        assertEquals("", SpeechText.lead(null))
        assertEquals("", SpeechText.lead(""))
        assertEquals("", SpeechText.lead("Hello "))
        assertEquals("", SpeechText.lead("Hello\n"))
        assertEquals(" ", SpeechText.lead("Hello"))
        assertEquals("", SpeechText.written(" ", ""))
        assertEquals(" And so", SpeechText.written(" ", "And so"))
    }

    @Test
    fun aGrowingTranscriptIsWrittenAsItsNewTailOnly() {
        // The field is rewritten from where the old and new text part, as the word in hand is.
        val edit = TentativeEdit.between(" And so my fellow.", " And so my fellow Americans.")
        assertEquals(1, edit.drop)
        assertEquals(" Americans.", edit.add)
    }

    @Test
    fun theVendoredLibraryIsTheVersionTheLinksServe() {
        val lib = read("native/tinyasr/src/lib.rs")
        val version = Regex("""pub fn version\(\) -> u32 \{\s*(\d+)\s*\}""").find(lib)?.groupValues?.get(1)?.toInt()
        assertEquals(SpeechPacks.LIBRARY_VERSION, version)
    }

    @Test
    fun theManifestMayRecordButNeverReachesTheNetwork() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android.permission.RECORD_AUDIO"))
        assertFalse(manifest.contains("android.permission.INTERNET"))
    }

    @Test
    fun speechCodeOpensNoConnection() {
        val dir = path("app/src/main/java/com/kinetica/keyboard/speech")
        Files.list(dir).use { files ->
            for (f in files) {
                val src = String(Files.readAllBytes(f))
                assertFalse("$f imports java.net", src.contains("import java.net"))
                assertFalse("$f opens a URL", src.contains("openConnection"))
            }
        }
    }

    @Test
    fun theBridgeExportsWhatSpeechNativeDeclares() {
        val bridge = read("native/jni/kinetica_asr.c")
        val kotlin = read("app/src/main/java/com/kinetica/keyboard/speech/SpeechNative.kt")
        val declared = Regex("""external fun (\w+)\(""").findAll(kotlin).map { it.groupValues[1] }.toSet()
        val exported = Regex("""JNICALL JFN\((\w+)\)""").findAll(bridge).map { it.groupValues[1] }.toSet()
        assertTrue(declared.isNotEmpty())
        assertEquals(declared, exported)
    }

    private fun path(rel: String): Path {
        val direct = Paths.get(rel.removePrefix("app/"))
        val p = if (rel.startsWith("app/") && Files.exists(direct)) direct else Paths.get(rel)
        val up = Paths.get("..", rel)
        val found = listOf(p, up).firstOrNull { Files.exists(it) }
        assumeTrue("$rel not found", found != null)
        return found!!
    }

    private fun read(rel: String): String = String(Files.readAllBytes(path(rel)))
}
