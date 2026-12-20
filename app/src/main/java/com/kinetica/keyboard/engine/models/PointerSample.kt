package com.kinetica.keyboard.engine.models

data class PointerSample(val x: Float, val y: Float, val timeMs: Long) {
    init {
        require(x.isFinite() && y.isFinite()) { "Contact coordinates must be finite" }
        require(timeMs >= 0) { "Contact time must be non-negative" }
    }
}
