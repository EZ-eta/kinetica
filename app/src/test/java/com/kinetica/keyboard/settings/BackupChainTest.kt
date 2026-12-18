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

import com.kinetica.keyboard.settings.BackupChain.Entry
import com.kinetica.keyboard.settings.BackupChain.Kind
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The daily backup's chain rules: a diff, its replay, a broken link, retention, when a run is due. */
class BackupChainTest {

    private val day0: LocalDate = LocalDate.of(2026, 12, 1)

    /** A keyboard that grows a little each day, loses a word, changes a setting, keeps one image. */
    private fun dataOn(i: Int) = Backup.Data(
        prefs = listOf(
            Backup.Pref("pref_autospace", Backup.PrefType.BOOL, (i % 2 == 0).toString()),
            Backup.Pref("pref_height", Backup.PrefType.INT, (40 + i).toString()),
        ),
        words = (0..i + 3).filter { it != i - 1 }.map { Backup.Word("en", "w$it", 1 + it + i) },
        blocked = if (i >= 3) listOf(Backup.Blocked("en", "teh")) else emptyList(),
        expansions = List(1 + i % 3) { Backup.Expand("vv", it, "t$it") },
        capitals = if (i % 4 == 0) listOf(Backup.Capital("en", "w1", "W1", 3)) else emptyList(),
        backdrop = Backup.Backdrop(byteArrayOf(1, 2, i.toByte()), "0,0,1,1", ""),
    )

    private fun records(d: Backup.Data): List<String> = Backup.encode(d).drop(1).toList()

    /** Writes [days] of [dataOn], a full every seventh day, as the run does. */
    private fun folder(days: Int): MutableMap<String, List<String>> {
        val files = LinkedHashMap<String, List<String>>()
        var prev: List<String> = emptyList()
        var last = ""
        for (i in 0 until days) {
            val date = day0.plusDays(i.toLong())
            val now = records(dataOn(i))
            if (i % 7 == 0) {
                last = BackupChain.nameOf(date, Kind.FULL)
                files[last] = BackupChain.fullFile(date, now)
            } else {
                val name = BackupChain.nameOf(date, Kind.DIFF)
                files[name] = BackupChain.diffFile(date, last, BackupChain.diff(prev, now))
                last = name
            }
            prev = now
        }
        return files
    }

    private fun entries(files: Map<String, List<String>>) = files.keys.mapNotNull(BackupChain::parseName)
    private fun reader(files: Map<String, List<String>>): (Entry) -> List<String>? = { files[it.name] }

    /** A backup's records in a fixed order, so two that hold the same things compare equal. */
    private fun canon(lines: List<String>): List<String> {
        val r = Backup.decode(lines.asSequence()) as Backup.Result.Ok
        return records(r.data).sorted()
    }

    @Test
    fun aDiffHoldsTheChangedTheNewAndTheGoneAndNoImage() {
        val old = listOf(
            "pref\tbool\tpref_a\ttrue", "word\ten\tcat\t3", "word\ten\tdog\t2", "backdrop\tc\tl\tAAAA",
        )
        val new = listOf(
            "pref\tbool\tpref_a\tfalse", "word\ten\tcat\t3", "word\ten\tcow\t1", "backdrop\tc\tl\tBBBB",
        )
        assertEquals(
            listOf("pref\tbool\tpref_a\tfalse", "word\ten\tcow\t1", "unset\tword\ten\tdog"),
            BackupChain.diff(old, new),
        )
    }

    @Test
    fun replayingEachDayGivesThatDaysFull() {
        val files = folder(20)
        val e = entries(files)
        for (i in 0 until 20) {
            val day = day0.plusDays(i.toLong())
            val replayed = BackupChain.replay(day, e, reader(files))!!
            val expected = records(dataOn(i)).filterNot(BackupChain::isImage) +
                // The image is the week's full's.
                records(dataOn(i - i % 7)).filter(BackupChain::isImage)
            assertEquals("day $i", expected.sorted(), canon(replayed))
        }
    }

    @Test
    fun aFullIsAPlainBackupAndADiffIsNot() {
        val files = folder(2)
        val full = files[BackupChain.nameOf(day0, Kind.FULL)]!!
        assertTrue(Backup.decode(full.asSequence()) is Backup.Result.Ok)
        val diff = files[BackupChain.nameOf(day0.plusDays(1), Kind.DIFF)]!!
        assertEquals(Backup.Result.NotABackup, Backup.decode(diff.asSequence()))
    }

    @Test
    fun aMissingDiffEndsTheChainTheDayBefore() {
        val files = folder(7)
        files.remove(BackupChain.nameOf(day0.plusDays(3), Kind.DIFF))
        val e = entries(files)
        val chain = BackupChain.chainFor(day0.plusDays(6), e, reader(files))!!
        assertEquals(day0.plusDays(2), chain.last().entry.date)
        assertEquals(
            listOf(2L, 1L, 0L).map { day0.plusDays(it) },
            BackupChain.restoreDays(e, reader(files)),
        )
    }

    @Test
    fun aFileCutShortIsNeverReplayed() {
        val files = folder(7)
        val name = BackupChain.nameOf(day0.plusDays(4), Kind.DIFF)
        files[name] = files[name]!!.dropLast(1)
        val chain = BackupChain.chainFor(day0.plusDays(6), entries(files), reader(files))!!
        assertEquals(day0.plusDays(3), chain.last().entry.date)
    }

    @Test
    fun aBrokenFullFallsBackToTheWeekBefore() {
        val files = folder(10)
        val name = BackupChain.nameOf(day0.plusDays(7), Kind.FULL)
        files[name] = files[name]!!.dropLast(1)
        val chain = BackupChain.chainFor(day0.plusDays(9), entries(files), reader(files))!!
        assertEquals(day0, chain.first().entry.date)
        assertEquals(day0.plusDays(6), chain.last().entry.date)
    }

    @Test
    fun noFullNoChain() {
        val files = folder(3)
        files.remove(BackupChain.nameOf(day0, Kind.FULL))
        assertNull(BackupChain.replay(day0.plusDays(2), entries(files), reader(files)))
    }

    @Test
    fun retentionKeepsFourFullsAndTheirDiffsAndNothingElse() {
        val files = folder(36)
        val names = files.keys + listOf("notes.txt", "kinetica_daily_2026-12-01_full (1).txt")
        val pruned = BackupChain.prune(names.mapNotNull(BackupChain::parseName)).map { it.name }.toSet()
        // Fulls on days 0, 7, 14, 21, 28, 35: the four newest begin on day 14.
        assertEquals((0 until 14).map { files.keys.elementAt(it) }.toSet(), pruned)
        assertTrue(BackupChain.prune(entries(folder(28))).isEmpty())
    }

    @Test
    fun onlyDailyNamesParse() {
        assertEquals(Entry(day0, Kind.FULL), BackupChain.parseName("kinetica_daily_2026-12-01_full.txt"))
        assertNull(BackupChain.parseName("kinetica_daily_2026-12-01_full (1).txt"))
        assertNull(BackupChain.parseName("kinetica_daily_2026-13-01_diff.txt"))
        assertNull(BackupChain.parseName("kinetica_backup_2026-12-01_1200.txt"))
    }

    @Test
    fun aRunIsDueADayAfterTheLastOrAnHourAfterAFailure() {
        val h = BackupChain.RETRY_MS
        val d = BackupChain.DAY_MS
        val t = 1_000_000_000_000L
        assertTrue(BackupChain.due(0, 0, t))
        assertFalse(BackupChain.due(t, t, t + d - 1))
        assertTrue(BackupChain.due(t, t, t + d))
        // The clock set back.
        assertTrue(BackupChain.due(t, t, t - 1))
        // A failed try after the last run waits an hour.
        assertFalse(BackupChain.due(t, t + d, t + d + h - 1))
        assertTrue(BackupChain.due(t, t + d, t + d + h))
        assertFalse(BackupChain.due(0, t, t + 1))
    }

    @Test
    fun aFullIsDueAWeekAfterTheLastOrWithNoChain() {
        assertTrue(BackupChain.fullDue(null, day0))
        assertFalse(BackupChain.fullDue(Entry(day0, Kind.FULL), day0.plusDays(6)))
        assertTrue(BackupChain.fullDue(Entry(day0, Kind.FULL), day0.plusDays(7)))
    }
}
