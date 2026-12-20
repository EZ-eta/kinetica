package com.kinetica.keyboard.capture

import com.kinetica.keyboard.engine.DecodeReport

/** Editor properties that decide whether a capture may be held for explicit export. */
internal data class CaptureEligibility(
    val secureEditor: Boolean = false,
    val passwordLike: Boolean = false,
    val noPersonalizedLearning: Boolean = false,
    val ownAppUi: Boolean = false,
) {
    val mustClear: Boolean
        get() = secureEditor || passwordLike || noPersonalizedLearning
    val mayRetain: Boolean
        get() = !mustClear && !ownAppUi
}

/** Main-thread state shared by the keyboard and DEV inspector. */
internal class CaptureStore(enabled: Boolean = false) {
    var enabled = enabled
        set(value) {
            field = value
            if (!value) clear()
        }

    // An unfinished word can still publish after the inspector clears the last snapshot.
    var discardInProgress: (() -> Unit)? = null
    var latest: DecodeCapture? = null
        private set
    private var pending: DecodeCapture? = null

    fun publish(
        capture: DecodeCapture,
        eligibility: CaptureEligibility,
        rankingExportExplicit: Boolean = false,
    ): Boolean {
        if (!enabled || !eligibility.mayRetain ||
            (capture.scope == CaptureScope.RANKING && !rankingExportExplicit)
        ) {
            clear()
            return false
        }
        latest = CaptureValidator.validate(capture)
        return true
    }

    /** A late result must never describe a subsequent gesture, even after pointer reuse. */
    fun attach(report: DecodeReport): Boolean {
        val capture = latest ?: return false
        val ids = capture.observed.liftedSegmentIds()
        if (ids.isEmpty() || ids != report.segmentIds) return false
        val previous = capture.inspection
        if (previous != null && (previous.generation > report.generation ||
            previous.generation == report.generation && previous.tailJoined && !report.tailJoined)) return false
        latest = capture.copy(inspection = report)
        return true
    }

    /** Keep this gesture selected while the label dialog or document picker is open. */
    fun beginExport(): Boolean {
        pending = latest
        return pending != null
    }

    fun labelIntendedWord(input: String): Boolean {
        val capture = pending ?: return false
        pending = CaptureLabels.withIntendedWord(capture, input)
        return true
    }

    fun finishExport(): DecodeCapture? = pending.also { pending = null }

    fun cancelPending() {
        pending = null
    }

    fun clear() {
        discardInProgress?.invoke()
        latest = null
        pending = null
    }
}
