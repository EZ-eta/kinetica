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


package com.kinetica.keyboard.ime

import com.kinetica.keyboard.settings.CalcFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar's calculator: exact sums over typed text, and nothing offered where it cannot answer. */
class CalculatorTest {

    private fun en(expr: String) = Calculator.evaluate(expr, CalcFormat.POINT_COMMA)
    private fun it(expr: String) = Calculator.evaluate(expr, CalcFormat.COMMA_POINT)
    private fun pl(expr: String) = Calculator.evaluate(expr, CalcFormat.COMMA_SPACE)
    private fun ch(expr: String) = Calculator.evaluate(expr, CalcFormat.POINT_APOSTROPHE)
    private fun exact(expr: String, want: String) = assertEquals(expr, want to true, en(expr))

    @Test
    fun sumsAreAnsweredExactly() {
        exact("4+8", "12")
        exact("0.1+0.2", "0.3")
        exact("1/3*3", "1")
        exact("(2+3)*4", "20")
        exact("6÷4", "1.5")
        exact("2×3", "6")
        exact("5−3", "2")
        exact("2 ^ 10", "1024")
        exact("2^3^2", "512")
        exact("2^-1", "0.5")
    }

    @Test
    fun theSignBindsBelowThePower() {
        exact("-2^2", "-4")
        exact("(-2)^2", "4")
        exact("-4+8", "4")
        exact("3--2", "5")
    }

    @Test
    fun aRepeatingResultIsRoundedAndMarked() {
        assertEquals("0.333333333333" to false, en("1/3"))
        assertEquals("0.666666666667" to false, en("2/3"))
    }

    @Test
    fun percentIsAPhoneCalculators() {
        exact("200+10%", "220")
        exact("200-10%", "180")
        exact("200*10%", "20")
        exact("200×10%", "20")
        exact("50%+1", "1.5")
        exact("200+-10%", "180")
        exact("(200)+10%", "220")
    }

    @Test
    fun largeAndTinyResultsUseAnExponent() {
        exact("10^20+0", "1e20")
        exact("1.5*10^15", "1.5e15")
        exact("1/10^7", "1e-7")
        assertEquals("1.26765060023e30" to false, en("2^100"))
        exact("999999999999999+0", "999999999999999")
    }

    /** The guard: each of these must come back at once with no answer, never hang or throw. */
    @Test
    fun whatCannotBeAnsweredQuicklyIsNotOffered() {
        val start = System.nanoTime()
        for (e in listOf(
            "10/0", "0^-1", "2^100000", "9^9^9", "2^0.5", "10^5000", "(10^1000)^10000", "(7/3)^9999", "(1+2", "1+2)", "1++", "*4+8", "4+",
            "(".repeat(17) + "1" + ")".repeat(17) + "+1", "1+" + "1".repeat(63), "4x8", "4:8",
        )) {
            assertNull(e, en(e))
        }
        assertTrue("took too long", System.nanoTime() - start < 500_000_000L)
    }

    @Test
    fun aNumberAloneIsNoSum() {
        for (e in listOf("2024", "-5", "50%", "(5)", "1.5")) assertNull(e, en(e))
    }

    @Test
    fun eachFormatReadsAndWritesItsOwnMarks() {
        assertEquals("3.5" to true, en("1.5+2"))
        assertEquals("1,001" to true, en("1,000+1"))
        assertEquals("3,5" to true, it("1,5+2"))
        assertEquals("1.001" to true, it("1.000+1"))
        assertEquals("0,25" to true, it("1/4"))
        assertEquals("1.001,5" to true, it("1.000+1,5"))
        assertEquals("1\u00A0001,5" to true, pl("1 000+1,5"))
        assertEquals("1\u00A0001" to true, pl("1\u00A0000+1"))
        assertEquals("2,5" to true, pl("1,5+1"))
        assertEquals("1'001.5" to true, ch("1'000+1.5"))
        assertEquals("1'001" to true, ch("1\u2019000+1"))
    }

    /** Strict: the setting is the rule, so a number written the other way gives no offer. */
    @Test
    fun aNumberWrittenTheOtherWayIsRefused() {
        assertNull(it("1.5+2"))
        assertNull(en("1,5+2"))
        assertNull(en("1.000,5+0"))
        assertNull(pl("1.000+1"))
        assertNull(ch("1,000+1"))
    }

    /** Under a space format a space joins a group of three only; elsewhere it splits. */
    @Test
    fun aSpaceGroupsOnlyUnderASpaceFormat() {
        assertNull(en("1 000+1"))
        assertEquals("1\u00A0002" to true, pl("1 000 + 2"))
        assertNull(pl("1 00+1"))
    }

    @Test
    fun numbersThatDoNotGroupByThreesAreRefused() {
        assertNull(en("1,2,3+1"))
        assertNull(en("0,500.5+1"))
        assertNull(en("12,34.5+1"))
        assertNull(it("1.00+1"))
    }

    @Test
    fun theOfferReadsTheSumBeforeTheCursor() {
        assertEquals(CalcOffer(3, "12", true), Calculator.offer("total 4+8", CalcFormat.POINT_COMMA))
        assertEquals(CalcOffer(7, "12", true), Calculator.offer("so 4 + 8 =", CalcFormat.POINT_COMMA))
        assertEquals(CalcOffer(5, "12", true, " "), Calculator.offer("4+8= ", CalcFormat.POINT_COMMA))
        assertEquals(CalcOffer(5, "12", true), Calculator.offer("(4+8)", CalcFormat.POINT_COMMA))
        assertEquals(CalcOffer(7, "220", true), Calculator.offer("200+10%", CalcFormat.POINT_COMMA))
    }

    @Test
    fun textThatOnlyLooksLikeASumIsNotOffered() {
        for (t in listOf(
            "COVID-19", "v1.2+3", "12/03/2025", "2025-12-22", "02-1234-5678", "year 2024", "50%", "4+8\n",
            "4+8   ", "well-known", "", "=", "4+8a",
        )) {
            assertNull(t, Calculator.offer(t, CalcFormat.POINT_COMMA))
        }
    }

    @Test
    fun aLongRunIsNotCutToFit() {
        assertNull(Calculator.offer("1+".repeat(40) + "1", CalcFormat.POINT_COMMA))
    }

    @Test
    fun aSpanOfHoursIsNotASum() {
        for (s in listOf("10:30-11", "open 9:00-17", "call 10:30-11 ")) assertNull(s, Calculator.offer(s, CalcFormat.POINT_COMMA))
        // A colon after a word opens a sum, and a space after a time does.
        assertEquals(CalcOffer(3, "12", true), Calculator.offer("Total:4+8", CalcFormat.POINT_COMMA))
        assertEquals(CalcOffer(3, "12", true), Calculator.offer("at 10:30: 4+8", CalcFormat.POINT_COMMA))
    }

    @Test
    fun aQuoteBeforeTheSumIsNotPartOfIt() {
        assertEquals(CalcOffer(3, "12", true), Calculator.offer("'4+8", CalcFormat.POINT_COMMA))
    }

    @Test
    fun theRegionSaysWhichFormatIsTheDefault() {
        assertEquals(CalcFormat.COMMA_POINT, CalcFormat.ofRegion(Locale.ITALY))
        assertEquals(CalcFormat.COMMA_POINT, CalcFormat.ofRegion(Locale.GERMANY))
        assertEquals(CalcFormat.COMMA_SPACE, CalcFormat.ofRegion(Locale.forLanguageTag("pl-PL")))
        assertEquals(CalcFormat.COMMA_SPACE, CalcFormat.ofRegion(Locale.FRANCE))
        assertEquals(CalcFormat.POINT_APOSTROPHE, CalcFormat.ofRegion(Locale.forLanguageTag("de-CH")))
        assertEquals(CalcFormat.POINT_COMMA, CalcFormat.ofRegion(Locale.US))
        assertEquals(CalcFormat.POINT_COMMA, CalcFormat.ofRegion(Locale.UK))
        assertEquals(CalcFormat.COMMA_POINT, CalcFormat.fromPref(CalcFormat.REGION, Locale.ITALY))
        assertEquals(CalcFormat.COMMA_SPACE, CalcFormat.fromPref("comma_space", Locale.US))
        assertEquals(CalcFormat.POINT_COMMA, CalcFormat.fromPref("unknown", Locale.US))
    }
}
