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

package com.kinetica.keyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The calibration's Android half: where the keyboard sets the engine's fit and where the run in
 * the calibration field takes its taps. Read off the source: none of it has JVM reach.
 */
class TapCalibrationSourceTest {

    private val ime by lazy { ImeSources.declaring("class KineticaIME :").text }
    private val calibrator by lazy { ImeSources.declaring("internal class TapCalibrator(").text }

    @Test
    fun theFitIsSetForEveryBoardFieldAndSwitchChange() {
        val geometry = ime.substringAfter("override fun onGeometryChanged(geometry: KeyboardGeometry) {").substringBefore("}")
        assertTrue(geometry, geometry.contains("tapCalibrator.apply(\"board\")"))
        val start = ime.substringAfter("override fun onStartInput(").substringBefore("override fun onStartInputView(")
        assertTrue(start.contains("tapCalibrator.onStart()"))
        assertTrue(start.indexOf("editorState = EditorState.from(") < start.indexOf("tapCalibrator.onStart()"))
        assertTrue(ime.contains("if (config.tapCalibration != previous.tapCalibration) tapCalibrator.apply(\"switch\")"))
    }

    @Test
    fun theCalibrationFieldReadsTapsRawAndAFitAppliesOnlyOnItsBoard() {
        val apply = calibrator.substringAfter("fun apply(src: String) {").substringBefore("fun onStart()")
        val order = listOf("\"field\"", "\"off\"", "\"none\"", "record.state != CalibrationRecord.State.APPLIED", "!record.board.matches(g, keyWidthDp(g))", "else -> \"on\"")
        val at = order.map { apply.indexOf(it) }
        assertTrue("$at", at.all { it >= 0 } && at == at.sorted())
        assertTrue(apply.contains("ime.engine.calibration = if (why == \"on\") record?.fit else null"))
    }

    @Test
    fun theRunTakesEveryGestureInItsFieldAndEndsAWordAtTheSpace() {
        val token = ime.substringAfter("override fun onTokenFinalized(token: InputToken) {").substringBefore("val comp = composer")
        val run = token.indexOf("if (editorState.calibrationWord != null) tapCalibrator.runToken(token)")
        // Before peck mode returns: a tapper in peck mode calibrates too.
        assertTrue(run > 0 && run < token.indexOf("if (config.peckMode || editorState.raw)"))
        val space = ime.substringAfter("KeyType.SPACE -> {").substringBefore("KeyType.BACKSPACE")
        assertTrue(space.indexOf("tapCalibrator.runWordEnd()") in 0 until space.indexOf("onSpace()"))
        val back = ime.substringAfter("KeyType.BACKSPACE -> {").substringBefore("KeyType.ENTER")
        // Through the helper every delete path shares (CalibrationDeleteSourceTest).
        assertTrue(back.indexOf("calibrationDelete()") in 0 until back.indexOf("backspace.onKey(tap = true)"))
        // The screen hears of a word after the key is done with.
        val end = calibrator.substringAfter("fun runWordEnd() {").substringBefore("private fun finish(")
        assertTrue(end.contains("ime.mainHandler.post { listener.onOutcome(outcome) }"))
    }

    @Test
    fun keptWordsReachTheCheckAndALossStopsThatOrientationAlone() {
        val commit = ImeSources.declaring("internal class CommitPath(").text
        val internal = commit.substringAfter("private fun commitWordInternal(").substringBefore("private fun learnOne(")
        val snap = internal.indexOf("ime.composer?.tokensSnapshot()")
        assertTrue(snap in 0 until internal.indexOf("ime.composer?.commitWord("))
        assertTrue(internal.indexOf("ime.tapCalibrator.committed(spelled, tapped, lesson != null)") > internal.indexOf("lesson = learnOne(last"))
        // A pick is read against the word picked, before the unlearn would drop it.
        val pick = commit.substringAfter("fun onCorrectionPicked(").substringBefore("fun clearTypingSpeed")
        assertTrue(pick.indexOf("ime.tapCalibrator.retarget(ime.lexical(current), spelled)") in 0 until pick.indexOf("ime.learner.unlearnWord(current)"))
        val learner = ImeSources.declaring("internal class Learner(").text
        assertTrue(learner.substringAfter("fun takeBack(lesson: CommitLesson) {").substringBefore("DecodeTrace").contains("unlearned?.invoke(lesson.word)"))
        assertTrue(learner.substringAfter("fun unlearnWord(word: String, filed: String? = null) {").substringBefore("val w = ").contains("unlearned?.invoke(lexicalForm(word, config().apostropheStrokes))"))
        assertTrue(ime.contains("learner.unlearned = tapCalibrator::unlearned"))
        // Only the engine's taps are noted: accent taps and reload anchors reach the composer elsewhere.
        val tap = ime.substringAfter("override fun onTokenFinalized(token: InputToken) {").substringAfter("val comp = composer")
            .substringBefore("is SwipeToken -> {")
        assertTrue(tap.indexOf("tapCalibrator.noteTap(token)") in 0 until tap.indexOf("comp?.onToken(token)"))
        val start = calibrator.substringAfter("fun onStart() {").substringBefore("fun noteTap(")
        assertTrue(start.indexOf("watch.end()?.let { keep(it) }") in 0 until start.indexOf("apply(\"start\")"))
        val keep = calibrator.substringAfter("private fun keep(").substringBefore("fun runToken(")
        assertTrue(keep.indexOf("if (!t.netLoss) return") in 0 until keep.indexOf("record.with(state = CalibrationRecord.State.STOPPED)"))
        assertTrue(keep.contains("if (store.peek(posture)?.madeAt != record.madeAt) return"))
        assertFalse(keep.contains("Prefs.TAP_CALIBRATION"))
    }

    /** A record per posture: a foldable's two screens each keep their own way up. */
    @Test
    fun theFitIsReadAndKeptByTheScreenInHand() {
        val calibrator = ImeSources.declaring("internal class TapCalibrator(").text
        assertTrue(calibrator.contains("fun posture(): Posture = ScreenOrientation.posture(ime.resources.configuration)"))
        val apply = calibrator.substringAfter("fun apply(src: String) {").substringBefore("fun onStart(")
        assertTrue(apply.contains("val posture = posture()") && apply.contains("store.load(posture, landscape())"))
        assertTrue(apply.contains("inUsePosture = posture"))
        val finish = calibrator.substringAfter("private fun finish(").substringBefore("companion object")
        assertTrue(finish.contains("val posture = posture()") && finish.contains("store.save(posture, record)"))
        assertFalse(Regex("""store\.(load|save|peek)\(landscape""").containsMatchIn(calibrator))
    }
}
