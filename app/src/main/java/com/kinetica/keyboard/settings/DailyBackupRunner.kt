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

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.engine.DecodeTrace
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A picked folder as a [BackupFolder], through [DocumentsContract] alone: no new dependency and no
 * storage permission, only the grant the user gave when picking it.
 */
class TreeFolder(context: Context, private val tree: Uri) : BackupFolder {

    private val resolver: ContentResolver = context.contentResolver
    private val treeId: String = DocumentsContract.getTreeDocumentId(tree)
    private var children: Map<String, String>? = null

    /** Display name to document id, read once and again after a write or delete. */
    private fun children(): Map<String, String> {
        children?.let { return it }
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val map = HashMap<String, String>()
        resolver.query(uri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                map[name] = id
            }
        } ?: throw IOException("cannot list $tree")
        children = map
        return map
    }

    private fun doc(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    override fun list(): List<String> = children().keys.toList()

    override fun read(name: String): List<String>? {
        val id = children()[name] ?: return null
        return resolver.openInputStream(doc(id))?.bufferedReader()?.use { it.readLines() }
            ?: throw IOException("cannot open $name")
    }

    override fun write(name: String, lines: List<String>) {
        delete(name)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
        val created = DocumentsContract.createDocument(resolver, parent, "text/plain", name)
            ?: throw IOException("cannot create $name")
        children = null
        try {
            resolver.openOutputStream(created, "w")?.bufferedWriter()?.use { w ->
                for (l in lines) {
                    w.write(l)
                    w.write(BackupRun.NEWLINE)
                }
            } ?: throw IOException("cannot open $name")
        } catch (e: IOException) {
            // A file cut short has no end line and is never replayed; removing it keeps the folder tidy.
            DocumentsContract.deleteDocument(resolver, created)
            throw e
        }
    }

    override fun delete(name: String): Boolean {
        val id = children()[name] ?: return false
        children = null
        return DocumentsContract.deleteDocument(resolver, doc(id))
    }
}

/**
 * Starts a daily backup run when one is due. Called as each field opens: the keyboard's data only
 * changes while typing, so no scheduler and no permission are needed. The run goes on the keyboard's
 * database thread; a failure is a line on the Backup screen, never a crash.
 */
object DailyBackupRunner {

    /** Why the last run failed, stored in [Prefs.DAILY_BACKUP_FAILURE] and named on the Backup screen. */
    const val NO_FOLDER = "folder"
    const val NO_ACCESS = "access"
    const val NO_WRITE = "write"
    const val OTHER = "other"

    private val running = AtomicBoolean(false)

    fun maybeRun(context: Context, executor: Executor) {
        val p = PreferenceManager.getDefaultSharedPreferences(context)
        if (!p.getBoolean(Prefs.DAILY_BACKUP, Prefs.DEFAULT_DAILY_BACKUP)) return
        val now = System.currentTimeMillis()
        if (!BackupChain.due(p.getLong(Prefs.DAILY_BACKUP_LAST, 0L), p.getLong(Prefs.DAILY_BACKUP_TRIED, 0L), now)) return
        // An import writes the same tables; the next field after it backs up what it wrote.
        if (BackupRun.progress.running) return
        if (!running.compareAndSet(false, true)) return
        p.edit().putLong(Prefs.DAILY_BACKUP_TRIED, now).apply()
        val app = context.applicationContext
        try {
            executor.execute {
                try {
                    runNow(app, p)
                } finally {
                    running.set(false)
                }
            }
        } catch (e: RejectedExecutionException) {
            running.set(false)
        }
    }

    private fun runNow(app: Context, p: SharedPreferences) {
        val code = try {
            val tree = p.getString(Prefs.DAILY_BACKUP_TREE, "").orEmpty()
            if (tree.isEmpty()) {
                NO_FOLDER
            } else {
                val uri = Uri.parse(tree)
                // A folder deleted or its grant revoked in system settings.
                val granted = app.contentResolver.persistedUriPermissions.any {
                    it.uri == uri && it.isReadPermission && it.isWritePermission
                }
                if (!granted) {
                    NO_ACCESS
                } else {
                    val phrases = p.getBoolean(Prefs.DAILY_BACKUP_PHRASES, Prefs.DEFAULT_DAILY_BACKUP_PHRASES)
                    val out = DailyBackup.run(TreeFolder(app, uri), LocalDate.now()) { withImage ->
                        Backup.encode(BackupRun.collect(app, phrases, withImage)).drop(1).toList()
                    }
                    DecodeTrace.log {
                        "  daily backup kind=${out.ran.name.lowercase()} lines=${out.lines} deleted=${out.deleted}"
                    }
                    null
                }
            }
        } catch (e: SecurityException) {
            NO_ACCESS
        } catch (e: IOException) {
            NO_WRITE
        } catch (e: RuntimeException) {
            OTHER
        }
        val e = p.edit().putString(Prefs.DAILY_BACKUP_FAILURE, code.orEmpty())
        if (code == null) {
            e.putLong(Prefs.DAILY_BACKUP_LAST, System.currentTimeMillis())
        } else {
            DecodeTrace.log { "  daily backup failed code=$code" }
        }
        e.apply()
    }
}
