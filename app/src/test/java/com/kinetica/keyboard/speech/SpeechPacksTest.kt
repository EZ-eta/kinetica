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
import com.kinetica.keyboard.speech.SpeechPacks.Kind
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

    private fun lang(code: String) = SpeechPacks.language(code)!!

    private val english get() = lang("en")
    private val hindi get() = lang("hi")
    private val russian get() = lang("ru")

    @Test
    fun eachFileDownloadsFromTinyasrsOwnListing() {
        // The links of tinyasr's models.json at library version 10.
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz", english.model.file.url)
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/hi-mr-ur.tzf.gz", hindi.model.file.url)
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/silero_vad.onnx.gz", SpeechPacks.DETECTOR.url)
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/tinylid.bin.gz", SpeechPacks.LANGUAGE_ID.url)
    }

    @Test
    fun aCodeIsServedByTheFirstModelThatListsIt() {
        // en-es-it-pt lists es, it, pt; English is en-ru-uk's, Khmer en-km's.
        assertEquals("en-ru-uk.tzf", english.model.stored)
        assertEquals("en-es-it-pt.tzf", lang("es").model.stored)
        assertEquals("en-km.tzf", lang("km").model.stored)
        assertEquals(english.model, russian.model)
    }

    @Test
    fun everyLanguageIsOfferedOnceInItsDefaultVariant() {
        val bases = SpeechPacks.LANGUAGES.map { it.base }
        assertEquals(bases.size, bases.toSet().size)
        assertTrue(SpeechPacks.LANGUAGES.size >= 70)
        assertEquals("uz-Latn", SpeechPacks.LANGUAGES.first { it.base == "uz" }.code)
        assertEquals("zh-Hans", SpeechPacks.LANGUAGES.first { it.base == "zh" }.code)
        assertEquals(37, SpeechPacks.MODELS.size)
    }

    @Test
    fun englishIsChosenWhenNothingIs() {
        assertEquals(listOf(english), SpeechPacks.chosen(null))
        assertEquals(listOf(english), SpeechPacks.chosen(emptySet()))
        assertEquals(listOf(english, hindi), SpeechPacks.chosen(setOf("hi", "en", "xx")))
    }

    @Test
    fun aFixedLanguageNeedsItsFile() {
        val chosen = listOf(english, hindi)
        val kept = setOf("en-ru-uk.tzf")
        assertNull(SpeechPacks.plan("hi", chosen, kept, languageId = true, last = null))
        val plan = SpeechPacks.plan("en", chosen, kept, languageId = true, last = null)!!
        assertEquals(english, plan.start)
        assertFalse(plan.detect)
        assertEquals(listOf(english), plan.choices)
    }

    @Test
    fun detectStartsInTheLastLanguageAndNeedsTwoReadyAndTheDetector() {
        val chosen = listOf(english, hindi)
        val both = setOf("en-ru-uk.tzf", "hi-mr-ur.tzf")
        val plan = SpeechPacks.plan(SpeechPacks.AUTO, chosen, both, languageId = true, last = "hi")!!
        assertEquals(hindi, plan.start)
        assertTrue(plan.detect)
        assertFalse(SpeechPacks.plan(SpeechPacks.AUTO, chosen, both, languageId = false, last = null)!!.detect)
        assertFalse(SpeechPacks.plan(SpeechPacks.AUTO, chosen, setOf("en-ru-uk.tzf"), languageId = true, last = "hi")!!.detect)
        assertNull(SpeechPacks.plan(SpeechPacks.AUTO, chosen, emptySet(), languageId = true, last = null))
    }

    @Test
    fun twoLanguagesOfOneFileAreBothReady() {
        val plan = SpeechPacks.plan(SpeechPacks.AUTO, listOf(english, russian), setOf("en-ru-uk.tzf"), languageId = true, last = null)!!
        assertEquals(listOf(english, russian), plan.choices)
        assertTrue(plan.detect)
    }

    @Test
    fun theLanguageKeyCyclesThroughTheReadyOnes() {
        val three = listOf(english, hindi, russian)
        assertEquals(hindi, SpeechPacks.other(english, three))
        assertEquals(english, SpeechPacks.other(russian, three))
        assertNull(SpeechPacks.other(english, listOf(english)))
    }

    @Test
    fun theFirstMissingPieceIsNamed() {
        val plan = SpeechPacks.Plan(english, listOf(english), false)
        assertEquals(Missing.LIBRARY, SpeechPacks.missing(false, true, plan, true))
        assertEquals(Missing.DETECTOR, SpeechPacks.missing(true, false, plan, true))
        assertEquals(Missing.MODEL, SpeechPacks.missing(true, true, null, true))
        assertEquals(Missing.MICROPHONE, SpeechPacks.missing(true, true, plan, false))
        assertNull(SpeechPacks.missing(true, true, plan, true))
    }

    @Test
    fun tinylidMustBeSurerTheLessItHeard() {
        assertFalse(SpeechPacks.sure(1, 0.70))
        assertTrue(SpeechPacks.sure(1, 0.86))
        assertTrue(SpeechPacks.sure(2, 0.924))
        assertFalse(SpeechPacks.sure(2, 0.70))
        assertTrue(SpeechPacks.sure(5, 0.61))
        assertFalse(SpeechPacks.sure(0, 0.99))
        assertEquals(listOf(1, 2, 5, 10, 20), SpeechPacks.DETECT_AT_S)
    }

    @Test
    fun tinylidsAnswerIsReadAgainstTheChoices() {
        val choices = listOf(english, hindi, lang("ku-Kurmanji"))
        assertEquals(english to 0.924, SpeechPacks.detected("en 0.924", choices))
        assertEquals(hindi, SpeechPacks.detected("hi 0.800", choices)?.first)
        assertEquals("ku-Kurmanji", SpeechPacks.detected("ku-Sorani 0.9", choices)?.first?.code)
        assertNull(SpeechPacks.detected(null, choices))
        assertNull(SpeechPacks.detected("fr 0.9", choices))
        assertEquals("en,hi,ku", SpeechPacks.candidates(choices))
    }

    @Test
    fun aWrongFileIsToldApartByItsFirstBytes() {
        val model = "TZF7....".toByteArray()
        val onnx = byteArrayOf(0x08, 0x08, 0x12, 0x06)
        val lid = byteArrayOf('T'.code.toByte(), 'L'.code.toByte(), 'I'.code.toByte(), 'D'.code.toByte(), 1, 0, 0, 0)
        assertTrue(SpeechPacks.looksLike(Kind.MODEL, model))
        assertFalse(SpeechPacks.looksLike(Kind.MODEL, onnx))
        assertTrue(SpeechPacks.looksLike(Kind.DETECTOR, onnx))
        assertFalse(SpeechPacks.looksLike(Kind.DETECTOR, model))
        assertTrue(SpeechPacks.looksLike(Kind.LANGUAGE_ID, lid))
        assertFalse(SpeechPacks.looksLike(Kind.LANGUAGE_ID, model))
        assertFalse(SpeechPacks.looksLike(Kind.MODEL, "<html>".toByteArray()))
        assertFalse(SpeechPacks.looksLike(Kind.MODEL, ByteArray(0)))
        assertEquals(Kind.DETECTOR, SpeechPacks.kind(SpeechPacks.DETECTOR))
        assertEquals(Kind.LANGUAGE_ID, SpeechPacks.kind(SpeechPacks.LANGUAGE_ID))
        assertEquals(Kind.MODEL, SpeechPacks.kind(hindi.model.file))
    }

    @Test
    fun gzipIsToldByItsMagic() {
        assertTrue(SpeechPacks.isGzip(byteArrayOf(0x1f, 0x8b.toByte(), 0x08)))
        assertFalse(SpeechPacks.isGzip("TZF7".toByteArray()))
        assertFalse(SpeechPacks.isGzip(byteArrayOf(0x1f)))
    }

    @Test
    fun learnedWordsGoAsTheUserWritesThemOnce() {
        val rows = listOf("kinetica" to "Kinetica", "purebillion" to null, "kinetica" to null, "a" to null, "x2" to null, "don't" to null)
        assertEquals("Kinetica purebillion don't", SpeechContext.words(rows))
        assertEquals("", SpeechContext.words(emptyList()))
    }

    @Test
    fun loudnessRunsFromSilenceToSpeakingUp() {
        assertEquals(0f, SpeechContext.level(FloatArray(1600), 1600), 0f)
        assertEquals(1f, SpeechContext.level(FloatArray(1600) { 0.5f }, 1600), 0f)
        val quiet = SpeechContext.level(FloatArray(1600) { 0.01f }, 1600)
        assertTrue(quiet > 0f && quiet < 1f)
        assertEquals(0f, SpeechContext.level(FloatArray(0), 0), 0f)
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
    fun theFieldsOwnCaseChangeIsFollowedAndAnythingElseStops() {
        assertEquals(SpeechText.Check.SAME, SpeechText.stillOurs(" ask not", " ask not"))
        assertEquals(SpeechText.Check.RECASED, SpeechText.stillOurs(" Ask not", " ask not"))
        assertEquals(SpeechText.Check.GONE, SpeechText.stillOurs(" ask nox", " ask not"))
        assertEquals(SpeechText.Check.GONE, SpeechText.stillOurs(null, " ask not"))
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
