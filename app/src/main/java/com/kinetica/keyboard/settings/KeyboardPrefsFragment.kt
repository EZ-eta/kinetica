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

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import java.io.IOException
import org.json.JSONException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.SeekBarPreference
import androidx.preference.TwoStatePreference
import androidx.recyclerview.widget.RecyclerView
import com.kinetica.keyboard.R
import com.kinetica.keyboard.data.ClipVault
import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.ime.AlphaLayouts
import com.kinetica.keyboard.ime.DictationHandoff
import com.kinetica.keyboard.ime.KeyboardViews
import com.kinetica.keyboard.keys.ActionRow
import com.kinetica.keyboard.layout.Key
import com.kinetica.keyboard.layout.LandscapeArrangement
import com.kinetica.keyboard.layout.LayoutLoader
import com.kinetica.keyboard.layout.LayoutTransforms
import com.kinetica.keyboard.layout.Posture
import com.kinetica.keyboard.layout.ScreenShape
import com.kinetica.keyboard.layout.SymbolRows
import com.kinetica.keyboard.speech.SpeechFiles
import com.kinetica.keyboard.speech.SpeechInput
import com.kinetica.keyboard.speech.SpeechNative
import com.kinetica.keyboard.speech.SpeechPacks
import com.kinetica.keyboard.ui.ExtraCatalog
import com.kinetica.keyboard.ui.KeyBorder
import com.kinetica.keyboard.ui.KeyboardTheme
import com.kinetica.keyboard.ui.SizePreviewView
import com.kinetica.keyboard.ui.TextContrast
import com.kinetica.keyboard.ui.ThemePalette
import com.kinetica.keyboard.ui.TrailGradient
import java.util.Locale

class KeyboardPrefsFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        // Before inflation, which would store and show the defaults over the old settings.
        preferenceManager.sharedPreferences?.let {
            LanguageMode.migrate(it)
            WordSlideStops.migrate(it)
            ShiftSlide.migrate(it)
            ColorPrefs.migrate(it)
            OrientationPrefs.migrate(it)
            ScreenOrientation.enter(resources.configuration, it)
        }
        // The changed-settings screen inflates the tree to learn each row's default: rows ask the
        // recorder for their value and write nothing.
        if (rootKey == CHANGED_SCREEN) preferenceManager.preferenceDataStore = defaultsSeen
        // The guided setup shows a few of these rows through the same wiring, from its own XML.
        setPreferencesFromResource(arguments?.getInt(ARG_XML, 0)?.takeIf { it != 0 } ?: R.xml.keyboard_prefs, rootKey)
        if (rootKey == SettingsSynonyms.LONGPRESS_GROUP) addLetterRows()
        if (rootKey == SettingsSynonyms.SYMBOL_PAGES_GROUP) addSymbolRows()
        // A search hit, a tip or the keyboard asked for one row: the screen opens with its
        // Advanced rows shown, or a row under them has no place in the list to scroll to.
        if (arguments?.getString(ARG_REVEAL) != null) preferenceScreen?.initialExpandedChildrenCount = Int.MAX_VALUE
        if (rootKey == null && arguments?.getInt(ARG_XML, 0)?.takeIf { it != 0 } == null) addSearchRow()
        dropIconSpace(preferenceScreen)
        hideOtherScreen()
        wireThemePreview(night = false)
        wireThemePreview(night = true)
        wireThemePreset(night = false)
        wireThemePreset(night = true)
        wireBackdrop(night = false)
        wireBackdrop(night = true)
        wireLookSets()
        wireSizePreview()
        wireSizeGroups()
        wireLookGroups()
        wireSymbolRows()
        wireDictation()
        wireSpeech()
        wireNowFormats()
        wireClips()
        wireKaomojiKeyModes()
        wireFeel()
        showVersion()
    }

    /**
     * Names the screen the user is on.
     *
     * Taken from the inflated root, not tracked in the activity, so it survives a rotation and a
     * Back press with no second copy of the titles.
     */
    override fun onResume() {
        super.onResume()
        activity?.title = preferenceScreen?.title ?: getString(R.string.settings_title)
        // A search result asks for its row before this fragment has a list to scroll, so
        // the request is held and spent here, once, whichever way it arrived.
        applyReveal()
        refreshBackdropRow(night = false)
        refreshBackdropRow(night = true)
        // The user comes back from the system's keyboard list here.
        refreshDictationStatus()
        // ...and from the app's settings, where the microphone may have been allowed.
        refreshSpeechRows()
        // Back from a calibration run, or the keyboard stopped a fit while away.
        refreshCalibrationRow()
        // Not in onCreatePreferences: a screen returned to from the back stack skips it.
        refreshHomeSummaries()
        refreshThemePresets()
        refreshChangedRows()
        if (sizePreview() != null) {
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(sizeListener)
            refreshSizePreview()
        }
        // Written while away (the keyboard, another screen), then live while on screen.
        preferenceManager.sharedPreferences?.let { prefs ->
            preferenceScreen?.let { RowSync.applyAll(it, prefs) }
            prefs.registerOnSharedPreferenceChangeListener(rowSync)
        }
        applyInertRows()
    }

    /** A Learn Kinetica tip that names a setting opens it. */
    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        val target = LearnTips.TARGETS[preference.key] ?: return super.onPreferenceTreeClick(preference)
        (activity as? SettingsActivity)?.revealSetting(target.screenKey, target.key)
        return true
    }

    override fun onPause() {
        preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(sizeListener)
        preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(rowSync)
        super.onPause()
    }

    /** A value written while this screen is open, by the keyboard above it or a dialog, shows in its row. */
    private val rowSync = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key != null) findPreference<Preference>(key)?.let { RowSync.apply(it, prefs) }
        // A row a preset writes, changed by hand, turns the preset's summary to Custom.
        if (key != null && Prefs.dayKey(key) in ThemePreset.KEYS) refreshThemePresets()
        applyInertRows()
    }

    // ------------------------------------------------------------------ size preview

    private val sizeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refreshSizePreview() }

    /** The screen's size preview: Size and layout has one, and the suggestion bar's screen its own. */
    private fun sizePreview(): SizePreviewPreference? =
        SIZE_PREVIEW_KEYS.firstNotNullOfOrNull { findPreference<SizePreviewPreference>(it) }

    /** The size sliders persist while the thumb moves, so the preview follows it. */
    private fun wireSizePreview() {
        if (sizePreview() == null) return
        for (key in SIZE_SLIDERS) findPreference<SeekBarPreference>(key)?.updatesContinuously = true
    }

    /**
     * Rebuilds the picture from the saved settings, through the same height arithmetic and the
     * same layout chain the service uses.
     */
    private fun refreshSizePreview() {
        val ctx = context ?: return
        val prefs = preferenceManager.sharedPreferences ?: return
        val dm = resources.displayMetrics
        fun spec(posture: Posture): SizePreviewView.Spec {
            val shape = postureShape(prefs, posture)
            val w = shape.w
            val h = shape.h
            val config = shape.config
            val pct = config.heightPct
            return SizePreviewView.Spec(
                screenW = w,
                screenH = h,
                barPx = KeyboardHeights.barDp(config.suggestionBarDp, config.recentWords) * dm.density,
                handlePx = config.dragHandleDp * dm.density,
                boardPx = KeyboardHeights.boardPx(KeyboardHeights.targetPx(h.toInt(), dm.density, pct), config.numberRow).toFloat(),
                bottomPx = config.bottomPadDp * dm.density,
                sidePadPx = LayoutTransforms.sidePadPx(config.sidePadDp, dm.density, w),
                keys = previewKeys(ctx, config),
                theme = config.theme(ctx),
                mode = config.layoutMode,
                landscapeArrangement = config.landscapeArrangement.takeIf { shape.arranged },
                splitGapPct = config.landscapeSplitGapPct,
            )
        }
        // The suggestion bar's sliders are the upright ones of the screen in hand, so its picture is too.
        for (posture in Posture.values()) {
            findPreference<SizePreviewPreference>(SizeGroups.previewKey(posture))?.show(spec(posture))
        }
        findPreference<SizePreviewPreference>(BAR_PREVIEW_KEY)?.show(spec(Posture.of(inHand.inner, sideways = false)))
    }

    /** The screen in hand drawn [posture]'s way up: its size, its config, and whether it arranges. */
    private class PostureShape(val w: Float, val h: Float, val config: KeyboardConfig, val arranged: Boolean)

    private fun postureShape(prefs: SharedPreferences, posture: Posture): PostureShape {
        val dm = resources.displayMetrics
        // Both orientations whichever way the phone is held: each has its own sizes, and
        // landscape its own arrangement, so split can be on in one and off in the other.
        val short = minOf(dm.widthPixels, dm.heightPixels).toFloat()
        val long = maxOf(dm.widthPixels, dm.heightPixels).toFloat()
        val w = if (posture.sideways) long else short
        val h = if (posture.sideways) short else long
        val wDp = (w / dm.density).toInt()
        val hDp = (h / dm.density).toInt()
        // The look the keyboard draws now, night or day.
        val night = LookSets.systemNight(resources.configuration.uiMode)
        val squareToo = prefs.getBoolean(Prefs.SQUARE_AS_LANDSCAPE, Prefs.DEFAULT_SQUARE_AS_LANDSCAPE)
        // The keyboard's own landscape rule, and its arrangement rule (KeyboardViews).
        val landscape = ScreenShape.landscape(posture.sideways, wDp, hDp, minOf(wDp, hDp), squareToo)
        val config = KeyboardConfig.from(prefs, posture, landscape, night)
        return PostureShape(w, h, config, LandscapeArrangement.appliesTo(landscape, wDp, config.wideArrangement))
    }

    // ------------------------------------------------------------------ inert rows

    /** Each ruled row's own summary and provider, kept to put back when it acts again. */
    private val ownSummaries = HashMap<String, Pair<CharSequence?, Preference.SummaryProvider<*>?>>()

    /**
     * Rows whose value nothing reads under their posture's other settings are disabled, the
     * reason in place of the summary ([SizeRowRules]). Stored values are never touched.
     */
    private fun applyInertRows() {
        if (preferenceScreen?.key == CHANGED_SCREEN) return
        val prefs = preferenceManager.sharedPreferences ?: return
        val readings = HashMap<Posture, SizeRowRules.Reading>()
        for ((key, rule) in SizeRowRules.rows()) {
            val row = findPreference<Preference>(key) ?: continue
            val (base, posture) = rule
            val reading = readings.getOrPut(posture) {
                val shape = postureShape(prefs, posture)
                val c = shape.config
                SizeRowRules.Reading(c.layoutMode, c.landscapeArrangement, shape.arranged, c.spacelessSpace, c.recentWords, c.wordDropdowns)
            }
            val reason = SizeRowRules.reason(base, reading)
            val own = ownSummaries.getOrPut(key) { row.summary.takeIf { row.summaryProvider == null } to row.summaryProvider }
            row.isEnabled = reason == null
            if (reason == null) {
                if (own.second != null) row.summaryProvider = own.second else row.summary = own.first
            } else {
                row.summaryProvider = null
                row.summary = getString(inertText(reason))
            }
        }
    }

    private fun inertText(reason: SizeRowRules.Reason): Int = when (reason) {
        SizeRowRules.Reason.LAYOUT_NOT_FULL -> R.string.size_inert_layout_not_full
        SizeRowRules.Reason.KEYS_NOT_SPLIT -> R.string.size_inert_keys_not_split
        SizeRowRules.Reason.WIDE_ARRANGEMENT_OFF -> R.string.size_inert_wide_off
        SizeRowRules.Reason.SPACELESS_OFF -> R.string.size_inert_spaceless_off
        SizeRowRules.Reason.RECENT_WORDS_OFF -> R.string.size_inert_recent_off
        SizeRowRules.Reason.DROPDOWNS_ON -> R.string.size_inert_dropdowns_on
    }

    /** The alpha layout as the service builds it, for [config]'s orientation (its row spread). */
    private fun previewKeys(ctx: Context, config: KeyboardConfig): List<Key> =
        try {
            val bundled = (ctx.assets.list("layouts") ?: emptyArray()).map { it.removeSuffix(".json") }.toSet()
            val base = LayoutLoader.load(ctx.assets, "layouts/${AlphaLayouts.name(config, bundled)}.json")
            AlphaLayouts.build(base, config).keys
        } catch (e: IOException) {
            Log.w(TAG, "size preview layout", e)
            emptyList()
        } catch (e: JSONException) {
            Log.w(TAG, "size preview layout", e)
            emptyList()
        }

    // ------------------------------------------------------------------ posture groups

    /** The posture the settings are held in: its screen's groups and rows are the ones shown. */
    private val inHand: Posture get() = ScreenOrientation.posture(resources.configuration)

    /** Rows of the other screen, kept out of the search and Changed settings. */
    private val hiddenKeys: Set<String> by lazy { SizeGroups.hiddenOn(inHand) }

    /** The other screen's posture rows go: their previews would draw on the wrong panel. */
    private fun hideOtherScreen() {
        for (key in SizeGroups.hiddenOn(inHand)) findPreference<Preference>(key)?.isVisible = false
    }

    /** Each posture's header opens and closes its rows; [SizeGroups] says which starts open. */
    private fun wireSizeGroups() {
        val prefs = preferenceManager.sharedPreferences ?: return
        val hidden = SizeGroups.hiddenOn(inHand)
        // A phone that has shown a large screen names its outer groups for the small one.
        if (!inHand.inner && Posture.values().any { it.inner && PosturePrefs.seen(prefs, it) }) {
            findPreference<Preference>(SizeGroups.PORTRAIT_HEADER)?.setTitle(R.string.pref_size_portrait_small_title)
            findPreference<Preference>(SizeGroups.LANDSCAPE_HEADER)?.setTitle(R.string.pref_size_landscape_small_title)
        }
        for ((headerKey, rowsKey) in SizeGroups.GROUPS) {
            if (headerKey in hidden) continue
            val header = findPreference<Preference>(headerKey) ?: continue
            val rows = findPreference<PreferenceCategory>(rowsKey) ?: continue
            // Which group the keyboard reads now, so a slider is not moved in the other by mistake.
            header.summary = getString(
                if (SizeGroups.POSTURES[rowsKey] == inHand) R.string.size_group_in_use else R.string.size_group_not_in_use,
                header.summary ?: "",
            )
            setGroupOpen(header, rows, SizeGroups.startsOpen(rowsKey, inHand))
            header.setOnPreferenceClickListener {
                setGroupOpen(header, rows, !rows.isVisible)
                true
            }
        }
    }

    private fun setGroupOpen(header: Preference, rows: PreferenceCategory, open: Boolean) {
        rows.isVisible = open
        header.setIcon(if (open) R.drawable.ic_group_open else R.drawable.ic_group_closed)
    }

    /**
     * The day and night looks' groups, as the orientations' above: the look shown now starts open;
     * the night group is there only while the switch is on.
     */
    private fun wireLookGroups() {
        val prefs = preferenceManager.sharedPreferences ?: return
        val nightShown = LookSets.nightDrawn(prefs, LookSets.systemNight(resources.configuration.uiMode))
        for ((headerKey, rowsKey) in LookGroups.GROUPS) {
            val header = findPreference<Preference>(headerKey) ?: continue
            val rows = findPreference<PreferenceCategory>(rowsKey) ?: continue
            setGroupOpen(header, rows, LookGroups.startsOpen(rowsKey, nightShown))
            header.setOnPreferenceClickListener {
                setGroupOpen(header, rows, !rows.isVisible)
                true
            }
        }
        showLookSets(prefs.getBoolean(Prefs.LOOK_SETS, Prefs.DEFAULT_LOOK_SETS))
    }

    /** With one look its group is named for it and stays open; the night group goes. */
    private fun showLookSets(on: Boolean) {
        val day = findPreference<Preference>(LookGroups.DAY_HEADER) ?: return
        day.setTitle(if (on) R.string.pref_look_day_title else R.string.pref_look_one_title)
        day.setSummary(if (on) R.string.pref_look_day_summary else R.string.pref_look_one_summary)
        findPreference<Preference>(LookGroups.NIGHT_HEADER)?.isVisible = on
        if (on) return
        findPreference<PreferenceCategory>(LookGroups.NIGHT_ROWS)?.isVisible = false
        findPreference<PreferenceCategory>(LookGroups.DAY_ROWS)?.let { setGroupOpen(day, it, true) }
    }

    /** A search result inside a closed group opens it first, or there is no row to scroll to. */
    private fun openGroupOf(key: String) {
        val parent = findPreference<Preference>(key)?.parent ?: return
        for ((headerKey, rowsKey) in SizeGroups.GROUPS + LookGroups.GROUPS) {
            if (parent.key != rowsKey || parent.isVisible) continue
            // The night group while the switch is off: no header to open it under.
            val header = findPreference<Preference>(headerKey)?.takeIf { it.isVisible } ?: continue
            setGroupOpen(header, parent as? PreferenceCategory ?: continue, true)
        }
    }

    // ------------------------------------------------------------------ changed settings

    /** Each row's default as it reported it, while the changed screen inflated the tree. */
    private val defaultsSeen = DefaultsRecorder()

    private val changedRows = ArrayList<Preference>()

    /**
     * One row per setting that differs from its default, read from the store each time the
     * screen shows, so a reset or a change made elsewhere is already reflected. The rows the
     * inflation built hold defaults, so only their titles and places are read.
     */
    private fun refreshChangedRows() {
        if (preferenceScreen?.key != CHANGED_SCREEN) return
        val ctx = context ?: return
        val screen = preferenceScreen ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val changed = ChangedSettings.changed(wholeTree(), withXmlDefaults(ctx), prefs.all)
        val picked = FeelPreset.picked(prefs.all)
        changedRows.forEach { screen.removePreference(it) }
        changedRows.clear()
        for ((i, entry) in changed.withIndex()) {
            val row = Preference(ctx).apply {
                order = i + 1
                title = entry.title
                val where = SettingsIndex.pathLabel(entry, getString(R.string.settings_title))
                summary = picked?.takeIf { ChangedSettings.setByFeel(entry.key, prefs.all, it) }
                    ?.let { getString(R.string.pref_changed_by_feel, where, feelName(it)) }
                    ?: getString(R.string.pref_changed_in, where)
                isPersistent = false
                isSingleLineTitle = false
                isIconSpaceReserved = false
                setOnPreferenceClickListener {
                    offerReset(entry)
                    true
                }
            }
            screen.addPreference(row)
            changedRows.add(row)
        }
        findPreference<Preference>(CHANGED_NOTE_KEY)?.setSummary(
            if (changed.isEmpty()) R.string.pref_changed_none else R.string.pref_changed_note_summary,
        )
        val resettable = changed.filter { ChangedSettings.resettable(it.key) }
        findPreference<Preference>(CHANGED_RESET_ALL_KEY)?.apply {
            order = Int.MAX_VALUE - 1
            isEnabled = resettable.isNotEmpty()
            setOnPreferenceClickListener {
                AlertDialog.Builder(ctx)
                    .setTitle(R.string.pref_changed_reset_all_title)
                    .setMessage(resources.getQuantityString(R.plurals.pref_changed_reset_all_message, resettable.size, resettable.size))
                    .setPositiveButton(R.string.pref_changed_reset) { _, _ -> reset(resettable.map { it.key }) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }
        }
    }

    /** Open the setting where it lives, or put it back to its default. */
    private fun offerReset(entry: SettingsIndex.Entry) {
        val ctx = context ?: return
        val dialog = AlertDialog.Builder(ctx)
            .setTitle(entry.title)
            .setNeutralButton(R.string.pref_changed_open) { _, _ ->
                (activity as? SettingsActivity)?.revealSetting(entry.screenKey, entry.key)
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (ChangedSettings.resettable(entry.key)) {
            dialog.setPositiveButton(R.string.pref_changed_reset) { _, _ -> reset(listOf(entry.key)) }
        } else {
            dialog.setMessage(R.string.pref_changed_managed)
        }
        dialog.show()
    }

    /** Writes each key's default in one edit, or removes the key when its default is empty. */
    private fun reset(keys: List<String>) {
        val ctx = context ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val writes = ChangedSettings.resetWrites(keys, withXmlDefaults(ctx), FeelPreset.picked(prefs.all))
        prefs.edit().putEach(writes).apply()
        refreshChangedRows()
    }

    /** Each value by its type; null removes the key. */
    private fun SharedPreferences.Editor.putEach(writes: Map<String, Any?>): SharedPreferences.Editor {
        for ((key, value) in writes) {
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is String -> putString(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> remove(key)
            }
        }
        return this
    }

    /** The whole settings tree, reached from this screen's root: its rows, titles and screens. */
    private fun wholeTree(): List<SettingsIndex.Entry> {
        var top: PreferenceGroup = preferenceScreen ?: return emptyList()
        while (true) top = top.parent ?: break
        val out = ArrayList<SettingsIndex.Entry>()
        collectEntries(top, null, getString(R.string.settings_title), emptyList(), out)
        return out
    }

    /**
     * The recorded defaults of the rows whose XML gives one. A row with none reports its class's
     * fallback (false, 0, empty), which is not a default the keyboard reads.
     */
    private fun withXmlDefaults(ctx: Context): Map<String, Any?> {
        val keys = HashSet<String>()
        val parser = ctx.resources.getXml(R.xml.keyboard_prefs)
        try {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                val key = parser.getAttributeValue(ANDROID_NS, "key") ?: continue
                if (parser.getAttributeValue(ANDROID_NS, "defaultValue") != null) keys.add(key)
            }
        } catch (e: XmlPullParserException) {
            Log.w(TAG, "settings defaults", e)
        } catch (e: IOException) {
            Log.w(TAG, "settings defaults", e)
        } finally {
            parser.close()
        }
        return defaultsSeen.seen.filterKeys { it in keys }
    }

    // ------------------------------------------------------------------ symbol pages

    /** Each symbol page's row opens its editor and says whether its rows are edited. */
    private fun wireSymbolRows() {
        val prefs = preferenceManager.sharedPreferences ?: return
        for (page in 1..2) {
            val row = findPreference<Preference>("pref_symbol_rows_$page") ?: continue
            val ctx = row.context
            row.summary = SymbolRowsDialog.summary(ctx, prefs, page)
            row.setOnPreferenceClickListener {
                SymbolRowsDialog.show(ctx, prefs, page) { row.summary = SymbolRowsDialog.summary(ctx, prefs, page) }
                true
            }
        }
    }

    // ------------------------------------------------------------------ search

    /**
     * A search row on top of the home screen. The toolbar's magnifier alone went unnoticed:
     * a row that says what it does is found. Built here without a key, so the index skips it and
     * the tree's row count never sees it.
     */
    private fun addSearchRow() {
        val ctx = context ?: return
        preferenceScreen?.addPreference(
            Preference(ctx).apply {
                order = -1
                title = getString(R.string.pref_home_search_title)
                summary = getString(R.string.pref_home_search_summary)
                setIcon(R.drawable.ic_settings_search)
                isPersistent = false
                isSingleLineTitle = false
                setOnPreferenceClickListener {
                    (activity as? SettingsActivity)?.openSearch()
                    true
                }
            },
        )
    }

    /**
     * Every row of the whole tree, for [SettingsIndex].
     *
     * Read off the inflated screen, not parsed out of the XML: rows whose summary is their
     * selected list entry resolve themselves, a row added to the XML is searchable with no second
     * list to update, and there is no stored index to go stale.
     *
     * Every fragment inflates the whole tree and shows one screen of it, so the walk starts at the
     * tree's root and a subscreen searches everything the home screen does.
     */
    fun searchEntries(): List<SettingsIndex.Entry> {
        val out = ArrayList<SettingsIndex.Entry>()
        var root: PreferenceGroup = preferenceScreen ?: return out
        while (true) root = root.parent ?: break
        collectEntries(root, null, getString(R.string.settings_title), emptyList(), out)
        return out
    }

    private fun collectEntries(
        group: PreferenceGroup,
        screenKey: String?,
        screenTitle: String,
        path: List<String>,
        out: MutableList<SettingsIndex.Entry>,
    ) {
        for (i in 0 until group.preferenceCount) {
            val child = group.getPreference(i)
            val key = child.key ?: continue
            val title = child.title?.toString().orEmpty()
            // The other screen's posture rows are not on this phone's screen in hand.
            if (key in hiddenKeys) continue
            // The night look's rows and header count only while it is on; its rows are named by it.
            if ((key == LookGroups.NIGHT_HEADER || key == LookGroups.NIGHT_ROWS) && !lookSetsOn()) continue
            // A category is a header over rows, not a place to land: its rows are the results.
            if (child is PreferenceCategory) {
                val night = key == LookGroups.NIGHT_ROWS
                val within = if (night) getString(R.string.pref_look_night_title) else screenTitle
                collectEntries(child, screenKey, within, if (night) path + within else path, out)
                continue
            }
            // The theme swatch is the only row with no title, and a result needs words.
            if (title.isNotEmpty()) {
                out.add(
                    SettingsIndex.Entry(
                        key = key,
                        title = title,
                        summary = child.summary?.toString().orEmpty(),
                        screenKey = screenKey,
                        screenTitle = screenTitle,
                        terms = SettingsSynonyms.termsFor(key),
                        path = path,
                    ),
                )
            }
            // A subscreen is both a row you can find and a screen things live on.
            if (child is PreferenceScreen) {
                collectEntries(child, key, title, path + title, out)
            } else if (child is PreferenceGroup) {
                collectEntries(child, screenKey, screenTitle, path, out)
            }
        }
    }

    private fun lookSetsOn(): Boolean =
        preferenceManager.sharedPreferences?.getBoolean(Prefs.LOOK_SETS, Prefs.DEFAULT_LOOK_SETS) == true

    /**
     * Scrolls to [key] and flashes it, or remembers to once there is a list.
     *
     * The flash is on the row's foreground, so the preference keeps its own background and its
     * ripple: a repainted background would leave the row looking selected.
     */
    fun revealPreference(key: String) {
        revealKey = key
        applyReveal()
    }

    private fun applyReveal() {
        if (!isAdded || view == null) return
        val key = SizeGroups.shownKey(revealKey ?: return, inHand)
        revealKey = null
        openGroupOf(key)
        scrollToPreference(key)
        val list = listView ?: return
        list.post { flashRow(list, key) }
    }

    /**
     * The on-screen row for [key], found by its title.
     *
     * androidx maps a key to an adapter position, but `PreferenceGroupAdapter` is `@RestrictTo`
     * and using it is a lint error, which this project keeps at zero. The row has just been
     * scrolled to, so it is among the visible children, and its title is what a public API
     * exposes about it. Cost: of two rows with the same title, the upper one flashes.
     */
    private fun flashRow(list: RecyclerView, key: String) {
        val want = findPreference<Preference>(key)?.title?.toString() ?: return
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i) ?: continue
            val label = row.findViewById<TextView>(android.R.id.title) ?: continue
            if (label.text?.toString() == want) {
                flash(row)
                return
            }
        }
    }

    private fun flash(row: View) {
        val tv = TypedValue()
        row.context.theme.resolveAttribute(androidx.appcompat.R.attr.colorAccent, tv, true)
        val tint = if (tv.resourceId != 0) {
            androidx.core.content.ContextCompat.getColor(row.context, tv.resourceId)
        } else {
            tv.data
        }
        val wash = ColorDrawable(tint)
        row.foreground = wash
        ObjectAnimator.ofInt(wash, "alpha", FLASH_ALPHA, 0).apply {
            duration = FLASH_MS
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        row.foreground = null
                    }
                },
            )
            start()
        }
    }

    /**
     * One row per letter on the long-press screen (#8). Each shows the letter's built-in list for
     * the active language and opens pre-filled with it, so dropping one accent is one deletion.
     * Built in code because the built-in list is only known at runtime; a failure to read it
     * leaves the rows with nothing pre-filled instead of taking the screen down.
     */
    private fun addLetterRows() {
        val screen = preferenceScreen ?: return
        val ctx = context ?: return
        val perLanguage = try {
            builtInListsPerLanguage()
        } catch (e: IOException) {
            Log.w(TAG, "built-in long-press lists unavailable", e)
            emptyList()
        } catch (e: JSONException) {
            Log.w(TAG, "built-in long-press lists unavailable", e)
            emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "built-in long-press lists unavailable", e)
            emptyList()
        }
        // The names come from the code, so the help can never list fewer than work.
        val note = getString(R.string.pref_letter_alternates_note_summary) + ". " +
            getString(R.string.pref_letter_alternates_names, ActionRow.listTokenNames())
        findPreference<Preference>(LETTER_NOTE_KEY)?.summary = note
        val maps = perLanguage.map { it.second }
        val defaults = LetterDefaults.unionPerLetter(maps, KeyboardConfig.MAX_LETTER_ALTERNATES)
        val rows = ArrayList<EditTextPreference>()
        // A letter's built-in list is the first enabled language's that has the letter, the
        // active one first, so a Latin row still has one with a Cyrillic board active.
        fun builtInFor(c: Char): List<String> = maps.firstOrNull { c in it }?.get(c).orEmpty()
        for (c in 'a'..'z') rows.add(addLetterRow(screen, c, builtInFor(c), defaults[c].orEmpty(), note))
        // Then each enabled board in another script, under its language's name.
        val names = resources.getStringArray(R.array.language_entries)
        val codes = resources.getStringArray(R.array.language_values)
        val shown = ('a'..'z').toHashSet()
        for ((lang, lists) in perLanguage) {
            if (Alphabet.forLanguage(lang) == Alphabet.LATIN) continue
            val letters = lists.keys.filter { shown.add(it) }
            if (letters.isEmpty()) continue
            val group = PreferenceCategory(ctx).apply {
                title = names.getOrNull(codes.indexOf(lang)) ?: lang
                isIconSpaceReserved = false
            }
            screen.addPreference(group)
            for (c in letters) rows.add(addLetterRow(group, c, builtInFor(c), defaults[c].orEmpty(), note))
        }
        // The numbers row's digits, empty until a list is written; used while the row is on.
        val digits = PreferenceCategory(ctx).apply {
            title = getString(R.string.pref_number_row_lists_title)
            isIconSpaceReserved = false
        }
        screen.addPreference(digits)
        for (c in KeyboardConfig.LIST_DIGITS) rows.add(addLetterRow(digits, c, emptyList(), emptyList(), note))
        screen.addPreference(
            Preference(ctx).apply {
                key = RESET_LETTER_LISTS_KEY
                title = getString(R.string.pref_letter_alternates_reset_title)
                isSingleLineTitle = false
                summary = getString(R.string.pref_letter_alternates_reset_summary)
                isPersistent = false
                setOnPreferenceClickListener {
                    AlertDialog.Builder(ctx)
                        .setTitle(R.string.pref_letter_alternates_reset_title)
                        .setMessage(R.string.pref_letter_alternates_reset_message)
                        .setPositiveButton(android.R.string.ok) { _, _ -> rows.forEach { it.text = null } }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    true
                }
            },
        )
    }

    /** One letter's row: its built-in list as the summary and the starting text, and Default. */
    private fun addLetterRow(
        group: PreferenceGroup,
        c: Char,
        own: List<String>,
        default: List<String>,
        note: String,
    ): EditTextPreference = addListRow(
        group, Prefs.letterAlternatesKey(c), c.uppercaseChar().toString(), own, default,
        getString(R.string.pref_letter_alternates_default), note,
    )

    /**
     * One symbol per row below the symbol pages' editors, the two pages as they are now,
     * typed rows included; a symbol on both pages once. Each shows its built-in list and opens
     * pre-filled with it. Built in code because the pages are the user's; a page that cannot be
     * read leaves its rows out instead of taking the screen down.
     */
    private fun addSymbolRows() {
        val screen = preferenceScreen ?: return
        val ctx = context ?: return
        val prefs = preferenceManager.sharedPreferences ?: return
        val config = KeyboardConfig.from(prefs)
        val note = getString(R.string.pref_symbol_alternates_note_summary) + ". " +
            getString(R.string.pref_letter_alternates_names, ActionRow.listTokenNames())
        findPreference<Preference>(SYMBOL_NOTE_KEY)?.summary = note
        val shown = HashSet<String>()
        val rows = ArrayList<EditTextPreference>()
        for (page in 1..2) {
            val name = if (page == 2) KeyboardViews.SYMBOLS2 else KeyboardViews.SYMBOLS
            val built = try {
                SymbolRows.apply(LayoutLoader.load(ctx.assets, "layouts/$name.json"), page, config.symbolRows(page))
            } catch (e: IOException) {
                Log.w(TAG, "symbol page $name", e)
                continue
            } catch (e: JSONException) {
                Log.w(TAG, "symbol page $name", e)
                continue
            }
            val group = PreferenceCategory(ctx).apply {
                title = getString(if (page == 2) R.string.pref_symbol_alternates_page2_title else R.string.pref_symbol_alternates_page1_title)
                isIconSpaceReserved = false
            }
            screen.addPreference(group)
            for (symbol in SymbolRows.symbolsOf(built)) {
                if (!shown.add(symbol)) continue
                val own = built.keys.firstOrNull { it.output == symbol }?.alternates.orEmpty()
                rows.add(
                    addListRow(group, Prefs.symbolAlternatesKey(symbol), symbol, own, own,
                        getString(R.string.pref_symbol_alternates_builtin_button), note),
                )
            }
        }
        // Last, below the lists; every list goes, those of symbols no longer on a page too.
        val reset = findPreference<Preference>(SYMBOL_RESET_KEY) ?: return
        screen.removePreference(reset)
        screen.addPreference(reset)
        reset.setOnPreferenceClickListener {
            AlertDialog.Builder(ctx)
                .setTitle(R.string.pref_letter_alternates_reset_title)
                .setMessage(R.string.pref_symbol_alternates_reset_message)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    rows.forEach { it.text = null }
                    val e = prefs.edit()
                    for (k in prefs.all.keys) if (Prefs.symbolOfAlternatesKey(k) != null) e.remove(k)
                    e.apply()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
    }

    /**
     * One list's row: its built-in list as the summary and the starting text, and a button that
     * fills in [default]. The built-in list typed back, or nothing, is stored as no list.
     */
    private fun addListRow(
        group: PreferenceGroup,
        key: String,
        shownAs: String,
        own: List<String>,
        default: List<String>,
        defaultLabel: String,
        note: String,
    ): EditTextPreference {
        val ownText = own.joinToString(" ")
        val letter = shownAs
        val row = EditTextPreference(group.context)
        row.key = key
        row.title = letter
        row.isSingleLineTitle = false
        row.dialogTitle = getString(R.string.pref_letter_alternates_dialog_title, letter)
        row.dialogMessage = note
        // The field on top and the note scrolling under it: every action name made the note long
        // enough to push the field out of sight.
        row.dialogLayoutResource = R.layout.preference_dialog_list
        row.summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
            val t = p.text
            when {
                !t.isNullOrBlank() -> t
                own.isEmpty() -> getString(R.string.pref_letter_alternates_none)
                else -> getString(R.string.pref_letter_alternates_builtin, ownText)
            }
        }
        val defaultText = default.joinToString(" ")
        row.setOnBindEditTextListener { edit ->
            if (row.text.isNullOrBlank() && ownText.isNotEmpty()) {
                edit.setText(ownText)
                edit.setSelection(ownText.length)
            }
            // Under the field, not a dialog button: EditTextPreference owns those.
            val box = edit.parent as? ViewGroup
            if (defaultText.isNotEmpty() && box != null) {
                box.addView(
                    Button(edit.context).apply {
                        text = defaultLabel
                        setOnClickListener {
                            edit.setText(defaultText)
                            edit.setSelection(defaultText.length)
                        }
                    },
                    box.indexOfChild(edit) + 1,
                )
            }
        }
        // The built-in list typed back, or nothing, is no override: stored as absent so a
        // later change to the language's own list still reaches this letter.
        row.setOnPreferenceChangeListener { _, value ->
            val list = KeyboardConfig.parseAlternates(value as? String, KeyboardConfig.MAX_LETTER_ALTERNATES)
            if (list.isEmpty() || list == own) {
                row.text = null
                false
            } else {
                true
            }
        }
        group.addPreference(row)
        return row
    }

    /**
     * Each enabled language's long-press lists as the keyboard would build them with no list of
     * the user's, the active language first, keyed by its board's letters.
     */
    private fun builtInListsPerLanguage(): List<Pair<String, Map<Char, List<String>>>> {
        val ctx = context ?: return emptyList()
        val prefs = preferenceManager.sharedPreferences ?: return emptyList()
        val config = KeyboardConfig.from(prefs).copy(letterAlternates = emptyMap())
        val bundled = (ctx.assets.list("layouts") ?: emptyArray()).map { it.removeSuffix(".json") }.toSet()
        val langs = (listOf(config.language) + config.enabledLanguages).distinct()
        return langs.map { lang ->
            val c = config.copy(language = lang)
            val base = LayoutLoader.load(ctx.assets, "layouts/${AlphaLayouts.name(c, bundled)}.json")
            lang to AlphaLayouts.build(base, c).keys
                .filter { it.isLetter }
                .associate { it.output[0] to it.alternates }
        }
    }

    /**
     * The icon gutter only beside rows that have an icon: the home screen's. Elsewhere it would
     * squeeze the description column on a 21:9 phone for nothing.
     *
     * Walked in code, not set per element in the XML: a new row would arrive without the
     * attribute, and this also reaches the categories and the theme preview. A group whose rows
     * have icons keeps the gutter itself, so its header lines up with their titles.
     */
    private fun dropIconSpace(group: PreferenceGroup) {
        val gutter = (0 until group.preferenceCount).any { group.getPreference(it).icon != null }
        group.isIconSpaceReserved = gutter
        for (i in 0 until group.preferenceCount) {
            val child = group.getPreference(i)
            if (child is PreferenceGroup) dropIconSpace(child) else child.isIconSpaceReserved = gutter
        }
    }

    /**
     * The version of the build that is running.
     *
     * Read from the installed package, not a compile-time constant, so the line says which APK is
     * on this phone. The debug build reports its `-dev` suffix, so the row also tells the two
     * installed apps apart.
     */
    private fun showVersion() {
        val pref = findPreference<Preference>(VERSION_KEY) ?: return
        val ctx = context ?: return
        pref.summary = versionText(ctx)
    }

    private fun versionText(ctx: Context): String =
        try {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "${info.versionName} ($code)"
        } catch (e: PackageManager.NameNotFoundException) {
            // Cannot happen for our own package; a blank row is better than a crash.
            ""
        }

    /**
     * The home rows say what is set, not only what is inside: the languages in use, the voice
     * keyboard the voice key opens, the version. Home only: a subscreen and the setup have a key.
     */
    private fun refreshHomeSummaries() {
        if (preferenceScreen?.key != null) return
        val ctx = context ?: return
        val prefs = preferenceManager.sharedPreferences ?: return
        val config = KeyboardConfig.from(prefs)
        val names = resources.getStringArray(R.array.language_entries)
        val codes = resources.getStringArray(R.array.language_values)
        val shown = (listOf(config.language) + config.enabledLanguages).distinct()
            .mapNotNull { names.getOrNull(codes.indexOf(it)) }
        if (shown.isNotEmpty()) findPreference<Preference>(LANGUAGES_KEY)?.summary = shown.joinToString(", ")
        findPreference<Preference>(DictationHandoff.SCREEN)?.summary = DictationHandoff.find(ctx)?.let {
            getString(R.string.pref_home_voice_found, it.info.loadLabel(ctx.packageManager))
        } ?: getString(R.string.pref_home_voice_none)
        findPreference<Preference>(HELP_KEY)?.summary = getString(R.string.pref_home_help_version, versionText(ctx))
        findPreference<Preference>(Prefs.FEEL)?.summary = FeelPreset.matching(prefs.all)
            ?.let { feelName(it) } ?: getString(R.string.pref_feel_custom)
    }

    private fun feelName(feel: FeelPreset): String = resources.getStringArray(R.array.feel_entries)[feel.ordinal]

    /** The Feel row: a list of the presets, a name over one line each, the one in force ticked. */
    private fun wireFeel() {
        findPreference<Preference>(Prefs.FEEL)?.setOnPreferenceClickListener {
            val ctx = context ?: return@setOnPreferenceClickListener true
            val prefs = preferenceManager.sharedPreferences ?: return@setOnPreferenceClickListener true
            val names = resources.getStringArray(R.array.feel_entries)
            val lines = resources.getStringArray(R.array.feel_summaries)
            val items = FeelPreset.values().map { feel ->
                SpannableStringBuilder(names[feel.ordinal]).apply {
                    setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val from = length
                    append("\n").append(lines[feel.ordinal])
                    setSpan(RelativeSizeSpan(FEEL_LINE_SIZE), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }.toTypedArray<CharSequence>()
            val current = FeelPreset.matching(prefs.all)?.ordinal ?: -1
            AlertDialog.Builder(ctx)
                .setTitle(R.string.pref_feel_title)
                .setSingleChoiceItems(items, current) { dialog, which ->
                    applyFeel(prefs, FeelPreset.values()[which])
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
    }

    /** Writes [feel]'s keys and nothing else, in one edit; Standard forgets the pick. */
    private fun applyFeel(prefs: SharedPreferences, feel: FeelPreset) {
        val writes = LinkedHashMap<String, Any?>(feel.values)
        writes[Prefs.FEEL] = if (feel == FeelPreset.STANDARD) null else feel.pref
        prefs.edit().putEach(writes).apply()
        refreshHomeSummaries()
    }

    /**
     * The link opens in the browser, so the app keeps no network permission. With no browser the
     * row shows the address instead.
     */
    private fun wireDictation() {
        for ((key, url) in listOf(
            DICTATION_GET_KEY to DictationHandoff.SUGGESTED_URL,
            DICTATION_GET_FUTO_KEY to DictationHandoff.FUTO_URL,
        )) {
            findPreference<Preference>(key)?.setOnPreferenceClickListener { row ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: ActivityNotFoundException) {
                    row.summary = url
                }
                true
            }
        }
        findPreference<Preference>(Prefs.DICTATION_KEYBOARD)?.setOnPreferenceClickListener {
            pickDictationKeyboard()
            true
        }
    }

    /**
     * The voice key's keyboard: automatic, or any keyboard turned on, for one whose own voice
     * button the user prefers. One turned off is not listed; the Keyboard settings row turns it on.
     */
    private fun pickDictationKeyboard() {
        val ctx = context ?: return
        val keyboards = DictationHandoff.keyboards(ctx)
        val rows = listOf(getString(R.string.pref_dictation_keyboard_auto)) +
            keyboards.map { it.loadLabel(ctx.packageManager).toString() }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.pref_dictation_keyboard_title)
            .setItems(rows.toTypedArray()) { _, which ->
                DictationHandoff.choose(ctx, if (which == 0) null else keyboards[which - 1].id)
                refreshDictationStatus()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * The screen in hand's calibration, each way up, in the row's summary: none, applied, no gain or
     * stopped, with its numbers. Read as stored: the keyboard copies an upgraded record on its own.
     */
    private fun refreshCalibrationRow() {
        val pref = findPreference<Preference>(Prefs.TAP_CALIBRATION_SCREEN) ?: return
        val ctx = context ?: return
        val store = TapCalibrationStore(ctx)
        val inner = ScreenOrientation.posture(resources.configuration).inner
        val records = listOf(false, true).map { it to store.peek(Posture.of(inner, sideways = it)) }
        if (records.all { it.second == null }) {
            pref.setSummary(R.string.pref_tap_calibration_screen_summary)
            return
        }
        pref.summary = records.joinToString("\n") { (sideways, record) ->
            val orientation = getString(if (sideways) R.string.tap_calibration_landscape else R.string.tap_calibration_portrait)
            if (record == null) return@joinToString getString(R.string.tap_calibration_row_none, orientation)
            val line = when (record.state) {
                CalibrationRecord.State.APPLIED -> R.string.tap_calibration_row_applied
                CalibrationRecord.State.NO_GAIN -> R.string.tap_calibration_row_no_gain
                CalibrationRecord.State.STOPPED -> R.string.tap_calibration_row_stopped
            }
            getString(line, orientation, record.run.fitHits, record.run.taps, record.run.rawHits)
        }
    }

    /** Names the keyboard the voice key opens, read from the phone each time. */
    private fun refreshDictationStatus() {
        val ctx = context ?: return
        val chosen = DictationHandoff.chosen(ctx)
        val keyboard = chosen?.let { id -> DictationHandoff.keyboards(ctx).firstOrNull { it.id == id } }
        findPreference<Preference>(Prefs.DICTATION_KEYBOARD)?.summary = when {
            chosen == null -> getString(R.string.pref_dictation_keyboard_summary_auto)
            keyboard == null -> getString(R.string.pref_dictation_keyboard_summary_off)
            else -> getString(R.string.pref_dictation_keyboard_summary_set, keyboard.loadLabel(ctx.packageManager))
        }
        val pref = findPreference<Preference>(DICTATION_STATUS_KEY) ?: return
        val found = DictationHandoff.find(ctx)
        pref.summary = if (found == null) {
            getString(R.string.pref_dictation_status_none)
        } else {
            getString(R.string.pref_dictation_status_found, found.info.loadLabel(ctx.packageManager))
        }
    }

    // ------------------------------------------------------------------ speech input

    /** Which file the open picker is for. */
    private var pickingSpeech: SpeechPacks.File? = null

    private val pickSpeechFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val file = pickingSpeech
            if (uri != null && file != null) importSpeechFile(uri, file)
        }

    /** Turning speech input on asks for the microphone; refused, the switch goes back off. */
    private val askMicrophone =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                openSpeechScreen()
            } else {
                findPreference<TwoStatePreference>(Prefs.SPEECH_ON_DEVICE)?.isChecked = false
                context?.let { Toast.makeText(it, R.string.speech_microphone_denied, Toast.LENGTH_LONG).show() }
            }
            refreshSpeechRows()
        }

    /**
     * Speech input: on Voice input the switch, and the TinyASR screen's row only while it is on;
     * the voice keyboard rows step aside meanwhile. On the TinyASR screen, a row per language the
     * user added says plainly whether its file is on the phone, and a tap downloads it in the
     * browser (the app keeps no network permission) or picks the downloaded file.
     */
    private fun wireSpeech() {
        findPreference<TwoStatePreference>(Prefs.SPEECH_ON_DEVICE)?.setOnPreferenceChangeListener { _, value ->
            val ctx = context
            if (value == true && ctx != null) {
                if (SpeechInput.microphoneGranted(ctx)) view?.post { openSpeechScreen() } else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
            }
            // The listener runs before the value is stored.
            view?.post { refreshSpeechRows() }
            true
        }
        findPreference<ListPreference>(Prefs.SPEECH_LANGUAGE)?.setOnPreferenceChangeListener { _, _ ->
            view?.post { refreshSpeechRows() }
            true
        }
        findPreference<Preference>(SPEECH_PAGE_KEY)?.setOnPreferenceClickListener { row ->
            openLink(row, SpeechPacks.PAGE_URL)
            true
        }
        findPreference<Preference>(SPEECH_ADD_KEY)?.setOnPreferenceClickListener {
            addSpeechLanguage()
            true
        }
        for ((key, file, title) in listOf(
            Triple(SPEECH_DETECTOR_KEY, SpeechPacks.DETECTOR, R.string.pref_speech_file_detector_title),
            Triple(SPEECH_LANGUAGE_ID_KEY, SpeechPacks.LANGUAGE_ID, R.string.pref_speech_file_language_id_title),
        )) {
            findPreference<Preference>(key)?.setOnPreferenceClickListener {
                speechFileMenu(getString(title), file, null)
                true
            }
        }
        refreshSpeechRows()
    }

    private fun openSpeechScreen() {
        val screen = findPreference<PreferenceScreen>(SpeechInput.SCREEN) ?: return
        screen.isVisible = true
        onNavigateToScreen(screen)
    }

    private fun openLink(row: Preference?, url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            row?.summary = url
        }
    }

    private fun speechPrefs(): SharedPreferences? = preferenceManager.sharedPreferences

    private fun chosenLanguages(): List<SpeechPacks.Language> =
        SpeechPacks.chosen(speechPrefs()?.getStringSet(Prefs.SPEECH_LANGUAGES, null))

    private fun storeLanguages(languages: List<SpeechPacks.Language>) {
        speechPrefs()?.edit()?.putStringSet(Prefs.SPEECH_LANGUAGES, languages.mapTo(HashSet()) { it.code })?.apply()
    }

    /** Add a language: every language not added yet, by the phone's name for it; its file menu follows. */
    private fun addSpeechLanguage() {
        val ctx = context ?: return
        val chosen = chosenLanguages()
        val offered = SpeechPacks.LANGUAGES.filter { it !in chosen }.sortedBy { SpeechInput.displayName(it) }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.pref_speech_add_title)
            .setItems(offered.map { SpeechInput.displayName(it) }.toTypedArray()) { _, which ->
                val language = offered[which]
                storeLanguages(chosen + language)
                refreshSpeechRows()
                if (!SpeechFiles.has(ctx, language.model.file)) {
                    speechFileMenu(SpeechInput.displayName(language), language.model.file, language)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * A file's menu: download it and choose it when it is missing, choose it again when it is
     * here; for a language, remove it too, and its file with it unless another language uses it.
     */
    private fun speechFileMenu(name: String, file: SpeechPacks.File, language: SpeechPacks.Language?) {
        val ctx = context ?: return
        val here = SpeechFiles.has(ctx, file)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (!here) items += getString(R.string.speech_file_download, file.download) to { openLink(null, file.url) }
        items += getString(if (here) R.string.speech_file_choose_again else R.string.speech_file_choose) to {
            pickingSpeech = file
            // Any type: a .gz comes as application/gzip, octet-stream or none at all.
            pickSpeechFile.launch(arrayOf("*/*"))
        }
        if (language != null) {
            items += getString(R.string.speech_language_remove, name) to {
                val left = chosenLanguages() - language
                storeLanguages(left)
                if (left.none { it.model.stored == file.stored }) SpeechFiles.remove(ctx, file)
                refreshSpeechRows()
            }
        } else if (here) {
            items += getString(R.string.speech_file_remove) to {
                SpeechFiles.remove(ctx, file)
                refreshSpeechRows()
            }
        }
        AlertDialog.Builder(ctx)
            .setTitle(name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Copies and checks the picked file off the main thread: it is 30 to 40 MB, gzipped. */
    private fun importSpeechFile(uri: Uri, file: SpeechPacks.File) {
        val app = requireContext().applicationContext
        Toast.makeText(app, R.string.speech_file_copying, Toast.LENGTH_SHORT).show()
        val main = Handler(Looper.getMainLooper())
        val names = SpeechPacks.LANGUAGES.filter { it.model.stored == file.stored }.map { SpeechInput.displayName(it) }
        val name = when (file) {
            SpeechPacks.DETECTOR -> getString(R.string.pref_speech_file_detector_title)
            SpeechPacks.LANGUAGE_ID -> getString(R.string.pref_speech_file_language_id_title)
            else -> names.firstOrNull() ?: file.stored
        }
        Thread({
            val result = SpeechFiles.import(app, uri, file)
            main.post {
                when (result) {
                    SpeechFiles.Result.KEPT -> Unit
                    SpeechFiles.Result.NOT_THAT_FILE -> Toast.makeText(
                        app, app.getString(R.string.speech_file_not_that, name, file.download), Toast.LENGTH_LONG,
                    ).show()
                    SpeechFiles.Result.FAILED -> Toast.makeText(app, R.string.speech_file_failed, Toast.LENGTH_LONG).show()
                }
                if (isAdded) refreshSpeechRows()
            }
        }, "speech-import").start()
    }

    /** One file's state in plain words: on the phone with its size, or what to tap to get it. */
    private fun speechFileLine(ctx: Context, file: SpeechPacks.File): String =
        if (SpeechFiles.has(ctx, file)) {
            getString(R.string.speech_file_ready, file.download, (SpeechFiles.file(ctx, file).length() / (1024 * 1024)).toInt())
        } else {
            getString(R.string.speech_file_needed, file.download, file.sizeMb)
        }

    private fun refreshSpeechRows() {
        val ctx = context ?: return
        val on = speechPrefs()?.getBoolean(Prefs.SPEECH_ON_DEVICE, false) == true
        // Voice input: the TinyASR row only while it is on, the voice keyboard rows only while off.
        findPreference<Preference>(SpeechInput.SCREEN)?.isVisible = on
        for (key in VOICE_KEYBOARD_KEYS) findPreference<Preference>(key)?.isVisible = !on

        val chosen = chosenLanguages()
        val group = findPreference<PreferenceCategory>(SPEECH_LANGUAGES_GROUP)
        if (group != null) {
            for (i in group.preferenceCount - 1 downTo 0) {
                val row = group.getPreference(i)
                if (row.key?.startsWith(SPEECH_LANGUAGE_ROW) == true) group.removePreference(row)
            }
            chosen.forEachIndexed { i, language ->
                val name = SpeechInput.displayName(language)
                val sharing = chosen.filter { it != language && it.model.stored == language.model.stored }
                val lines = listOfNotNull(
                    speechFileLine(ctx, language.model.file),
                    sharing.takeIf { it.isNotEmpty() }?.let { s ->
                        getString(R.string.speech_file_shared, s.joinToString(", ") { SpeechInput.displayName(it) })
                    },
                )
                group.addPreference(
                    Preference(ctx).apply {
                        key = SPEECH_LANGUAGE_ROW + language.code
                        title = name
                        summary = lines.joinToString("\n")
                        order = i
                        isPersistent = false
                        isSingleLineTitle = false
                        isIconSpaceReserved = false
                        setOnPreferenceClickListener {
                            speechFileMenu(name, language.model.file, language)
                            true
                        }
                    },
                )
            }
        }

        findPreference<ListPreference>(Prefs.SPEECH_LANGUAGE)?.let { list ->
            list.entries = (listOf(getString(R.string.pref_speech_language_auto)) + chosen.map { SpeechInput.displayName(it) }).toTypedArray<CharSequence>()
            list.entryValues = (listOf(SpeechPacks.AUTO) + chosen.map { it.code }).toTypedArray<CharSequence>()
            if (list.findIndexOfValue(list.value) < 0) list.value = SpeechPacks.AUTO
        }
        findPreference<Preference>(SPEECH_DETECTOR_KEY)?.summary = speechFileLine(ctx, SpeechPacks.DETECTOR)
        findPreference<Preference>(SPEECH_LANGUAGE_ID_KEY)?.summary = speechFileLine(ctx, SpeechPacks.LANGUAGE_ID)

        val missing = SpeechPacks.missing(
            SpeechNative.available, SpeechFiles.has(ctx, SpeechPacks.DETECTOR), SpeechInput.plan(ctx),
            SpeechInput.microphoneGranted(ctx),
        )
        val status = when (missing) {
            null -> getString(R.string.pref_speech_status_ready)
            SpeechPacks.Missing.LIBRARY -> getString(R.string.pref_speech_status_library)
            SpeechPacks.Missing.DETECTOR -> getString(R.string.pref_speech_status_detector)
            SpeechPacks.Missing.MODEL -> getString(R.string.pref_speech_status_model)
            SpeechPacks.Missing.MICROPHONE -> getString(R.string.pref_speech_status_microphone)
        }
        findPreference<Preference>(SPEECH_STATUS_KEY)?.summary = status
        findPreference<Preference>(SpeechInput.SCREEN)?.summary = status
    }

    /**
     * Keeps the palette swatch under the colour in step with the preferences that decide it. The change listeners take the new value from the callback: onPreferenceChange runs
     * before the value is persisted, so reading preferences here would show the previous palette.
     * The night look's screen has the same rows under the night keys, and its own preview.
     */
    private fun wireThemePreview(night: Boolean) {
        fun k(key: String) = if (night) Prefs.nightTwin(key) else key
        val preview = findPreference<ThemePreviewPreference>(k(PREVIEW_KEY)) ?: return
        val colour = findPreference<ColorHexPreference>(k(Prefs.THEME_COLOR_HEX))
        val exact = findPreference<TwoStatePreference>(k(Prefs.THEME_EXACT))
        val shade = findPreference<SeekBarPreference>(k(Prefs.KEY_SPECIAL_SHADE))
        val mode = findPreference<ListPreference>(k(Prefs.THEME_MODE))
        val palette = findPreference<ListPreference>(k(Prefs.THEME_PALETTE))
        val brightness = findPreference<ListPreference>(k(Prefs.THEME_BRIGHTNESS))
        val borders = findPreference<TwoStatePreference>(k(Prefs.KEY_BORDERS))
        val borderWidth = findPreference<SeekBarPreference>(k(Prefs.KEY_BORDER_WIDTH))
        val borderOwn = findPreference<TwoStatePreference>(k(Prefs.KEY_BORDER_OWN))
        val borderHex = findPreference<ColorHexPreference>(k(Prefs.KEY_BORDER_COLOR_HEX))
        val borderStyle = findPreference<ListPreference>(k(Prefs.KEY_BORDER_STYLE))
        val borderHex2 = findPreference<ColorHexPreference>(k(Prefs.KEY_BORDER_COLOR2_HEX))
        val textOwn = findPreference<TwoStatePreference>(k(Prefs.KEY_TEXT_OWN))
        val textHex = findPreference<ColorHexPreference>(k(Prefs.KEY_TEXT_COLOR_HEX))

        fun refresh(
            newColour: String? = null,
            newMode: String? = null,
            newBrightness: String? = null,
            newBorders: Boolean? = null,
            newBorderWidth: Int? = null,
            newBorderOwn: Boolean? = null,
            newBorderHex: String? = null,
            newExact: Boolean? = null,
            newShade: Int? = null,
            newTextOwn: Boolean? = null,
            newTextHex: String? = null,
            newBorderStyle: String? = null,
            newBorderHex2: String? = null,
            newPalette: String? = null,
        ) {
            val prefs = preferenceManager.sharedPreferences ?: return
            // KeyboardConfig owns the default, so going through it keeps the swatch correct on
            // first open, before a colour is typed.
            val config = KeyboardConfig.from(LookSets.view(prefs, night))
            val primary = HexColor.colorOr(newColour, config.themeColor)
            val resolvedMode = newMode ?: config.themeMode
            val bordersOn = newBorders ?: (borders?.isChecked ?: Prefs.DEFAULT_KEY_BORDERS)
            // The setup's theme step has no border rows: the saved borders, not the default.
            val borderDp = when {
                borders == null -> config.keyBorderDp
                bordersOn -> newBorderWidth ?: borderWidth?.value ?: Prefs.DEFAULT_KEY_BORDER_WIDTH
                else -> 0
            }
            val borderColor = when {
                borderOwn == null -> config.keyBorderColor
                newBorderOwn ?: borderOwn.isChecked -> HexColor.colorOr(newBorderHex ?: borderHex?.hex, 0)
                else -> null
            }
            val textColor = when {
                textOwn == null -> config.keyTextColor
                newTextOwn ?: textOwn.isChecked -> HexColor.colorOr(newTextHex ?: textHex?.hex, 0)
                else -> null
            }
            val shownPalette = ThemePalette.fromId(newPalette ?: palette?.value ?: config.themePalette)
                .takeIf { resolvedMode == KeyboardTheme.MODE_PALETTE }
            val theme = KeyboardTheme.resolve(
                requireContext(),
                resolvedMode,
                primary,
                newBrightness ?: config.themeBrightness,
                newExact ?: exact?.isChecked ?: config.themeExact,
                shownPalette?.id,
            ).withSpecialShade(newShade ?: shade?.value ?: config.keySpecialShade).withText(textColor)
            // Judged on the look as it would be drawn, so a theme change re-judges the same colour.
            textHex?.warning = textColor?.let { TextContrast.low(it, theme.key) }?.let {
                getString(R.string.pref_key_text_low_contrast, String.format(Locale.ROOT, "%.1f", it))
            }
            preview.show(
                theme,
                when {
                    shownPalette != null -> getString(R.string.theme_preview_note_palette, shownPalette.title)
                    KeyboardTheme.colourAffects(resolvedMode) -> getString(R.string.theme_preview_note_custom)
                    else -> getString(R.string.theme_preview_note_fixed)
                },
                borderDp,
                borderColor,
                if (borderStyle == null) config.keyBorderStyle else KeyBorder.Style.of(newBorderStyle ?: borderStyle.value),
                if (borderHex2 == null) config.keyBorderColor2 else HexColor.colorOr(newBorderHex2 ?: borderHex2.hex, 0),
                shownPalette?.swatches,
            )
        }

        colour?.setOnPreferenceChangeListener { _, value ->
            refresh(newColour = value as? String)
            true
        }
        // The exact board is a custom look's: no other mode reads the colour. A palette is light or
        // dark by its flavour and has its own colours, so the colour and brightness rows go with it.
        fun modeRows(m: String) {
            val fromPalette = m == KeyboardTheme.MODE_PALETTE
            exact?.isVisible = KeyboardTheme.colourAffects(m)
            palette?.isVisible = fromPalette
            colour?.isVisible = !fromPalette
            brightness?.isVisible = !fromPalette
        }
        mode?.setOnPreferenceChangeListener { _, value ->
            refresh(newMode = value as? String)
            modeRows(value as? String ?: "")
            true
        }
        palette?.setOnPreferenceChangeListener { _, value ->
            refresh(newPalette = value as? String)
            true
        }
        exact?.setOnPreferenceChangeListener { _, value ->
            refresh(newExact = value as? Boolean)
            true
        }
        shade?.setOnPreferenceChangeListener { _, value ->
            refresh(newShade = value as? Int)
            true
        }
        // The colour row only once the labels take their own colour.
        textOwn?.setOnPreferenceChangeListener { _, value ->
            refresh(newTextOwn = value as? Boolean)
            textHex?.isVisible = value == true
            true
        }
        textHex?.setOnPreferenceChangeListener { _, value ->
            refresh(newTextHex = value as? String)
            true
        }
        textHex?.isVisible = textOwn?.isChecked == true
        modeRows(mode?.value ?: "")
        brightness?.setOnPreferenceChangeListener { _, value ->
            refresh(newBrightness = value as? String)
            true
        }
        // A row that does nothing in the look as set is hidden, not greyed: the width without
        // borders, the typed trail colour unless the trail is Custom.
        val trail = findPreference<ListPreference>(k(Prefs.TRAIL_COLOR))
        val trailHex = findPreference<Preference>(k(Prefs.TRAIL_COLOR_HEX))
        val gradient = findPreference<ListPreference>(k(Prefs.TRAIL_GRADIENT))
        val gradientHex = findPreference<Preference>(k(Prefs.TRAIL_GRADIENT_HEX))
        // The colour row only once the borders take their own colour; the second only for a gradient.
        fun borderRows(on: Boolean, own: Boolean, style: KeyBorder.Style) {
            borderWidth?.isVisible = on
            borderOwn?.isVisible = on
            borderHex?.isVisible = on && own
            borderStyle?.isVisible = on
            borderHex2?.isVisible = on && style == KeyBorder.Style.GRADIENT
        }
        fun styleNow() = KeyBorder.Style.of(borderStyle?.value)
        borders?.setOnPreferenceChangeListener { _, value ->
            refresh(newBorders = value as? Boolean)
            borderRows(value == true, borderOwn?.isChecked == true, styleNow())
            true
        }
        borderOwn?.setOnPreferenceChangeListener { _, value ->
            refresh(newBorderOwn = value as? Boolean)
            borderRows(borders?.isChecked == true, value == true, styleNow())
            true
        }
        borderStyle?.setOnPreferenceChangeListener { _, value ->
            refresh(newBorderStyle = value as? String)
            borderRows(borders?.isChecked == true, borderOwn?.isChecked == true, KeyBorder.Style.of(value as? String))
            true
        }
        borderHex2?.setOnPreferenceChangeListener { _, value ->
            refresh(newBorderHex2 = value as? String)
            true
        }
        borderHex?.setOnPreferenceChangeListener { _, value ->
            refresh(newBorderHex = value as? String)
            true
        }
        borderWidth?.setOnPreferenceChangeListener { _, value ->
            refresh(newBorderWidth = value as? Int)
            true
        }
        trail?.setOnPreferenceChangeListener { _, value ->
            trailHex?.isVisible = value == CUSTOM_TRAIL
            true
        }
        borderRows(borders?.isChecked == true, borderOwn?.isChecked == true, styleNow())
        trailHex?.isVisible = trail?.value == CUSTOM_TRAIL
        // The second colour does nothing while the gradient is off.
        gradient?.setOnPreferenceChangeListener { _, value ->
            gradientHex?.isVisible = TrailGradient.fromPref(value as? String) != TrailGradient.OFF
            true
        }
        gradientHex?.isVisible = TrailGradient.fromPref(gradient?.value) != TrailGradient.OFF
        // A preset writes many rows at once and RowSync sets them without their listeners: the
        // visibility rules and the preview read again from the rows.
        fun resync() {
            modeRows(mode?.value ?: "")
            textHex?.isVisible = textOwn?.isChecked == true
            borderRows(borders?.isChecked == true, borderOwn?.isChecked == true, styleNow())
            trailHex?.isVisible = trail?.value == CUSTOM_TRAIL
            gradientHex?.isVisible = TrailGradient.fromPref(gradient?.value) != TrailGradient.OFF
            refresh()
        }
        lookResync[night] = ::resync
        refresh()
    }

    /** Each look's [wireThemePreview] rules, run again after a preset writes its rows. */
    private val lookResync = HashMap<Boolean, () -> Unit>()

    /**
     * The Theme preset row of the day or [night] look: Kinetica and every palette, a name over the
     * palette's colours, the one in force ticked. A pick writes [ThemePreset.values] in one edit.
     */
    private fun wireThemePreset(night: Boolean) {
        val row = findPreference<Preference>(themePresetKey(night)) ?: return
        row.setOnPreferenceClickListener {
            val ctx = context ?: return@setOnPreferenceClickListener true
            val prefs = preferenceManager.sharedPreferences ?: return@setOnPreferenceClickListener true
            val items = ThemePreset.ALL.map { presetLine(it) }.toTypedArray<CharSequence>()
            val current = ThemePreset.ALL.indexOf(ThemePreset.matching(prefs.all, night))
            AlertDialog.Builder(ctx)
                .setTitle(R.string.pref_theme_preset_title)
                .setSingleChoiceItems(items, current) { dialog, which ->
                    prefs.edit().putEach(ThemePreset.ALL[which].values(night)).apply()
                    lookResync[night]?.invoke()
                    refreshThemePresets()
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
    }

    private fun themePresetKey(night: Boolean): String = if (night) Prefs.nightTwin(Prefs.THEME_PRESET) else Prefs.THEME_PRESET

    private fun presetName(preset: ThemePreset): String = preset.palette?.title ?: getString(R.string.theme_preset_kinetica)

    /** A list row: the name, then the palette's swatch strip, or Kinetica's one line. */
    private fun presetLine(preset: ThemePreset): CharSequence = SpannableStringBuilder(presetName(preset)).apply {
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append("\n")
        val from = length
        val palette = preset.palette
        if (palette == null) {
            append(getString(R.string.theme_preset_kinetica_line))
            setSpan(RelativeSizeSpan(FEEL_LINE_SIZE), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            append(SwatchSpan.PLACEHOLDER)
            setSpan(SwatchSpan(palette.swatches, resources.displayMetrics.density), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Each look's preset row names the preset its rows hold now, or Custom. */
    private fun refreshThemePresets() {
        val prefs = preferenceManager.sharedPreferences ?: return
        for (night in listOf(false, true)) {
            val row = findPreference<Preference>(themePresetKey(night)) ?: continue
            row.summary = ThemePreset.matching(prefs.all, night)?.let(::presetName)
                ?: getString(R.string.pref_theme_preset_custom)
        }
    }

    // ------------------------------------------------------------------ background image

    /** Which look's image the open picker is for. */
    private var pickingNight = false

    private val pickBackdrop =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importBackdrop(uri, pickingNight)
        }

    /** The image row picks a picture, or offers another or none once one is set. */
    private fun wireBackdrop(night: Boolean) {
        val row = findPreference<Preference>(if (night) BACKDROP_ROW_NIGHT_KEY else BACKDROP_ROW_KEY) ?: return
        row.setOnPreferenceClickListener {
            val ctx = requireContext()
            val prefs = preferenceManager.sharedPreferences
            pickingNight = night
            if (prefs != null && BackdropStore.isSet(ctx, prefs, night)) {
                AlertDialog.Builder(ctx)
                    .setTitle(R.string.backdrop_title)
                    .setItems(
                        arrayOf(
                            getString(R.string.backdrop_change), getString(R.string.backdrop_adjust),
                            getString(R.string.backdrop_remove),
                        ),
                    ) { _, which ->
                        when (which) {
                            0 -> pickBackdrop.launch(arrayOf("image/*"))
                            1 -> startActivity(
                                Intent(ctx, BackdropCropActivity::class.java).putExtra(BackdropCropActivity.EXTRA_NIGHT, night),
                            )
                            else -> removeBackdrop(night)
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            } else {
                pickBackdrop.launch(arrayOf("image/*"))
            }
            true
        }
        refreshBackdropRow(night)
    }

    /** The row says whether an image is set; its two opacities only act while one is. */
    private fun refreshBackdropRow(night: Boolean) {
        fun k(key: String) = if (night) Prefs.nightTwin(key) else key
        val row = findPreference<Preference>(if (night) BACKDROP_ROW_NIGHT_KEY else BACKDROP_ROW_KEY) ?: return
        val ctx = context ?: return
        val prefs = preferenceManager.sharedPreferences ?: return
        val set = BackdropStore.isSet(ctx, prefs, night)
        row.setSummary(if (set) R.string.backdrop_set else R.string.backdrop_none)
        findPreference<Preference>(k(Prefs.BACKDROP_ALPHA))?.isVisible = set
        findPreference<Preference>(k(Prefs.KEY_ALPHA))?.isVisible = set
    }

    /**
     * Copies the picked image in off the main thread, then opens the crop screen on it; that
     * screen's Save makes it the image and writes the stamp the keyboard watches.
     */
    private fun importBackdrop(uri: Uri, night: Boolean) {
        val app = requireContext().applicationContext
        val dm = resources.displayMetrics
        val maxLong = maxOf(dm.widthPixels, dm.heightPixels)
        val main = Handler(Looper.getMainLooper())
        Thread({
            val ok = try {
                BackdropStore.import(app, uri, maxLong)
                true
            } catch (e: IOException) {
                Log.w(TAG, "background image not imported", e)
                false
            } catch (e: SecurityException) {
                Log.w(TAG, "background image not readable", e)
                false
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "background image too large", e)
                false
            }
            main.post {
                val host = activity
                when {
                    !ok -> Toast.makeText(app, R.string.backdrop_failed, Toast.LENGTH_LONG).show()
                    // The settings closed while the copy ran: nothing to fit it in, so it goes.
                    host == null -> BackdropStore.dropPending(app)
                    else -> host.startActivity(
                        Intent(host, BackdropCropActivity::class.java)
                            .putExtra(BackdropCropActivity.EXTRA_PENDING, true)
                            .putExtra(BackdropCropActivity.EXTRA_NIGHT, night),
                    )
                }
                refreshBackdropRow(night)
            }
        }, "kinetica-backdrop-import").start()
    }

    private fun removeBackdrop(night: Boolean) {
        fun k(key: String) = if (night) Prefs.nightTwin(key) else key
        val ctx = requireContext()
        BackdropStore.remove(ctx, night)
        preferenceManager.sharedPreferences?.edit()?.let { edit ->
            edit.putString(k(Prefs.BACKDROP), "")
            for (cut in Prefs.BACKDROP_CROPS) edit.remove(k(cut))
            edit.apply()
        }
        refreshBackdropRow(night)
    }

    /**
     * The first time the day and night looks are turned on, the night look starts as a copy of
     * the day look, image included, so turning it on changes nothing until it is edited.
     */
    // ------------------------------------------------------------------ date and time formats

    /**
     * The three now lists, each with its typed pattern shown only under Custom. The pattern's
     * dialog previews the moment as typed and warns under the field; a pattern that cannot be
     * used is still stored, so a half-typed one is not lost, and the keyboard falls back
     * (`NowPreset.Kind.resolve`).
     */
    /**
     * Off clears the clipboard history here too, so it goes with the keyboard not running; the
     * keyboard's own listener does the same when it is. The clear row leaves the switch on.
     */
    private fun wireClips() {
        findPreference<TwoStatePreference>(Prefs.CLIP_HISTORY)?.setOnPreferenceChangeListener { _, value ->
            if (value == false) {
                val short = preferenceManager.sharedPreferences?.getBoolean(Prefs.CLIP_SHORT, Prefs.DEFAULT_CLIP_SHORT) ?: false
                ClipVault.configure(requireContext(), enabled = false, shortLife = short, why = "off")
            }
            true
        }
        findPreference<Preference>(Prefs.CLIP_CLEAR)?.setOnPreferenceClickListener {
            ClipVault.clear(requireContext(), "settings")
            Toast.makeText(requireContext(), R.string.pref_clip_cleared, Toast.LENGTH_SHORT).show()
            true
        }
    }

    /**
     * The comma and period lists offer the kaomoji key only while Keys > Kaomoji and symbols is
     * on (a stored choice stays shown); the switch's own row refreshes both as it changes.
     */
    private fun wireKaomojiKeyModes() {
        val lists = listOfNotNull(findPreference<ListPreference>(Prefs.COMMA_MODE), findPreference<ListPreference>(Prefs.PERIOD_MODE))
        if (lists.isEmpty()) return
        val full = lists.map { it.entries.toList() to it.entryValues.map { v -> v.toString() } }
        fun apply(mode: String) {
            for ((list, all) in lists.zip(full)) {
                val keep = KaomojiOffer.keyModes(all.second, mode, list.value)
                list.entries = keep.map { all.first[it] }.toTypedArray()
                list.entryValues = keep.map { all.second[it] }.toTypedArray()
            }
        }
        val prefs = preferenceManager.sharedPreferences ?: return
        apply(KaomojiOffer.mode(prefs))
        findPreference<ListPreference>(Prefs.KAOMOJI)?.setOnPreferenceChangeListener { _, value ->
            apply(ExtraCatalog.mode(value as? String))
            true
        }
    }

    private fun wireNowFormats() {
        val rows = listOf(
            Prefs.DATE_STYLE to Prefs.DATE_PATTERN,
            Prefs.TIME_STYLE to Prefs.TIME_PATTERN,
            Prefs.STAMP_STYLE to Prefs.STAMP_PATTERN,
        )
        for ((listKey, patternKey) in rows) {
            val list = findPreference<ListPreference>(listKey) ?: continue
            val pattern = findPreference<EditTextPreference>(patternKey) ?: continue
            list.setOnPreferenceChangeListener { _, value ->
                pattern.isVisible = value == NowPreset.CUSTOM.value
                true
            }
            pattern.isVisible = list.value == NowPreset.CUSTOM.value
            pattern.summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
                val t = p.text
                if (t.isNullOrEmpty()) getString(R.string.pref_now_pattern_none) else nowPreview(t)
            }
            pattern.setOnBindEditTextListener { edit -> addNowPreview(edit) }
        }
    }

    /** `pattern` written for this moment, and its warning on a second line if it has one. */
    private fun nowPreview(pattern: String): String {
        val problem = NowPattern.problem(pattern)
        val shown = if (problem?.blocking == true) "" else NowPattern.format(pattern, java.time.LocalDateTime.now())
        val lines = listOfNotNull(
            shown.takeIf { it.isNotEmpty() }?.let { getString(R.string.pref_now_pattern_preview, it) },
            problem?.let { getString(nowProblemText(it)) },
        )
        return lines.joinToString("\n")
    }

    private fun nowProblemText(problem: NowPattern.Problem): Int = when (problem) {
        NowPattern.Problem.EMPTY -> R.string.pref_now_problem_empty
        NowPattern.Problem.NO_FIELD -> R.string.pref_now_problem_no_field
        NowPattern.Problem.LETTERS_AS_TEXT -> R.string.pref_now_problem_letters
        NowPattern.Problem.TWELVE_HOUR_NO_MARK -> R.string.pref_now_problem_twelve_hour
        NowPattern.Problem.OPEN_QUOTE -> R.string.pref_now_problem_open_quote
    }

    /** A line under the dialog's field, rewritten on every keystroke. */
    private fun addNowPreview(edit: android.widget.EditText) {
        val box = edit.parent as? ViewGroup ?: return
        val line = TextView(edit.context)
        line.setPadding(edit.paddingLeft, edit.paddingTop, edit.paddingRight, 0)
        box.addView(line, box.indexOfChild(edit) + 1)
        fun show() {
            line.text = nowPreview(edit.text?.toString().orEmpty())
        }
        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = show()
        })
        show()
    }

    private fun wireLookSets() {
        findPreference<TwoStatePreference>(Prefs.LOOK_SETS)?.setOnPreferenceChangeListener { _, value ->
            val prefs = preferenceManager.sharedPreferences
            if (value == true && prefs != null && !prefs.getBoolean(Prefs.LOOK_NIGHT_SEEDED, false)) {
                // The file first: the copied stamp then points at an image that is there.
                BackdropStore.copyDayToNight(requireContext())
                LookSets.seed(prefs)
                // The rows follow the copies through rowSync; the image row is not a pref.
                refreshBackdropRow(night = true)
                // RowSync sets the rows without their listeners: the look's own rules run here.
                lookResync[true]?.invoke()
            }
            showLookSets(value == true)
            true
        }
    }

    private var revealKey: String? = null

    companion object {
        /** The XML to inflate instead of the settings tree; the setup's [forSetup]. */
        const val ARG_XML = "com.kinetica.keyboard.settings.XML"

        /** The row a screen is opened for, set by [SettingsActivity.revealSetting]. */
        const val ARG_REVEAL = "com.kinetica.keyboard.settings.REVEAL_ROW"

        /** One step of the guided setup: [screenKey] of the setup XML, wired as the settings are. */
        fun forSetup(screenKey: String): KeyboardPrefsFragment = KeyboardPrefsFragment().apply {
            arguments = Bundle().apply {
                putInt(ARG_XML, R.xml.setup_prefs)
                putString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT, screenKey)
            }
        }

        private const val TAG = "KineticaPrefs"
        private const val RESET_LETTER_LISTS_KEY = "pref_letter_alternates_reset"
        private const val LETTER_NOTE_KEY = "pref_letter_alternates_note"
        private const val SYMBOL_NOTE_KEY = "pref_symbol_alternates_note"
        private const val SYMBOL_RESET_KEY = "pref_symbol_alternates_reset"
        private const val PREVIEW_KEY = "pref_theme_preview"
        private const val BACKDROP_ROW_KEY = "pref_backdrop_image"
        private const val BACKDROP_ROW_NIGHT_KEY = "pref_backdrop_image_night"
        private const val CUSTOM_TRAIL = "custom"
        private const val BAR_PREVIEW_KEY = "pref_bar_preview"
        private val SIZE_PREVIEW_KEYS = Posture.values().map(SizeGroups::previewKey) + BAR_PREVIEW_KEY

        /** Every posture's sliders: each persists while the thumb moves, so its preview follows. */
        private val SIZE_SLIDERS = Posture.values().flatMap { posture ->
            (Prefs.POSTURE_KEYS - Prefs.LAYOUT_MODE + Prefs.LANDSCAPE_SPLIT_GAP_PCT).map { Prefs.postureKey(it, posture) }
        }.distinct()
        private const val VERSION_KEY = "pref_version"
        private const val CHANGED_SCREEN = "pref_group_changed"

        // A preset's line under its name, a little smaller, so the names scan first.
        private const val FEEL_LINE_SIZE = 0.85f
        private const val CHANGED_NOTE_KEY = "pref_changed_note"
        private const val CHANGED_RESET_ALL_KEY = "pref_changed_reset_all"
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        private const val LANGUAGES_KEY = "pref_group_languages"
        private const val HELP_KEY = "pref_group_learn"
        private const val DICTATION_STATUS_KEY = "pref_dictation_status"
        private const val SPEECH_STATUS_KEY = "pref_speech_status"
        private const val SPEECH_PAGE_KEY = "pref_speech_page"
        private const val SPEECH_ADD_KEY = "pref_speech_add"
        private const val SPEECH_LANGUAGES_GROUP = "pref_speech_languages_group"
        private const val SPEECH_LANGUAGE_ROW = "pref_speech_lang_"
        private const val SPEECH_DETECTOR_KEY = "pref_speech_file_detector"
        private const val SPEECH_LANGUAGE_ID_KEY = "pref_speech_file_language_id"

        /** The voice keyboard's rows on Voice input, set aside while speech input is on. */
        private val VOICE_KEYBOARD_KEYS = listOf(
            "pref_dictation_status", "pref_dictation_keyboard", "pref_dictation_get", "pref_dictation_get_futo",
            "pref_dictation_ime_settings",
        )
        private const val DICTATION_GET_KEY = "pref_dictation_get"
        private const val DICTATION_GET_FUTO_KEY = "pref_dictation_get_futo"
        // Visible enough to find by eye, faint enough not to read as a selection, and long
        // enough to still be fading when the scroll settles.
        private const val FLASH_ALPHA = 90
        private const val FLASH_MS = 900L
    }
}
