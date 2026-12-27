package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.test.Test
import kotlin.test.assertEquals

class MatricesTest {
    private fun m(rows: String) = "\\begin{pmatrix}${rows.replace(";", "\\\\").replace(",", "&")}\\end{pmatrix}"
    /** `[1,2;3,4]` stands for a matrix here. */
    private fun latex(line: String) = Regex("\\[([^\\]]*)]").replace(line) { m(it.groupValues[1]) }.replace("->", "\\vec ")
    private fun LineCheck.told() = listOfNotNull(verdict.name, slip?.name, part?.let { "at " + MathPrinter.latex(it) }, instead?.let { "not " + MathPrinter.latex(it) }).joinToString(" ")
    private fun told(vararg lines: String) {
        val expected = lines.map { it.substringAfter("::").trim().let(::latex).let { text -> text } }
        val checks = WorkingChecker().check(lines.map { MathParser().parse(latex(it.substringBefore("::").trim())).orNull() })
        assertEquals(expected.joinToString("\n"), checks.joinToString("\n") { it.told() }, lines.joinToString(" | "))
    }

    @Test fun sumsAndProducts() {
        told("[1,2;3,4] + [5,6;7,8] = [6,8;10,12] :: RIGHT")
        told("[1,2;3,4] \\cdot [5,6;7,8] = [1\\cdot5+2\\cdot7,1\\cdot6+2\\cdot8;3\\cdot5+4\\cdot7,3\\cdot6+4\\cdot8] = [19,22;43,50] :: RIGHT")
        told("A = [1,2;3,4] :: START", "B = [5,6;7,8] :: START", "A B :: START", "= [19,22;43,50] :: RIGHT", "B A = [23,34;31,46] :: RIGHT", "2A - B = [-3,-2;-1,0] :: RIGHT")
        told("A = [1,2;3,4], B = [0,1;1,0] :: START", "AB = [2,1;4,3] :: RIGHT", "A^T = [1,3;2,4] :: RIGHT", "A^2 = [7,10;15,22] :: RIGHT")
        told("[1,2,0;0,1,1] [1;2;3] = [5;5] :: RIGHT")
        told("[x,1;0,x]^2 = [x^2,2x;0,x^2] :: RIGHT")
        told("C = [1,2;3,4] [5;6] = [17;39] :: RIGHT", "C^T C = 1810 :: RIGHT")
        told("[1,2;3,4] - \\lambda E = [1-\\lambda,2;3,4-\\lambda] :: RIGHT")
    }

    @Test fun slipsWithTables() {
        told("[1,2;3,4] + [5,6;7,8] = [6,8;11,12] :: WRONG NUMBER at 11 not \\begin{pmatrix}6&8\\\\10&12\\end{pmatrix}")
        told("[1,2;3,4] - [5,6;7,8] = [-4,-4;4,-4] :: WRONG SIGN at 4 not \\begin{pmatrix}-4&-4\\\\-4&-4\\end{pmatrix}")
        told("[1,2;3,4] [5,6;7,8] = [5,12;21,32] :: WRONG ENTRY_BY_ENTRY at \\begin{pmatrix}5&12\\\\21&32\\end{pmatrix}")
        told("[1,2;3,4]^2 = [1,4;9,16] :: WRONG ENTRY_BY_ENTRY at \\begin{pmatrix}1&4\\\\9&16\\end{pmatrix}")
        told("[1,2;3,4] [5,6;7,8] = [23,34;31,46] :: WRONG ORDER at \\begin{pmatrix}23&34\\\\31&46\\end{pmatrix}")
        told("[1,2;3,4] [5,6;7,8] = [1,1;1,1] :: WRONG at \\begin{pmatrix}1&1\\\\1&1\\end{pmatrix}", "= [1,1;1,1] :: RIGHT")
        told("[1,2;3,4] + [1;2] = [2,4;4,6] :: WRONG SIZES at \\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}+\\begin{pmatrix}1\\\\2\\end{pmatrix}")
        told("[1,2;3,4] [1,2,3] = [1,2] :: WRONG SIZES at \\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}\\begin{pmatrix}1&2&3\\end{pmatrix}")
        told("[1,2;3,4] [1;2] = [5,11] :: WRONG SIZES at \\begin{pmatrix}5&11\\end{pmatrix}")
    }

    @Test fun determinantsAndInverses() {
        told("\\begin{vmatrix}1&2\\\\3&4\\end{vmatrix} = 1 \\cdot 4 - 2 \\cdot 3 = -2 :: RIGHT")
        told("A = [1,2;3,4] :: START", "\\det A = 4 + 6 = 10 :: WRONG DETERMINANT at 4+6")
        told("A = [2,0,1;1,3,2;1,1,1] :: START", "|A| = 2(3 - 2) - 0 + 1(1 - 3) = 0 :: RIGHT")
        told("A = [1,2;3,4] :: START", "A^{-1} = \\frac{1}{-2} [4,-2;-3,1] = [-2,1;1.5,-0.5] :: RIGHT", "A A^{-1} = [1,0;0,1] :: RIGHT")
        told("[1,2;3,4]^{-1} = [4,-2;-3,1] :: WRONG NO_DETERMINANT at \\begin{pmatrix}4&-2\\\\-3&1\\end{pmatrix}")
        told("[1,2;2,4]^{-1} = [4,-2;-2,1] :: UNCLEAR")
        told("\\det [1,2,3;4,5,6] = 3 :: WRONG SIZES at \\det\\begin{pmatrix}1&2&3\\\\4&5&6\\end{pmatrix}")
    }

    @Test fun vectors() {
        told("->a = (1, 2, 2) :: START", "->b = (3; 0; 4) :: START", "->a \\cdot ->b = 3 + 0 + 8 = 11 :: RIGHT", "|->a| = \\sqrt{1 + 4 + 4} = 3 :: RIGHT", "|->b| = 25 :: WRONG NO_ROOT at 25",
            "\\cos \\varphi = \\frac{->a \\cdot ->b}{|->a||->b|} = \\frac{11}{15} :: RIGHT", "->a \\times ->b = (8, 2, -6) :: RIGHT")
        told("->a = (1, 2, 2), ->b = (3, 0, 4) :: START", "->a \\times ->b = (8, -2, -6) :: WRONG MIDDLE_SIGN at (8, -2, -6)")
        told("[1;2;2] \\times [3;0;4] = [-8;-2;6] :: WRONG ORDER at \\begin{pmatrix}-8\\\\-2\\\\6\\end{pmatrix}")
        told("\\binom{1}{2} + \\vec a = \\binom{4}{6} :: UNCLEAR")
        told("->u = \\binom{1}{2} :: START", "->u + \\binom{3}{4} = \\binom{4}{6} :: RIGHT", "->u + \\binom{3}{4} = \\binom{4}{7} :: WRONG NUMBER at 7 not \\binom{4}{6}")
        told("->a = (1, 2) :: START", "->a \\cdot (2, 1) = (2, 2) :: WRONG SIZES at (2, 2)", "->a = 5 :: WRONG SIZES at 5")
        told("->a = (x, 2, 1) :: START", "->a \\cdot (2, 1, -4) = 0 :: START", "2x + 2 - 4 = 0 :: RIGHT", "x = 1 :: RIGHT")
    }

    @Test fun equationsForWhatStandsInThem() {
        told("[2,1;1,3] [x;y] = [3;5] :: START", "[2x+y;x+3y] = [3;5] :: RIGHT", "x = 4/5, y = 7/5 :: RIGHT")
        told("[2,1;1,3] [x;y] = [3;5] :: START", "[2x+y;x-3y] = [3;5] :: WRONG")
        told("A = [2,1;1,2] :: START", "\\det(A - \\lambda E) = 0 :: START", "(2-\\lambda)^2 - 1 = 0 :: RIGHT", "\\lambda = 1, \\lambda = 3 :: RIGHT")
        told("A = [2,1;1,2] :: START", "\\det(A - \\lambda E) = (2-\\lambda)^2 - 1 = 0 :: START", "\\lambda = 1 \\lor \\lambda = 3 :: RIGHT")
        told("A = [2,1;1,2] :: START", "\\det(A - \\lambda E) = (2-\\lambda)^2 + 1 = 0 :: WRONG DETERMINANT at (2-\\lambda)^{2}+1")
    }

    @Test fun otherWorkingsAreLeftAlone() {
        told("\\begin{cases}x + y = 3\\\\x - y = 1\\end{cases} :: START", "x = 2, y = 1 :: RIGHT")
        told("->F = m ->a :: UNCLEAR", "2x = 4 :: START", "x = 2 :: RIGHT")
        told("A = [1,2;3,4] :: START", "2x + 3 = 11 :: START", "2x = 14 :: WRONG NUMBER at 14 not 2x=8")
    }

    private fun lines(vararg lines: String) = lines.map { MathParser().parse(latex(it)).orNull()!! }
    private fun solved(vararg lines: String, steps: String) = assertEquals(steps.trimIndent().lines().joinToString("\n") { latex(it) },
        MatrixSolver.solve(lines(*lines))?.joinToString("\n") { "${it.step} ${MathPrinter.latex(it.line)}" }, lines.joinToString(" | "))

    @Test fun solutionsOfSumsAndProducts() {
        solved("A = [1,2;3,4]", "B = [5,6;7,8]", "A + 2B", steps = """
            GIVEN A+2B
            SUBSTITUTE_KNOWN =[1,2;3,4]+2[5,6;7,8]
            EACH_TIMES =[1,2;3,4]+[10,12;14,16]
            EACH_ADDED =[1+10,2+12;3+14,4+16]
            ADDED_UP =[11,14;17,20]""")
        solved("[1,2;3,4] \\cdot [5;6]", steps = """
            GIVEN [1,2;3,4]\cdot[5;6]
            ROWS_BY_COLUMNS =[1\cdot5+2\cdot6;3\cdot5+4\cdot6]
            ADDED_UP =[17;39]""")
        solved("[1,2;0,1]^3", steps = """
            GIVEN [1,2;0,1]^{3}
            AS_PRODUCT =[1,2;0,1]\cdot[1,2;0,1]\cdot[1,2;0,1]
            ROWS_BY_COLUMNS =[1\cdot1+2\cdot0,1\cdot2+2\cdot1;0\cdot1+1\cdot0,0\cdot2+1\cdot1]\cdot[1,2;0,1]
            ADDED_UP =[1,4;0,1]\cdot[1,2;0,1]
            ROWS_BY_COLUMNS =[1\cdot1+4\cdot0,1\cdot2+4\cdot1;0\cdot1+1\cdot0,0\cdot2+1\cdot1]
            ADDED_UP =[1,6;0,1]""")
        solved("[1,2;3,4]^T", steps = "GIVEN [1,2;3,4]^{T}\nTRANSPOSE =[1,3;2,4]")
    }

    @Test fun solutionsOfDeterminantsAndInverses() {
        solved("\\det [1,2;3,4]", steps = "GIVEN \\det[1,2;3,4]\nDETERMINANT =1\\cdot4-2\\cdot3\nRESULT =-2")
        solved("|A|", "A = [2,0,1;1,3,2;1,1,1]", "|A|", steps = """
            GIVEN \left|A\right|
            SUBSTITUTE_KNOWN =\begin{vmatrix}2&0&1\\1&3&2\\1&1&1\end{vmatrix}
            EXPAND =2\cdot\begin{vmatrix}3&2\\1&1\end{vmatrix}+1\cdot\begin{vmatrix}1&3\\1&1\end{vmatrix}
            DETERMINANT =2\cdot(3\cdot1-2\cdot1)+1\cdot\begin{vmatrix}1&3\\1&1\end{vmatrix}
            DETERMINANT =2\cdot(3\cdot1-2\cdot1)+1\cdot(1\cdot1-3\cdot1)
            RESULT =0""")
        solved("[1,2;3,4]^{-1}", steps = """
            GIVEN [1,2;3,4]^{-1}
            DETERMINANT \begin{vmatrix}1&2\\3&4\end{vmatrix}=1\cdot4-2\cdot3=-2
            INVERSE =\frac{1}{-2}\cdot[4,-2;-3,1]
            EACH_TIMES =[-2,1;\frac{3}{2},-\frac{1}{2}]""")
        solved("[1,2;2,4]^{-1}", steps = """
            GIVEN [1,2;2,4]^{-1}
            DETERMINANT \begin{vmatrix}1&2\\2&4\end{vmatrix}=1\cdot4-2\cdot2=0
            NO_INVERSE \begin{vmatrix}1&2\\2&4\end{vmatrix}=0""")
    }

    @Test fun solutionsWithVectors() {
        solved("->a = (1, 2, 2)", "->b = (3, 0, 4)", "->a \\cdot ->b", steps = """
            GIVEN \vec{a}\cdot\vec{b}
            SUBSTITUTE_KNOWN =(1, 2, 2)\cdot(3, 0, 4)
            DOT =1\cdot3+2\cdot0+2\cdot4
            RESULT =11""")
        solved("(1, 2, 2) \\times (3, 0, 4)", steps = """
            GIVEN (1, 2, 2)\times(3, 0, 4)
            CROSS =(2\cdot4-2\cdot0, 2\cdot3-1\cdot4, 1\cdot0-2\cdot3)
            ADDED_UP =(8, 2, -6)""")
        solved("->a = (1, 2, 2)", "|->a|", steps = """
            GIVEN \left|\vec{a}\right|
            SUBSTITUTE_KNOWN =\left|(1, 2, 2)\right|
            LENGTH =\sqrt{1^{2}+2^{2}+2^{2}}
            RESULT =3""")
    }

    @Test fun solutionsOfEquations() {
        solved("[2,1;1,3] [x;y] = [3;5]", steps = """
            GIVEN [2,1;1,3][x;y]=[3;5]
            ROWS_BY_COLUMNS [2x+1y;1x+3y]=[3;5]
            ADDED_UP [2x+y;x+3y]=[3;5]
            AS_EQUATIONS \begin{cases}2x+y=3\\x+3y=5\end{cases}
            ELIMINATE 5x=4
            DIVIDE x=\frac{4}{5}
            SUBSTITUTE y=\frac{7}{5}
            RESULT x=\frac{4}{5}, y=\frac{7}{5}""")
        solved("A = [2,1;1,2]", "\\det(A - \\lambda E) = 0", steps = """
            GIVEN \det(A-\lambda E)=0
            SUBSTITUTE_KNOWN \det([2,1;1,2]-\lambda E)=0
            EACH_ADDED \det[2-\lambda,1;1,2-\lambda]=0
            DETERMINANT (2-\lambda)\cdot(2-\lambda)-1\cdot1=0
            SIMPLIFY \lambda^{2}-4\lambda+3=0
            DISCRIMINANT D=(-4)^{2}-4\cdot1\cdot3=4
            FORMULA \lambda=\frac{4\pm\sqrt{4}}{2}
            RESULT \lambda=1, \lambda=3""")
    }

    @Test fun theNextStepIsTheOneAfterWhatIsWritten() {
        fun help(vararg lines: String) = lines(*lines).let { WorkingHelp(it, WorkingChecker().check(it)) }
        assertEquals(Step.ROWS_BY_COLUMNS, help("[1,2;3,4] [5;6]").hint()?.step)
        assertEquals("=" + m("17;39"), help("[1,2;3,4] [5;6]", "= [1 \\cdot 5 + 2 \\cdot 6;3 \\cdot 5 + 4 \\cdot 6]").hint()?.let { MathPrinter.latex(it.line) })
        assertEquals(true, help("[1,2;3,4] [5;6]", "= [17;39]").isDone)
        assertEquals(null, help("[1,2;3,4] [5;6]", "= [17;39]").hint())
        assertEquals(false, help("[1,2;3,4] [5;6] = [17;38]").isDone)
        assertEquals(null, help("A = [1,2;3,4]").solution())
        val equation = help("[2,1;1,3] [x;y] = [3;5]", "[2x+y;x+3y] = [3;5]")
        assertEquals(Step.AS_EQUATIONS, equation.hint()?.step)
        assertEquals(null, help("[2,1;1,3] [x;y] = [3;5]", "x = 4/5, y = 7/5").hint()?.step)
        assertEquals(true, help("\\begin{cases}x + y = 3\\\\x - y = 1\\end{cases}", "x = 2, y = 1").isDone)
        assertEquals(false, help("\\begin{cases}x + y = 3\\\\x - y = 1\\end{cases}", "x = 2").isDone && help("\\begin{cases}x + y = 3\\\\x - y = 1\\end{cases}", "2x = 4").isDone)
    }

    /** What the app writes is what it would call right, and what it comes to is what comes of the numbers. */
    @Test fun everyStepIsRightByTheChecker() {
        val random = kotlin.random.Random(7)
        fun number() = random.nextInt(-4, 6).toString()
        fun table(height: Int, width: Int) = List(height) { List(width) { number() }.joinToString(",") }.joinToString(";", "[", "]")
        fun vector() = List(3) { number() }.joinToString(", ", "(", ")")
        var solved = 0
        repeat(12) {
            val n = 2 + it % 2
            val (a, b) = "A = ${table(n, n)}" to "B = ${table(n, n)}"
            val (u, v) = "->u = ${vector()}" to "->v = ${vector()}"
            for (task in listOf("A + B", "2A - 3B", "A B", "B A", "A^2 - B", "(A + B)A", "A^T B", "A^{-1}", "\\det A", "\\det (A B)", "\\frac{1}{2}A", "->u \\cdot ->v", "->u \\times ->v", "|->u|", "2->u - ->v", "(->u + ->v) \\cdot ->v")) {
                val given = lines(a, b, u, v, task)
                val steps = MatrixSolver.solve(given) ?: continue
                if (steps.last().step == Step.NO_INVERSE) continue
                val written = steps.map { step -> step.line }.filter { line -> line is MathExpr.Relation && line.first == null }
                val checks = WorkingChecker().check(given + written).drop(given.size)
                assertEquals(List(written.size) { Verdict.RIGHT }, checks.map { check -> check.verdict }, "$a $b $u $v $task\n" + steps.joinToString("\n") { step -> MathPrinter.latex(step.line) })
                assertEquals(true, MatrixSolver.isWorkedOut((written.last() as MathExpr.Relation).links.last().body) || task == "|->u|", "$a $b $u $v $task " + MathPrinter.latex(written.last()))
                solved++
            }
        }
        assertEquals(true, solved > 170, "$solved")
    }

    @Test fun aCommaIsADecimalOneOnlyWhereItPartsNothing() {
        fun read(text: String) = ReadWorking(com.example.noteapp.core.math.MathReading(latex(text))).exprs.map { MathPrinter.latex(it!!) }
        assertEquals(listOf("\\vec{a}=(1, 2)"), read("->a = (1,2)"))
        assertEquals(listOf("\\vec{a}=(1.5; 2)"), read("->a = (1,5; 2)"))
        assertEquals(listOf("\\left|\\vec{a}\\right|=2.5"), read("|->a| = 2,5"))
        assertEquals(listOf("\\begin{pmatrix}0.5&1\\end{pmatrix}+\\begin{pmatrix}1&2\\end{pmatrix}"), read("\\begin{pmatrix}0,5&1\\end{pmatrix}+\\begin{pmatrix}1&2\\end{pmatrix}"))
    }

    @Test fun anEmptyPlaceBehindTheSignIsToBeFilled() {
        val line = MathParser().parse(latex("[1,2;3,4] + [1,0;0,1] =")).orNull()
        assertEquals(MathParser().parse(latex("[1,2;3,4] + [1,0;0,1]")).orNull(), Unfinished.finished(listOf(line)).single())
        val named = listOf("A = [1,2;3,4]", "A + A^2 =").map { MathParser().parse(latex(it)).orNull() }
        assertEquals(MathParser().parse("A + A^2").orNull(), Unfinished.finished(named).last())
    }

    @Test fun equationsNeedSidesOfTheSameSize() {
        fun told(line: String) = WorkingChecker().check(lines(line)).single().let { it.verdict to it.slip }
        assertEquals(Verdict.WRONG to Slip.SIZES, told("[2,1;1,3] [x;y] = [3;5;6]"))
        assertEquals(Verdict.START to null, told("[2,1;1,3] [x;y] = (3, 5)"))
    }
}
