package com.example.noteapp.core.assistant

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.check.MathSolver
import com.example.noteapp.core.math.check.SolvedStep
import com.example.noteapp.core.math.check.has

/**
 * A problem told in words, as equations. The language model only says which: they are solved by the app's own rules,
 * which do not make up numbers.
 *
 * @param unknowns each letter and what it stands for.
 * @param solution null when the app cannot solve them itself.
 */
class WordProblem(val unknowns: List<Pair<String, String>>, val equations: List<MathExpr>, val solution: List<SolvedStep>?) {
    companion object {
        internal const val INSTRUCTION: String =
            "This is a problem told in words. Turn it into equations, and do not solve it. Answer in exactly this form and with nothing else:\n" +
                "LET\nx = what it stands for, and its unit\nEQUATIONS\none equation on each line\nFIND\nx\n" +
                "Use as few unknowns as you can, best only one, each a single letter. Write the equations in LaTeX without dollar signs, with numbers and these letters only: " +
                "no units and no words in them. Change all quantities to units that go together first. " +
                "Say what the letters stand for in the language of the problem. If it is no such problem, answer only NONE."

        /** Null when the answer is not in the form that was asked for. */
        fun read(answer: String): WordProblem? {
            var part = ""
            val unknowns = ArrayList<Pair<String, String>>()
            val lines = ArrayList<String>()
            for (raw in answer.lines()) {
                val line = raw.trim().trim('*', '`').removePrefix("- ").trim()
                val name = line.trimEnd(':').uppercase()
                when {
                    line.isEmpty() -> Unit
                    name in PARTS -> part = name
                    part == "LET" -> line.split('=', ':', limit = 2).map { it.trim(' ', '$') }.takeIf { it.size == 2 && it[0].length in 1..12 }?.let { unknowns += it[0] to it[1] }
                    part == "EQUATIONS" -> lines += line.replace("$", "").removePrefix("\\[").removeSuffix("\\]").trim().trimEnd('.', ';').removeSuffix("\\\\")
                }
            }
            val equations = lines.map { line -> MathParser().parse(line).orNull()?.takeUnless { it.has { part -> part is MathExpr.Missing } } ?: return null }
            if (equations.isEmpty() || equations.any { it !is MathExpr.Relation }) return null
            return WordProblem(unknowns, equations, MathSolver.solve(equations))
        }

        private val PARTS = setOf("LET", "EQUATIONS", "FIND")
    }
}
