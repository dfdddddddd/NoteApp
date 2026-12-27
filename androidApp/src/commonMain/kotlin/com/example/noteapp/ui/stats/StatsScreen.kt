package com.example.noteapp.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.stats.StatsBuilder
import com.example.noteapp.core.stats.StatsReport
import com.example.noteapp.core.stats.TimeRow
import com.example.noteapp.core.stats.TimeTotals
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

const val STATS_TOTAL_TAG: String = "stats-total"
const val STATS_EMPTY_TAG: String = "stats-empty"
fun statsPeriodTag(period: StatsPeriod): String = "stats-period-${period.name}"
fun statsDayBarTag(day: Long): String = "stats-day-$day"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(viewModel: StatsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    Scaffold(
        containerColor = appColors.ground,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = appColors.ground),
                title = { Text(stringResource(Res.string.sort_total_time)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back))
                    }
                },
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp)) {
            StatsContent(state.period, state.report, state.loading, viewModel::setPeriod)
        }
    }
}

/** The screen's body, apart from the scaffold, so a test can reach it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsContent(
    period: StatsPeriod,
    report: StatsReport?,
    loading: Boolean,
    onPeriod: (StatsPeriod) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatsPeriod.entries.forEach {
            FilterChip(
                selected = it == period,
                onClick = { onPeriod(it) },
                label = { Text(stringResource(it.label)) },
                modifier = Modifier.testTag(statsPeriodTag(it)),
            )
        }
    }
    if (loading || report == null) return
    if (report.isEmpty) {
        Text(
            stringResource(Res.string.stats_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 24.dp).testTag(STATS_EMPTY_TAG),
        )
        return
    }
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            StatsBuilder.describe(report.totals.openMillis),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.testTag(STATS_TOTAL_TAG),
        )
        Text(
            stringResource(Res.string.stats_open_and_writing, StatsBuilder.describe(report.totals.activeMillis), report.totals.sessions),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Days(report.days)
    Ranking(stringResource(Res.string.library_title), report.notes)
    Ranking(stringResource(Res.string.library_folders), report.folders)
}

@Composable
private fun Days(days: List<Pair<Long, TimeTotals>>) {
    val shown = days.takeLast(MAX_BARS)
    val most = shown.maxOfOrNull { it.second.openMillis }?.coerceAtLeast(1L) ?: return
    Text(stringResource(Res.string.stats_per_day), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
    Row(
        Modifier.fillMaxWidth().height(120.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for ((day, totals) in shown) {
            Box(Modifier.weight(1f).fillMaxHeight().testTag(statsDayBarTag(day)), contentAlignment = Alignment.BottomCenter) {
                Box(
                    Modifier.fillMaxWidth()
                        .height((120 * totals.openMillis.toFloat() / most).dp.coerceAtLeast(2.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                )
                Box(
                    Modifier.fillMaxWidth()
                        .height((120 * totals.activeMillis.toFloat() / most).dp.coerceAtLeast(0.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
    Text(
        stringResource(Res.string.stats_legend),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Ranking(title: String, rows: List<TimeRow>) {
    if (rows.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 24.dp, bottom = 4.dp))
    for (row in rows.take(MAX_ROWS)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(row.name, modifier = Modifier.weight(1f), maxLines = 1)
            Text(
                StatsBuilder.describe(row.totals.openMillis),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(96.dp),
            )
        }
        HorizontalDivider()
    }
}

private const val MAX_BARS = 30
private const val MAX_ROWS = 15
