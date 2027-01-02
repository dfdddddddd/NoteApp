package com.example.noteapp.ui.help

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.theme.appColors
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

const val TOUR_SKIP_TAG: String = "tour-skip"
const val TOUR_NEXT_TAG: String = "tour-next"
const val TOUR_BACK_TAG: String = "tour-back"

/** The main things in a few pages. Opens by itself the first time, and from the help after that. */
@Composable
fun TourScreen(onDone: () -> Unit) {
    val pages = rememberPagerState { TOUR.size }
    val scope = rememberCoroutineScope()
    fun go(by: Int) { scope.launch { pages.animateScrollToPage((pages.currentPage + by).coerceIn(TOUR.indices)) } }
    BackHandler(enabled = true) { if (pages.currentPage > 0) go(-1) else onDone() }
    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val isLast = pages.currentPage == TOUR.lastIndex
            TextButton(onDone, Modifier.align(Alignment.End).testTag(TOUR_SKIP_TAG)) { Text(stringResource(Res.string.tour_skip)) }
            HorizontalPager(pages, Modifier.weight(1f).fillMaxWidth()) { at ->
                val page = TOUR[at]
                // Centred where there is room, and scrolled where a large text leaves none.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        GuideDrawing(page.picture)
                        Text(stringResource(page.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        Text(said(page.text), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    }
                }
            }
            val place = stringResource(Res.string.tour_place, pages.currentPage + 1, TOUR.size)
            Row(Modifier.padding(vertical = 14.dp).clearAndSetSemantics { contentDescription = place }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in TOUR.indices) Box(Modifier.size(9.dp).background(if (i == pages.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
            }
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ go(-1) }, Modifier.testTag(TOUR_BACK_TAG), enabled = pages.currentPage > 0) { Text(stringResource(Res.string.tour_back)) }
                Button({ if (isLast) onDone() else go(1) }, Modifier.testTag(TOUR_NEXT_TAG)) { Text(stringResource(if (isLast) Res.string.tour_start else Res.string.tour_next)) }
            }
        }
    }
}
