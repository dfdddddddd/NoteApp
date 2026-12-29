package com.example.noteapp.core.math

/**
 * One sign of LaTeX: a digit, a letter, a command. [text] is the one spelling used for it here,
 * whichever of several it had, and [start] until [end] is where it was.
 */
class MathToken(val text: String, val start: Int, val end: Int, val side: Side = Side.UNKNOWN) {
    /** Said by `\left` and `\right`. A bar looks the same on both sides. */
    enum class Side { UNKNOWN, LEFT, RIGHT }
    override fun toString() = text
}

/** Cuts LaTeX into signs. It fails on nothing: what makes no sense is for [MathParser] to say. */
object MathLexer {
    fun tokens(latex: String): List<MathToken> {
        val out = ArrayList<MathToken>()
        var at = 0
        var side = MathToken.Side.UNKNOWN
        fun put(text: String, end: Int) {
            out += MathToken(text, at, end, side)
            side = MathToken.Side.UNKNOWN
        }
        while (at < latex.length) {
            val c = latex[at]
            if (c == '\\') {
                var end = at + 1
                while (end < latex.length && latex[end].isAsciiLetter()) end++
                if (end == at + 1) end = minOf(at + 2, latex.length)
                val command = latex.substring(at, end)
                when (val name = command.drop(1)) {
                    in IGNORED -> Unit
                    "left", "bigl", "Bigl", "biggl", "Biggl" -> side = MathToken.Side.LEFT
                    "right", "bigr", "Bigr", "biggr", "Biggr" -> side = MathToken.Side.RIGHT
                    "begin", "end", "text", "textrm", "mathrm", "operatorname", "textnormal" -> {
                        val argument = braced(latex, end)
                        if (argument == null) put(command, end) else {
                            end = argument.last + 2
                            val inside = latex.substring(argument.first, argument.last + 1)
                            val kind = if (name == "begin" || name == "end") name else if (name.startsWith("text")) "text" else "mathrm"
                            put(if (kind == "mathrm" && (inside == "Re" || inside == "Im")) "\\$inside" else "\\$kind{${inside.removeSuffix("*")}}", end)
                        }
                    }
                    else -> put(ALIASES[command] ?: command, end)
                }
                at = end
                continue
            }
            var end = at + 1
            if (c.isAsciiLetter()) {
                // Typed by hand, "sin" is meant as the sine. A recogniser puts spaces between letters.
                while (end < latex.length && latex[end].isAsciiLetter()) end++
                val run = latex.substring(at, end)
                if (run == "Re" || run == "Im") {
                    put("\\$run", end)
                    at = end
                    continue
                }
                if (run in MathSigns.FUNCTIONS) {
                    put(if (run in MathSigns.LATEX_FUNCTIONS) "\\$run" else "\\mathrm{$run}", end)
                    at = end
                    continue
                }
                end = at + 1
            }
            when {
                c.isWhitespace() || c == '~' || c == '$' -> Unit
                c in RAISED -> { put("^", end); put(RAISED.getValue(c), end) }
                else -> put(ALIASES[c.toString()] ?: c.toString(), end)
            }
            at = end
        }
        return out
    }

    /** What is between the braces that open at or after [from], or null when none do or they never close. */
    private fun braced(latex: String, from: Int): IntRange? {
        var at = from
        while (at < latex.length && latex[at] == ' ') at++
        if (at >= latex.length || latex[at] != '{') return null
        val first = at + 1
        var depth = 0
        while (at < latex.length) {
            if (latex[at] == '{') depth++
            if (latex[at] == '}' && --depth == 0) return first until at
            at++
        }
        return null
    }

    private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

    private val IGNORED = setOf(
        ",", ";", ":", "!", " ", ">", "quad", "qquad", "displaystyle", "textstyle", "scriptstyle", "limits", "nolimits",
        "big", "Big", "bigg", "Bigg", "thinspace", "medspace", "thickspace", "nonumber", "notag",
    )

    private val RAISED = mapOf('⁰' to "0", '¹' to "1", '²' to "2", '³' to "3", '⁴' to "4", '⁵' to "5", '⁶' to "6", '⁷' to "7", '⁸' to "8", '⁹' to "9", 'ⁿ' to "n")

    private val ALIASES: Map<String, String> = buildMap {
        fun same(to: String, vararg from: String) = from.forEach { put(it, to) }
        same("-", "−", "–"); same("\\cdot", "·", "⋅", "∙", "\\bullet"); same("\\times", "×"); same("\\div", "÷"); same("*", "\\ast", "∗")
        same("\\pm", "±"); same("\\mp", "∓"); same("\\frac", "\\dfrac", "\\tfrac", "\\cfrac"); same("\\binom", "\\dbinom", "\\tbinom")
        same("\\ne", "\\neq", "≠"); same("\\le", "\\leq", "\\leqslant", "\\leqq", "≤"); same("\\ge", "\\geq", "\\geqslant", "\\geqq", "≥")
        same(":", "\\colon"); same("<", "\\lt"); same(">", "\\gt"); same("\\approx", "≈", "\\doteq"); same("\\sim", "∼"); same("\\equiv", "≡"); same("\\cong", "≅")
        same("\\to", "\\rightarrow", "\\longrightarrow", "→"); same("\\Rightarrow", "\\implies", "\\Longrightarrow", "⇒")
        same("\\Leftrightarrow", "\\iff", "\\Longleftrightarrow", "⇔"); same("\\in", "∈"); same("\\notin", "∉"); same("\\subset", "⊂"); same("\\subseteq", "⊆")
        same("\\cup", "∪"); same("\\cap", "∩"); same("\\setminus", "\\backslash"); same("\\land", "\\wedge", "∧"); same("\\lor", "\\vee", "∨")
        same("\\perp", "⊥", "\\bot"); same("\\parallel", "∥"); same("\\propto", "∝"); same("\\mapsto", "↦")
        same("\\{", "\\lbrace"); same("\\}", "\\rbrace"); same("[", "\\lbrack"); same("]", "\\rbrack")
        same("|", "\\vert", "\\lvert", "\\rvert"); same("\\|", "\\Vert", "\\lVert", "\\rVert", "‖")
        same("\\langle", "⟨", "〈"); same("\\rangle", "⟩", "〉"); same("\\%", "%"); same("\\circ", "°", "\\degree"); same("'", "′", "’")
        same("\\infty", "∞"); same("\\emptyset", "\\varnothing", "∅"); same("\\hbar", "ℏ"); same("\\nabla", "∇"); same("\\forall", "∀"); same("\\exists", "∃")
        same("\\dots", "\\ldots", "…", "\\dotsc"); same("\\cdots", "⋯", "\\dotsb"); same("\\neg", "\\lnot", "¬"); same("\\triangle", "△")
        same("\\sqrt", "√"); same("\\sum", "∑"); same("\\prod", "∏"); same("\\int", "∫"); same("\\iint", "∬"); same("\\iiint", "∭"); same("\\oint", "∮"); same("\\partial", "∂")
        same("\\square", "\\Box", "□"); same("\\hat", "\\widehat"); same("\\tilde", "\\widetilde")
        same("\\mathbf", "\\boldsymbol", "\\bm"); same("\\mathcal", "\\mathscr")
        put("ϕ", "\\phi"); put("ε", "\\varepsilon"); put("ϵ", "\\epsilon"); put("Ω", "\\Omega"); put("µ", "\\mu"); put("∆", "\\Delta")
        "αβγδζηθικλμνξπρστυφχψωΓΔΘΛΞΠΣΥΦΨ".toList().zip(
            ("alpha beta gamma delta zeta eta theta iota kappa lambda mu nu xi pi rho sigma tau upsilon varphi chi psi omega " +
                "Gamma Delta Theta Lambda Xi Pi Sigma Upsilon Phi Psi").split(' '),
        ) { letter, name -> put(letter.toString(), "\\$name") }
    }
}
