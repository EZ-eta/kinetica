package com.kinetica.keyboard.engine

import com.kinetica.keyboard.capture.*
import com.kinetica.keyboard.engine.models.WordCandidate
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class DecodeReportTest {
    private val direct = Executor { it.run() }
    private val sample = SwipeEngineCaptureFixture.capture("the", listOf("t", "h", "e"), segment = 21)
    private val tokens = CaptureReplay.replay(sample).engineTokens

    private class Bar : WordComposer.Callbacks {
        var words = emptyList<WordCandidate>()
        override fun onCandidates(candidates: List<WordCandidate>, tentative: WordCandidate?,
            literal: String, generation: Int, literalScore: Float) {
            words = candidates
        }
    }

    private fun composer(bar: Bar, main: Executor = direct) = WordComposer(
        WordPredictor(TestData.smallDictionary(), BigramTable.EMPTY, sample.layout.toGeometry()),
        direct, main, bar,
    )

    @Test fun observedScoreProductsAndRanksMatchTheUninstrumentedKeyboard() {
        val baseline = Bar()
        val original = composer(baseline)
        tokens.forEach(original::onToken)
        val bar = Bar()
        val live = composer(bar)
        val reports = mutableListOf<DecodeReport>()
        live.inspectionSink = { reports.add(it) }
        tokens.forEach(live::onToken)
        val report = reports.last()
        assertEquals(baseline.words, bar.words)
        assertEquals(listOf(21L, 22L, 23L), report.segmentIds)
        assertEquals("the", report.candidates.first().word)
        assertEquals(bar.words.map { it.score }, report.candidates.map { it.score })
        assertTrue(report.searches.isNotEmpty())
        assertTrue(report.durationsNs.containsKey("active"))
        assertTrue(report.activePassNs.isNotEmpty())
        for (row in report.candidates) {
            assertEquals(row.score, row.frequency * row.geometry * row.bigram * row.personal *
                row.personalPair * row.contact, 1e-6f)
        }
        val slot = CaptureStore(enabled = true)
        slot.publish(sample, CaptureEligibility())
        assertFalse(slot.attach(reports.first()))
        assertTrue(slot.attach(report))
        val frozen = slot.latest!!
        val decoded = CaptureCodec.decode(CaptureCodec.encode(frozen))
        assertEquals(report, decoded.inspection)
        assertTrue(CaptureReplay.replay(decoded).observedMatches)
        assertFalse(CaptureReplay.replay(decoded).fidelity.rankingExact)
        slot.clear()
        assertFalse(slot.attach(report))
        assertNull(slot.latest)
    }

    @Test fun swipesAndOverlappingLiftsStayLinkedToTheRecordedContacts() {
        for (overlap in listOf(false, true)) {
            val capture = SwipeEngineCaptureFixture.capture("the", listOf("the"), segment = 31, overlap = overlap)
            val replay = CaptureReplay.replay(capture)
            val bar = Bar()
            val live = composer(bar)
            val reports = mutableListOf<DecodeReport>()
            live.inspectionSink = { reports.add(it) }
            replay.engineTokens.forEach(live::onToken)
            val report = reports.last()
            val slot = CaptureStore(enabled = true)
            slot.publish(capture, CaptureEligibility())
            assertTrue(slot.attach(report))
            assertEquals(if (overlap) listOf(32L, 31L) else listOf(31L), report.segmentIds)
            assertEquals(bar.words.map { it.word }, report.candidates.map { it.word })
            val spans = mapOf("draw" to 500L)
            slot.attachDurations(report.generation - 1, 31L, spans)
            slot.attachDurations(report.generation, 32L, spans)
            assertFalse("draw" in slot.latest!!.inspection!!.durationsNs)
            slot.attachDurations(report.generation, 31L, spans)
            assertTrue(slot.attach(report.copy(tailJoined = true)))
            assertEquals(500L, slot.latest!!.inspection!!.durationsNs["draw"])
            assertFalse(slot.attach(report))
            assertFalse(slot.attach(report.copy(generation = report.generation - 1)))
            assertTrue(CaptureReplay.replay(CaptureCodec.decode(CaptureCodec.encode(slot.latest!!))).observedMatches)
        }
    }

    @Test fun obsoleteGenerationsNeverReachInspection() {
        val queued = mutableListOf<Runnable>()
        val live = composer(Bar(), Executor { queued.add(it) })
        val reports = mutableListOf<DecodeReport>()
        live.inspectionSink = { reports.add(it) }
        tokens.forEach(live::onToken)
        queued.forEach { it.run() }
        assertEquals(1, reports.size)
        assertEquals(live.currentGeneration, reports.single().generation)
    }
}
