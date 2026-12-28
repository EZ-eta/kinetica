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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The settings screens' view wiring, which no JVM test can inflate, scanned as source like
 * [RowSyncSourceTest]. Read off disk: a fail-first check needs `--rerun-tasks`.
 */
class SettingsWiringSourceTest {

    private fun source(name: String): String {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/settings/$name")
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/settings/$name")
        assumeTrue("$name not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        assertTrue("$signature not found", start >= 0)
        return src.substring(start, src.indexOf("\n    }\n", start))
    }

    @Test
    fun theSearchKeepsItsQueryAndBackReturnsToTheResults() {
        val src = source("SettingsActivity.kt")
        // The magnifier on every screen: nothing hides it by depth or rebuilds the menu, which would
        // collapse a search opened again on the way back.
        assertFalse(src.contains("backStackEntryCount == 0"))
        assertFalse(src.contains("invalidateOptionsMenu()"))
        // The collapse blanks the field: that is no query typed.
        val menu = body(src, "override fun onCreateOptionsMenu(")
        assertTrue(menu.contains("memory.typed(newText, collapsing)"))
        val collapse = menu.substring(menu.indexOf("override fun onMenuItemActionCollapse("))
        assertTrue(collapse.indexOf("collapsing = true") in 0 until collapse.indexOf("hideResults()"))
        assertTrue(menu.contains("view.post { view.setQuery(memory.query, false) }"))
        // A result records where it opened; another activity's result leaves the search open.
        val open = body(src, "private fun openResult(")
        assertTrue(open.indexOf("return") in 0 until open.indexOf("closeSearch()"))
        assertTrue(open.indexOf("memory.opened(searchAt, supportFragmentManager.backStackEntryCount)") > open.indexOf("revealSetting("))
        // Back and Up from the result go back to the results.
        assertTrue(src.contains("onBackPressedDispatcher.addCallback(this, backToResults)"))
        val up = body(src, "override fun onSupportNavigateUp(")
        assertTrue(up.indexOf("backToResults.isEnabled") in 0 until up.indexOf("popBackStack()"))
        assertTrue(body(src, "override fun onSaveInstanceState(").contains("outState.putString(STATE_QUERY, memory.query)"))
        // Every screen searches the whole tree.
        assertTrue(body(source("KeyboardPrefsFragment.kt"), "fun searchEntries(").contains("while (true) root = root.parent ?: break"))
    }

    @Test
    fun learnedWordsOpensWithNoWordAndAnAddReloadsOnce() {
        // The add row lives in the list: hidden at 0 words, there was no way to the first add.
        val src = source("DictionarySettingsActivity.kt")
        assertFalse("Learned words must show at 0 words", src.contains("if (s.personalWords > 0)"))
        assertFalse("an empty list must still open", body(src, "private fun showPersonalWords(").contains("rows.isEmpty()"))
        // Every list writes through WordWrites: one reload per action, the add through LearnedWordAdd.
        val writes = source("WordWrites.kt")
        val add = writes.substringAfter("fun add(").substringBefore("\n\n    ")
        assertTrue("an add writes through LearnedWordAdd", add.contains("LearnedWordAdd.write("))
        val write = body(writes, "private fun write(")
        assertTrue("one reload per action", write.split("bumpGeneration()").size == 2)
    }

    @Test
    fun theEditingPagesSlideIsMovedUpAfterItIsSeeded() {
        // A set saved before the page gets the slide up; one seeded with the slide down has it moved
        // once. In this order, so the move reads what the first seed wrote.
        val apply = body(source("EdgeSwipeDefaults.kt"), "fun applyTo(")
        val seed = apply.indexOf("seed(prefs, Prefs.EDIT_PAGE_SEEDED, EdgeSwipeBindings::withEditPage)")
        val up = apply.indexOf("seed(prefs, Prefs.EDIT_PAGE_UP_SEEDED, EdgeSwipeBindings::withEditPageUp)")
        assertTrue("both seeds must run, the move second", seed >= 0 && up > seed)
    }

    @Test
    fun theHomeScreenHasASearchRowAndOnlyIt() {
        // The toolbar's magnifier went unnoticed; a row that says Search is found. On home only:
        // the index walks the home tree, and a subscreen has no search.
        val create = body(source("KeyboardPrefsFragment.kt"), "override fun onCreatePreferences(")
        assertTrue("the search row must be home only", create.contains("if (rootKey == null && ") && create.contains("addSearchRow()"))
        val row = body(source("KeyboardPrefsFragment.kt"), "private fun addSearchRow()")
        assertTrue("the row must sit above the groups and open the search", row.contains("order = -1") && row.contains("openSearch()"))
        assertTrue("the row must open the toolbar's search", body(source("SettingsActivity.kt"), "fun openSearch()").contains("expandActionView()"))
    }

    @Test
    fun theSetupRowStartsTheStepsOver() {
        // The row's extra and the activity's must be the same string, and only a fresh start reads
        // it: after a rotation the setup stays on its step.
        val xml = PrefsXml.read()
        val name = Regex("""android:key="pref_setup_again"[\s\S]*?<extra android:name="([^"]+)" android:value="true"""").find(xml)?.groupValues?.get(1)
        val main = Files.readAllLines(mainActivity()).joinToString("\n")
        assertTrue("the setup row's extra is missing", name != null)
        assertTrue("MainActivity must read $name", main.contains("const val EXTRA_RESTART = \"$name\""))
        assertTrue("only a fresh start restarts", main.contains("savedInstanceState == null && intent?.getBooleanExtra(EXTRA_RESTART, false) == true"))
    }

    private fun mainActivity(): Path {
        val direct = Paths.get("src/main/java/com/kinetica/keyboard/onboarding/MainActivity.kt")
        return if (Files.exists(direct)) direct else Paths.get("app/src/main/java/com/kinetica/keyboard/onboarding/MainActivity.kt")
    }

    @Test
    fun onlyTheChangedScreenReadsDefaultsThroughTheRecorder() {
        // The recorder keeps no write: set on any other screen, its rows would stop saving.
        val src = source("KeyboardPrefsFragment.kt")
        val sets = Regex("""preferenceManager\.preferenceDataStore\s*=""").findAll(src).count()
        assertTrue("one place sets the data store", sets == 1)
        assertTrue(
            "the recorder is for the changed screen only",
            src.contains("if (rootKey == CHANGED_SCREEN) preferenceManager.preferenceDataStore = defaultsSeen"),
        )
        // Stored values come from the store itself, never from rows inflated with defaults.
        val rows = body(src, "private fun refreshChangedRows()")
        assertTrue(rows.contains("PreferenceManager.getDefaultSharedPreferences(ctx)") && rows.contains("prefs.all"))
    }

    @Test
    fun theTryFieldLearnsNothingAndNeverOpensTheKeyboardByItself() {
        // Practice in settings never reaches the personal words. The root
        // takes the first focus, and the window starts with the keyboard hidden, so opening a
        // screen does not pop the keyboard over it.
        val src = source("SettingsActivity.kt")
        val field = body(src, "private fun screenWithTryField()")
        assertTrue("the field must ask for no learning", field.contains("imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING"))
        assertTrue("the root must take the first focus", field.contains("isFocusableInTouchMode = true") && field.contains("requestFocus()"))
        assertTrue("the field and the container need resource ids", field.contains("id = R.id.settings_try_field") && field.contains("id = R.id.settings_body"))
        assertTrue("the settings key must know the field", field.contains("privateImeOptions = EditorState.TRY_FIELD_OPTION"))
        assertTrue("no screen may go to the window's content root", !src.contains("android.R.id.content"))
        val manifest = Files.readAllLines(manifest()).joinToString("\n")
        val entry = Regex("""<activity\s+android:name="\.settings\.SettingsActivity"[^>]*>""").find(manifest)?.value.orEmpty()
        assertTrue("the window must resize above the keyboard and start without it", entry.contains("adjustResize|stateHidden"))
    }

    private fun manifest(): Path {
        val direct = Paths.get("src/main/AndroidManifest.xml")
        return if (Files.exists(direct)) direct else Paths.get("app/src/main/AndroidManifest.xml")
    }

    @Test
    fun aRevealedRowOpensItsScreenExpanded() {
        // A row under Advanced has no list position until the group is expanded, so a search hit,
        // a tip or the keyboard's link would scroll to nothing and flash nothing.
        val open = body(source("SettingsActivity.kt"), "private fun openScreen(")
        assertTrue("openScreen must pass the row", open.contains("putString(KeyboardPrefsFragment.ARG_REVEAL"))
        val create = body(source("KeyboardPrefsFragment.kt"), "override fun onCreatePreferences(")
        assertTrue(
            "the screen must open expanded for a revealed row",
            create.contains("getString(ARG_REVEAL)") && create.contains("initialExpandedChildrenCount = Int.MAX_VALUE"),
        )
    }

    @Test
    fun theLookGroupsFollowTheSwitchAndHideWhatDoesNotApply() {
        // Theme and look: the night group only with the switch, a reveal opens a look group like an
        // orientation's, and a row that does nothing in the look as set is hidden.
        val src = source("KeyboardPrefsFragment.kt")
        val create = body(src, "override fun onCreatePreferences(")
        assertTrue(create.contains("wireLookGroups()"))
        val groups = body(src, "private fun wireLookGroups(")
        assertTrue(groups.contains("LookGroups.startsOpen(rowsKey, nightShown)"))
        assertTrue(groups.contains("showLookSets(prefs.getBoolean(Prefs.LOOK_SETS"))
        val show = body(src, "private fun showLookSets(")
        assertTrue(show.contains("findPreference<Preference>(LookGroups.NIGHT_HEADER)?.isVisible = on"))
        assertTrue(show.contains("findPreference<PreferenceCategory>(LookGroups.NIGHT_ROWS)?.isVisible = false"))
        assertTrue("the switch must show and hide the night group", body(src, "private fun wireLookSets(").contains("showLookSets(value == true)"))
        assertTrue(body(src, "private fun openGroupOf(").contains("SizeGroups.GROUPS + LookGroups.GROUPS"))
        val preview = body(src, "private fun wireThemePreview(")
        assertTrue(preview.contains("borderRows(value == true, borderOwn?.isChecked == true, styleNow())"))
        assertTrue(preview.contains("borderRows(borders?.isChecked == true, value == true, styleNow())"))
        assertTrue(preview.contains("borderRows(borders?.isChecked == true, borderOwn?.isChecked == true, KeyBorder.Style.of(value as? String))"))
        assertTrue(preview.contains("borderHex?.isVisible = on && own"))
        assertTrue(preview.contains("borderStyle?.isVisible = on"))
        assertTrue(preview.contains("borderHex2?.isVisible = on && style == KeyBorder.Style.GRADIENT"))
        assertTrue(preview.contains("trailHex?.isVisible = value == CUSTOM_TRAIL"))
        // The mode's rows: the exact board under Custom; a palette's row under Published palette,
        // which hides the colour and the brightness it ignores. Run at a change and at open.
        val modeRows = preview.substringAfter("fun modeRows(").substringBefore("\n        }\n")
        assertTrue(modeRows.contains("exact?.isVisible = KeyboardTheme.colourAffects(m)"))
        assertTrue(modeRows.contains("palette?.isVisible = fromPalette"))
        assertTrue(modeRows.contains("colour?.isVisible = !fromPalette"))
        assertTrue(modeRows.contains("brightness?.isVisible = !fromPalette"))
        assertTrue(preview.contains("modeRows(value as? String ?: \"\")"))
        assertTrue(preview.contains("modeRows(mode?.value ?: \"\")"))
        assertTrue(preview.contains("newExact ?: exact?.isChecked ?: config.themeExact"))
        assertTrue(preview.contains(".withSpecialShade(newShade ?: shade?.value ?: config.keySpecialShade).withText(textColor)"))
        assertTrue(preview.contains("textHex?.warning = textColor?.let { TextContrast.low(it, theme.key) }"))
        assertTrue(preview.contains("textHex?.isVisible = value == true"))
        assertTrue(preview.contains("textHex?.isVisible = textOwn?.isChecked == true"))
        assertTrue(preview.contains("borderRows(borders?.isChecked == true, borderOwn?.isChecked == true, styleNow())"))
        assertTrue(preview.contains("trailHex?.isVisible = trail?.value == CUSTOM_TRAIL"))
        val image = body(src, "private fun refreshBackdropRow(")
        assertTrue(image.contains("k(Prefs.BACKDROP_ALPHA))?.isVisible = set"))
        assertTrue(image.contains("k(Prefs.KEY_ALPHA))?.isVisible = set"))
        val entries = body(src, "private fun collectEntries(")
        assertTrue("night rows must not be found while the switch is off", entries.contains("LookGroups.NIGHT_ROWS) && !lookSetsOn()) continue"))
        assertTrue(entries.contains("getString(R.string.pref_look_night_title)"))
    }

    @Test
    fun theCaseButtonWritesALockedCase() {
        // Every learned list carries the button; a tap writes the other spelling, locked, then reloads.
        val src = source("DictionarySettingsActivity.kt")
        assertTrue(src.contains("caseMark = PersonalWordRows::caseMark,"))
        assertTrue(src.contains("writes.setCase(lang, row.word, PersonalWordRows.caseToggle(row)) {"))
        val body = source("WordWrites.kt").substringAfter("fun setCase(").substringBefore("\n\n    ")
        assertTrue(body.contains("setCase(word.lowercase(), lang, display, KineticaConstants.CASE_VOTES_LOCKED)"))
        // The list shows each row as it is written, which needs the list's split first.
        assertTrue(src.contains("split.newWords.map(PersonalWordRows::shown), split.reweighted.map(PersonalWordRows::shown)"))
    }

    @Test
    fun lowercaseTickedLocksTheLowercaseAndKeepsTheCount() {
        // The lowercase stored as the case, locked; the row and its count stay; the keyboard reloads.
        val src = source("DictionarySettingsActivity.kt")
        val body = source("WordWrites.kt").substringAfter("fun lowercase(").substringBefore("\n\n    ")
        assertTrue(body.contains("dao.setCase(w.lowercase(), lang, w.lowercase(), KineticaConstants.CASE_VOTES_LOCKED)"))
        assertTrue(body.contains("write(onDone, "))
        assertFalse(body.contains("dao.delete("))
        assertTrue(src.contains("if (capitalsOnly) writes.lowercase(lang, words, ::refresh) else writes.raise(lang, words, ::refresh)"))
        assertTrue(src.contains("capital = row.display,"))
    }
}
