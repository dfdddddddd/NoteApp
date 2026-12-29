package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathParser

/**
 * The formulas of physics that everybody learns at school. They are used where numbers are given, something is asked for (`v = ?`) and
 * nobody has written which formula leads there. A formula fits by the letters and by what they are measured in: `V` is a volume or a voltage.
 */
internal object Formulas {
    /** A letter of a formula, and what people write for it. A letter with an index means just that one. */
    private class Role(val name: String, val kind: Dimension, val letters: Set<String>)
    /** @param without what must not be given: with an acceleration `v = s/t` is only an average. */
    private class Formula(val law: MathExpr.Relation, val roles: List<Role>, val without: Dimension?, /** No other formula has just these letters. */ val isFirm: Boolean)
    /** @param used how many of the numbers that are given go into it. */
    class Way(val laws: List<MathExpr.Relation>, val used: Int)

    private val DELTA = MathExpr.Symbol("Delta")
    private val NONE = Dimension.NONE

    /** What a letter means in the formulas below, unless one says otherwise. */
    private val ROLES: Map<String, Pair<Dimension, String>> = with(Units) {
        mapOf(
            "s" to (LENGTH to "s d l x"), "h" to (LENGTH to "h H"), "r" to (LENGTH to "r R"), "l" to (LENGTH to "l L d"), "x" to (LENGTH to "x y s l_Delta"), "t" to (TIME to "t tau"), "v" to (SPEED to "v u w"), "v_0" to (SPEED to "v_0 u_0"), "v_Delta" to (SPEED to "v_Delta"),
            "a" to (ACCELERATION to "a"), "a_d" to (ACCELERATION to "a_d a_c a_n a"), "m" to (MASS to "m M"), "m_1" to (MASS to "m_1 M"), "m_2" to (MASS to "m_2 m"), "F" to (FORCE to "F"), "F_G" to (FORCE to "F_G F_g G"), "F_d" to (FORCE to "F_d F_c F_n F"), "F_vz" to (FORCE to "F_{vz} F_v F_b F"),
            "p" to (PRESSURE to "p P"), "p_1" to (PRESSURE to "p_1"), "p_2" to (PRESSURE to "p_2"), "S" to (AREA to "S A"), "S_1" to (AREA to "S_1 A_1"), "S_2" to (AREA to "S_2 A_2"), "v_1" to (SPEED to "v_1"), "v_2" to (SPEED to "v_2"),
            "V" to (VOLUME to "V"), "V_1" to (VOLUME to "V_1"), "V_2" to (VOLUME to "V_2"), "rho" to (MASS / VOLUME to "rho"), "E_k" to (ENERGY to "E_k E_K E W_k"), "E_p" to (ENERGY to "E_p E_P E W_p"), "W" to (ENERGY to "W A E"), "E" to (ENERGY to "E W"), "P" to (POWER to "P"),
            "k" to (FORCE / LENGTH to "k"), "omega" to (NONE / TIME to "omega"), "f" to (NONE / TIME to "f nu"), "T" to (TIME to "T"), "lambda" to (LENGTH to "lambda"), "M" to (FORCE * LENGTH to "M"),
            "Q" to (ENERGY to "Q"), "c" to (ENERGY / MASS / HEAT to "c"), "T_Delta" to (HEAT to "T_Delta t_Delta vartheta_Delta"), "T_K" to (HEAT to "T t vartheta"), "T_1" to (HEAT to "T_1 t_1"), "T_2" to (HEAT to "T_2 t_2"), "n" to (AMOUNT to "n"), "M_m" to (MASS / AMOUNT to "M M_m"),
            "l_Delta" to (LENGTH to "l_Delta"), "l_0" to (LENGTH to "l_0 l_1 l"), "alpha_T" to (NONE / HEAT to "alpha"),
            "U" to (VOLTAGE to "U V"), "I" to (CURRENT to "I"), "R" to (RESISTANCE to "R"), "q" to (CHARGE to "Q q"), "C" to (CHARGE / VOLTAGE to "C"), "rho_e" to (RESISTANCE * LENGTH to "rho"), "B" to (FORCE / CURRENT / LENGTH to "B"), "L" to (VOLTAGE * TIME / CURRENT to "L"), "E_e" to (FORCE / CHARGE to "E"),
            "alpha" to (NONE to "alpha phi theta varphi beta"), "alpha_1" to (NONE to "alpha alpha_1"), "beta" to (NONE to "beta alpha_2"), "n_1" to (NONE to "n_1"), "n_2" to (NONE to "n_2"), "mu" to (NONE to "mu f"), "F_t" to (FORCE to "F_t F_T F"), "F_n" to (FORCE to "F_n F_N N"), "f_l" to (LENGTH to "f"), "a_l" to (LENGTH to "a"), "b_l" to (LENGTH to "b"), "eta" to (NONE to "eta"),
            "p_m" to (MASS * SPEED to "p"),
        )
    }

    private val ALL: List<Formula> by lazy {
        fun one(law: String, roles: String, without: Dimension? = null, isFirm: Boolean = false) =
            Formula(MathParser().parse(law).orNull() as MathExpr.Relation, roles.split(' ').map { text ->
                // `T:T_K` is the `T` of this formula, with the meaning of `T_K`.
                val (name, role) = text.substringBefore(':') to text.substringAfter(':')
                val (kind, letters) = ROLES.getValue(role)
                Role(plain(name), kind, letters.split(' ').mapTo(LinkedHashSet(), ::plain))
            }, without, isFirm)
        listOf(
            // Movement
            one("v = \\frac{s}{t}", "v s t", Units.ACCELERATION), one("v = a t", "v a t", Units.SPEED), one("s = \\frac{1}{2} a t^2", "s a t", Units.SPEED, isFirm = true), one("v = \\sqrt{2 a s}", "v a s"),
            one("v = v_0 + a t", "v v_0 a t"), one("s = v_0 t + \\frac{1}{2} a t^2", "s v_0 a t", isFirm = true), one("v^2 = v_0^2 + 2 a s", "v v_0 a s"), one("a = \\frac{\\Delta v}{t}", "a v_Delta t"), one("a = \\frac{\\Delta v}{\\Delta t}", "a v_Delta t_Delta:t"),
            one("h = \\frac{1}{2} g t^2", "h t", isFirm = true), one("v = \\sqrt{2 g h}", "v h"), one("v = \\omega r", "v omega r"), one("v = \\frac{2 \\pi r}{T}", "v r T"), one("\\omega = 2 \\pi f", "omega f", isFirm = true), one("\\omega = \\frac{2 \\pi}{T}", "omega T", isFirm = true), one("f = \\frac{1}{T}", "f T", isFirm = true),
            one("a_d = \\frac{v^2}{r}", "a_d v r"), one("F_d = \\frac{m v^2}{r}", "F_d m v r"),
            // Forces and energy
            one("F = m a", "F m a"), one("F_G = m g", "F_G m"), one("p = m v", "p:p_m m v"), one("F_t = \\mu F_n", "F_t mu F_n"), one("F = k x", "F k x"), one("M = F r", "M F r"),
            one("W = F s", "W F s"), one("W = F s \\cos \\alpha", "W F s alpha"), one("P = \\frac{W}{t}", "P W t"), one("P = F v", "P F v"),
            one("E_k = \\frac{1}{2} m v^2", "E_k m v", isFirm = true), one("E_p = m g h", "E_p m h"), one("W = m g h", "W m h"), one("E_p = \\frac{1}{2} k x^2", "E_p k x", isFirm = true),
            one("T = 2 \\pi \\sqrt{\\frac{l}{g}}", "T l", isFirm = true), one("T = 2 \\pi \\sqrt{\\frac{m}{k}}", "T m k", isFirm = true),
            one("F_G = G \\frac{m_1 m_2}{r^2}", "F_G:F m_1 m_2 r", isFirm = true),
            // Liquids and what things weigh
            one("\\rho = \\frac{m}{V}", "rho m V"), one("p = \\frac{F}{S}", "p F S"), one("p = h \\rho g", "p h rho"), one("F_{vz} = V \\rho g", "F_{vz}:F_vz V rho"), one("S_1 v_1 = S_2 v_2", "S_1 v_1 S_2 v_2"),
            // Heat and gases
            one("Q = m c \\Delta T", "Q m c T_Delta"), one("Q = m c (T_2 - T_1)", "Q m c T_2 T_1"), one("n = \\frac{m}{M}", "n m M:M_m"), one("p V = n R T", "p V n T:T_K"),
            one("\\frac{p_1 V_1}{T_1} = \\frac{p_2 V_2}{T_2}", "p_1 V_1 T_1 p_2 V_2 T_2"), one("p_1 V_1 = p_2 V_2", "p_1 V_1 p_2 V_2", Units.HEAT), one("\\frac{V_1}{T_1} = \\frac{V_2}{T_2}", "V_1 T_1 V_2 T_2", Units.PRESSURE), one("\\frac{p_1}{T_1} = \\frac{p_2}{T_2}", "p_1 T_1 p_2 T_2", Units.VOLUME),
            one("\\Delta l = \\alpha l \\Delta T", "l_Delta alpha:alpha_T l:l_0 T_Delta"),
            // Electricity
            one("I = \\frac{U}{R}", "I U R"), one("P = U I", "P U I"), one("P = \\frac{U^2}{R}", "P U R"), one("P = R I^2", "P R I"), one("W = U I t", "W U I t"), one("W = P t", "W P t"), one("I = \\frac{Q}{t}", "I Q:q t"),
            one("R = \\rho \\frac{l}{S}", "R rho:rho_e l S"), one("C = \\frac{Q}{U}", "C Q:q U"), one("E = \\frac{1}{2} C U^2", "E C U", isFirm = true), one("F = B I l", "F B I l"), one("F = Q v B", "F Q:q v B"), one("E = \\frac{F}{Q}", "E:E_e F Q:q"), one("T = 2 \\pi \\sqrt{L C}", "T L C", isFirm = true),
            // Waves and light
            one("v = \\lambda f", "v lambda f"), one("c = \\lambda f", "lambda f"), one("E = h f", "E f"), one("E = \\frac{h c}{\\lambda}", "E lambda"), one("E = m c^2", "E m"),
            one("n_1 \\sin \\alpha = n_2 \\sin \\beta", "n_1 alpha:alpha_1 n_2 beta"), one("\\frac{1}{f} = \\frac{1}{a} + \\frac{1}{b}", "f:f_l a:a_l b:b_l"),
        )
    }

    /** What nobody has to be told. */
    fun constants(letters: Set<String>): Map<String, Quantity> = buildMap {
        fun has(vararg names: String) = names.all { name -> letters.any { base(it) == name } }
        fun put(name: String, value: Double, kind: Dimension) { if (name in letters) put(name, Quantity(Measured(value, 0.0), kind)) }
        with(Units) {
            if (has("n", "T") || has("n", "t")) put("R", 8.314, ENERGY / AMOUNT / HEAT)
            if (has("E", "f") || has("E", "lambda") || has("E", "nu")) put("h", 6.626e-34, ENERGY * TIME)
            if (has("lambda", "f") || has("lambda", "h") || has("lambda", "nu") || letters.size == 3 && has("E", "m")) put("c", 2.998e8, SPEED)
            if (has("m", "r") || has("M", "r") || has("M", "R")) put("G", 6.674e-11, FORCE * AREA / MASS / MASS)
        }
    }

    private val meaning by lazy { QuantityMeaning(Meaning.fit(emptyList()), emptyList()) }
    /** The name of a letter as the checker has it. */
    private fun plain(name: String): String = if (name.endsWith("_Delta")) meaning.key(MathExpr.Product(listOf(Factor(Times.NOTHING, DELTA), Factor(Times.NOTHING, letter(name.removeSuffix("_Delta"))))))!! else meaning.key(letter(name))!!
    private fun letter(name: String): MathExpr = MathParser().parse(if (name.substringBefore('_').length > 1) "\\$name" else name).orNull()!!
    private fun base(name: String): String? = QuantityMeaning.base(MathSolverNames.of(name))

    /** Whether somebody who writes [name] may mean [role]. */
    private fun isMeant(name: String, role: Role): Boolean {
        if (name in role.letters) return true
        val index = (MathSolver.name(name) as? MathExpr.Subscript)?.index ?: return false
        val letter = base(name) ?: return false
        // `v_1`, `s_c`: any index, but `v_0` is another speed, `Delta v` a change, and `E_p` another energy.
        return letter in role.letters && index != MathExpr.Number("0") && !Warmth.isChange(name) && (index is MathExpr.Number || letter != "E" && letter != "W")
    }

    /** What stands for each letter of [formula] when [asked] is one of them. Null when it does not fit; with [open] one of them may be missing. */
    private fun names(formula: Formula, asked: String, given: Map<String, Dimension>, open: Role? = null): Map<Role, String>? {
        if (formula.without != null && given.any { (name, kind) -> kind == formula.without && name != "g" && name != asked }) return null
        val its = formula.roles.filter { it !== open && isMeant(asked, it) }.let { all -> all.firstOrNull { it.name == asked } ?: all.firstOrNull() } ?: return null
        val names = HashMap<Role, String>()
        names[its] = asked
        for (role in formula.roles) {
            if (role === its || role === open) continue
            val some = given.filter { (name, kind) -> kind == role.kind && name != asked && name !in names.values && isMeant(name, role) }.keys
            names[role] = some.singleOrNull() ?: some.firstOrNull { it == role.name } ?: return null
        }
        return names
    }

    private fun renamed(formula: Formula, names: Map<Role, String>): MathExpr.Relation {
        val by = names.entries.associate { it.key.name to MathSolverNames.of(it.value) }
        fun changed(of: MathExpr): MathExpr {
            meaning.key(of)?.let { by[it] }?.let { return it }
            if (of !is MathExpr.Product) return of.rebuilt(::changed)
            val out = ArrayList<Factor>()
            var i = 0
            while (i < of.factors.size) {
                val factor = of.factors[i]
                val isChange = factor.body == DELTA && i + 1 < of.factors.size
                val made = changed(if (isChange) MathExpr.Product(listOf(Factor(Times.NOTHING, DELTA), of.factors[i + 1])).let { two -> meaning.key(two)?.let { by[it] } ?: two } else factor.body)
                if (made is MathExpr.Product) made.factors.forEachIndexed { k, it -> out += if (k == 0) Factor(factor.times, it.body) else it } else out += Factor(factor.times, made)
                i += if (isChange) 2 else 1
            }
            return MathExpr.Product(out)
        }
        return MathExpr.Relation(changed(formula.law.first!!), formula.law.links.map { MathExpr.Relation.Link(it.sign, changed(it.body)) })
    }

    /** Every way to [asked] from what is [given]: by one formula, or where there is none by two. */
    fun ways(asked: String, given: Map<String, Dimension>): List<Way> {
        val straight = ALL.mapNotNull { formula -> names(formula, asked, given)?.let { Way(listOf(renamed(formula, it)), it.size - 1) } }
        if (straight.isNotEmpty()) return straight
        return ALL.flatMap { formula ->
            formula.roles.flatMap roles@{ open ->
                val names = names(formula, asked, given, open) ?: return@roles emptyList()
                // `F` may be given already as something else.
                if (open.name in given || open.name == asked) return@roles emptyList()
                val rest = names.values.toSet() - asked
                ALL.mapNotNull { first ->
                    if (first === formula) return@mapNotNull null
                    val its = names(first, open.name, given - asked)?.takeIf { it.entries.first { (_, name) -> name == open.name }.key.kind == open.kind } ?: return@mapNotNull null
                    Way(listOf(renamed(first, its), renamed(formula, names + (open to open.name))), (rest + its.values - open.name).size)
                }
            }
        }
    }

    /** The formula with just these letters, where there is only one. */
    fun meant(line: MathExpr.Relation, letters: Set<String>): MathExpr.Relation? {
        val name = line.first?.let(meaning::key) ?: return null
        return ALL.singleOrNull { it.isFirm && it.roles.any { role -> role.name == name } && (letters - it.roles.map { role -> role.name }.toSet() - "g" - "G").isEmpty() && it.roles.all { role -> role.name in letters } && meaning.key(it.law.first!!) == name }?.law
    }
}
