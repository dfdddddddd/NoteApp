package com.example.noteapp.core.math

import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathToken.Side

/** What became of a text that was to be maths. */
sealed interface MathParse {
    data class Good(val expr: MathExpr) : MathParse

    /** [at] is the token it stumbled over, one past the last when the text ended too soon. */
    data class Bad(val problem: Problem, val at: Int) : MathParse

    enum class Problem { NOTHING, UNKNOWN_SIGN, UNEXPECTED, NOT_CLOSED, TWO_SCRIPTS, TOO_DEEP, TOO_LONG }

    fun orNull(): MathExpr? = (this as? Good)?.expr
}

/**
 * Reads LaTeX, as a recogniser or a person writes it, into a [MathExpr].
 *
 * What it is given may come from another machine, so nothing in it can make this throw or run for long:
 * it gives up on what is absurdly long or deep.
 *
 * @param decimalComma whether `2,5` is two and a half, or two things. `2{,}5` always is a number.
 */
class MathParser(private val decimalComma: Boolean = false) {

    fun parse(latex: String): MathParse = parse(MathLexer.tokens(latex))

    /** The parts of what comes back say which of [tokens] they were read from. */
    fun parse(tokens: List<MathToken>): MathParse = parse(tokens, 0)

    /** A text of several lines, one step of working under another. */
    fun parseLines(latex: String): List<MathParse> = split(latex).map { parse(it) }

    internal fun split(latex: String): List<List<MathToken>> = numbered(latex).map { line -> line.map { it.value } }

    /** The lines, each token with its place in the whole text. */
    internal fun numbered(latex: String): List<List<IndexedValue<MathToken>>> {
        val lines = ArrayList<List<IndexedValue<MathToken>>>()
        var line = ArrayList<IndexedValue<MathToken>>()
        // Inside a matrix, a new row is not a new line.
        var depth = 0
        for (numbered in MathLexer.tokens(latex).withIndex()) {
            val token = numbered.value
            val lined = token.text.substringAfter('{', "").removeSuffix("}") in LINED
            when {
                lined && (token.text.startsWith("\\begin") || token.text.startsWith("\\end")) -> continue
                token.text.startsWith("\\begin") -> depth++
                token.text.startsWith("\\end") -> depth--
                depth == 0 && token.text == "&" -> continue
                depth == 0 && token.text == "\\\\" -> { lines += line; line = ArrayList(); continue }
            }
            line += numbered
        }
        lines += line
        return lines.filter { it.isNotEmpty() }
    }

    private fun parse(tokens: List<MathToken>, from: Int): MathParse {
        if (tokens.isEmpty()) return MathParse.Bad(MathParse.Problem.NOTHING, 0)
        if (tokens.size > LONGEST) return MathParse.Bad(MathParse.Problem.TOO_LONG, LONGEST)
        val reading = Reading(given(tokens), from)
        return try {
            val expr = reading.listing()
            if (reading.at < tokens.size) reading.fail(if (reading.isKnown()) MathParse.Problem.UNEXPECTED else MathParse.Problem.UNKNOWN_SIGN)
            MathParse.Good(expr)
        } catch (stop: Stop) {
            MathParse.Bad(stop.problem, stop.at)
        }
    }

    /** The bar in `P(A | B)` is none of an absolute value. */
    private fun given(tokens: List<MathToken>): List<MathToken> {
        if (tokens.none { it.text == "P" || it.text == "p" } || tokens.none { it.text == "|" }) return tokens
        val out = tokens.toMutableList()
        for (at in 1 until tokens.size) if (tokens[at].text == "(" && tokens[at - 1].text.let { it == "P" || it == "p" }) {
            var depth = 0
            val end = (at until tokens.size).firstOrNull { i -> when (tokens[i].text) { "(" -> depth++; ")" -> depth-- }; depth == 0 } ?: continue
            val bar = (at + 1 until end).filter { tokens[it].text == "|" }.singleOrNull() ?: continue
            out[bar] = tokens[bar].let { MathToken("\\mid", it.start, it.end) }
        }
        return out
    }

    private class Stop(val problem: MathParse.Problem, val at: Int) : Exception()

    private inner class Reading(private val tokens: List<MathToken>, var at: Int) {
        private var depth = 0

        /** Integrals at this level of brackets whose dx is still to come. */
        private var awaited = 0
        private var insideIntegral = false

        /** The plain ds at the head of a fraction's two halves, as in `dy/dx`. */
        private val derivative = HashSet<Int>()

        /** Bars at this level that are open: the next one closes. */
        private var openBar: String? = null

        fun fail(problem: MathParse.Problem): Nothing = throw Stop(problem, at)

        private fun peek(ahead: Int = 0): String? = tokens.getOrNull(at + ahead)?.text
        private fun take(text: String): Boolean = (peek() == text).also { if (it) at++ }
        private fun expect(text: String) { if (!take(text)) fail(if (at >= tokens.size) MathParse.Problem.NOT_CLOSED else MathParse.Problem.UNEXPECTED) }

        private fun <T : MathExpr> T.from(start: Int): T = apply { if (tokens == null) tokens = start until at }

        fun isKnown(): Boolean = peek().let { it == null || !it.startsWith("\\") || it in KNOWN || it.startsWith("\\text{") || it.startsWith("\\mathrm{") || it.startsWith("\\begin{") || it.startsWith("\\end{") }

        /** Something in brackets of its own: what is open outside does not count in there. */
        private inline fun <T> within(bar: String? = null, read: () -> T): T {
            if (++depth > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
            val (outerAwaited, outerBar) = awaited to openBar
            awaited = 0
            openBar = bar
            return read().also { awaited = outerAwaited; openBar = outerBar; depth-- }
        }

        // ------------------------------------------------- from the loosest to the tightest

        fun listing(): MathExpr {
            val start = at
            val items = arrayListOf(commas())
            while (take(";")) items += commas()
            return if (items.size == 1) items[0] else MathExpr.Listing(items, semicolons = true).from(start)
        }

        private fun commas(): MathExpr {
            val start = at
            val items = arrayListOf(statements())
            while (take(",")) items += statements()
            return if (items.size == 1) items[0] else MathExpr.Listing(items).from(start)
        }

        private fun statements() = linked(statements = true) { linked(statements = false) { sum() } }

        private fun linked(statements: Boolean, operand: () -> MathExpr): MathExpr {
            val start = at
            fun sign() = RELATIONS[peek()]?.takeIf { it.joinsStatements == statements && tokens[at].side == Side.UNKNOWN }
            val first = if (sign() != null) null else operand()
            val links = ArrayList<MathExpr.Relation.Link>()
            while (true) {
                val sign = sign() ?: break
                at++
                links += MathExpr.Relation.Link(sign, if (ends(statements)) MathExpr.Missing().from(at) else operand())
            }
            return if (links.isEmpty()) first!! else MathExpr.Relation(first, links).from(start)
        }

        /** Whether nothing stands to the right of a sign. A statement may begin with one: `=> = 5`. */
        private fun ends(statement: Boolean): Boolean {
            val text = peek() ?: return true
            if (tokens[at].side == Side.RIGHT || text in CLOSING || text.startsWith("\\end{") || isClosingBar()) return true
            return RELATIONS[text]?.let { !statement || it.joinsStatements } == true
        }

        private fun sum(): MathExpr {
            val start = at
            val terms = ArrayList<MathExpr.Sum.Term>()
            var sign = SUMS[peek()]?.takeIf { it.canLead }
            if (sign != null) at++
            while (true) {
                terms += MathExpr.Sum.Term(sign, signed())
                sign = SUMS[peek()] ?: break
                at++
            }
            return if (terms.size == 1 && terms[0].sign == null) terms[0].body else MathExpr.Sum(terms).from(start)
        }

        /** What follows a sign, which may have one more of its own: `3 - -2`. */
        private fun signed(): MathExpr {
            val sign = SUMS[peek()]?.takeIf { it.canLead } ?: return product()
            val start = at++
            if (++depth > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
            return MathExpr.Sum(listOf(MathExpr.Sum.Term(sign, signed()))).from(start).also { depth-- }
        }

        private fun product(): MathExpr {
            val start = at
            val factors = arrayListOf(MathExpr.Product.Factor(Times.NOTHING, factor()))
            while (true) {
                val times = TIMES[peek()]
                if (times != null) {
                    at++
                    factors += MathExpr.Product.Factor(times, if (SUMS[peek()]?.canLead == true) signed() else factor())
                } else if (startsFactor()) {
                    factors += MathExpr.Product.Factor(Times.NOTHING, factor())
                } else break
            }
            return if (factors.size == 1) factors[0].body else MathExpr.Product(factors).from(start)
        }

        private fun startsFactor(): Boolean {
            val text = peek() ?: return false
            if (awaited > 0 && differentialAt(at) && !isMultiplied(at)) return false
            if (isClosingBar()) return false
            if (text == "." && tokens[at].side == Side.UNKNOWN && peek(1)?.singleOrNull()?.isDigit() == true) return true
            if (tokens[at].side != Side.UNKNOWN) return tokens[at].side == Side.LEFT
            return text !in CLOSING && text !in RELATIONS && text !in SUMS && text !in TIMES && text !in NEVER_FIRST && isKnown() && !text.startsWith("\\end")
        }

        private fun isClosingBar(): Boolean {
            val token = tokens.getOrNull(at) ?: return false
            return (token.text == "|" || token.text == "\\|") && (token.side == Side.RIGHT || token.side == Side.UNKNOWN && token.text == openBar)
        }

        private fun factor(): MathExpr = function() ?: large() ?: integral() ?: scripted()

        // -------------------------------------------------------- what takes in what follows

        private fun function(): MathExpr? {
            val start = at
            val name = functionName(peek()) ?: return null
            at++
            var lower: MathExpr? = null
            var power: MathExpr? = null
            while (true) {
                if (peek() == "_" && lower == null) { at++; lower = argument() }
                else if (peek() == "^" && power == null) { at++; power = argument() }
                else break
            }
            if (peek() == "^" || peek() == "_") fail(MathParse.Problem.TWO_SCRIPTS)
            return MathExpr.FunctionCall(name, argumentOfFunction(), lower, power).from(start)
        }

        /** `sin 2x` takes both; `sin(x) y` only the brackets; `sin x cos x` stops before the next one. */
        private fun argumentOfFunction(): MathExpr? {
            if (!startsFactor()) return null
            val start = at
            if (functionName(peek()) != null) {
                if (++depth > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
                return function().also { depth-- }
            }
            if (runsOn()) return null
            if (peek() == "{" || peek() in BRACKETS || tokens[at].side == Side.LEFT) return scripted()
            val factors = ArrayList<MathExpr.Product.Factor>()
            while (startsFactor() && !runsOn()) factors += MathExpr.Product.Factor(Times.NOTHING, scripted())
            return if (factors.size == 1) factors[0].body else MathExpr.Product(factors).from(start)
        }

        private fun runsOn() = functionName(peek()) != null || peek() in LARGE || peek() in INTEGRALS

        private fun functionName(text: String?): String? = when {
            text == null -> null
            text.startsWith("\\mathrm{") -> text.substring(8, text.length - 1).filterNot { it.isWhitespace() }.takeIf { it in MathSigns.FUNCTIONS }
            text.startsWith("\\") -> text.drop(1).takeIf { it in MathSigns.LATEX_FUNCTIONS }
            else -> null
        }

        private fun limits(): Pair<MathExpr?, MathExpr?> {
            var lower: MathExpr? = null
            var upper: MathExpr? = null
            while (true) {
                if (peek() == "_" && lower == null) { at++; lower = argument() }
                else if (peek() == "^" && upper == null) { at++; upper = argument() }
                else break
            }
            if (peek() == "^" || peek() == "_") fail(MathParse.Problem.TWO_SCRIPTS)
            return lower to upper
        }

        private fun large(): MathExpr? {
            val start = at
            val sign = LARGE[peek()] ?: return null
            at++
            val (lower, upper) = limits()
            if (++depth > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
            val body = if (startsFactor()) product() else null
            depth--
            return MathExpr.Large(sign, lower, upper, body).from(start)
        }

        private fun integral(): MathExpr? {
            val start = at
            val sign = INTEGRALS[peek()] ?: return null
            at++
            if (++depth > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
            val outer = insideIntegral
            insideIntegral = true
            val (lower, upper) = limits()
            val closed = isClosedByDifferential()
            if (closed) awaited++
            val body = if (startsFactor() || closed && SUMS[peek()]?.canLead == true) (if (closed) sum() else product()) else null
            val variable = if (closed) { awaited--; if (!differentialAt(at) || isMultiplied(at)) fail(MathParse.Problem.UNEXPECTED); differential() } else null
            // `\iint x dx dy` ends in as many as it has signs.
            val more = ArrayList<MathExpr.Differential>()
            while (variable != null && more.size + 1 < sign.count && differentialAt(at) && startsVariable(tokens.getOrNull(at + 1)?.text)) more += differential()
            insideIntegral = outer
            depth--
            return MathExpr.Integral(sign, lower, upper, body, variable, more).from(start)
        }

        /** Whether a dx comes for the integral that has just begun, before whatever it stands in ends. */
        private fun isClosedByDifferential(): Boolean {
            var nested = 0
            // Those that are open, each with how many d it may have.
            val open = arrayListOf(1)
            var i = at
            while (i < tokens.size) {
                val text = tokens[i].text
                when {
                    tokens[i].side == Side.LEFT || text == "{" || text in BRACKETS && tokens[i].side == Side.UNKNOWN || text.startsWith("\\begin") -> nested++
                    tokens[i].side == Side.RIGHT || text == "}" || text in BRACKETS.values || text.startsWith("\\end") -> if (--nested < 0) return false
                    nested > 0 -> Unit
                    text in RELATIONS || text == "," || text == ";" || text == "&" || text == "\\\\" -> return false
                    text in INTEGRALS -> open += INTEGRALS.getValue(text).count
                    differentialAt(i, integral = true) -> {
                        // The d has been counted. What it is of may be a letter d as well.
                        fun skip() { if (isVariable(tokens.getOrNull(i + 1)?.text)) i++ }
                        if (!isMultiplied(i)) {
                            if (open.size == 1) return true
                            skip()
                            repeat(open.removeAt(open.lastIndex) - 1) { if (differentialAt(i + 1, integral = true)) { i++; skip() } }
                        } else skip()
                    }
                }
                i++
            }
            return false
        }

        // --------------------------------------------------------------------- dx

        private fun isVariable(text: String?) = text != null && (text.length == 1 && text[0].isLetter() || text.drop(1) in MathSigns.GREEK && text[0] == '\\')

        /** Whether [i] begins a differential. A plain d is one only where one is to be expected. */
        private fun differentialAt(i: Int, integral: Boolean = insideIntegral): Boolean {
            val next = tokens.getOrNull(i + 1)?.text
            return when (tokens.getOrNull(i)?.text) {
                "\\mathrm{d}" -> awaited == 0 || next != "^" && startsVariable(next)
                "d" -> integral && (isVariable(next) || isMultiplied(i) && (next in ACCENTS || next in STYLES)) || i in derivative
                else -> false
            }
        }

        /** In a product of vectors, `E \\cdot dS`, the d is of what is multiplied and ends no integral. */
        private fun isMultiplied(i: Int) = tokens.getOrNull(i - 1)?.text in TIMES

        private fun startsVariable(text: String?) = isVariable(text) || text == "{" || text in ACCENTS || text in STYLES

        private fun differential(): MathExpr.Differential {
            val start = at
            val partial = peek() == "\\partial"
            at++
            // A row of ds is one inside the other.
            if (++depth > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
            return differentialOf(start, partial).also { depth-- }
        }

        private fun differentialOf(start: Int, partial: Boolean): MathExpr.Differential {
            val order = if (take("^")) argument() else null
            if (!startsVariable(peek())) return MathExpr.Differential(null, order, partial).from(start)
            val inner = at
            var of = atom()
            if (take("_")) of = MathExpr.Subscript(of, argument()).from(inner)
            return MathExpr.Differential(of, order, partial).from(start)
        }

        // --------------------------------------------------------- things with scripts

        private fun scripted(): MathExpr {
            val start = at
            var expr = atom()
            var raised = false
            var lowered = false
            var steps = 0
            while (true) {
                if (++steps > DEEPEST) fail(MathParse.Problem.TOO_DEEP)
                val sign = POSTFIXES[peek()]
                if (sign != null) {
                    at++
                    expr = Postfix(expr, sign).from(start)
                    raised = false
                    lowered = false
                } else if (peek() == "^") {
                    at++
                    val special = degreesOrPrimes()
                    if (special != null) {
                        repeat(special.first) { expr = Postfix(expr, special.second).from(start) }
                        raised = false
                        lowered = false
                        continue
                    }
                    if (raised) { at--; fail(MathParse.Problem.TWO_SCRIPTS) }
                    val exponent = argument()
                    expr = MathExpr.Power(expr, exponent).from(start)
                    raised = true
                } else if (peek() == "_") {
                    if (lowered) fail(MathParse.Problem.TWO_SCRIPTS)
                    at++
                    val index = argument()
                    // Written over and under each other, the lower one belongs to the letter.
                    val power = expr
                    expr = if (raised && power is MathExpr.Power) {
                        MathExpr.Power(MathExpr.Subscript(power.base, index).from(start), power.exponent).from(start)
                    } else {
                        MathExpr.Subscript(expr, index).from(start)
                    }
                    lowered = true
                } else return expr
            }
        }

        /** The ring of a degree and the strokes of a prime are raised, but are no power. */
        private fun degreesOrPrimes(): Pair<Int, Postfix.Sign>? {
            val braced = peek() == "{"
            var i = at + if (braced) 1 else 0
            val text = tokens.getOrNull(i)?.text
            val sign = when (text) { "\\circ" -> Postfix.Sign.DEGREE; "\\prime" -> Postfix.Sign.PRIME; "+" -> Postfix.Sign.FROM_ABOVE; "-" -> Postfix.Sign.FROM_BELOW; else -> return null }
            var count = 1
            i++
            while (braced && (sign == Postfix.Sign.DEGREE || sign == Postfix.Sign.PRIME) && tokens.getOrNull(i)?.text == text) { count++; i++ }
            if (braced && tokens.getOrNull(i++)?.text != "}") return null
            // `2^-1` without its braces is something else.
            if (!braced && (sign == Postfix.Sign.FROM_ABOVE || sign == Postfix.Sign.FROM_BELOW) && tokens.getOrNull(i)?.text.let { it != null && it != "}" }) return null
            at = i
            return count to sign
        }

        /** What stands raised, lowered or in a command's braces: a whole expression in braces, or one sign. */
        private fun argument(): MathExpr {
            val start = at
            if (peek() == "{") return braces()
            val text = peek() ?: fail(MathParse.Problem.NOT_CLOSED)
            if (text.length == 1 && text[0].isDigit()) { at++; return MathExpr.Number(text).from(start) }
            if (text in CLOSING || text in BRACKETS) fail(MathParse.Problem.UNEXPECTED)
            return within { atom() }
        }

        private fun braces(): MathExpr {
            val start = at
            expect("{")
            if (take("}")) return MathExpr.Missing().from(start)
            return within { listing() }.also { expect("}") }
        }

        // ------------------------------------------------------------------ single things

        private fun atom(): MathExpr {
            val start = at
            val token = tokens.getOrNull(at) ?: fail(MathParse.Problem.NOT_CLOSED)
            val text = token.text
            if (differentialAt(at) && (awaited == 0 || isMultiplied(at))) return differential()
            if (text.length == 1 && (text[0].isDigit() || text == "." && peek(1)?.singleOrNull()?.isDigit() == true && token.side == Side.UNKNOWN)) return number()
            if (text.length == 1 && text[0].isLetter()) { at++; return MathExpr.Symbol(text).from(start) }
            if (text == "{") return braces()
            if (token.side == Side.LEFT || text in BRACKETS || text == "|" || text == "\\|") return group()
            if (text.startsWith("\\begin{")) return matrix()
            if (text.startsWith("\\text{") || text.startsWith("\\mathrm{")) {
                at++
                val word = text.substring(text.indexOf('{') + 1, text.length - 1).trim()
                return when {
                    word.isEmpty() -> MathExpr.Missing()
                    word.length == 1 && word[0].isLetter() && text.startsWith("\\mathrm") -> MathExpr.Symbol(word)
                    word.any { it in "{}\\" } -> { at = start; fail(MathParse.Problem.UNKNOWN_SIGN) }
                    else -> MathExpr.Word(word)
                }.from(start)
            }
            at++
            return when (text) {
                "\\frac" -> fraction()
                "\\binom" -> MathExpr.Binomial(argument(), argument())
                "\\sqrt" -> {
                    val degree = if (peek() == "[") { at++; within { listing() }.also { expect("]") } } else null
                    MathExpr.Root(argument(), degree)
                }
                // `v = ?`
                "\\square", "?" -> MathExpr.Missing()
                "\\partial" -> { at = start; differential() }
                in ACCENTS -> MathExpr.Accent(ACCENTS.getValue(text), argument())
                in STYLES -> {
                    val inside = argument()
                    val symbol = inside as? MathExpr.Symbol ?: run { at = start; fail(MathParse.Problem.UNEXPECTED) }
                    MathExpr.Symbol(symbol.name, STYLES.getValue(text))
                }
                else -> {
                    val name = text.drop(1)
                    if (text[0] == '\\' && name in MathSigns.SYMBOLS) MathExpr.Symbol(name)
                    else { at = start; fail(if (isKnown()) MathParse.Problem.UNEXPECTED else MathParse.Problem.UNKNOWN_SIGN) }
                }
            }.from(start)
        }

        /** `dy/dx`: with a d at the head of both, they are differentials and not letters. */
        private fun fraction(): MathExpr {
            if (peek() == "{" && peek(1) in D) {
                var i = at + 1
                var nested = 1
                while (i < tokens.size && nested > 0) { when (tokens[i].text) { "{" -> nested++; "}" -> nested-- }; i++ }
                if (tokens.getOrNull(i)?.text == "{" && tokens.getOrNull(i + 1)?.text in D && startsVariable(tokens.getOrNull(i + 2)?.text)) {
                    derivative += at + 1
                    derivative += i + 1
                }
            }
            return MathExpr.Fraction(argument(), argument())
        }

        private fun number(): MathExpr {
            val start = at
            val digits = StringBuilder()
            fun digit(ahead: Int = 0) = peek(ahead)?.singleOrNull()?.isDigit() == true
            fun digits() { while (digit()) digits.append(tokens[at++].text) }
            digits()
            if (peek() == "." && tokens[at].side == Side.UNKNOWN && digit(1) || decimalComma && peek() == "," && digit(1)) {
                at++
                digits.append('.')
                digits()
            } else if (peek() == "{" && peek(1) == "," && peek(2) == "}" && digit(3)) {
                at += 3
                digits.append('.')
                digits()
            }
            return MathExpr.Number(digits.toString()).from(start)
        }

        private fun group(): MathExpr {
            val start = at
            val opening = tokens[at++]
            val open = LEFT[opening.text] ?: run { at = start; fail(MathParse.Problem.UNEXPECTED) }
            val isBar = (opening.text == "|" || opening.text == "\\|") && opening.side == Side.UNKNOWN
            var body = within(bar = opening.text.takeIf { isBar }) {
                if (peek() in BRACKETS.values || tokens.getOrNull(at)?.side == Side.RIGHT) MathExpr.Missing().from(at) else listing()
            }
            val closing = tokens.getOrNull(at) ?: fail(MathParse.Problem.NOT_CLOSED)
            val close = RIGHT[closing.text] ?: fail(MathParse.Problem.UNEXPECTED)
            if (isBar && closing.text != opening.text) fail(MathParse.Problem.UNEXPECTED)
            at++
            val plain = body as? MathExpr.Matrix
            if (plain?.kind == MathExpr.Matrix.Kind.PLAIN) {
                val kind = when {
                    open == Bracket.CURLY && close == Bracket.NONE -> MathExpr.Matrix.Kind.CASES
                    open != close -> null
                    else -> when (open) {
                        Bracket.ROUND -> MathExpr.Matrix.Kind.ROUND
                        Bracket.SQUARE -> MathExpr.Matrix.Kind.SQUARE
                        Bracket.CURLY -> MathExpr.Matrix.Kind.CURLY
                        Bracket.BAR -> MathExpr.Matrix.Kind.BAR
                        Bracket.DOUBLE_BAR -> MathExpr.Matrix.Kind.DOUBLE_BAR
                        else -> null
                    }
                }
                if (kind != null) return MathExpr.Matrix(plain.rows, kind, plain.bar).from(start)
            }
            return MathExpr.Group(open, body, close).from(start)
        }

        private fun matrix(): MathExpr {
            val start = at
            val name = tokens[at++].text.substring(7).dropLast(1)
            val kind = if (name == "array") MathExpr.Matrix.Kind.PLAIN else MathExpr.Matrix.Kind.entries.firstOrNull { it.environment == name }
                ?: run { at = start; fail(MathParse.Problem.UNKNOWN_SIGN) }
            var bar: Int? = null
            if (name == "array" && take("{")) {
                var columns = 0
                while (!take("}")) { if (at >= tokens.size) fail(MathParse.Problem.NOT_CLOSED); if (tokens[at].text == "|") { if (columns > 0) bar = columns } else columns++; at++ }
            }
            val rows = arrayListOf(ArrayList<MathExpr>())
            while (true) {
                // Written by hand, the bar is a column by itself.
                if (peek() == "|" && tokens.getOrNull(at + 1)?.text.let { it == "&" || it == "\\\\" || it?.startsWith("\\end{") == true }) { at++; if (rows.last().isNotEmpty()) bar = rows.last().size; if (take("&")) continue }
                val cell = if (peek() == "&" || peek() == "\\\\" || peek()?.startsWith("\\end{") == true) MathExpr.Missing().from(at) else within { listing() }
                rows.last() += cell
                if (take("&")) continue
                if (take("\\\\")) {
                    if (peek()?.startsWith("\\end{") == true) break
                    rows += ArrayList<MathExpr>()
                    continue
                }
                break
            }
            expect("\\end{$name}")
            val width = rows.maxOf { it.size }
            return MathExpr.Matrix(rows.map { row -> row + List(width - row.size) { MathExpr.Missing() } }, kind, bar?.takeIf { it < width }).from(start)
        }
    }

    private companion object {
        /** Deeper than anybody writes, and far from what a device's stack holds. */
        const val DEEPEST = 60
        const val LONGEST = 4_000

        val LINED = setOf("aligned", "align", "gathered", "gather", "split", "eqnarray", "equation", "multline")
        val D = setOf("d", "\\mathrm{d}", "\\partial")
        val RELATIONS = MathExpr.Relation.Sign.entries.associateBy { it.latex }
        val SUMS = MathExpr.Sum.Sign.entries.associateBy { it.latex }
        val TIMES = Times.entries.filter { it != Times.NOTHING }.associateBy { it.latex }
        val LARGE = MathExpr.Large.Sign.entries.associateBy { "\\${it.command}" }
        val INTEGRALS = MathExpr.Integral.Sign.entries.associateBy { "\\${it.command}" }
        val ACCENTS = MathExpr.Accent.Kind.entries.associateBy { "\\${it.command}" }
        val STYLES = MathExpr.Symbol.Style.entries.filter { it.command != null }.associateBy { "\\${it.command}" }
        val POSTFIXES = mapOf("!" to Postfix.Sign.FACTORIAL, "\\%" to Postfix.Sign.PERCENT, "'" to Postfix.Sign.PRIME, "\\circ" to Postfix.Sign.DEGREE)

        /** What opens, with what usually closes it. */
        val BRACKETS = mapOf("(" to ")", "[" to "]", "\\{" to "\\}", "\\langle" to "\\rangle", "\\lfloor" to "\\rfloor", "\\lceil" to "\\rceil")
        val LEFT = mapOf(
            "." to Bracket.NONE, "(" to Bracket.ROUND, "[" to Bracket.SQUARE, "]" to Bracket.SQUARE, "\\{" to Bracket.CURLY, "\\langle" to Bracket.ANGLE, "<" to Bracket.ANGLE,
            "|" to Bracket.BAR, "\\|" to Bracket.DOUBLE_BAR, "\\lfloor" to Bracket.FLOOR, "\\lceil" to Bracket.CEILING,
        )
        val RIGHT = mapOf(
            "." to Bracket.NONE, ")" to Bracket.ROUND, "]" to Bracket.SQUARE, "\\}" to Bracket.CURLY, "\\rangle" to Bracket.ANGLE, ">" to Bracket.ANGLE,
            "|" to Bracket.BAR, "\\|" to Bracket.DOUBLE_BAR, "\\rfloor" to Bracket.FLOOR, "\\rceil" to Bracket.CEILING,
        )
        val CLOSING = BRACKETS.values.toSet() + setOf("}", ",", ";", "&", "\\\\")
        val NEVER_FIRST = setOf("^", "_", ".", "\\prime") + POSTFIXES.keys
        val KNOWN = CLOSING + NEVER_FIRST + RELATIONS.keys + SUMS.keys + TIMES.keys + LARGE.keys + INTEGRALS.keys + ACCENTS.keys + STYLES.keys + BRACKETS.keys +
            setOf("\\|", "\\frac", "\\binom", "\\sqrt", "\\square", "\\partial") + MathSigns.SYMBOLS.map { "\\$it" } + MathSigns.LATEX_FUNCTIONS.map { "\\$it" }
    }
}
