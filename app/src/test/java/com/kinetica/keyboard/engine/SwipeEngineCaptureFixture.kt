package com.kinetica.keyboard.engine

import com.kinetica.keyboard.capture.*
import com.kinetica.keyboard.engine.models.ContactSegment
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import org.junit.Assert.assertTrue

internal object SwipeEngineCaptureFixture {
    private val geometry = TestData.qwertyGeometry()

    fun capture(label: String, parts: List<String> = listOf("ab"),
        origin: Long = 100, pointer: Int = 0, segment: Long = 0,
        overlap: Boolean = false, extraSamples: Int = 0, dxKw: Float = 0f): DecodeCapture {
        val tokens = ArrayList<InputToken>()
        val contacts = ArrayList<ContactSegment>()
        var allUp = 0
        val recorder = CaptureRecorder("test", "engine", "model", CaptureScope.TRAJECTORY,
            CapturedLayout.fromGeometry(geometry), CapturedEnvironment(
                decoderConfig = CapturedDecoderConfig(tapMaxDispKw = .5f, maxPointers = 2,
                    firstSegmentId = segment), integrationReplay = CapturedIntegrationReplay("test")))
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) { tokens += token }
            override fun onKeyTransition(streamId: StreamId, code: Int) = Unit
            override fun onAllPointersUp() { allUp++ }
            override fun onContactEnded(contact: ContactSegment) { contacts += contact }
        })
        engine.maxPointers = 2
        engine.inputObserver = recorder
        engine.setGeometry(geometry, 50f)
        engine.setFirstSegmentIdForReplay(segment)
        fun x(letter: Char) = geometry.centerX(letter - 'a') + dxKw
        fun y(letter: Char) = geometry.centerY(letter - 'a')
        for ((index, part) in parts.withIndex()) {
            val start = origin + index * 300L
            val id = pointer + index % 2
            assertTrue(engine.onPointerDownKw(id, x(part.first()), y(part.first()), start))
            for (sample in 1..extraSamples)
                engine.onPointerSampleKw(id, x(part.first()), y(part.first()), start + sample)
            val base = start + extraSamples
            if (overlap && index == 0) {
                require(parts.size == 1 && part.length >= 2)
                assertTrue(engine.onPointerDownKw(id + 1, x('c'), y('c'), base + 20))
            }
            for (letter in 1 until part.length)
                engine.onPointerMoveKw(id, x(part[letter]), y(part[letter]), base + letter * 40L)
            if (overlap && index == 0) engine.onPointerUpKw(id + 1, x('c'), y('c'), base + part.length * 40L + 10)
            engine.onPointerUpKw(id, x(part.last()), y(part.last()), base + part.length * 40L + 20)
        }
        val recorded = recorder.snapshot(CapturedResult.fromEngine(tokens, contacts, allUp))
        return CaptureCodec.decodeUtf8(CaptureCodec.encodeUtf8(CaptureLabels.withIntendedWord(recorded, label)))
    }

}
