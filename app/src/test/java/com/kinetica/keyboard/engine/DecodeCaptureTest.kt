package com.kinetica.keyboard.engine

import com.kinetica.keyboard.capture.CaptureCodec
import com.kinetica.keyboard.capture.CaptureEligibility
import com.kinetica.keyboard.capture.CaptureLabels
import com.kinetica.keyboard.capture.CaptureRecorder
import com.kinetica.keyboard.capture.CaptureReplay
import com.kinetica.keyboard.capture.CaptureScope
import com.kinetica.keyboard.capture.CaptureStore
import com.kinetica.keyboard.capture.CapturedContext
import com.kinetica.keyboard.capture.CapturedDecoderConfig
import com.kinetica.keyboard.capture.CapturedEnvironment
import com.kinetica.keyboard.capture.CapturedIntegrationReplay
import com.kinetica.keyboard.capture.CapturedLabel
import com.kinetica.keyboard.capture.CapturedLabelSource
import com.kinetica.keyboard.capture.CapturedPointerAction
import com.kinetica.keyboard.capture.CapturedPointerEvent
import com.kinetica.keyboard.capture.CapturedResult
import com.kinetica.keyboard.capture.DecodeCapture
import com.kinetica.keyboard.capture.EnvironmentComponent
import com.kinetica.keyboard.capture.InvalidCaptureException
import com.kinetica.keyboard.capture.ReplayEnvironment
import com.kinetica.keyboard.capture.UnsupportedCaptureVersionException
import com.kinetica.keyboard.engine.models.ContactSegment
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DecodeCaptureTest {
    private val geometry = TestData.qwertyGeometry()

    private fun environment() = CapturedEnvironment(
        languages = listOf("en-US"),
        decoderConfig = CapturedDecoderConfig(tapMaxDispKw = 0.5f, maxPointers = 2),
        integrationReplay = CapturedIntegrationReplay("quadrature-v1", 17L),
        lexiconDigests = mapOf("en-US" to "digest-en"),
        languageModelDigest = "lm-en",
        context = CapturedContext("context-digest"),
        personalizationDigest = "personal-digest",
    )

    private fun liveCapture(scope: CaptureScope = CaptureScope.TRAJECTORY): DecodeCapture {
        val tokens = ArrayList<InputToken>()
        val contacts = ArrayList<ContactSegment>()
        var allUp = 0
        val layout = com.kinetica.keyboard.capture.CapturedLayout.fromGeometry(geometry)
        val recorder = CaptureRecorder("1.1.1-dev", "engine-a", "model-a", scope, layout, environment())
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) { tokens += token }
            override fun onKeyTransition(streamId: StreamId, code: Int) = Unit
            override fun onAllPointersUp() { allUp++ }
            override fun onContactEnded(contact: ContactSegment) { contacts += contact }
        })
        engine.maxPointers = 2
        engine.inputObserver = recorder
        engine.setGeometry(geometry, 50f)
        val qx = geometry.centerX('q' - 'a') * geometry.keyWidthPx
        val qy = geometry.centerY('q' - 'a') * geometry.keyWidthPx
        val wx = geometry.centerX('w' - 'a') * geometry.keyWidthPx
        val wy = geometry.centerY('w' - 'a') * geometry.keyWidthPx
        check(engine.onPointerDown(0, qx, qy, 0L))
        engine.onPointerSample(0, qx + 1f, qy, 5L)
        engine.onPointerUp(0, qx, qy, 10L)
        check(engine.onPointerDown(1, wx, wy, 20L))
        engine.onPointerCancel(1, wx + 2f, wy, 30L)
        check(engine.onPointerDown(2, qx, qy, 40L))
        engine.cancelPointer(2)
        return recorder.snapshot(CapturedResult.fromEngine(tokens, contacts, allUp))
    }

    @Test
    fun recorderCapturesStableLifecycleAndReplayUsesNormalEngine() {
        val capture = liveCapture()
        assertEquals(
            listOf(
                CapturedPointerAction.DOWN,
                CapturedPointerAction.SAMPLE,
                CapturedPointerAction.UP,
                CapturedPointerAction.DOWN,
                CapturedPointerAction.CANCEL,
                CapturedPointerAction.DOWN,
                CapturedPointerAction.DISCARD,
            ),
            capture.events.map { it.action },
        )
        val replay = CaptureReplay.replay(capture)
        assertTrue(replay.observedMatches)
        assertTrue(replay.fidelity.trajectoryExact)
        assertEquals(capture.observed, replay.result)
        assertEquals(3, replay.result.contacts.size)
        assertEquals(1, replay.result.allPointersUpCount)
    }

    @Test
    fun jsonRoundTripPreservesFloatsLongsAndIgnoresAdditiveFields() {
        val capture = liveCapture()
        val encoded = CaptureCodec.encode(capture)
        val decoded = CaptureCodec.decode(encoded)
        assertEquals(capture, decoded)
        assertEquals(encoded, CaptureCodec.encode(decoded))

        val withUnknown = encoded.dropLast(1) + ",\"futureField\":{\"revision\":4}}"
        assertEquals(capture, CaptureCodec.decode(withUnknown))
        assertEquals(capture.events.map { it.timeMs }, CaptureCodec.decode(encoded).events.map { it.timeMs })
    }

    @Test
    fun fixedPrefixSurvivesJsonAndAffectsRankingFidelityWithoutAddingSensorEvidence() {
        val original = liveCapture(CaptureScope.RANKING)
        val capture = original.copy(environment = original.environment.copy(fixedPrefix = "can"))
        val decoded = CaptureCodec.decodeUtf8(CaptureCodec.encodeUtf8(capture))
        assertEquals(capture, decoded)
        assertEquals(original.events, decoded.events)
        assertEquals(original.observed, decoded.observed)
        val environment = ReplayEnvironment.fromCapture(decoded)
        assertTrue(CaptureReplay.replay(decoded, environment).fidelity.rankingExact)
        val changed = CaptureReplay.replay(decoded, environment.copy(fixedPrefix = "car"))
        assertTrue(changed.observedMatches)
        assertFalse(changed.fidelity.rankingExact)
        assertEquals(setOf(EnvironmentComponent.FIXED_PREFIX), changed.fidelity.mismatches)
        for (prefix in listOf("Can", "can'", "cán", "a b", "a".repeat(KineticaConstants.MAX_WORD_LEN + 1))) {
            assertInvalid(original.copy(environment = original.environment.copy(fixedPrefix = prefix)))
        }
        assertEquals("a".repeat(KineticaConstants.MAX_WORD_LEN), CaptureCodec.decode(CaptureCodec.encode(original.copy(
            environment = original.environment.copy(fixedPrefix = "a".repeat(KineticaConstants.MAX_WORD_LEN)))))
            .environment.fixedPrefix)
    }

    @Test
    fun absentAndEmptyPrefixesKeepTheSameCanonicalCaptureBytes() {
        val original = liveCapture()
        val encoded = CaptureCodec.encode(original)
        assertFalse(encoded.contains("\"fixedPrefix\""))
        val explicitEmpty = encoded.replace("\"environment\":{", "\"environment\":{\"fixedPrefix\":\"\",")
        assertTrue(explicitEmpty != encoded)
        val restored = CaptureCodec.decode(explicitEmpty)
        assertEquals(original, restored)
        assertArrayEquals(CaptureCodec.encodeUtf8(original), CaptureCodec.encodeUtf8(restored))
        val continuation = original.copy(environment = original.environment.copy(fixedPrefix = "can"))
        assertTrue(CaptureCodec.encode(continuation).contains("\"fixedPrefix\":\"can\""))
    }

    @Test
    fun savedSearchLimitsSurviveJsonAndAreCheckedDuringReplay() {
        val original = liveCapture(CaptureScope.RANKING)
        val config = original.environment.decoderConfig.copy(maxMotorExpandedStates = 20,
            maxSpellingPaths = 8, maxPhysicalSpellingLength = 5, maxAssignmentsPerPath = 4)
        val capture = original.copy(environment = original.environment.copy(decoderConfig = config))
        val decoded = CaptureCodec.decodeUtf8(CaptureCodec.encodeUtf8(capture))
        assertEquals(config, decoded.environment.decoderConfig)
        assertTrue(CaptureReplay.replay(decoded, ReplayEnvironment.fromCapture(decoded))
            .fidelity.rankingExact)
        val changed = ReplayEnvironment.fromCapture(decoded).copy(decoderConfig =
            config.copy(maxSpellingPaths = 9))
        val mismatch = CaptureReplay.replay(decoded, changed).fidelity
        assertFalse(mismatch.rankingExact)
        assertEquals(setOf(EnvironmentComponent.DECODER_CONFIG), mismatch.mismatches)
        assertInvalid(capture.copy(environment = capture.environment.copy(decoderConfig =
            config.copy(maxMotorExpandedStates = -1))))
        assertInvalid(capture.copy(environment = capture.environment.copy(decoderConfig =
            config.copy(maxSpellingPaths = 0))))
        assertInvalid(capture.copy(environment = capture.environment.copy(decoderConfig =
            config.copy(maxPhysicalSpellingLength = 0))))
        assertInvalid(capture.copy(environment = capture.environment.copy(decoderConfig =
            config.copy(maxAssignmentsPerPath = 0))))
    }

    @Test
    fun newerSchemaIsRejectedBeforeImplementationDecoding() {
        val encoded = CaptureCodec.encode(liveCapture())
        val newer = encoded.replaceFirst("\"version\":1", "\"version\":2")
        var rejected = false
        try {
            CaptureCodec.decode(newer)
        } catch (e: UnsupportedCaptureVersionException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun malformedLifecycleAndTimesAreRejected() {
        val valid = liveCapture()
        val repeatedDown = valid.copy(
            events = listOf(
                CapturedPointerEvent(0L, 0, CapturedPointerAction.DOWN, 0f, 0f),
                CapturedPointerEvent(0L, 0, CapturedPointerAction.DOWN, 0f, 0f),
            ),
        )
        assertInvalid(repeatedDown)

        val backwards = valid.copy(
            events = listOf(
                CapturedPointerEvent(10L, 0, CapturedPointerAction.DOWN, 0f, 0f),
                CapturedPointerEvent(9L, 0, CapturedPointerAction.CANCEL, 0f, 0f),
            ),
        )
        assertInvalid(backwards)

        val discard = valid.events.last()
        assertInvalid(valid.copy(events = valid.events.dropLast(1) + discard.copy(timeMs = discard.timeMs - 1)))

        val cancelInactive = valid.copy(
            events = listOf(CapturedPointerEvent(0L, 0, CapturedPointerAction.CANCEL, 0f, 0f)),
        )
        assertInvalid(cancelInactive)
    }

    @Test
    fun nonFiniteCoordinatesAreRejectedBeforeEncoding() {
        val invalid = liveCapture().copy(
            events = listOf(CapturedPointerEvent(0L, 0, CapturedPointerAction.DOWN, Float.NaN, 0f)),
        )
        assertInvalid(invalid)
    }

    @Test
    fun rankingFidelityRequiresScopeAndEveryRelevantEnvironmentComponent() {
        val capture = liveCapture(CaptureScope.RANKING)
        val exact = CaptureReplay.replay(capture, ReplayEnvironment.fromCapture(capture))
        assertTrue(exact.fidelity.rankingExact)
        assertTrue(exact.fidelity.mismatches.isEmpty())

        val changed = ReplayEnvironment.fromCapture(capture).copy(modelRevision = "model-b")
        val mismatch = CaptureReplay.replay(capture, changed)
        assertFalse(mismatch.fidelity.rankingExact)
        assertTrue(EnvironmentComponent.MODEL_REVISION in mismatch.fidelity.mismatches)

        val trajectory = liveCapture(CaptureScope.TRAJECTORY)
        val trajectoryReplay = CaptureReplay.replay(trajectory, ReplayEnvironment.fromCapture(trajectory))
        assertFalse(trajectoryReplay.fidelity.rankingExact)
    }

    @Test
    fun committedV1GoldenFixtureDecodesAndReencodes() {
        val stream = javaClass.classLoader!!.getResourceAsStream("captures/kinetica-decode-capture-v1.json")!!
        val bytes = stream.use { it.readBytes() }
        val capture = CaptureCodec.decodeUtf8(bytes)
        assertEquals(1, capture.version)
        assertEquals("kinetica-decode-capture", capture.format)
        assertEquals("", capture.environment.fixedPrefix)
        assertEquals(Int.MAX_VALUE, capture.environment.decoderConfig.maxSpellingPaths)
        assertEquals(Int.MAX_VALUE, capture.environment.decoderConfig.maxMotorExpandedStates)
        assertEquals(Int.MAX_VALUE, capture.environment.decoderConfig.maxPhysicalSpellingLength)
        assertEquals(capture, CaptureCodec.decode(CaptureCodec.encode(capture)))
    }

    @Test
    fun storeOnlyKeepsEligibleDefaultScopeAndRequiresExplicitRankingExport() {
        val slot = CaptureStore(enabled = true)
        val trajectory = liveCapture(CaptureScope.TRAJECTORY)
        assertTrue(slot.publish(trajectory, CaptureEligibility()))
        assertEquals(trajectory, slot.latest)

        val ranking = liveCapture(CaptureScope.RANKING)
        assertFalse(slot.publish(ranking, CaptureEligibility()))
        assertEquals(null, slot.latest)
        assertFalse(slot.publish(ranking, CaptureEligibility(passwordLike = true), rankingExportExplicit = true))
        assertEquals(null, slot.latest)
        assertTrue(slot.publish(ranking, CaptureEligibility(), rankingExportExplicit = true))
        assertEquals(ranking, slot.latest)
    }

    @Test
    fun userConfirmedLabelIsOptionalAndDoesNotChangeReplay() {
        val raw = liveCapture()
        assertEquals(null, raw.label)
        val labeled = CaptureLabels.withIntendedWord(raw, "  naïve’s  ")
        assertEquals(CapturedLabel("naïve’s", CapturedLabelSource.USER_CONFIRMED), labeled.label)
        assertEquals(null, raw.label)
        assertEquals(labeled, CaptureCodec.decodeUtf8(CaptureCodec.encodeUtf8(labeled)))
        assertTrue(CaptureReplay.replay(labeled).observedMatches)

        for (invalid in listOf("", "two words", "x\u0000y", "\ud800", "a".repeat(65))) {
            var rejected = false
            try { CaptureLabels.withIntendedWord(raw, invalid) }
            catch (_: InvalidCaptureException) { rejected = true }
            assertTrue("invalid label accepted: ${invalid.length} chars", rejected)
        }
    }

    @Test
    fun exportHandoffFreezesChosenWordButSecureClearInvalidatesIt() {
        val slot = CaptureStore(enabled = true)
        val first = liveCapture()
        val later = first.copy(appVersion = "newer-edit")
        assertTrue(slot.publish(first, CaptureEligibility()))
        assertTrue(slot.beginExport())
        assertTrue(slot.publish(later, CaptureEligibility())) // Label entry or picker filename.
        assertTrue(slot.labelIntendedWord("hello"))
        assertEquals(first.copy(label = CapturedLabel("hello")), slot.finishExport())
        assertEquals(later, slot.latest)
        assertEquals(null, slot.finishExport())

        assertTrue(slot.beginExport())
        slot.clear() // Password/no-learning field entered while the picker was open.
        assertFalse(slot.labelIntendedWord("secret"))
        assertEquals(null, slot.finishExport())
    }

    @Test
    fun disablingInspectionDropsBothTheLastGestureAndThePendingExport() {
        val store = CaptureStore()
        val capture = liveCapture()
        assertFalse(store.publish(capture, CaptureEligibility()))
        store.enabled = true
        assertTrue(store.publish(capture, CaptureEligibility()))
        assertTrue(store.beginExport())
        store.enabled = false
        assertEquals(null, store.latest)
        assertEquals(null, store.finishExport())
        assertFalse(store.publish(capture, CaptureEligibility()))
    }

    private fun assertInvalid(capture: DecodeCapture) {
        var rejected = false
        try {
            CaptureCodec.encode(capture)
        } catch (e: InvalidCaptureException) {
            rejected = true
        }
        assertTrue("invalid capture was accepted", rejected)
    }
    @Test fun captureLayoutPreservesItsNativeAlphabet() {
        val alphabet = Alphabet.ARABIC
        val code = alphabet.letterCount - 1
        val geometry = KeyboardGeometry.fromPx(1f, .5f,
            listOf(floatArrayOf(0f, 0f, 1f, 1f)), intArrayOf(code), alphabet)
        val restored = com.kinetica.keyboard.capture.CapturedLayout.fromGeometry(geometry).toGeometry()
        assertSame(alphabet, restored.alphabet)
        assertEquals(code, restored.keyAt(.5f, .5f))
        assertEquals(1L shl code, restored.physicalKeyMask)
    }

}
