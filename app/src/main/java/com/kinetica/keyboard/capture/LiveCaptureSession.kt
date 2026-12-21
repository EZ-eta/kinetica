package com.kinetica.keyboard.capture

import com.kinetica.keyboard.engine.GestureEngine
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.models.ContactEnd
import com.kinetica.keyboard.engine.models.ContactSegment
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.PointerAction
import com.kinetica.keyboard.engine.models.PointerEvent

/**
 * Records one eligible word's normalized input on the IME thread. Nothing is
 * written to disk; the last complete snapshot is handed to [store] only after
 * every contact has ended. Re-layout and field changes discard partial input.
 */
internal class LiveCaptureSession(
    private val appVersion: String,
    private val engineBuildId: String,
    val store: CaptureStore,
) : GestureEngine.InputObserver {
    val recording: Boolean get() = store.enabled && eligibility.mayRetain
    private var eligibility = CaptureEligibility(secureEditor = true)
    private var geometry: KeyboardGeometry? = null
    private var tapMaxDispKw = 0f
    private var maxPointers = 2
    private val active = HashSet<Int>()
    private var ignoreUntilAllUp = false
    private var awaitingAllUp = false
    private var resetAfterAllUp = false
    private var interruptedWord = false
    private var recorder: CaptureRecorder? = null
    private val tokens = ArrayList<InputToken>()
    private val contacts = ArrayList<ContactSegment>()
    private var allUp = 0

    fun startField(value: CaptureEligibility) {
        resetWord()
        ignoreUntilAllUp = active.isNotEmpty()
        eligibility = value
        if (value.mustClear) store.clear()
    }

    /** Leaving the editor keeps its last finished capture for the inspector. */
    fun endField() {
        resetWord()
        ignoreUntilAllUp = active.isNotEmpty()
        eligibility = CaptureEligibility(secureEditor = true)
    }

    fun onGeometryChanged(value: KeyboardGeometry, tapDispKw: Float, pointerLimit: Int) {
        require(tapDispKw.isFinite() && tapDispKw >= 0f && pointerLimit in 1..2)
        if (resetAfterAllUp) resetWord() else {
            interruptedWord = interruptedWord || recorder != null
            resetRecording()
        }
        ignoreUntilAllUp = active.isNotEmpty()
        geometry = value
        tapMaxDispKw = tapDispKw
        maxPointers = pointerLimit
    }

    override fun onInput(event: PointerEvent) {
        when (event.action) {
            PointerAction.DOWN -> active.add(event.pointerId)
            PointerAction.UP, PointerAction.CANCEL, PointerAction.DISCARD -> active.remove(event.pointerId)
            else -> Unit
        }
        if (ignoreUntilAllUp) {
            if (active.isEmpty()) ignoreUntilAllUp = false
            return
        }
        if (!recording || interruptedWord) return
        if (event.action == PointerAction.DOWN && recorder == null) {
            val g = geometry ?: return
            store.discardInProgress = ::discardPartialWord
            recorder = CaptureRecorder(appVersion, engineBuildId, "gesture-engine-v1",
                CaptureScope.TRAJECTORY, CapturedLayout.fromGeometry(g),
                CapturedEnvironment(
                    decoderConfig = CapturedDecoderConfig(
                        tapMaxDispKw = tapMaxDispKw, maxPointers = maxPointers),
                    integrationReplay = CapturedIntegrationReplay("trajectory-only"),
                ))
        }
        val current = recorder ?: return
        if (current.eventCount >= MAX_EVENTS) {
            discardPartialWord()
            return
        }
        current.onInput(event)
        if (event.action == PointerAction.UP && active.isEmpty()) awaitingAllUp = true
    }

    fun onTokenFinalized(token: InputToken) {
        if (recorder != null) tokens.add(token)
    }

    fun onContactEnded(contact: ContactSegment) {
        if (recorder == null) return
        contacts.add(contact)
        // GestureEngine does not emit onAllPointersUp for CANCEL or DISCARD.
        if (contact.end != ContactEnd.UP && active.isEmpty()) {
            publish()
        }
    }

    fun onAllPointersUp() {
        if (recorder == null || !awaitingAllUp) return
        awaitingAllUp = false
        allUp++
        val committed = resetAfterAllUp
        publish()
        if (committed) resetWord()
    }

    /** Called on commit or abandonment; never combines the next word's events. */
    fun finishWord() {
        // A commit can run inside onTokenFinalized, just before onAllPointersUp.
        if (awaitingAllUp) {
            resetAfterAllUp = true
        } else {
            resetWord()
            ignoreUntilAllUp = active.isNotEmpty()
        }
    }

    private fun publish() {
        val current = recorder ?: return
        try {
            store.publish(current.snapshot(CapturedResult.fromEngine(tokens, contacts, allUp)), eligibility)
        } catch (_: InvalidCaptureException) {
            // An inconsistent device event sequence must not interrupt typing.
            discardPartialWord()
        }
    }

    private fun resetWord() {
        resetRecording()
        interruptedWord = false
    }

    private fun discardPartialWord() {
        resetRecording()
        interruptedWord = true
        ignoreUntilAllUp = active.isNotEmpty()
    }

    private fun resetRecording() {
        store.discardInProgress = null
        recorder = null
        tokens.clear()
        contacts.clear()
        allUp = 0
        awaitingAllUp = false
        resetAfterAllUp = false
    }

    private companion object { const val MAX_EVENTS = 8192 }
}
