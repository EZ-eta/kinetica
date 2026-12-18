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
import java.io.IOException
import java.time.LocalDate

/** The folder a daily backup writes into, by file name. The device's is a picked document tree. */
interface BackupFolder {
    @Throws(IOException::class)
    fun list(): List<String>

    /** A file's lines, or null when there is no such file. */
    @Throws(IOException::class)
    fun read(name: String): List<String>?

    /** Writes [name] whole, replacing a file of that name. */
    @Throws(IOException::class)
    fun write(name: String, lines: List<String>)

    @Throws(IOException::class)
    fun delete(name: String): Boolean
}

/**
 * One daily run and one restore, over a [BackupFolder]. No Android here, so a month of runs and
 * every restore are tested on the JVM.
 */
object DailyBackup {

    enum class Ran { FULL, DIFF, NONE }

    data class Outcome(val ran: Ran, val lines: Int, val deleted: Int)

    /**
     * Writes today's file: a full when one is due, else the changes since the chain's last file;
     * nothing when nothing changed or today's file is there already. Then drops what no kept chain
     * reads. [records] gives the keyboard's record lines, the image's too when asked: it is read
     * only when a file is written, and the image only for a full.
     */
    @Throws(IOException::class)
    fun run(folder: BackupFolder, today: LocalDate, records: (withImage: Boolean) -> List<String>): Outcome {
        val entries = folder.list().mapNotNull(BackupChain::parseName)
        val chain = BackupChain.chainFor(today, entries) { folder.read(it.name) }
        var ran = Ran.NONE
        var lines = 0
        if (chain == null || chain.last().entry.date != today) {
            if (BackupChain.fullDue(chain?.first()?.entry, today)) {
                val now = records(true)
                folder.write(BackupChain.nameOf(today, Kind.FULL), BackupChain.fullFile(today, now))
                ran = Ran.FULL
                lines = now.size
            } else {
                val changes = BackupChain.diff(BackupChain.state(chain!!).values, records(false))
                if (changes.isNotEmpty()) {
                    folder.write(
                        BackupChain.nameOf(today, Kind.DIFF),
                        BackupChain.diffFile(today, chain.last().entry.name, changes),
                    )
                    ran = Ran.DIFF
                    lines = changes.size
                }
            }
        }
        val after = folder.list().mapNotNull(BackupChain::parseName)
        val deleted = BackupChain.prune(after).count { folder.delete(it.name) }
        return Outcome(ran, lines, deleted)
    }

    /** The days a restore can pick, newest first. */
    @Throws(IOException::class)
    fun days(folder: BackupFolder): List<LocalDate> =
        BackupChain.restoreDays(folder.list().mapNotNull(BackupChain::parseName)) { folder.read(it.name) }

    /** [day] as a plain backup read back; [Backup.Result.NotABackup] when no chain rebuilds it. */
    @Throws(IOException::class)
    fun restore(folder: BackupFolder, day: LocalDate): Backup.Result {
        val entries: List<Entry> = folder.list().mapNotNull(BackupChain::parseName)
        val lines = BackupChain.replay(day, entries) { folder.read(it.name) } ?: return Backup.Result.NotABackup
        return Backup.decode(lines.asSequence())
    }
}
