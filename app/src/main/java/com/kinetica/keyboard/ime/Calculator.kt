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

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import com.kinetica.keyboard.settings.CalcFormat

/**
 * A number as an exact fraction, so typed decimals add up as written (`0.1+0.2` is `0.3`), the
 * way the Android calculator keeps typed input. Every result is held under [Calculator.MAX_BITS].
 */
internal class Ratio private constructor(val num: BigInteger, val den: BigInteger) {

    fun plus(o: Ratio): Ratio? = of(num * o.den + o.num * den, den * o.den)
    fun minus(o: Ratio): Ratio? = of(num * o.den - o.num * den, den * o.den)
    fun times(o: Ratio): Ratio? = of(num * o.num, den * o.den)
    fun div(o: Ratio): Ratio? = if (o.num.signum() == 0) null else of(num * o.den, den * o.num)
    fun negate(): Ratio = Ratio(num.negate(), den)
    val isInteger: Boolean get() = den == BigInteger.ONE

    /**
     * An integer power, refused before it is computed when the result could pass the bit cap:
     * `9^9^9` would otherwise run for minutes.
     */
    fun pow(e: Ratio): Ratio? {
        if (!e.isInteger || e.num.abs() > BigInteger.valueOf(Calculator.MAX_EXPONENT.toLong())) return null
        val k = e.num.toInt()
        if (num.signum() == 0) return if (k < 0) null else if (k == 0) ONE else ZERO
        val bits = maxOf(num.abs().bitLength(), den.bitLength()).toLong()
        val grows = num.abs() != BigInteger.ONE || den != BigInteger.ONE
        if (grows && (bits - 1).coerceAtLeast(1) * kotlin.math.abs(k) > Calculator.MAX_BITS) return null
        val n = num.pow(kotlin.math.abs(k))
        val d = den.pow(kotlin.math.abs(k))
        return if (k >= 0) of(n, d) else of(d, n)
    }

    companion object {
        val ZERO = Ratio(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Ratio(BigInteger.ONE, BigInteger.ONE)
        val HUNDRED = Ratio(BigInteger.valueOf(100), BigInteger.ONE)

        /** Reduced, the sign on the numerator; null past the bit cap or over zero. */
        fun of(n: BigInteger, d: BigInteger): Ratio? {
            if (d.signum() == 0) return null
            val g = n.gcd(d)
            var a = if (g.signum() == 0) n else n / g
            var b = if (g.signum() == 0) d else d / g
            if (b.signum() < 0) {
                a = a.negate()
                b = b.negate()
            }
            if (a.bitLength() > Calculator.MAX_BITS || b.bitLength() > Calculator.MAX_BITS) return null
            return Ratio(a, b)
        }
    }
}

/**
 * What the bar offers for an expression: [span] characters before the cursor become [text], then
 * the [tail] of spaces that followed it.
 */
internal data class CalcOffer(val span: Int, val text: String, val exact: Boolean, val tail: String = "") {
    val written: String get() = text + tail
}

/**
 * The bar's calculator: `+ - * / ^ %` and brackets over typed numbers, exact on fractions.
 * Anything it cannot answer exactly and quickly (a root, a huge power, a division by zero, a
 * parse error) gives no offer rather than a wrong one.
 */
internal object Calculator {

    /** The longest expression read: a sum typed in a message, not a pasted table. */
    const val MAX_CHARS = 64

    /** Bracket nesting read at most; deeper is not arithmetic anyone types. */
    const val MAX_DEPTH = 16

    /** Size cap for any numerator or denominator, about 1 200 digits: kept small enough to stay instant. */
    const val MAX_BITS = 4096

    /** The largest exponent tried; with [MAX_BITS] it keeps `2^100000` from being computed at all. */
    const val MAX_EXPONENT = 10_000

    /** Shown whole when exact and this short; otherwise rounded to [ROUNDED_DIGITS]. */
    const val EXACT_DIGITS = 15
    const val ROUNDED_DIGITS = 12

    /** Spaces a result keeps after the expression, so `4+8 ` is still offered. */
    private const val MAX_TAIL = 2

    /**
     * The offer for the text before the cursor: its trailing expression, a typed `=` and up to
     * two spaces after it taken into [CalcOffer.span] (the spaces written back after the result).
     * Null when that text is not a sum to answer: no operator between two numbers, glued to a
     * letter (`COVID-19`) or to a clock time (`10:30-11`), shaped as a date (`12/03/2025`), or not answerable.
     */
    fun offer(before: CharSequence, format: CalcFormat): CalcOffer? {
        var end = before.length
        var tail = 0
        while (end > 0 && before[end - 1] == ' ' && tail < MAX_TAIL) {
            end--
            tail++
        }
        if (end == 0) return null
        var core = end
        if (before[core - 1] == '=') {
            core--
            while (core > 0 && before[core - 1] == ' ') core--
        }
        if (core == 0) return null
        val last = before[core - 1]
        if (!(last.isDigit() || last == ')' || last == '%')) return null
        var start = core
        while (start > 0 && isExpressionChar(before[start - 1])) start--
        val run = start
        // A quote before the sum (`'4+8`) is not part of it.
        while (start < core && (isSpace(before[start]) || before[start] == '\'' || before[start] == '\u2019')) start++
        // `COVID-19`, `v1.2+3`: a number written into a word is not a sum.
        if (start == run && start > 0 && Character.isLetter(before[start - 1])) return null
        // `10:30-11` is a span of hours: the run is the minutes and what follows them.
        if (start == run && start > 1 && before[start - 1] == ':' && before[start - 2].isDigit()) return null
        if (core - start > MAX_CHARS) return null
        val value = evaluate(before.subSequence(start, core).toString(), format) ?: return null
        val span = before.length - start
        return CalcOffer(span, value.first, value.second, before.subSequence(end, before.length).toString())
    }

    /** [expr] answered as written text and whether it is exact, or null. */
    fun evaluate(expr: String, format: CalcFormat): Pair<String, Boolean>? {
        if (expr.length > MAX_CHARS) return null
        val tokens = tokenize(expr) ?: return null
        if (isDateShape(tokens)) return null
        val numbers = tokens.filterIsInstance<Tok.Num>()
        val values = numbers.map { CalcNumbers.parse(it.raw, format) ?: return null }
        val parser = Parser(tokens, values)
        val result = parser.parse() ?: return null
        if (parser.binaryOps == 0) return null
        val grouped = numbers.any { CalcNumbers.isGrouped(it.raw, format) }
        return CalcNumbers.format(result, format, grouped)
    }

    private fun isSpace(c: Char) = c == ' ' || c == '\u00A0' || c == '\u202F'

    private fun isExpressionChar(c: Char): Boolean =
        c in '0'..'9' || c in ".,'\u2019+-*/^%()×÷·−" || isSpace(c)

    internal sealed class Tok {
        data class Num(val raw: String) : Tok()
        data class Op(val c: Char) : Tok()
    }

    /**
     * Numbers keep every mark between digits, a plain space too, for [CalcNumbers] to judge by
     * the format; a space anywhere else only splits.
     */
    private fun tokenize(s: String): List<Tok>? {
        val out = ArrayList<Tok>()
        var i = 0
        fun digitAt(k: Int) = k < s.length && s[k] in '0'..'9'
        while (i < s.length) {
            val c = s[i]
            when {
                c in '0'..'9' || c in ".," && digitAt(i + 1) -> {
                    val b = StringBuilder()
                    while (i < s.length) {
                        val d = s[i]
                        val joins = when {
                            d in '0'..'9' -> true
                            // A plain space between digits too: `1 234` under a space format, refused by the others.
                            else -> d in " .,'\u2019\u00A0\u202F" && digitAt(i + 1)
                        }
                        if (!joins) break
                        b.append(d)
                        i++
                    }
                    out += Tok.Num(b.toString())
                }
                c == ' ' -> i++
                c in "+-*/^%()×÷·−" -> {
                    out += Tok.Op(
                        when (c) {
                            '×', '·' -> '*'
                            '÷' -> '/'
                            '−' -> '-'
                            else -> c
                        },
                    )
                    i++
                }
                else -> return null
            }
        }
        return out
    }

    /** Three numbers joined by two of the same `/` or `-` and nothing else: a date or a phone number. */
    private fun isDateShape(t: List<Tok>): Boolean {
        if (t.size != 5) return false
        val a = t[1] as? Tok.Op ?: return false
        val b = t[3] as? Tok.Op ?: return false
        return a.c == b.c && (a.c == '/' || a.c == '-') && t[0] is Tok.Num && t[2] is Tok.Num && t[4] is Tok.Num
    }

    /** A value and whether it is a bare percent, which `+` and `-` read as a share of their left. */
    private class Val(val q: Ratio, val percent: Boolean)

    /**
     * Recursive descent: sum of terms, product of signed powers, `^` right-associative and above
     * the sign (`-2^2` is -4), postfix `%`. Null on any error; no exception leaves it.
     */
    private class Parser(private val t: List<Tok>, private val values: List<Ratio>) {
        private var pos = 0
        private var num = 0
        private var depth = 0
        var binaryOps = 0

        fun parse(): Ratio? {
            val v = sum() ?: return null
            return if (pos == t.size) v.q else null
        }

        private fun peek(): Char? = (t.getOrNull(pos) as? Tok.Op)?.c

        private fun sum(): Val? {
            var left = product() ?: return null
            while (true) {
                val op = peek()
                if (op != '+' && op != '-') return left
                pos++
                val right = product() ?: return null
                binaryOps++
                // A phone calculator's percent: 200+10% is 220, a tenth of the left added.
                val r = if (right.percent) left.q.times(right.q) ?: return null else right.q
                left = Val((if (op == '+') left.q.plus(r) else left.q.minus(r)) ?: return null, false)
            }
        }

        private fun product(): Val? {
            var left = signed() ?: return null
            while (true) {
                val op = peek()
                if (op != '*' && op != '/') return left
                pos++
                val right = signed() ?: return null
                binaryOps++
                left = Val((if (op == '*') left.q.times(right.q) else left.q.div(right.q)) ?: return null, false)
            }
        }

        private fun signed(): Val? {
            val op = peek()
            if (op == '-' || op == '+') {
                pos++
                if (++depth > MAX_CHARS) return null
                val v = signed() ?: return null
                depth--
                return if (op == '-') Val(v.q.negate(), v.percent) else v
            }
            return power()
        }

        private fun power(): Val? {
            val base = percent() ?: return null
            if (peek() != '^') return base
            pos++
            val e = signed() ?: return null
            binaryOps++
            return Val(base.q.pow(e.q) ?: return null, false)
        }

        private fun percent(): Val? {
            var v = primary() ?: return null
            while (peek() == '%') {
                pos++
                v = Val(v.q.div(Ratio.HUNDRED) ?: return null, true)
            }
            return v
        }

        private fun primary(): Val? {
            val tok = t.getOrNull(pos) ?: return null
            if (tok is Tok.Num) {
                pos++
                return Val(values[num++], false)
            }
            if (peek() != '(') return null
            pos++
            if (++depth > MAX_DEPTH) return null
            val v = sum() ?: return null
            if (peek() != ')') return null
            pos++
            depth--
            return Val(v.q, false)
        }
    }
}

/**
 * Typed numbers under the chosen [CalcFormat], read strictly: one decimal mark at most, grouping
 * only by its own mark and by threes, so `1,2,3`, or `1.5` under `1.234,5`, is no number.
 */
internal object CalcNumbers {

    /** [raw] read under [format], or null when it is not written that way. */
    fun parse(raw: String, format: CalcFormat): Ratio? {
        val at = raw.indexOf(format.decimal)
        if (at >= 0 && raw.indexOf(format.decimal, at + 1) >= 0) return null
        val whole = if (at >= 0) raw.substring(0, at) else raw
        val frac = if (at >= 0) raw.substring(at + 1) else ""
        if (frac.any { it !in '0'..'9' }) return null
        if (whole.any { it !in '0'..'9' && it !in format.groups }) return null
        val groups = whole.split(*format.groups.toCharArray())
        if (groups.size > 1) {
            val first = groups.first()
            if (first.length !in 1..3 || first[0] == '0' || groups.drop(1).any { it.length != 3 }) return null
        }
        val digits = groups.joinToString("")
        if (digits.isEmpty() && frac.isEmpty()) return null
        val n = BigInteger((digits + frac).ifEmpty { "0" })
        return Ratio.of(n, BigInteger.TEN.pow(frac.length))
    }

    /** Whether [raw] groups its digits: the answer is grouped the same way. */
    fun isGrouped(raw: String, format: CalcFormat): Boolean =
        raw.substringBefore(format.decimal).any { it in format.groups }

    /**
     * [q] as text under [format], and whether that text is exact: whole up to
     * [Calculator.EXACT_DIGITS] significant digits, else rounded to [Calculator.ROUNDED_DIGITS];
     * from 1e15 or under 1e-6 as `1.5e20`.
     */
    fun format(q: Ratio, format: CalcFormat, grouped: Boolean): Pair<String, Boolean> {
        if (q.num.signum() == 0) return "0" to true
        val n = BigDecimal(q.num)
        val d = BigDecimal(q.den)
        var v = n.divide(d, MathContext(Calculator.EXACT_DIGITS, RoundingMode.HALF_EVEN))
        val exact = v.multiply(d).compareTo(n) == 0
        if (!exact) v = n.divide(d, MathContext(Calculator.ROUNDED_DIGITS, RoundingMode.HALF_EVEN))
        v = v.stripTrailingZeros()
        val abs = v.abs()
        val text = if (abs >= BigDecimal("1e15") || abs < BigDecimal("1e-6")) {
            val exp = v.precision() - v.scale() - 1
            local(v.movePointLeft(exp).toPlainString(), format, false) + "e" + exp
        } else {
            local(v.toPlainString(), format, grouped)
        }
        return text to exact
    }

    private fun local(plain: String, format: CalcFormat, grouped: Boolean): String {
        val neg = plain.startsWith("-")
        val body = plain.removePrefix("-")
        val whole = body.substringBefore('.')
        val frac = body.substringAfter('.', "")
        val w = if (grouped) whole.reversed().chunked(3).joinToString(format.outGroup.toString()).reversed() else whole
        return (if (neg) "-" else "") + w + (if (frac.isEmpty()) "" else "${format.decimal}$frac")
    }
}
