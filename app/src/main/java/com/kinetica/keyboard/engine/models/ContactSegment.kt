package com.kinetica.keyboard.engine.models

import java.util.Collections

@JvmInline
value class SegmentId(val value: Long)

/** Routing metadata, not an anatomical hand. */
@JvmInline
value class LaneId(val value: Int)

enum class ContactEnd { UP, CANCEL, DISCARDED }

/** Detached raw contact in key-width units; null [end] denotes an active contact. */
class ContactSegment(
    val id: SegmentId,
    val pointerId: Int,
    val observedLane: LaneId?,
    samples: List<PointerSample>,
    val end: ContactEnd? = ContactEnd.UP,
) {
    val samples: List<PointerSample> = Collections.unmodifiableList(ArrayList(samples))

    init {
        require(pointerId >= 0) { "Pointer id must be non-negative" }
        require(this.samples.isNotEmpty()) { "A contact needs a DOWN sample" }
        for (i in 1 until this.samples.size) {
            require(this.samples[i].timeMs >= this.samples[i - 1].timeMs) {
                "Contact timestamps must be non-decreasing"
            }
        }
    }
}
