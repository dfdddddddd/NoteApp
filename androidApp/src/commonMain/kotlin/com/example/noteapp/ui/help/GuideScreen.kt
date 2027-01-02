package com.example.noteapp.ui.help

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.SearchField
import com.example.noteapp.ui.settings.SettingsSection
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

/** Opens the help, from wherever there is a button for it. Null where there is none, as in most tests. */
val LocalOpenGuide = staticCompositionLocalOf<(() -> Unit)?> { null }

const val GUIDE_OPEN_TAG: String = "guide-open"
const val GUIDE_MENU_TAG: String = "guide-menu"
const val GUIDE_SEARCH_TAG: String = "guide-search"
const val GUIDE_TOUR_TAG: String = "guide-tour"
const val GUIDE_SETTINGS_TAG: String = "guide-settings"
fun guideFolderTag(folder: GuideFolder): String = "guide-folder-${folder.name}"
fun guideArticleTag(id: String): String = "guide-article-$id"

/** How everything works: folders by what it is about, a search over all of it, and one page for each thing. */
@Composable
fun GuideScreen(onBack: () -> Unit, onTour: () -> Unit, onOpenSettings: (SettingsSection) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf<GuideFolder?>(null) }
    var articleId by rememberSaveable { mutableStateOf<String?>(null) }
    val article = remember(articleId) { guideArticles().firstOrNull { it.id == articleId } }
    val back = {
        when {
            article != null -> articleId = null
            query.isNotEmpty() -> query = ""
            folder != null -> folder = null
            else -> onBack()
        }
    }
    BackHandler(enabled = true, onBack = back)
    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), contentAlignment = Alignment.TopCenter) {
            val columns = if (maxWidth >= TWO_COLUMNS_FROM) 2 else 1
            Column(Modifier.widthIn(max = 860.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), back)
                    val title = when {
                        article != null -> article.folder.label
                        query.isBlank() && folder != null -> folder!!.label
                        else -> Res.string.guide_title
                    }
                    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                if (article == null) SearchField(query, { query = it }, stringResource(Res.string.guide_search), stringResource(Res.string.settings_search_clear), GUIDE_SEARCH_TAG)
                // Each page begins at its top.
                key(articleId, folder, query.isBlank()) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val inFolder = folder
                        when {
                            article != null -> Article(article, onOpenSettings) { articleId = it }
                            query.isNotBlank() -> {
                                val found = remember(query) { findInGuide(query) }
                                if (found.isEmpty()) Text(stringResource(Res.string.guide_nothing), Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                for (one in found) ArticleLine(one, withFolder = true) { articleId = one.id }
                            }
                            inFolder != null -> for (one in guideArticles().filter { it.folder == inFolder }) ArticleLine(one) { articleId = one.id }
                            else -> {
                                for (row in GuideFolder.entries.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    for (one in row) FolderCard(one, Modifier.weight(1f)) { folder = one }
                                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                                }
                                TextButton(onTour, Modifier.testTag(GUIDE_TOUR_TAG)) { Text(stringResource(Res.string.guide_tour)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TWO_COLUMNS_FROM = 640.dp
private val CardShape = RoundedCornerShape(18.dp)

@Composable
private fun FolderCard(folder: GuideFolder, modifier: Modifier, onOpen: () -> Unit) = Row(
    modifier.testTag(guideFolderTag(folder)).clip(CardShape).background(appColors.card).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 84.dp).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Box(Modifier.clip(CircleShape).background(appColors.selected).padding(11.dp)) { AppIcon(folder.icon, null, tint = appColors.onSelected) }
    Column {
        Text(stringResource(folder.label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(folder.about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ArticleLine(article: GuideArticle, withFolder: Boolean = false, onOpen: () -> Unit) = Row(
    Modifier.testTag(guideArticleTag(article.id)).fillMaxWidth().clip(CardShape).background(appColors.card).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(article.title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        if (withFolder) Text(stringResource(article.folder.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    AppIcon(Res.drawable.ic_keyboard_arrow_right, null)
}

@Composable
internal fun said(what: Say): String = stringResource(what.text, *what.with.map { stringResource(it) }.toTypedArray())

@Composable
private fun Article(article: GuideArticle, onOpenSettings: (SettingsSection) -> Unit, onOpen: (String) -> Unit) = Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Text(stringResource(article.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Text(said(article.about), style = MaterialTheme.typography.bodyLarge)
    GuideDrawing(article.picture)
    article.steps.forEachIndexed { i, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.defaultMinSize(28.dp, 28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text("${i + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Text(said(step), Modifier.weight(1f).padding(top = 3.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }
    article.opens?.let { section -> Button({ onOpenSettings(section) }, Modifier.testTag(GUIDE_SETTINGS_TAG)) { Text(stringResource(Res.string.guide_open_settings)) } }
    val others = guideArticles().filter { it.folder == article.folder && it.id != article.id }
    if (others.isNotEmpty()) Text(stringResource(Res.string.guide_related), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    for (one in others) ArticleLine(one) { onOpen(one.id) }
}
