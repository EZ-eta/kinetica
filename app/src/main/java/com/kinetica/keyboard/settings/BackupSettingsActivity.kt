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

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.setPadding
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.R
import com.kinetica.keyboard.data.KineticaDb
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The whole-keyboard backup on its own screen: export, restore and the undo of the last import,
 * with the restore's progress. The run itself belongs to [BackupRun], so closing this screen never
 * stops it.
 */
class BackupSettingsActivity : AppCompatActivity() {

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var container: LinearLayout

    private val createBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) exportBackup(uri, includePhrases, includeImage)
        }
    private val pickBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importBackup(uri)
        }
    private val pickFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) keepFolder(uri) else if (dailyTree() == null) setDaily(false)
            refresh()
        }

    /** Ticked in the export dialog; phrases ride only when it is. */
    private var includePhrases = false

    /** Ticked in the export dialog; the background image rides only when it is. */
    private var includeImage = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val pad = (16 * resources.displayMetrics.density).toInt()
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad)
        }
        setContentView(ScrollView(this).apply { addView(container) })
        refresh()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    /** Redraws the buttons: the undo appears once there is a snapshot, all wait while a run goes. */
    private fun refresh() {
        container.removeAllViews()
        val pad = (8 * resources.displayMetrics.density).toInt()
        // It carries every setting, every learned word in every language, the blocked words, the
        // chords and the edge swipes, so moving to a new phone loses nothing.
        container.addView(
            TextView(this).apply {
                text = getString(R.string.backup_heading)
                setPadding(0, pad * 2, 0, 0)
                textSize = 16f
            },
        )
        container.addView(
            TextView(this).apply {
                text = getString(R.string.backup_note)
                setPadding(0, pad / 2, 0, 0)
                textSize = 13f
            },
        )
        container.addView(
            Button(this).apply {
                text = getString(R.string.backup_export)
                isEnabled = !BackupRun.progress.running
                setOnClickListener { askThenExport() }
            },
        )
        container.addView(
            Button(this).apply {
                text = getString(R.string.backup_import)
                isEnabled = !BackupRun.progress.running
                setOnClickListener {
                    pickBackup.launch(arrayOf("text/plain", "text/*", "*/*"))
                }
            },
        )
        // Only once there is something to undo: a restore button that is always there and usually
        // does nothing looks broken.
        val snapshot = BackupRun.snapshotFile(this)
        if (snapshot.exists()) {
            container.addView(
                Button(this).apply {
                    text = getString(
                        R.string.backup_restore,
                        java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.SHORT, java.text.DateFormat.SHORT,
                        ).format(java.util.Date(snapshot.lastModified())),
                    )
                    isEnabled = !BackupRun.progress.running
                    setOnClickListener { confirmRestoreSnapshot() }
                },
            )
        }
        addDailySection(pad)
    }

    // ------------------------------------------------------------- daily backup

    private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }

    /** The picked folder, or null; a grant revoked since shows as a failure after the next run. */
    private fun dailyTree(): Uri? =
        prefs.getString(Prefs.DAILY_BACKUP_TREE, "").orEmpty().takeIf { it.isNotEmpty() }?.let(Uri::parse)

    /** On or off; either way the next field opening checks again, so a new folder fills at once. */
    private fun setDaily(on: Boolean) {
        prefs.edit()
            .putBoolean(Prefs.DAILY_BACKUP, on)
            .remove(Prefs.DAILY_BACKUP_LAST)
            .remove(Prefs.DAILY_BACKUP_TRIED)
            .putString(Prefs.DAILY_BACKUP_FAILURE, "")
            .apply()
    }

    /** Keeps the grant across reboots and lets the last folder's go; a refused grant keeps nothing. */
    private fun keepFolder(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.backup_daily_folder_failed, Toast.LENGTH_LONG).show()
            if (dailyTree() == null) setDaily(false)
            return
        }
        val old = dailyTree()
        if (old != null && old != uri) {
            try {
                contentResolver.releasePersistableUriPermission(old, flags)
            } catch (e: SecurityException) {
                // Already gone: nothing to let go.
            }
        }
        prefs.edit().putString(Prefs.DAILY_BACKUP_TREE, uri.toString()).apply()
        setDaily(true)
    }

    /** The folder's path as the picker named it (`primary:Documents/Kinetica`), its volume dropped. */
    private fun folderLabel(tree: Uri): String = try {
        DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { tree.toString() }
    } catch (e: IllegalArgumentException) {
        tree.toString()
    }

    private fun stamp(ms: Long): String = java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT, java.text.DateFormat.SHORT,
    ).format(java.util.Date(ms))

    private fun addDailySection(pad: Int) {
        container.addView(
            TextView(this).apply {
                text = getString(R.string.backup_daily_heading)
                setPadding(0, pad * 4, 0, 0)
                textSize = 16f
            },
        )
        container.addView(
            TextView(this).apply {
                text = getString(R.string.backup_daily_note)
                setPadding(0, pad / 2, 0, 0)
                textSize = 13f
            },
        )
        val on = prefs.getBoolean(Prefs.DAILY_BACKUP, Prefs.DEFAULT_DAILY_BACKUP)
        val tree = dailyTree()
        container.addView(
            SwitchCompat(this).apply {
                text = getString(R.string.backup_daily_switch)
                isChecked = on
                setPadding(0, pad, 0, pad)
                setOnCheckedChangeListener { _, checked ->
                    if (checked && dailyTree() == null) {
                        pickFolder.launch(null)
                    } else {
                        setDaily(checked)
                        refresh()
                    }
                }
            },
        )
        container.addView(
            Button(this).apply {
                text = if (tree == null) {
                    getString(R.string.backup_daily_pick_folder)
                } else {
                    getString(R.string.backup_daily_folder, folderLabel(tree))
                }
                setOnClickListener { pickFolder.launch(tree) }
            },
        )
        container.addView(
            CheckBox(this).apply {
                text = getString(R.string.backup_daily_phrases)
                isChecked = prefs.getBoolean(Prefs.DAILY_BACKUP_PHRASES, Prefs.DEFAULT_DAILY_BACKUP_PHRASES)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(Prefs.DAILY_BACKUP_PHRASES, checked).apply()
                }
            },
        )
        val failure = prefs.getString(Prefs.DAILY_BACKUP_FAILURE, "").orEmpty()
        val last = prefs.getLong(Prefs.DAILY_BACKUP_LAST, 0L)
        val status = when {
            !on -> null
            failure.isNotEmpty() -> getString(
                R.string.backup_daily_failed,
                stamp(prefs.getLong(Prefs.DAILY_BACKUP_TRIED, 0L)),
                getString(failureRes(failure)),
            )
            last > 0L -> getString(R.string.backup_daily_last, stamp(last))
            else -> getString(R.string.backup_daily_waiting)
        }
        if (status != null) {
            container.addView(
                TextView(this).apply {
                    text = status
                    setPadding(0, pad / 2, 0, pad / 2)
                    textSize = 13f
                },
            )
        }
        if (tree != null) {
            container.addView(
                Button(this).apply {
                    text = getString(R.string.backup_daily_restore)
                    isEnabled = !BackupRun.progress.running
                    setOnClickListener { pickDay(tree) }
                },
            )
        }
    }

    private fun failureRes(code: String): Int = when (code) {
        DailyBackupRunner.NO_FOLDER -> R.string.backup_daily_failed_folder
        DailyBackupRunner.NO_ACCESS -> R.string.backup_daily_failed_access
        DailyBackupRunner.NO_WRITE -> R.string.backup_daily_failed_write
        else -> R.string.backup_daily_failed_other
    }

    /** The days the folder rebuilds, newest first, read off the main thread; a pick asks merge or replace. */
    private fun pickDay(tree: Uri) {
        io.execute {
            val days = try {
                DailyBackup.days(TreeFolder(this, tree))
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            }
            main.post {
                if (isDestroyed) return@post
                when {
                    days == null -> Toast.makeText(this, R.string.backup_daily_restore_failed, Toast.LENGTH_LONG).show()
                    days.isEmpty() -> Toast.makeText(this, R.string.backup_daily_no_days, Toast.LENGTH_LONG).show()
                    else -> {
                        val fmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
                        AlertDialog.Builder(this)
                            .setTitle(R.string.backup_daily_restore_title)
                            .setItems(days.map { it.format(fmt) }.toTypedArray()) { _, i ->
                                askMergeOrReplace { replace ->
                                    if (BackupRun.start(this, BackupRun.Source.Daily(tree, days[i]), replace)) showProgress()
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                }
            }
        }
    }

    // ------------------------------------------------------- whole-keyboard backup

    /**
     * Phrases and the background image are the parts the export asks about, each unticked.
     *
     * Learned word pairs are opt-in because a pair is a fragment of a sentence, and a backup file
     * can be copied anywhere. Leaving them out silently would lose data and putting them in
     * silently would undo the consent, so the export asks, unticked, every time. The image is
     * a photo of the user's own, and most of the file's size.
     */
    private fun askThenExport() {
        io.execute {
            val pairs = try {
                Prefs.ALL_LANGUAGES.sumOf { KineticaDb.get(this).userBigrams().countForLanguage(it) }
            } catch (e: RuntimeException) {
                0
            }
            val prefs = PreferenceManager.getDefaultSharedPreferences(this)
            // The day and night looks' images travel together, under one tick.
            val imageBytes = listOf(false, true)
                .filter { BackdropStore.isSet(this, prefs, it) }
                .sumOf { BackdropStore.file(this, it).length() }
            main.post {
                if (isDestroyed) return@post
                val choices = ArrayList<String>()
                if (pairs > 0) choices.add(getString(R.string.backup_include_phrases, pairs))
                if (imageBytes > 0) {
                    choices.add(getString(R.string.backup_include_image, Formatter.formatShortFileSize(this, imageBytes)))
                }
                includePhrases = false
                includeImage = false
                if (choices.isEmpty()) {
                    createBackup.launch(Backup.filename(LocalDateTime.now()))
                    return@post
                }
                val checked = BooleanArray(choices.size)
                AlertDialog.Builder(this)
                    .setTitle(R.string.backup_export)
                    .setMultiChoiceItems(choices.toTypedArray(), checked) { _, i, isChecked -> checked[i] = isChecked }
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        // Phrases come first when offered, so the image is the last row either way.
                        includePhrases = pairs > 0 && checked[0]
                        includeImage = imageBytes > 0 && checked[choices.size - 1]
                        createBackup.launch(Backup.filename(LocalDateTime.now()))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun exportBackup(uri: Uri, withPhrases: Boolean, withImage: Boolean) {
        io.execute {
            try {
                val data = BackupRun.collect(this, withPhrases, withImage)
                val dropped = Backup.unencodable(data)
                var lines = 0
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
                    for (line in Backup.encode(data)) {
                        w.write(line)
                        w.write(BackupRun.NEWLINE)
                        lines++
                    }
                } ?: throw IOException("cannot open $uri")
                if (dropped > 0) {
                    toastLater(R.string.backup_export_partial, lines - 1, dropped)
                } else {
                    toastLater(R.string.backup_export_done, lines - 1)
                }
            } catch (e: IOException) {
                toastLater(R.string.backup_export_failed)
            } catch (e: RuntimeException) {
                toastLater(R.string.backup_export_failed)
            }
        }
    }

    private fun importBackup(uri: Uri) {
        askMergeOrReplace { replace -> runBackupImport(uri, replace) }
    }

    /** The one question every restore asks, a file's or a day's. */
    private fun askMergeOrReplace(then: (replace: Boolean) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_import)
            .setMessage(R.string.backup_import_message)
            .setPositiveButton(R.string.dict_personal_import_merge) { _, _ -> then(false) }
            .setNegativeButton(R.string.dict_personal_import_replace) { _, _ -> then(true) }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmRestoreSnapshot() {
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_restore_title)
            .setMessage(R.string.backup_restore_message)
            .setPositiveButton(android.R.string.ok) { _, _ -> restoreSnapshot() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun restoreSnapshot() {
        if (BackupRun.start(this, BackupRun.Source.Snapshot, replace = true)) showProgress()
    }

    private fun runBackupImport(uri: Uri, replace: Boolean) {
        if (BackupRun.start(this, BackupRun.Source.Document(uri), replace)) showProgress()
    }

    // --------------------------------------------------------- import progress

    /** Up while a run is going; rebuilt after a rotation, because the run outlives the screen. */
    private var progressDialog: AlertDialog? = null
    private var progressBar: ProgressBar? = null
    private var progressText: TextView? = null

    /** The run end this screen last drew, so it refreshes once per run. */
    private var seenEnd = BackupRun.progress.ended

    private val progressTick = object : Runnable {
        override fun run() {
            val pr = BackupRun.progress
            if (pr.running) {
                drawProgress(pr)
                main.postDelayed(this, PROGRESS_TICK_MS)
            } else {
                progressDialog?.dismiss()
                progressDialog = null
                if (seenEnd != pr.ended) {
                    seenEnd = pr.ended
                    refresh()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (BackupRun.progress.running) showProgress() else progressTick.run()
    }

    override fun onStop() {
        main.removeCallbacks(progressTick)
        progressDialog?.dismiss()
        progressDialog = null
        super.onStop()
    }

    /**
     * Not cancelable: closing the screen no longer aborts a run, but the dialog is what tells
     * the user that leaving the app now could, before Android reclaims the process.
     */
    private fun showProgress() {
        if (progressDialog == null) {
            val pad = (20 * resources.displayMetrics.density).toInt()
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
            val text = TextView(this)
            progressBar = bar
            progressText = text
            progressDialog = AlertDialog.Builder(this)
                .setTitle(R.string.backup_progress_title)
                .setView(
                    LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(pad)
                        addView(text)
                        addView(bar)
                    },
                )
                .setCancelable(false)
                .show()
        }
        main.removeCallbacks(progressTick)
        progressTick.run()
    }

    private fun drawProgress(pr: BackupProgress) {
        val line = when (pr.phase) {
            BackupProgress.Phase.READING, BackupProgress.Phase.IDLE -> getString(R.string.backup_progress_reading)
            BackupProgress.Phase.SAVING -> getString(R.string.backup_progress_saving)
            BackupProgress.Phase.WRITING -> getString(R.string.backup_progress_writing, pr.done, pr.total)
        }
        progressText?.text = getString(R.string.backup_progress_keep_open, line)
        progressBar?.isIndeterminate = pr.phase != BackupProgress.Phase.WRITING
        progressBar?.progress = pr.percent()
    }

    private fun toastLater(resId: Int, vararg args: Any) {
        main.post {
            if (!isDestroyed) {
                Toast.makeText(this, getString(resId, *args), Toast.LENGTH_LONG).show()
            }
        }
    }

    private companion object {
        /** About ten redraws a second: smooth enough, and nothing for the run's thread. */
        const val PROGRESS_TICK_MS = 100L
    }
}
