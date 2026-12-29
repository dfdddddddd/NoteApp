package com.example.noteapp.ui.math

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathLayout
import com.example.noteapp.core.math.check.LineCheck
import com.example.noteapp.core.math.check.ReadLine
import com.example.noteapp.core.math.check.Slip
import com.example.noteapp.core.math.check.SolvedStep
import com.example.noteapp.core.math.check.Step
import com.example.noteapp.core.math.check.Verdict
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

const val MATHS_CHECK_TAG = "maths-check"
const val MATHS_HINT_TAG = "maths-hint"
const val MATHS_SOLVE_TAG = "maths-solve"
const val MATHS_SHOW_ON_PAGE_TAG = "maths-show-on-page"
const val MATHS_HELP_TAG = "maths-help"
const val MATHS_SHOW_STEP_TAG = "maths-show-step"
const val MATHS_MISREAD_TAG = "maths-misread"
fun mathsLineTag(index: Int) = "maths-line-$index"

/** What can be asked about the working, and the answer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MathsHelpView(help: MathsHelp?, onAsk: (MathsAsked) -> Unit, onCorrect: (List<String>, String) -> Unit, onShowOnPage: () -> Unit = {}, choices: @Composable () -> Unit = {}) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((what, name, tag) in listOf(
            Triple(MathsAsked.CHECK, Res.string.maths_check, MATHS_CHECK_TAG), Triple(MathsAsked.HINT, Res.string.maths_hint, MATHS_HINT_TAG), Triple(MathsAsked.SOLUTION, Res.string.maths_solve, MATHS_SOLVE_TAG),
        )) PillButton(stringResource(name), { onAsk(what) }, Modifier.heightIn(min = 44.dp).testTag(tag), active = help?.asked == what, onCard = true)
        PillButton(stringResource(Res.string.maths_show_on_page), onShowOnPage, Modifier.heightIn(min = 44.dp).testTag(MATHS_SHOW_ON_PAGE_TAG), onCard = true)
    }
    choices()
    if (help == null) return
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), color = appColors.field) {
        Column(Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag(MATHS_HELP_TAG), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val lines = help.lines
            if (lines.orEmpty().any { it.isTakenAsZero }) Text(stringResource(Res.string.maths_taken_as_zero), style = MaterialTheme.typography.bodyMedium)
            when {
                lines == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(28.dp))
                help.asked == MathsAsked.CHECK -> Checked(lines, onCorrect)
                help.asked == MathsAsked.HINT -> Hint(help)
                else -> Solution(help)
            }
        }
    }
}

// ------------------------------------------------------------------------ checking

@Composable
private fun Checked(lines: List<ReadLine>, onCorrect: (List<String>, String) -> Unit) {
    Text(summary(lines), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    lines.forEachIndexed { i, line -> CheckedLine(line, Modifier.testTag(mathsLineTag(i)), onCorrect) }
}

@Composable
private fun summary(lines: List<ReadLine>): String {
    val wrong = lines.indexOfFirst { it.check.verdict == Verdict.WRONG }
    val verdicts = lines.map { it.check.verdict }
    val odd = verdicts.indexOfFirst { it == Verdict.LOST || it == Verdict.EXTRA || it == Verdict.NOT_ALWAYS || it == Verdict.WHERE_POSITIVE || it == Verdict.NO_CONSTANT }
    return when {
        wrong >= 0 && (lines[wrong].isDoubtful || lines[wrong].misread != null) -> stringResource(Res.string.maths_check_doubtful, wrong + 1)
        wrong >= 0 -> stringResource(Res.string.maths_check_wrong, wrong + 1)
        odd >= 0 -> stringResource(Res.string.maths_check_look, odd + 1)
        Verdict.UNCLEAR in verdicts || Verdict.UNREAD in verdicts -> stringResource(Res.string.maths_check_unclear)
        Verdict.RIGHT in verdicts -> stringResource(Res.string.maths_check_right)
        else -> stringResource(Res.string.maths_check_alone)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckedLine(line: ReadLine, modifier: Modifier, onCorrect: (List<String>, String) -> Unit) {
    val check = line.check
    val misread = line.misread
    val isDoubtful = check.verdict == Verdict.WRONG && (line.isDoubtful || misread != null)
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(26.dp), Alignment.Center) {
            val (icon, name) = when (check.verdict) {
                Verdict.START -> null to Res.string.maths_line_right
                Verdict.RIGHT -> Res.drawable.ic_check to Res.string.maths_line_right
                Verdict.WRONG -> if (isDoubtful) Res.drawable.ic_info to Res.string.maths_line_unclear else Res.drawable.ic_close to Res.string.maths_line_wrong
                Verdict.LOST, Verdict.EXTRA, Verdict.WHERE_POSITIVE, Verdict.NOT_ALWAYS, Verdict.NO_CONSTANT -> Res.drawable.ic_info to Res.string.maths_line_look
                Verdict.UNCLEAR, Verdict.UNREAD -> Res.drawable.ic_info to Res.string.maths_line_unclear
            }
            val color = when {
                check.verdict == Verdict.RIGHT -> MaterialTheme.colorScheme.primary
                check.verdict == Verdict.WRONG && !isDoubtful -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            if (icon != null) Icon(painterResource(icon), stringResource(name), Modifier.size(22.dp), tint = color)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            line.expr?.let { MathView(listOf(it), 20.sp) }
            for (text in said(line, isDoubtful)) Text(text, style = MaterialTheme.typography.bodyMedium)
            if (check.solutions.isNotEmpty()) MathView(listOf(together(check.solutions)), 18.sp)
            if (misread != null) {
                val sign = MathLayout.shown(misread.instead)
                Text(stringResource(Res.string.maths_misread, MathLayout.shown(misread.read), sign), style = MaterialTheme.typography.bodyMedium)
                PillButton(stringResource(Res.string.maths_misread_yes, sign), { onCorrect(misread.strokeIds, misread.instead) }, Modifier.heightIn(min = 44.dp).testTag(MATHS_MISREAD_TAG))
            }
        }
    }
}

private fun together(of: List<MathExpr>) = of.singleOrNull() ?: MathExpr.Listing(of)

@Composable
private fun said(line: ReadLine, isDoubtful: Boolean): List<String> {
    val check: LineCheck = line.check
    val text = when (check.verdict) {
        Verdict.START, Verdict.RIGHT -> null
        Verdict.WRONG -> check.slip?.let(::text) ?: if (check.above == null) Res.string.maths_wrong_itself else Res.string.maths_wrong_unknown
        Verdict.LOST -> Res.string.maths_lost
        Verdict.EXTRA -> Res.string.maths_extra
        Verdict.WHERE_POSITIVE -> Res.string.maths_where_positive
        Verdict.NOT_ALWAYS -> Res.string.maths_not_always
        Verdict.NO_CONSTANT -> Res.string.maths_no_constant
        Verdict.UNCLEAR -> Res.string.maths_unclear
        Verdict.UNREAD -> Res.string.maths_unread
    } ?: return emptyList()
    // First that it may be the app that is wrong, and not whoever wrote it.
    return listOfNotNull(if (isDoubtful && line.misread == null) stringResource(Res.string.maths_doubtful_line) else null, if (line.misread == null) stringResource(text) else null)
}

private fun text(slip: Slip): StringResource = when (slip) {
    Slip.SIGN -> Res.string.maths_slip_sign
    Slip.DIRECTION -> Res.string.maths_slip_direction
    Slip.BRACKET -> Res.string.maths_slip_bracket
    Slip.MINUS_BEFORE_BRACKET -> Res.string.maths_slip_minus
    Slip.SQUARE_OF_SUM -> Res.string.maths_slip_square
    Slip.ROOT_OF_SUM -> Res.string.maths_slip_root
    Slip.CANCELLED_IN_SUM -> Res.string.maths_slip_cancelled
    Slip.ADDED_FRACTIONS -> Res.string.maths_slip_fractions
    Slip.UPSIDE_DOWN -> Res.string.maths_slip_upside_down
    Slip.NOT_EVERY_TERM -> Res.string.maths_slip_every_term
    Slip.ONE_SIDE -> Res.string.maths_slip_one_side
    Slip.NUMBER -> Res.string.maths_slip_number
    Slip.DISCRIMINANT -> Res.string.maths_slip_discriminant
    Slip.PRODUCT_RULE -> Res.string.maths_slip_product_rule
    Slip.QUOTIENT_RULE -> Res.string.maths_slip_quotient_rule
    Slip.CHAIN_RULE -> Res.string.maths_slip_chain_rule
    Slip.POWER_RULE -> Res.string.maths_slip_power_rule
    Slip.DERIVED_INSTEAD -> Res.string.maths_slip_derived_instead
    Slip.INTEGRATED_INSTEAD -> Res.string.maths_slip_integrated_instead
    Slip.CONSTANT_FACTOR -> Res.string.maths_slip_constant_factor
    Slip.BOUNDS -> Res.string.maths_slip_bounds
    Slip.SIZES -> Res.string.maths_slip_sizes
    Slip.ENTRY_BY_ENTRY -> Res.string.maths_slip_entry_by_entry
    Slip.ORDER -> Res.string.maths_slip_order
    Slip.DETERMINANT -> Res.string.maths_slip_determinant
    Slip.NO_DETERMINANT -> Res.string.maths_slip_no_determinant
    Slip.MIDDLE_SIGN -> Res.string.maths_slip_middle_sign
    Slip.NO_ROOT -> Res.string.maths_slip_no_root
    Slip.KINDS -> Res.string.maths_slip_kinds
    Slip.NO_UNIT -> Res.string.maths_slip_no_unit
    Slip.CONVERSION -> Res.string.maths_slip_conversion
    Slip.CELSIUS -> Res.string.maths_slip_celsius
    Slip.FORMULA -> Res.string.maths_slip_formula
    Slip.I_SQUARED -> Res.string.maths_slip_i_squared
    Slip.NO_CHANCE -> Res.string.maths_slip_no_chance
}

// ------------------------------------------------------------------------- solving

@Composable
private fun Hint(help: MathsHelp) {
    val hint = help.hint
    val wrong = help.lines.orEmpty().indexOfFirst { it.check.verdict == Verdict.WRONG }
    if (wrong >= 0) Text(if (wrong == 0) stringResource(Res.string.maths_hint_after_first) else stringResource(Res.string.maths_hint_after_wrong, wrong + 1), style = MaterialTheme.typography.bodyMedium)
    if (hint == null) return Text(stringResource(if (help.isDone) Res.string.maths_hint_done else Res.string.maths_hint_unknown), style = MaterialTheme.typography.bodyMedium)
    var isShown by remember(hint) { mutableStateOf(false) }
    StepText(hint)
    if (isShown) MathView(listOf(hint.line), 22.sp) else PillButton(stringResource(Res.string.maths_show_step), { isShown = true }, Modifier.heightIn(min = 44.dp).testTag(MATHS_SHOW_STEP_TAG))
}

@Composable
private fun Solution(help: MathsHelp) {
    val steps = help.solution ?: return Text(stringResource(Res.string.maths_solve_unknown), style = MaterialTheme.typography.bodyMedium)
    SolutionSteps(steps)
}

/** The way from a problem to its solution, with what is done in each step. */
@Composable
internal fun SolutionSteps(steps: List<SolvedStep>) {
    for (step in steps) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (step.step != Step.GIVEN) StepText(step)
        MathView(listOf(step.line), 22.sp)
    }
}

/** What is done, and with what: "Divide both sides by 2". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepText(step: SolvedStep) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(text(step.step)), style = MaterialTheme.typography.bodyMedium)
    step.by?.let { MathView(listOf(it), 16.sp) }
}

private fun text(step: Step): StringResource = when (step) {
    Step.GIVEN -> Res.string.maths_title
    Step.NOT_ALLOWED -> Res.string.maths_step_not_allowed
    Step.MULTIPLY -> Res.string.maths_step_multiply
    Step.SIMPLIFY -> Res.string.maths_step_simplify
    Step.COLLECT -> Res.string.maths_step_collect
    Step.TO_ZERO -> Res.string.maths_step_to_zero
    Step.DIVIDE -> Res.string.maths_step_divide
    Step.DIVIDE_AND_TURN -> Res.string.maths_step_divide_and_turn
    Step.FACTOR -> Res.string.maths_step_factor
    Step.DISCRIMINANT -> Res.string.maths_step_discriminant
    Step.FORMULA -> Res.string.maths_step_formula
    Step.RAISE -> Res.string.maths_step_raise
    Step.LOGARITHM -> Res.string.maths_step_logarithm
    Step.LOGARITHM_AND_TURN -> Res.string.maths_step_logarithm_and_turn
    Step.EXPONENTIAL -> Res.string.maths_step_exponential
    Step.DOMAIN -> Res.string.maths_step_domain
    Step.SAME_AT -> Res.string.maths_step_same_at
    Step.ELIMINATE -> Res.string.maths_step_eliminate
    Step.OTHER_FUNCTION -> Res.string.maths_step_other_function
    Step.SUBSTITUTE -> Res.string.maths_step_substitute
    Step.RESULT -> Res.string.maths_step_result
    Step.ABOUT -> Res.string.maths_step_about
    Step.THROWN_OUT -> Res.string.maths_step_thrown_out
    Step.NO_SOLUTION -> Res.string.maths_step_no_solution
    Step.ALWAYS -> Res.string.maths_step_always
    Step.BY_TRYING -> Res.string.maths_step_by_trying
    Step.SUM_RULE -> Res.string.maths_step_sum_rule
    Step.PRODUCT_RULE -> Res.string.maths_step_product_rule
    Step.QUOTIENT_RULE -> Res.string.maths_step_quotient_rule
    Step.CHAIN_RULE -> Res.string.maths_step_chain_rule
    Step.DERIVE -> Res.string.maths_step_derive
    Step.TERM_BY_TERM -> Res.string.maths_step_term_by_term
    Step.SUBSTITUTE_FOR -> Res.string.maths_step_substitute_for
    Step.SUBSTITUTE_BACK -> Res.string.maths_step_substitute_back
    Step.BY_PARTS -> Res.string.maths_step_by_parts
    Step.PARTIAL_FRACTIONS -> Res.string.maths_step_partial_fractions
    Step.INTEGRATE -> Res.string.maths_step_integrate
    Step.WITHOUT_BOUNDS -> Res.string.maths_step_without_bounds
    Step.WITH_BOUNDS -> Res.string.maths_step_with_bounds
    Step.BOUNDS -> Res.string.maths_step_bounds
    Step.PUT_IN -> Res.string.maths_step_put_in
    Step.CANCEL -> Res.string.maths_step_cancel
    Step.DIVIDE_BY_HIGHEST -> Res.string.maths_step_divide_by_highest
    Step.L_HOPITAL -> Res.string.maths_step_l_hopital
    Step.ADD_UP -> Res.string.maths_step_add_up
    Step.SUM_FORMULA -> Res.string.maths_step_sum_formula
    Step.NUMERICALLY -> Res.string.maths_step_numerically
    Step.IN_RADIANS -> Res.string.maths_step_in_radians
    Step.IN_DEGREES -> Res.string.maths_step_in_degrees
    Step.SUBSTITUTE_KNOWN -> Res.string.maths_step_substitute_known
    Step.EACH_ADDED -> Res.string.maths_step_each_added
    Step.EACH_TIMES -> Res.string.maths_step_each_times
    Step.ROWS_BY_COLUMNS -> Res.string.maths_step_rows_by_columns
    Step.ADDED_UP -> Res.string.maths_step_added_up
    Step.AS_PRODUCT -> Res.string.maths_step_as_product
    Step.TRANSPOSE -> Res.string.maths_step_transpose
    Step.DETERMINANT -> Res.string.maths_step_determinant
    Step.EXPAND -> Res.string.maths_step_expand
    Step.INVERSE -> Res.string.maths_step_inverse
    Step.NO_INVERSE -> Res.string.maths_step_no_inverse
    Step.DOT -> Res.string.maths_step_dot
    Step.CROSS -> Res.string.maths_step_cross
    Step.LENGTH -> Res.string.maths_step_length
    Step.AS_EQUATIONS -> Res.string.maths_step_as_equations
    Step.IN_BASE_UNITS -> Res.string.maths_step_in_base_units
    Step.LAW -> Res.string.maths_step_law
    Step.KNOWN_FORMULA -> Res.string.maths_step_known_formula
    Step.CANCEL_LETTER -> Res.string.maths_step_cancel_letter
    Step.REARRANGE -> Res.string.maths_step_rearrange
    Step.PUT_IN_NUMBERS -> Res.string.maths_step_put_in_numbers
    Step.MULTIPLY_OUT -> Res.string.maths_step_multiply_out
    Step.I_SQUARED -> Res.string.maths_step_i_squared
    Step.CONJUGATE -> Res.string.maths_step_conjugate
    Step.MIRROR -> Res.string.maths_step_mirror
    Step.MODULUS -> Res.string.maths_step_modulus
    Step.ARGUMENT -> Res.string.maths_step_argument
    Step.AS_SQUARES -> Res.string.maths_step_as_squares
    Step.SEPARATE -> Res.string.maths_step_separate
    Step.INTEGRATE_BOTH -> Res.string.maths_step_integrate_both
    Step.INTEGRATING_FACTOR -> Res.string.maths_step_integrating_factor
    Step.PUT_IN_VALUES -> Res.string.maths_step_put_in_values
    Step.CONSTANT -> Res.string.maths_step_constant
    Step.CHARACTERISTIC -> Res.string.maths_step_characteristic
    Step.FROM_ROOTS -> Res.string.maths_step_from_roots
    Step.WITHOUT_RIGHT_SIDE -> Res.string.maths_step_without_right_side
    Step.PARTICULAR -> Res.string.maths_step_particular
    Step.ADD_BOTH -> Res.string.maths_step_add_both
    Step.NEW_EQUATION -> Res.string.maths_step_new_equation
    Step.VARY_CONSTANTS -> Res.string.maths_step_vary_constants
    Step.CONSTANT_SLOPES -> Res.string.maths_step_constant_slopes
    Step.ONE_FUNCTION -> Res.string.maths_step_one_function
    Step.COUNT_WAYS -> Res.string.maths_step_count_ways
    Step.MEAN -> Res.string.maths_step_mean
    Step.MEDIAN -> Res.string.maths_step_median
    Step.MODE -> Res.string.maths_step_mode
    Step.VARIANCE -> Res.string.maths_step_variance
    Step.DEVIATION -> Res.string.maths_step_deviation
    Step.OPPOSITE -> Res.string.maths_step_opposite
    Step.EITHER -> Res.string.maths_step_either
    Step.BOTH -> Res.string.maths_step_both
    Step.GIVEN_THAT -> Res.string.maths_step_given_that
    Step.EACH_CASE -> Res.string.maths_step_each_case
    Step.BINOMIAL -> Res.string.maths_step_binomial
    Step.DISTRIBUTION -> Res.string.maths_step_distribution
    Step.STANDARDIZE -> Res.string.maths_step_standardize
    Step.COUNT_ALL -> Res.string.maths_step_count_all
    Step.SPREAD_TOGETHER -> Res.string.maths_step_spread_together
    Step.SPREAD_OF_ONE -> Res.string.maths_step_spread_of_one
    Step.CORRELATION -> Res.string.maths_step_correlation
    Step.SLOPE_OF_LINE -> Res.string.maths_step_slope_of_line
    Step.START_OF_LINE -> Res.string.maths_step_start_of_line
    Step.LINE_OF_BEST_FIT -> Res.string.maths_step_line_of_best_fit
    Step.TEST_VALUE -> Res.string.maths_step_test_value
    Step.CRITICAL_VALUE -> Res.string.maths_step_critical_value
    Step.REJECTED -> Res.string.maths_step_rejected
    Step.NOT_REJECTED -> Res.string.maths_step_not_rejected
    Step.INTERVAL -> Res.string.maths_step_interval
    Step.CASES -> Res.string.maths_step_cases
    Step.COMPARE_EXPONENTS -> Res.string.maths_step_compare_exponents
    Step.LOG_RULES -> Res.string.maths_step_log_rules
    Step.WAVE_RULES -> Res.string.maths_step_wave_rules
    Step.PERIODIC -> Res.string.maths_step_periodic
    Step.TIMES_OTHER_SIGN -> Res.string.maths_step_times_other_sign
    Step.PRIME_FACTORS -> Res.string.maths_step_prime_factors
    Step.COMMON_PRIMES -> Res.string.maths_step_common_primes
    Step.DIVIDE_OUT -> Res.string.maths_step_divide_out
    Step.EXPRESS -> Res.string.maths_step_express
    Step.ZEROS -> Res.string.maths_step_zeros
    Step.STATIONARY -> Res.string.maths_step_stationary
    Step.MAXIMUM -> Res.string.maths_step_maximum
    Step.MINIMUM -> Res.string.maths_step_minimum
    Step.INFLECTION -> Res.string.maths_step_inflection
    Step.IN_RANGE -> Res.string.maths_step_in_range
    Step.ONE_BY_ONE -> Res.string.maths_step_one_by_one
    Step.INNER -> Res.string.maths_step_inner
    Step.PARTIAL -> Res.string.maths_step_partial
    Step.AS_TABLE -> Res.string.maths_step_as_table
    Step.SWAP_ROWS -> Res.string.maths_step_swap_rows
    Step.SUBTRACT_ROWS -> Res.string.maths_step_subtract_rows
    Step.SUBSTITUTE_BACK_ROWS -> Res.string.maths_step_substitute_back_rows
    Step.PARAMETER -> Res.string.maths_step_parameter
    Step.RANK -> Res.string.maths_step_rank
    Step.EIGENVALUES -> Res.string.maths_step_eigenvalues
    Step.FOR_EIGENVALUE -> Res.string.maths_step_for_eigenvalue
    Step.EIGENVECTOR -> Res.string.maths_step_eigenvector
    Step.BETWEEN_POINTS -> Res.string.maths_step_between_points
    Step.NORMAL -> Res.string.maths_step_normal
    Step.AS_EQUATION -> Res.string.maths_step_as_equation
    Step.PARALLEL -> Res.string.maths_step_parallel
    Step.LIES_IN -> Res.string.maths_step_lies_in
    Step.SKEW -> Res.string.maths_step_skew
    Step.INTERSECTION -> Res.string.maths_step_intersection
    Step.DISTANCE -> Res.string.maths_step_distance
    Step.ANGLE -> Res.string.maths_step_angle
    Step.ALL_ROOTS -> Res.string.maths_step_all_roots
    Step.MOIVRE -> Res.string.maths_step_moivre
    Step.EULER -> Res.string.maths_step_euler
    Step.COMPLEX_LOGARITHM -> Res.string.maths_step_complex_logarithm
    Step.COMPLEX_WAVE -> Res.string.maths_step_complex_wave
    Step.X_AND_Y -> Res.string.maths_step_x_and_y
    Step.SQUARED_LENGTHS -> Res.string.maths_step_squared_lengths
    Step.CIRCLE -> Res.string.maths_step_circle
    Step.DISC -> Res.string.maths_step_disc
    Step.OUTSIDE_CIRCLE -> Res.string.maths_step_outside_circle
    Step.RING -> Res.string.maths_step_ring
    Step.STRAIGHT_LINE -> Res.string.maths_step_straight_line
    Step.HALF_PLANE -> Res.string.maths_step_half_plane
}
