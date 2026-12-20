package com.kinetica.keyboard.engine

import com.kinetica.keyboard.capture.CaptureCodec
import com.kinetica.keyboard.capture.CaptureEligibility
import com.kinetica.keyboard.capture.CaptureReplay
import com.kinetica.keyboard.capture.CaptureScope
import com.kinetica.keyboard.capture.CaptureStore
import com.kinetica.keyboard.capture.LiveCaptureSession
import com.kinetica.keyboard.engine.models.ContactEnd
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.StreamId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCaptureSessionTest {
    private val g = TestData.qwertyGeometry()

    private fun fixture(commitAt: Int = Int.MAX_VALUE,
        relayoutAt: Int = Int.MAX_VALUE):
        Triple<GestureEngine, LiveCaptureSession, CaptureStore> {
        val slot = CaptureStore(enabled = true)
        val session = LiveCaptureSession("1.1.1-dev", "test-build", slot)
        var count = 0
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) {
                session.onTokenFinalized(token)
                count++
                if (count == commitAt) session.finishWord()
                if (count == relayoutAt) session.onGeometryChanged(g, .5f, 2)
            }
            override fun onContactEnded(contact: com.kinetica.keyboard.engine.models.ContactSegment) {
                session.onContactEnded(contact)
            }
            override fun onKeyTransition(streamId: StreamId, code: Int) = Unit
            override fun onAllPointersUp() = session.onAllPointersUp()
        })
        engine.maxPointers = 2
        engine.inputObserver = session
        engine.setGeometry(g, 50f)
        session.onGeometryChanged(g, 0.5f, 2)
        session.startField(CaptureEligibility())
        return Triple(engine, session, slot)
    }

    private fun tap(engine: GestureEngine, key: Char, pointer: Int, start: Long) {
        val x = g.centerX(key - 'a') * g.keyWidthPx
        val y = g.centerY(key - 'a') * g.keyWidthPx
        assertTrue(engine.onPointerDown(pointer, x, y, start))
        engine.onPointerSample(pointer, x, y, start + 5)
        engine.onPointerUp(pointer, x, y, start + 10)
    }

    @Test fun finishedWordExportsExactTwoTapReplayWithoutRankingContext() {
        val (engine, _, slot) = fixture(commitAt = 2)
        tap(engine, 'q', 1, 100)
        tap(engine, 'w', 2, 120)
        val capture = checkNotNull(slot.latest)
        assertEquals(CaptureScope.TRAJECTORY, capture.scope)
        assertEquals(2, capture.observed.tokens.size)
        assertEquals(2, capture.observed.allPointersUpCount)
        assertTrue(capture.environment.languages.isEmpty())
        assertTrue(capture.environment.lexiconDigests.isEmpty())
        assertTrue(CaptureReplay.replay(CaptureCodec.decode(CaptureCodec.encode(capture))).observedMatches)
        tap(engine, 'e', 3, 140)
        assertEquals(1, slot.latest?.observed?.tokens?.size)
        assertEquals(140L, slot.latest?.events?.first()?.timeMs)
    }

    @Test fun secureOrNoLearningFieldErasesCaptureAndNeverRecordsItsTouch() {
        val (engine, session, slot) = fixture()
        tap(engine, 'q', 1, 100)
        assertTrue(slot.latest != null)
        session.endField() // Settings may export the finished eligible word.
        assertTrue(slot.latest != null)
        val completed = slot.latest
        session.startField(CaptureEligibility(ownAppUi = true))
        tap(engine, 'w', 2, 120) // Typing the export label does not replace it.
        assertEquals(completed, slot.latest)
        session.startField(CaptureEligibility(noPersonalizedLearning = true))
        assertNull(slot.latest)
        tap(engine, 'w', 2, 135)
        assertNull(slot.latest)
        session.startField(CaptureEligibility())
        tap(engine, 'e', 3, 150)
        assertEquals(150L, slot.latest?.events?.first()?.timeMs)
        session.startField(CaptureEligibility(passwordLike = true))
        assertNull(slot.latest)
    }

    @Test fun geometryChangeAndCancelledContactNeverMixIncompatibleWords() {
        val (engine, session, slot) = fixture()
        tap(engine, 'q', 1, 100)
        val first = checkNotNull(slot.latest)
        session.onGeometryChanged(g, 0.5f, 2)
        tap(engine, 'e', 3, 110)
        assertEquals(first, slot.latest)
        session.finishWord()
        val x = g.centerX('w' - 'a') * g.keyWidthPx
        val y = g.centerY('w' - 'a') * g.keyWidthPx
        assertTrue(engine.onPointerDown(2, x, y, 120))
        engine.onPointerCancel(2, x, y, 130)
        val capture = checkNotNull(slot.latest)
        assertEquals(120L, capture.events.first().timeMs)
        assertEquals(ContactEnd.CANCEL.name.lowercase(), capture.observed.contacts.single().end.name.lowercase())
        assertTrue(CaptureReplay.replay(capture).observedMatches)
        session.startField(CaptureEligibility(secureEditor = true))
        assertNull(slot.latest)
        assertTrue(first.events.first().timeMs == 100L)
    }

    @Test fun abandoningWhileContactIsActiveDiscardsPartialWord() {
        val (engine, session, slot) = fixture()
        tap(engine, 'q', 1, 100)
        val saved = checkNotNull(slot.latest)
        val x = g.centerX('w' - 'a') * g.keyWidthPx
        val y = g.centerY('w' - 'a') * g.keyWidthPx
        assertTrue(engine.onPointerDown(2, x, y, 120))
        session.finishWord()
        engine.onPointerUp(2, x, y, 130)
        assertEquals(saved, slot.latest)
        tap(engine, 'e', 3, 140)
        assertEquals(140L, slot.latest?.events?.first()?.timeMs)
    }

    @Test fun layoutChangesCannotRestartAPartialWord() {
        val (engine, session, slot) = fixture()
        tap(engine, 'q', 1, 100)
        val saved = checkNotNull(slot.latest)
        session.onGeometryChanged(g, .6f, 2)
        tap(engine, 'w', 2, 120)
        assertEquals(saved, slot.latest)
        session.onGeometryChanged(g, .5f, 2)
        tap(engine, 'e', 3, 140)
        assertEquals(saved, slot.latest)
        session.finishWord()
        tap(engine, 'r', 4, 160)
        assertEquals(160L, slot.latest?.events?.first()?.timeMs)
    }

    @Test fun eventLimitDiscardsTheWholeWordUntilItsBoundary() {
        val (engine, session, slot) = fixture()
        tap(engine, 'q', 1, 100)
        val saved = checkNotNull(slot.latest)
        val x = g.centerX('w' - 'a')
        val y = g.centerY('w' - 'a')
        assertTrue(engine.onPointerDownKw(2, x, y, 120))
        repeat(8200) { engine.onPointerSampleKw(2, x, y, 121L + it) }
        engine.onPointerUpKw(2, x, y, 8400)
        tap(engine, 'e', 3, 8500)
        assertEquals(saved, slot.latest)
        session.finishWord()
        tap(engine, 'r', 4, 8600)
        assertEquals(8600L, slot.latest?.events?.first()?.timeMs)
        assertTrue(CaptureReplay.replay(checkNotNull(slot.latest)).observedMatches)
    }

    @Test fun relayoutDuringDeferredCommitStillStartsANewWord() {
        val (engine, _, slot) = fixture(commitAt = 1, relayoutAt = 1)
        tap(engine, 'q', 1, 100)
        assertNull(slot.latest)
        tap(engine, 'w', 2, 120)
        val capture = checkNotNull(slot.latest)
        assertEquals(120L, capture.events.first().timeMs)
        assertEquals(1, capture.observed.tokens.size)
        assertTrue(CaptureReplay.replay(capture).observedMatches)
    }

    @Test fun invalidPublicationDuringDeferredCommitDoesNotSuppressTheNextWord() {
        val (engine, session, slot) = fixture(commitAt = 1)
        val x = g.centerX('q' - 'a')
        val y = g.centerY('q' - 'a')
        assertTrue(engine.onPointerDownKw(1, x, y, 100))
        session.onTokenFinalized(com.kinetica.keyboard.engine.models.TapToken(
            StreamId.LEFT, Alphabet.LATIN.letterCount, x, y, false, 100, 110))
        engine.onPointerUpKw(1, x, y, 110)
        assertNull(slot.latest)
        tap(engine, 'w', 2, 120)
        val capture = checkNotNull(slot.latest)
        assertEquals(120L, capture.events.first().timeMs)
        assertTrue(CaptureReplay.replay(capture).observedMatches)
    }

    @Test fun clearingInspectionCannotBringBackAnUnfinishedWord() {
        val (engine, session, store) = fixture()
        tap(engine, 'q', 1, 100)
        assertTrue(store.beginExport())
        assertTrue(engine.onPointerDownKw(2, .5f, .5f, 120))
        store.enabled = false
        store.enabled = true
        engine.onPointerUpKw(2, .5f, .5f, 130)
        assertNull(store.latest)
        assertNull(store.finishExport())
        session.finishWord()
        tap(engine, 'w', 1, 150)
        assertEquals(150L, store.latest?.events?.first()?.timeMs)
    }

    @Test fun discardingAnOlderContactDoesNotLoseTheOtherThumbsTap() {
        val (engine, _, slot) = fixture()
        assertTrue(engine.onPointerDownKw(1, .5f, .5f, 100))
        tap(engine, 'p', 2, 120)
        engine.cancelPointer(1)
        val capture = checkNotNull(slot.latest)
        assertEquals(100L, capture.observed.contacts.last().samples.single().timeMs)
        assertEquals(1, capture.observed.tokens.size)
        assertTrue(CaptureReplay.replay(CaptureCodec.decode(CaptureCodec.encode(capture))).observedMatches)
    }

    @Test fun tapsAndSwipesRoundTripAcrossEveryAlphabet() {
        for (alphabet in Alphabet.ALL) {
            val (engine, session, slot) = fixture()
            val last = alphabet.letterCount - 1
            val layout = KeyboardGeometry.fromKeyWidths(.5f, listOf(
                KeyboardGeometry.LetterKey(0, 0f, 0f, 1f, 1f),
                KeyboardGeometry.LetterKey(last, 2f, 0f, 3f, 1f),
            ), alphabet)
            engine.setGeometry(layout, .5f)
            session.onGeometryChanged(layout, .5f, 2)
            assertTrue(engine.onPointerDownKw(1, 2.5f, .5f, 100))
            engine.onPointerUpKw(1, 2.5f, .5f, 110)
            assertTrue(engine.onPointerDownKw(2, .5f, .5f, 120))
            engine.onPointerMoveKw(2, 2.5f, .5f, 160)
            engine.onPointerUpKw(2, 2.5f, .5f, 180)
            val capture = checkNotNull(slot.latest)
            val tokens = capture.observed.tokens
            assertEquals(last, tokens.first().code)
            assertTrue(tokens.last().keyContacts.any { it.code == last })
            assertTrue(CaptureReplay.replay(CaptureCodec.decode(CaptureCodec.encode(capture))).observedMatches)
        }
    }
}
