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

package com.kinetica.keyboard.keys

import kotlin.math.abs

/**
 * Spacebar slide-to-move-cursor. Under 8dp of travel the touch is a plain space tap; past that
 * it becomes cursor mode, emitting one cursor step per [stepDp] of horizontal movement from a
 * moving anchor.
 *
 * The step size and its granularity are settings. The travel-to-steps arithmetic does not care
 * what a step means: [wordMode] is passed straight to the listener, the only place that needs to
 * know. Defaults are 20dp and characters.
 */
class SpacebarCursorController(
    private val density: Float,
    private val onCursorMove: (direction: Int, byWord: Boolean) -> Unit,
) {
    /**
     * Travel that advances the cursor by one step.
     *
     * Lower is faster. Floored at the enter threshold: a shorter step would fire on the sample
     * that armed cursor mode, so the first movement would jump two.
     */
    var stepDp = DEFAULT_STEP_DP

    /** Whether a step is a word instead of a character, like the backspace slide's. */
    var wordMode = false

    /**
     * A held shift swaps [wordMode] (Prefs.SHIFT_SWAPS_SLIDES). Read at every step, so pressing or
     * lifting shift mid-slide changes the next step: a cursor step has no count to keep.
     */
    var flipped = false

    /**
     * Whether the left [SPACELESS_FRACTION] of the key ends the word without a space.
     *
     * Off by default: it spends a third of the spacebar's tap area.
     */
    var spacelessZone = false

    /**
     * Whether a second space tap inside [DOUBLE_TAP_MS] ends the sentence instead.
     *
     * Off by default: anyone who types a double space on purpose would lose the second one.
     */
    var doubleSpacePeriod = false

    /**
     * Whether a vertical swipe on the spacebar is bound to a shortcut. With one bound, a
     * touch that heads more up or down than sideways never arms the slide, so its drift moves no
     * cursor before the lift fires the shortcut. Without one, any 8dp sideways arms it, as before.
     */
    var verticalSwipeBound = false

    private var lastSpaceAt = 0L
    private var startX = 0f
    private var startY = 0f
    private var anchorX = 0f
    private var cursorMode = false
    private var inSpacelessZone = false

    /** Whether this touch has become a cursor slide, which ends it as a chord trigger. */
    val sliding: Boolean get() = cursorMode

    /**
     * Ends the touch as nothing: a chord used the spacebar as its trigger, so there is no space,
     * no spaceless space and no slide, and the next tap cannot read as a double space.
     */
    fun consume() {
        cursorMode = false
        inSpacelessZone = false
        lastSpaceAt = 0L
    }

    /**
     * [keyLeft] and [keyWidth] are the spacebar's own rect, in the same coordinates as
     * [x]. Zero width means the caller does not know it, and then no touch is ever in the zone,
     * as with an unconfigured controller.
     */
    fun onDown(x: Float, keyLeft: Float = 0f, keyWidth: Float = 0f, y: Float = 0f) {
        startX = x
        startY = y
        anchorX = x
        cursorMode = false
        inSpacelessZone =
            spacelessZone && keyWidth > 0f && x < keyLeft + keyWidth * SPACELESS_FRACTION
    }

    fun onMove(x: Float, y: Float = startY) {
        if (!cursorMode && abs(x - startX) >= ENTER_SLIDE_DP * density &&
            !(verticalSwipeBound && abs(y - startY) > abs(x - startX))
        ) {
            cursorMode = true
            anchorX = x
        }
        if (!cursorMode) return
        val step = effectiveStepDp() * density
        while (x - anchorX >= step) {
            onCursorMove(1, wordMode != flipped)
            anchorX += step
        }
        while (anchorX - x >= step) {
            onCursorMove(-1, wordMode != flipped)
            anchorX -= step
        }

    }

    /**
     * What the lift was.
     *
     * The slide always wins: a touch that starts in the spaceless zone and travels past the enter
     * threshold is a cursor slide, since the zone only refines a tap.
     */
    fun onUp(nowMs: Long = 0L): Lift {
        val lift = when {
            cursorMode -> Lift.SLIDE
            inSpacelessZone -> Lift.SPACELESS
            doubleSpacePeriod && lastSpaceAt != 0L && nowMs - lastSpaceAt <= DOUBLE_TAP_MS ->
                Lift.DOUBLE
            else -> Lift.SPACE
        }
        // Only a plain space opens the window and a double closes it, so three taps are a sentence
        // end and a fresh space, not two sentence ends. A slide or a spaceless tap closes it too:
        // neither wrote the space a period would replace.
        lastSpaceAt = if (lift == Lift.SPACE) nowMs else 0L
        return lift
    }

    /** Outcome of a spacebar touch. */
    enum class Lift { SPACE, SPACELESS, SLIDE, DOUBLE }

    internal fun effectiveStepDp(): Float = stepDp.coerceIn(ENTER_SLIDE_DP, MAX_STEP_DP)

    companion object {
        const val ENTER_SLIDE_DP = 8f

        /**
         * Share of the spacebar, from the left, that is the spaceless zone.
         *
         * 0.30, the figure the feature was requested with. Not swept: the cost is tap area, not
         * accuracy, and only use on a device can price that.
         */
        const val SPACELESS_FRACTION = 0.30f
        const val DEFAULT_STEP_DP = 20f
        const val MAX_STEP_DP = 60f

        /**
         * Window for the second tap of a double space.
         *
         * The same 300 ms ShiftState uses for caps lock, so the two double taps feel alike. A
         * separate constant, since either gesture could be retuned alone.
         */
        const val DOUBLE_TAP_MS = 300L
    }
}
