package com.example.noteapp.ui.math

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.math.check.AngleUnit
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.math.check.Angles
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.ChoicePills
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

fun angleUnitTag(use: AngleUse, unit: AngleUnit): String = "angles-$use-$unit"

/** Degrees or radians, for calculus or for everything else, and what that comes to. */
@Composable
fun AngleChoice(use: AngleUse, angles: Angles, onUnit: (AngleUnit) -> Unit, modifier: Modifier = Modifier) {
    val isCalculus = use == AngleUse.CALCULUS
    // A slope is of a letter, and that is in one or the other.
    val units = if (isCalculus) listOf(AngleUnit.RADIANS, AngleUnit.DEGREES) else listOf(AngleUnit.AUTOMATIC, AngleUnit.DEGREES, AngleUnit.RADIANS)
    val chosen = angles.of(use)
    Column(modifier, Arrangement.spacedBy(2.dp)) {
        Text(stringResource(if (isCalculus) Res.string.angles_in_calculus else Res.string.angles_elsewhere), style = MaterialTheme.typography.bodyLarge)
        ChoicePills(units.map { it to stringResource(name(it)) }, chosen, onUnit, tagOf = { angleUnitTag(use, it) })
        Text(stringResource(about(isCalculus, chosen)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun name(unit: AngleUnit): StringResource = when (unit) {
    AngleUnit.AUTOMATIC -> Res.string.angles_automatic
    AngleUnit.DEGREES -> Res.string.angles_degrees
    AngleUnit.RADIANS -> Res.string.angles_radians
}

private fun about(isCalculus: Boolean, unit: AngleUnit): StringResource = when {
    isCalculus -> if (unit == AngleUnit.DEGREES) Res.string.angles_calculus_degrees_about else Res.string.angles_calculus_radians_about
    unit == AngleUnit.DEGREES -> Res.string.angles_degrees_about
    unit == AngleUnit.RADIANS -> Res.string.angles_radians_about
    else -> Res.string.angles_automatic_about
}
