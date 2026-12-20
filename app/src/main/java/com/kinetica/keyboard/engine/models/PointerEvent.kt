package com.kinetica.keyboard.engine.models

/** Events accepted at the normalized gesture input boundary, in call order. */
data class PointerEvent(
    val action: PointerAction,
    val pointerId: Int,
    val xKw: Float,
    val yKw: Float,
    val timeMs: Long,
) {
    init {
        require(pointerId in 0 until 64)
        require(xKw.isFinite() && yKw.isFinite())
        require(timeMs >= 0L)
    }
}

enum class PointerAction {
    DOWN, MOVE, UP, CANCEL,
    /** A real platform sample that does not update the tap/swipe classifier. */
    SAMPLE,
    /** UI disposal. Coordinates/time repeat the last observation, with no new sample. */
    DISCARD,
}
