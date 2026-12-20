package com.kinetica.keyboard.engine

import com.kinetica.keyboard.engine.models.*
import org.junit.Assert.*
import org.junit.Test

class ContactSegmentTest {
    private val geometry = TestData.qwertyGeometry()
    private val tokens = ArrayList<InputToken>()
    private val contacts = ArrayList<ContactSegment>()
    private val transitions = ArrayList<Int>()
    private var allUp = 0
    private val listener = object : GestureEngine.Listener {
        override fun onTokenFinalized(token: InputToken) { tokens.add(token) }
        override fun onKeyTransition(streamId: StreamId, code: Int) { transitions.add(code) }
        override fun onAllPointersUp() { allUp++ }
        override fun onContactEnded(contact: ContactSegment) { contacts.add(contact) }
    }
    private val engine = GestureEngine(listener, captureContacts = true).apply {
        maxPointers = 2
        setGeometry(geometry, 0.5f * geometry.keyWidthPx)
    }

    private fun x(key: Char) = geometry.centerX(key - 'a') * geometry.keyWidthPx
    private fun y(key: Char) = geometry.centerY(key - 'a') * geometry.keyWidthPx
    private fun down(id: Int, key: Char, t: Long) = engine.onPointerDown(id, x(key), y(key), t)
    private fun up(id: Int, key: Char, t: Long) = engine.onPointerUp(id, x(key), y(key), t)

    @Test
    fun ordinaryTypingDoesNotKeepRawContacts() {
        val plain = GestureEngine(listener)
        plain.setGeometry(geometry, geometry.keyWidthPx / 2)
        assertTrue(plain.onPointerDown(0, x('q'), y('q'), 10))
        assertNull(plain.contactSnapshot(0))
        val tap = plain.onPointerUp(0, x('q'), y('q'), 50) as TapToken
        assertEquals('q' - 'a', tap.code)
        assertNull(tap.contactSegment)
        assertTrue(contacts.isEmpty())
    }

    @Test
    fun tapsPreserveDownMoveUpWithOriginalCoordinatesAndDuplicateTimes() {
        assertTrue(down(7, 'q', 100))
        engine.onPointerMove(7, x('q') + 0.01f, y('q'), 100)
        engine.onPointerMove(7, x('q') + 0.01f, y('q'), 100)
        engine.onPointerMove(7, x('q') + 2f, y('q') - 1f, 137)
        engine.onPointerUp(7, x('q') + 3f, y('q'), 183)
        val token = tokens.single() as TapToken
        val contact = token.contactSegment!!
        assertSame(contact, contacts.single())
        assertEquals(ContactEnd.UP, contact.end)
        assertEquals(7, contact.pointerId)
        assertEquals(LaneId(0), contact.observedLane)
        assertEquals(listOf(100L, 100L, 100L, 137L, 183L), contact.samples.map { it.timeMs })
        assertEquals((x('q') + 0.01f) / geometry.keyWidthPx, contact.samples[1].x, 0f)
        assertEquals((y('q') - 1f) / geometry.keyWidthPx, contact.samples[3].y, 0f)
        assertEquals((x('q') + 3f) / geometry.keyWidthPx, contact.samples.last().x, 0f)
        assertEquals(geometry.centerX('q' - 'a'), token.x, 0f)
        assertEquals(1, allUp)
    }

    @Test
    fun legacyDeduplicationDoesNotDiscardMotorSamples() {
        down(0, 'q', 0)
        engine.onPointerMove(0, x('q'), y('q'), 0)
        engine.onPointerMove(0, x('w'), y('w'), 27)
        up(0, 'e', 51)
        val swipe = tokens.single() as SwipeToken
        assertEquals(listOf(0L, 27L, 51L), swipe.rawPath.map { it.t })
        assertEquals(listOf(0L, 0L, 27L, 51L), swipe.contactSegment!!.samples.map { it.timeMs })
    }

    @Test
    fun simultaneousContactsAndReusedPointerHaveDistinctSegmentIdentities() {
        down(3, 'q', 10)
        down(9, 'p', 20)
        val left = engine.contactSnapshot(3)!!
        val right = engine.contactSnapshot(9)!!
        assertNotEquals(left.id, right.id)
        assertEquals(LaneId(0), left.observedLane)
        assertEquals(LaneId(1), right.observedLane)
        up(9, 'p', 40)
        assertEquals(0, allUp)
        up(3, 'q', 70)
        down(9, 'q', 80)
        up(9, 'q', 100)
        assertEquals(3, contacts.map { it.id }.toSet().size)
        assertEquals(right.pointerId, contacts.last().pointerId)
        assertEquals(LaneId(0), contacts.last().observedLane)
        assertEquals(2, allUp)
    }

    @Test
    fun rawOnlyBoundarySamplesLeaveTheLegacyPathAndKeyCallbacksUnchanged() {
        down(0, 'q', 10)
        engine.onPointerSample(0, x('p'), y('p'), 25)
        assertTrue(transitions.isEmpty())
        assertFalse(engine.isSwipeCommitted(0))
        up(0, 'q', 50)
        assertTrue(tokens.single() is TapToken)
        assertEquals(geometry.centerX('p' - 'a'), contacts.single().samples[1].x, 0f)
    }

    @Test
    fun snapshotsAreDetachedAndCannotBeMutated() {
        down(0, 'q', 10)
        val snapshot = engine.contactSnapshot(0)!!
        engine.onPointerMove(0, x('w'), y('w'), 20)
        up(0, 'e', 40)
        assertNull(snapshot.end)
        assertEquals(1, snapshot.samples.size)
        assertEquals(3, contacts.single().samples.size)
        assertThrows(UnsupportedOperationException::class.java) { (snapshot.samples as MutableList).clear() }
        val source = arrayListOf(PointerSample(0f, 0f, 0))
        val copied = ContactSegment(SegmentId(0), 0, null, source)
        source.clear()
        assertEquals(1, copied.samples.size)
    }

    @Test
    fun cancelRetainsThePlatformEndpointButEmitsNoWordToken() {
        down(2, 'q', 10)
        engine.onPointerCancel(2, x('e'), y('e'), 74)
        assertTrue(tokens.isEmpty())
        assertFalse(engine.hasActivePointers())
        val cancelled = contacts.single()
        assertEquals(ContactEnd.CANCEL, cancelled.end)
        assertEquals(PointerSample(geometry.centerX('e' - 'a'), geometry.centerY('e' - 'a'), 74), cancelled.samples.last())
        assertEquals(0, allUp)
        down(2, 'q', 100)
        up(2, 'q', 140)
        assertNotEquals(cancelled.id, tokens.single().contactSegment!!.id)
    }

    @Test
    fun uiDiscardDoesNotInventAnUpOrCancelSample() {
        down(0, 'q', 10)
        down(1, 'p', 20)
        engine.cancelAll()
        assertFalse(engine.hasActivePointers())
        assertTrue(tokens.isEmpty())
        assertEquals(2, contacts.size)
        assertTrue(contacts.all { it.end == ContactEnd.DISCARDED && it.samples.size == 1 })
        assertEquals(listOf(10L, 20L), contacts.map { it.samples.single().timeMs })
    }

    @Test
    fun duplicateDownCannotLeaveAnOrphanedStream() {
        assertTrue(down(5, 'q', 0))
        assertFalse(down(5, 'p', 10))
        up(5, 'q', 30)
        assertFalse(engine.hasActivePointers())
        assertEquals(1, contacts.size)
    }

    @Test
    fun malformedSamplesAreRejectedWithoutAlteringTheActiveContact() {
        down(0, 'q', 50)
        assertThrows(IllegalArgumentException::class.java) { engine.onPointerMove(0, Float.NaN, y('q'), 60) }
        assertThrows(IllegalArgumentException::class.java) { engine.onPointerMove(0, x('q'), y('q'), 49) }
        assertEquals(1, engine.contactSnapshot(0)!!.samples.size)
        assertThrows(IllegalArgumentException::class.java) { PointerSample(0f, Float.POSITIVE_INFINITY, 0) }
        assertThrows(IllegalArgumentException::class.java) { PointerSample(0f, 0f, -1) }
        assertThrows(IllegalArgumentException::class.java) {
            ContactSegment(SegmentId(1), 0, null, listOf(PointerSample(0f, 0f, 5), PointerSample(0f, 0f, 4)))
        }
    }

}
