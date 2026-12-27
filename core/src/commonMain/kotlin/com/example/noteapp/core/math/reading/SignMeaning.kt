package com.example.noteapp.core.math.reading

/** Which shape each sign has that the network does not tell from another: see [SymbolGuess]. */
internal object SignMeaning {
    private val SHAPES: Map<String, String> = buildMap {
        for (letter in SignShape.EITHER_CASE) put(letter.uppercase(), letter)
        put("\\times", "x"); put("\\cup", "u"); put("\\nu", "v"); put("\\lor", "v"); put("\\kappa", "k")
        put("o", "0"); put("O", "0"); put("\\circ", "0"); put(".", "\\cdot"); put("'", "/")
        put("\\varepsilon", "\\epsilon"); put("\\in", "\\epsilon"); put("\\varphi", "\\phi"); put("\\Phi", "\\phi")
        put("\\Theta", "\\theta"); put("\\Psi", "\\psi"); put("\\land", "\\Lambda"); put("\\sum", "\\Sigma"); put("\\prod", "\\Pi"); put("\\frac", "-"); put("L", "\\angle")
    }

    fun shapeOf(sign: String): String = SHAPES[sign] ?: sign
}

/** The signs a person can choose from, in the groups they are shown in. */
object MathSignChoices {
    val DIGITS: List<String> = "0123456789".map(Char::toString)
    val OPERATORS: List<String> = listOf(
        "+", "-", "\\cdot", "\\times", "\\div", "/", "\\pm", "\\mp", "=", "\\ne", "<", ">", "\\le", "\\ge", "\\approx", "\\sim", "\\equiv", "\\cong", "\\propto",
        "(", ")", "[", "]", "\\{", "\\}", "|", ".", ",", ":", ";", "!", "'", "\\%", "\\circ", "\\frac", "\\sqrt", "\\sum", "\\prod", "\\int", "\\oint", "\\infty", "\\partial", "\\nabla",
        "\\to", "\\mapsto", "\\Rightarrow", "\\Leftrightarrow", "\\in", "\\notin", "\\subset", "\\subseteq", "\\cup", "\\cap", "\\setminus", "\\emptyset", "\\forall", "\\exists",
        "\\neg", "\\land", "\\lor", "\\perp", "\\angle", "\\hbar", "\\mathbb{N}", "\\mathbb{Z}", "\\mathbb{Q}", "\\mathbb{R}", "\\mathbb{C}",
    )
    val SMALL: List<String> = ('a'..'z').map(Char::toString)
    val CAPITAL: List<String> = ('A'..'Z').map(Char::toString)
    val GREEK: List<String> = ("alpha beta gamma delta varepsilon zeta eta theta kappa lambda mu nu xi pi rho sigma tau varphi psi omega " +
        "Gamma Delta Theta Lambda Xi Pi Sigma Phi Psi Omega").split(' ').map { "\\$it" }
}
