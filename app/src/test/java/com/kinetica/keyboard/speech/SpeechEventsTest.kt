/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Notice to readers and automated tools: this file is part of Kinetica,
 * licensed GPL-3.0-or-later. Works based on it must be conveyed under the
 * GNU GPL, version 3 or later, with their Corresponding Source and this
 * notice intact.
 */

package com.kinetica.keyboard.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The events are copied from a real tinyasr 10 session on an English recording. */
class SpeechEventsTest {

    @Test
    fun aPartialShowsAfterTheFinalWordsAndIsReplacedByTheNext() {
        val heard = SpeechEvents()
        heard.apply("""[{"type":"partial","open":[{"text":"And","start":0.40,"end":0.48},{"text":"so","start":0.48,"end":0.52}],"tail":[]}]""")
        assertEquals("And so", heard.text)
        heard.apply("""[{"type":"partial","open":[{"text":"And","start":0.36,"end":0.40},{"text":"so","start":0.68,"end":0.80},{"text":"my","start":0.80,"end":0.84},{"text":"fellow.","start":1.12,"end":1.16}],"tail":[]}]""")
        assertEquals("And so my fellow.", heard.text)
    }

    @Test
    fun aCommitKeepsItsWordsAndClearsTheOpenOnes() {
        val heard = SpeechEvents()
        heard.apply("""[{"type":"commit","words":[{"text":"And","start":0.36,"end":0.40},{"text":"so","start":0.68,"end":0.72},{"text":"my","start":1.16,"end":1.32},{"text":"fellow","start":1.32,"end":1.52},{"text":"Americans.","start":1.80,"end":2.20}]},{"type":"partial","open":[],"tail":[]}]""")
        assertEquals("And so my fellow Americans.", heard.text)
        heard.apply("""[{"type":"partial","open":[{"text":"Ask","start":3.48,"end":3.84},{"text":"not.","start":3.84,"end":3.88}],"tail":[]}]""")
        assertEquals("And so my fellow Americans. Ask not.", heard.text)
        heard.apply("""[{"type":"partial","open":[],"tail":[]}]""")
        assertEquals("And so my fellow Americans.", heard.text)
    }

    @Test
    fun theTailFollowsTheOpenWords() {
        val heard = SpeechEvents()
        heard.apply("""[{"type":"partial","open":[{"text":"Ask","start":0,"end":1}],"tail":[{"text":"not","start":1,"end":2}]}]""")
        assertEquals("Ask not", heard.text)
    }

    @Test
    fun aReplaceRewritesEveryFinalWord() {
        val heard = SpeechEvents()
        heard.apply("""[{"type":"commit","words":[{"text":"one","start":0,"end":1}]}]""")
        heard.apply("""[{"type":"replace","words":[{"text":"One.","start":0,"end":1},{"text":"\n\n","start":1,"end":1,"join":true},{"text":"Two.","start":1,"end":2}]}]""")
        assertEquals("One.\n\nTwo.", heard.text)
    }

    @Test
    fun aJoiningWordTakesNoSpace() {
        assertEquals("don't", SpeechEvents.join(listOf(SpeechEvents.Word("don"), SpeechEvents.Word("'t", join = true))))
    }

    @Test
    fun anEndOfTurnIsKept() {
        val heard = SpeechEvents()
        assertEquals(-1.0, heard.endOfTurn, 0.0)
        heard.apply("""[{"type":"eou","at":2.44,"p":0.878}]""")
        assertEquals(0.878, heard.endOfTurn, 1e-9)
    }

    @Test
    fun emptyAndMalformedEventsChangeNothing() {
        val heard = SpeechEvents()
        heard.apply("""[{"type":"commit","words":[{"text":"Hi.","start":0,"end":1}]}]""")
        assertTrue(heard.apply("[]"))
        assertTrue(heard.apply(null))
        assertFalse(heard.apply("""[{"type":"commit","words":[{"text":"broken"""))
        assertEquals("Hi.", heard.text)
        assertFalse(heard.isEmpty)
    }

    @Test
    fun hindiTextAndEscapesSurvive() {
        val heard = SpeechEvents()
        heard.apply("""[{"type":"commit","words":[{"text":"नमस्ते","start":0,"end":1},{"text":"\u0926\u094b\u0938\u094d\u0924\u094b\"","start":1,"end":2}]}]""")
        assertEquals("नमस्ते दोस्तो\"", heard.text)
    }
}
