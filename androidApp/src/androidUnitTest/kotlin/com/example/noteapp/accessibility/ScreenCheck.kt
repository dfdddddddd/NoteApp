package com.example.noteapp.accessibility

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.Parameters
import com.google.android.apps.common.testing.accessibility.framework.uielement.AccessibilityHierarchyAndroid
import com.google.android.apps.common.testing.accessibility.framework.utils.contrast.BitmapImage
import java.util.Locale
import kotlin.math.abs

/** What is wrong with the screen that is shown now, for someone who cannot see it, or not well. */
object ScreenCheck {

    var name = ""

    /** [covered] when something lies over most of the screen, as an open drawer does: what is under it is not looked at. */
    fun problems(compose: ComposeTestRule, covered: Boolean = false): List<String> {
        compose.waitForIdle()
        val roots = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
        return roots.flatMap { ofTree(it) } + roots.flatMap { ofView(it, covered) }
    }

    /** What TalkBack stops at, and what it says there. */
    private fun ofTree(root: SemanticsNode): List<String> {
        val found = mutableListOf<String>()
        fun visit(node: SemanticsNode) {
            val c = node.config
            // Material's own: its words are the system's, and a sheet also closes with "back".
            if (c.getOrNull(SemanticsProperties.ContentDescription)?.any { it in MATERIALS_OWN } == true) return
            val acts = SemanticsActions.OnClick in c || SemanticsActions.SetProgress in c || SemanticsActions.SetText in c
            if (acts && SemanticsProperties.Disabled !in c) {
                val name = nameOf(node)
                val what = "\"$name\" ${c.getOrNull(SemanticsProperties.TestTag).orEmpty()}"
                if (name.isBlank()) found += "no name: $what ${node.boundsInRoot}"
                if (SemanticsActions.OnClick in c && c.getOrNull(SemanticsProperties.Role) == null && SemanticsActions.SetText !in c) found += "no role: $what"
            }
            node.children.forEach(::visit)
        }
        visit(root)
        return found + small(root) + cutText(root)
    }

    /**
     * Compose makes the touch area of a small button bigger, but not where another begins: they share
     * what is between them. This is what is left for each, across and down. What is scrolled out of
     * sight counts as if it were not.
     */
    private fun small(root: SemanticsNode): List<String> {
        val scale = root.layoutInfo.density.density
        val full = 48 * scale
        val acting = listOf(SemanticsActions.OnClick, SemanticsActions.SetProgress)
        val targets = all(root).filter { node -> acting.any { it in node.config } && SemanticsProperties.Disabled !in node.config && node.size.width > 0 }
            .filter { it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { name -> name in MATERIALS_OWN } != true }
        fun SemanticsNode.area() = Rect(positionInRoot, size.toSize())
        fun room(size: Float, before: Float, after: Float): Float {
            val wanted = ((full - size) / 2).coerceAtLeast(0f)
            return size + minOf(wanted, before / 2) + minOf(wanted, after / 2)
        }
        return targets.mapNotNull { node ->
            val at = node.area()
            // One inside another is a button on a card, not a neighbour.
            val others = targets.filter { it !== node }.map { it.area() }.filter { !it.overlaps(at) }
            val beside = others.filter { it.top < at.bottom && it.bottom > at.top }
            val inLine = others.filter { it.left < at.right && it.right > at.left }
            val width = room(at.width, beside.filter { it.right <= at.left }.minOfOrNull { at.left - it.right } ?: full, beside.filter { it.left >= at.right }.minOfOrNull { it.left - at.right } ?: full)
            val height = room(at.height, inLine.filter { it.bottom <= at.top }.minOfOrNull { at.top - it.bottom } ?: full, inLine.filter { it.top >= at.bottom }.minOfOrNull { it.top - at.bottom } ?: full)
            if (width / scale >= SMALLEST_DP && height / scale >= SMALLEST_DP) null
            else "small: \"${nameOf(node)}\" ${node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()} ${(width / scale).toInt()}x${(height / scale).toInt()}"
        }
    }

    /** Words that do not fit where they are: ended with dots, or cut through. */
    private fun cutText(root: SemanticsNode): List<String> = all(root.unmerged()).mapNotNull { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.firstOrNull() ?: return@mapNotNull null
        val text = layout.layoutInput.text.text
        if (text.isBlank() || node.boundsInRoot.isEmpty) return@mapNotNull null // Nothing, or out of sight: a closed drawer.
        val scrolls = generateSequence(node.parent) { it.parent }.any { SemanticsProperties.VerticalScrollAxisRange in it.config || SemanticsProperties.HorizontalScrollAxisRange in it.config }
        val ellipsis = (0 until layout.lineCount).any(layout::isLineEllipsized)
        val widest = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) - layout.getLineLeft(it) } ?: 0f
        val overflows = layout.multiParagraph.didExceedMaxLines || layout.multiParagraph.height > layout.size.height + 1 || widest > layout.size.width + 1
        val clipped = !scrolls && (node.boundsInRoot.height < node.size.height - 1 || node.boundsInRoot.width < node.size.width - 1)
        // A word broken in the middle because the column is narrower than the word.
        // An invitation is a code to copy, not words: it may go on in the next line anywhere.
        val broken = !text.startsWith("noteapp-live://") && (0 until layout.lineCount - 1).any { line -> layout.getLineEnd(line).let { it in 1 until text.length && text[it - 1].isLetter() && text[it].isLetter() } }
        val why = listOfNotNull("dots".takeIf { ellipsis }, "overflow".takeIf { overflows && !ellipsis }, "clipped".takeIf { clipped }, "broken word".takeIf { broken })
        if (why.isEmpty()) null else "cut (${why.joinToString()}): \"$text\""
    }

    /**
     * Words and pictures too near the colour behind them, by WCAG: 4.5 to 1 for words, 3 to 1 for large
     * ones and for the picture on a button. Google's check has this too, but finds nothing in Compose.
     */
    private fun faint(root: SemanticsNode, picture: Bitmap): List<String> = all(root.unmerged()).mapNotNull { node ->
        val at = node.boundsInRoot
        val off = generateSequence(node) { it.parent }.any { SemanticsProperties.Disabled in it.config }
        val area = android.graphics.Rect(at.left.toInt(), at.top.toInt(), at.right.toInt(), at.bottom.toInt())
        if (off || !area.intersect(0, 0, picture.width, picture.height) || area.width() < 4 || area.height() < 4) return@mapNotNull null
        val pixels = IntArray(area.width() * area.height()).also { picture.getPixels(it, 0, area.width(), area.left, area.top, area.width(), area.height()) }
        val behind = Color(pixels.toList().groupingBy { it }.eachCount().maxBy { it.value }.key)
        if (behind.alpha < 1f) return@mapNotNull null
        fun strongest() = pixels.toSet().maxOf { contrast(Color(it), behind) }
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.firstOrNull()
        val isPicture = layout == null && node.config.getOrNull(SemanticsProperties.Role) == Role.Image
        if (!isPicture && layout?.layoutInput?.text.isNullOrBlank()) return@mapNotNull null
        // Scrolled half away, as at the end of a bar that fades there, there is only the rim of it to look at.
        if (isPicture && (at.width < node.size.width / 2f || at.height < node.size.height / 2f)) return@mapNotNull null
        val style = layout?.layoutInput?.style
        val color = style?.color?.takeIf { it.isSpecified }
        // Drawn over by something else, as by a message at the bottom: none of its own colour is to be seen.
        if (color != null && color.alpha == 1f && pixels.none { near(Color(it), color) }) return@mapNotNull null
        val found = if (color != null) contrast(color.compositeOver(behind), behind) else strongest()
        val sp = style?.fontSize?.value ?: 0f
        val wanted = if (isPicture || sp >= 18f || sp >= 14f && (style?.fontWeight?.weight ?: 400) >= 700) 3f else 4.5f
        val what = layout?.layoutInput?.text?.text ?: nameOf(node)
        if (found >= wanted) null else "faint: \"$what\" ${"%.1f".format(Locale.ROOT, found)} of $wanted, on ${behind.toHex()}"
    }

    private fun near(a: Color, b: Color) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.3f

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun Color.toHex() = "#%06X".format(toArgb() and 0xFFFFFF)

    private fun SemanticsNode.unmerged(): SemanticsNode = (root as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    /** Android asks for 48 dp and WCAG for 44, at its strictest level. Rows that touch each other may have 44. */
    private const val SMALLEST_DP = 43.5f

    private val MATERIALS_OWN = setOf("Close sheet", "Zavřít sešit", "Drag handle", "Úchyt pro přetažení", "Close navigation menu", "Zavřít navigační panel")

    private fun nameOf(node: SemanticsNode): String {
        val c = node.config
        val own = c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text)
        return own.joinToString(" ")
    }

    /** Google's checks, those that Accessibility Scanner makes on a device. */
    private fun ofView(root: SemanticsNode, covered: Boolean): List<String> {
        val view = (root.root as? ViewRootForTest)?.view ?: return listOf("no view")
        val hierarchy = AccessibilityHierarchyAndroid.newBuilder(view).build()
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        // To look at them: SCREENS=/some/folder ./gradlew ... --tests '*Accessibility*'
        System.getenv("SCREENS")?.let { dir -> java.io.File(dir, "$name-${root.hashCode()}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        val parameters = Parameters().apply { putScreenCapture(BitmapImage(picture)) }
        return (if (covered) emptyList() else faint(root, picture)) + AccessibilityCheckPreset.getAccessibilityHierarchyChecksForPreset(AccessibilityCheckPreset.LATEST)
            .flatMap { it.runCheckOnHierarchy(hierarchy, null, parameters) }
            .filter { it.type == AccessibilityCheckResultType.ERROR || it.type == AccessibilityCheckResultType.WARNING }
            .map { r ->
                val on = r.element
                "${r.type} ${r.sourceCheckClass.simpleName}: \"${on?.contentDescription ?: on?.text ?: ""}\" ${on?.boundsInScreen} ${r.getMessage(Locale.ENGLISH)}"
            }
    }
}
