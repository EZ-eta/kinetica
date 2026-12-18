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

package com.kinetica.keyboard.settings

import com.kinetica.keyboard.settings.BackupChain.Kind
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A month of daily runs into one folder, then a restore of every day the folder still holds. */
class DailyBackupTest {

    private class MemoryFolder : BackupFolder {
        val files = LinkedHashMap<String, List<String>>()
        override fun list(): List<String> = files.keys.toList()
        override fun read(name: String): List<String>? = files[name]
        override fun write(name: String, lines: List<String>) {
            files[name] = lines
        }
        override fun delete(name: String): Boolean = files.remove(name) != null
    }

    private val day0: LocalDate = LocalDate.of(2026, 12, 1)

    /** Day [i]'s keyboard: learns, forgets one word, changes a setting; unchanged on every fifth day. */
    private fun dataOn(i: Int, withPhrases: Boolean, withImage: Boolean): Backup.Data {
        val n = if (i > 0 && i % 5 == 0) i - 1 else i
        return Backup.Data(
            prefs = listOf(Backup.Pref("pref_height", Backup.PrefType.INT, (40 + n).toString())),
            words = (0..n + 2).filter { it != n - 2 }.map { Backup.Word("en", "w$it", 1 + it + n) },
            phrases = if (withPhrases) listOf(Backup.Phrase("en", "w0", "w$n", n + 1)) else emptyList(),
            backdrop = if (withImage) Backup.Backdrop(byteArrayOf(7, (n / 7).toByte()), "0,0,1,1", "") else null,
        )
    }

    private fun lines(d: Backup.Data): List<String> = Backup.encode(d).drop(1).toList()

    private fun sorted(r: Backup.Result): List<String> = lines((r as Backup.Result.Ok).data).sorted()

    @Test
    fun everyKeptDayRestoresAsItWas() {
        val folder = MemoryFolder()
        val ran = ArrayList<DailyBackup.Ran>()
        val fullImage = HashMap<LocalDate, List<String>>()
        for (i in 0 until 30) {
            val today = day0.plusDays(i.toLong())
            val out = DailyBackup.run(folder, today) { img -> lines(dataOn(i, withPhrases = true, withImage = img)) }
            ran.add(out.ran)
        }
        assertEquals(DailyBackup.Ran.FULL, ran[0])
        assertEquals(DailyBackup.Ran.FULL, ran[7])
        assertEquals(DailyBackup.Ran.DIFF, ran[1])
        // Day 5 is day 4's keyboard again: no file.
        assertEquals(DailyBackup.Ran.NONE, ran[5])
        assertFalse(folder.files.containsKey(BackupChain.nameOf(day0.plusDays(5), Kind.DIFF)))

        val days = DailyBackup.days(folder)
        assertEquals(day0.plusDays(29), days.first())
        for (day in days) {
            val i = (day.toEpochDay() - day0.toEpochDay()).toInt()
            val week = i - i % 7
            val expected = lines(dataOn(i, withPhrases = true, withImage = false)) +
                lines(dataOn(week, withPhrases = false, withImage = true)).filter(BackupChain::isImage)
            assertEquals("day $i", expected.sorted(), sorted(DailyBackup.restore(folder, day)))
        }
    }

    @Test
    fun theImageRidesInFullsOnly() {
        val folder = MemoryFolder()
        for (i in 0 until 9) {
            DailyBackup.run(folder, day0.plusDays(i.toLong())) { img -> lines(dataOn(i, true, img)) }
        }
        for ((name, body) in folder.files) {
            val full = BackupChain.parseName(name)!!.kind == Kind.FULL
            assertEquals(name, full, body.any(BackupChain::isImage))
        }
    }

    @Test
    fun aRunTheSameDayWritesNothing() {
        val folder = MemoryFolder()
        DailyBackup.run(folder, day0) { img -> lines(dataOn(0, false, img)) }
        val again = DailyBackup.run(folder, day0) { img -> lines(dataOn(3, false, img)) }
        assertEquals(DailyBackup.Ran.NONE, again.ran)
        assertEquals(1, folder.files.size)
    }

    @Test
    fun withoutTheTickNoPairIsWritten() {
        val folder = MemoryFolder()
        for (i in 0 until 3) {
            DailyBackup.run(folder, day0.plusDays(i.toLong())) { img -> lines(dataOn(i, false, img)) }
        }
        assertTrue(folder.files.values.flatten().none { it.startsWith("phrase\t") })
        val r = DailyBackup.restore(folder, day0.plusDays(2)) as Backup.Result.Ok
        assertTrue(r.data.phrases.isEmpty())
    }

    @Test
    fun aMonthKeepsFourWeeksAndNothingForeign() {
        val folder = MemoryFolder()
        folder.files["notes.txt"] = listOf("mine")
        var deleted = 0
        for (i in 0 until 36) {
            deleted += DailyBackup.run(folder, day0.plusDays(i.toLong())) { img -> lines(dataOn(i, false, img)) }.deleted
        }
        assertTrue(folder.files.containsKey("notes.txt"))
        val fulls = folder.files.keys.mapNotNull(BackupChain::parseName).filter { it.kind == Kind.FULL }
        assertEquals(4, fulls.size)
        assertTrue(deleted > 0)
        assertEquals(day0.plusDays(14), DailyBackup.days(folder).last())
    }

    @Test
    fun aDayWithNoChainIsNotABackup() {
        assertEquals(Backup.Result.NotABackup, DailyBackup.restore(MemoryFolder(), day0))
    }
}
