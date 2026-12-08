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

import com.kinetica.keyboard.engine.TapCalibration
import com.kinetica.keyboard.engine.models.StreamId

/**
 * One orientation's tap calibration as it is kept on the device: the offsets, the board they were
 * fitted on, what the run measured, the live check's counts and whether it still applies. Pure: a
 * string in and out, so the codec runs on the JVM.
 */
class CalibrationRecord(
    val state: State,
    /** When the run ended, ms since the epoch. */
    val madeAt: Long,
    val board: TapCalibration.Board,
    val fit: TapCalibration.Fit,
    val run: Run,
    val tally: TapCalibration.Tally,
    /** The spacebar has said once that the board changed since the run. */
    val boardNoticeShown: Boolean = false,
) {
    /** Applied: the run gained; no gain: the run did not, so never applied; stopped: kept taps lost since. */
    enum class State { APPLIED, NO_GAIN, STOPPED }

    /** The run's own check, pass against pass, and where each thumb landed, kw. */
    class Run(
        val taps: Int,
        val rawHits: Int,
        val fitHits: Int,
        val lost: Int,
        val gained: Int,
        val leftTaps: Int,
        val rightTaps: Int,
        val leftDx: Float,
        val leftDy: Float,
        val rightDx: Float,
        val rightDy: Float,
    )

    fun with(
        state: State = this.state,
        boardNoticeShown: Boolean = this.boardNoticeShown,
    ): CalibrationRecord = CalibrationRecord(state, madeAt, board, fit, run, tally, boardNoticeShown)

    fun encode(): String {
        val sb = StringBuilder(VERSION)
        fun sec(values: List<Any>) {
            sb.append(SEC).append(values.joinToString(","))
        }
        sec(listOf(state.name, madeAt, if (boardNoticeShown) 1 else 0))
        sec(listOf(board.letters, board.keyWidthDp))
        sec(board.present.map { if (it) 1 else 0 })
        sec(board.centersX.toList())
        sec(board.centersY.toList())
        for (s in StreamId.entries) {
            sec((0 until fit.letters).map { fit.dx(s, it) })
            sec((0 until fit.letters).map { fit.dy(s, it) })
        }
        sec(listOf(run.taps, run.rawHits, run.fitHits, run.lost, run.gained, run.leftTaps, run.rightTaps))
        sec(listOf(run.leftDx, run.leftDy, run.rightDx, run.rightDy))
        sec(listOf(tally.olderTaps, tally.olderRaw, tally.olderFit, tally.newerTaps, tally.newerRaw, tally.newerFit))
        return sb.toString()
    }

    companion object {
        private const val VERSION = "tapcal1"
        private const val SEC = "|"

        // The version, the state, the board's shape, present, centres x and y, each thumb's x and y
        // offsets, the run, the thumbs' means, the tally.
        private const val SECTIONS = 13

        /** The record [s] holds, or null for none, another version or a string that does not read whole. */
        fun decode(s: String?): CalibrationRecord? {
            if (s.isNullOrEmpty()) return null
            val parts = s.split(SEC)
            if (parts.size != SECTIONS || parts[0] != VERSION) return null
            return try {
                val head = parts[1].split(",")
                val shape = parts[2].split(",")
                val n = shape[0].toInt()
                val present = ints(parts[3], n).map { it == 1 }.toBooleanArray()
                val board = TapCalibration.Board(n, present, floats(parts[4], n), floats(parts[5], n), shape[1].toFloat())
                val streams = StreamId.entries.size
                val xs = Array(streams) { floats(parts[6 + 2 * it], n) }
                val ys = Array(streams) { floats(parts[7 + 2 * it], n) }
                val r = ints(parts[10], 7)
                val m = floats(parts[11], 4)
                val t = ints(parts[12], 6)
                CalibrationRecord(
                    State.valueOf(head[0]),
                    head[1].toLong(),
                    board,
                    TapCalibration.Fit(xs, ys),
                    Run(r[0], r[1], r[2], r[3], r[4], r[5], r[6], m[0], m[1], m[2], m[3]),
                    TapCalibration.Tally(t[0], t[1], t[2], t[3], t[4], t[5]),
                    head[2] == "1",
                )
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: IndexOutOfBoundsException) {
                null
            }
        }

        private fun floats(s: String, n: Int): FloatArray {
            val f = s.split(",")
            require(f.size == n) { "${f.size} values, not $n" }
            return FloatArray(n) { f[it].toFloat() }
        }

        private fun ints(s: String, n: Int): IntArray {
            val f = s.split(",")
            require(f.size == n) { "${f.size} values, not $n" }
            return IntArray(n) { f[it].toInt() }
        }
    }
}
