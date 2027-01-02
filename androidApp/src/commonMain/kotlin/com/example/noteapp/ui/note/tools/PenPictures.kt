package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.note.tools.PenTint.*
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import kotlin.math.min
import org.jetbrains.compose.resources.StringResource

/** What a part of a pen's picture is coloured with. [INK] is the pen's own colour. */
internal enum class PenTint { INK, BODY, DARK, CARD, WOOD, GOLD, TAN, PINK, WHITE, SLIT }

internal class PenPart(val path: Path, val tint: PenTint, val edged: Boolean, val lineWidth: Float? = null, val alpha: Float = 1f)

/** One of the five pictures of a kind of pen. */
class PenPicture internal constructor(val name: StringResource, draw: PenPictureScope.() -> Unit) {
    internal val parts: List<PenPart> by lazy { PenPictureScope().apply(draw).parts }

    companion object {
        /** The five of [kind], the usual one first. The tape is no pen, and has a roll of its own. */
        fun of(kind: PenKind): List<PenPicture> = PICTURES[kind].orEmpty()
    }
}

/**
 * A pen, tip up as in a cup, in its colour. Its thin edge keeps black to be seen in the dark theme and white in
 * the light one.
 */
@Composable
fun PenPictureImage(kind: PenKind, picture: Int, color: ArgbColor, modifier: Modifier = Modifier) {
    val parts = PenPicture.of(kind).let { it.getOrNull(picture) ?: it.firstOrNull() }?.parts ?: return
    val isDark = LocalIsDarkTheme.current
    val card = appColors.card
    Canvas(modifier) { drawPenPicture(parts, Color(color.withAlpha(0xFF).packed), isDark, card) }
}

private fun DrawScope.drawPenPicture(parts: List<PenPart>, ink: Color, isDark: Boolean, card: Color) {
    val scale = min(size.width / WIDTH, size.height / HEIGHT)
    val edge = if (isDark) Color(0xFFC3CBD3) else Color(0xFF4A5560)
    fun colorOf(tint: PenTint): Color = when (tint) {
        INK -> ink
        BODY -> if (isDark) Color(0xFF4A515A) else Color(0xFFE3E8ED)
        DARK -> if (isDark) Color(0xFF8B9198) else Color(0xFF8A959F)
        CARD -> card
        WOOD -> Color(0xFFEBCB9B)
        GOLD -> Color(0xFFE3B34C)
        TAN -> Color(0xFFD9B36C)
        PINK -> Color(0xFFE79AA5)
        WHITE -> Color.White
        SLIT -> Color(0xFF4A5560)
    }
    withTransform({
        translate((size.width - WIDTH * scale) / 2f, (size.height - HEIGHT * scale) / 2f)
        // Drawn tip down, and turned over here.
        scale(scale, -scale, Offset.Zero)
        translate(0f, -BASE)
    }) {
        for (part in parts) {
            if (part.lineWidth != null) {
                drawPath(part.path, colorOf(part.tint), part.alpha, Stroke(part.lineWidth, cap = StrokeCap.Round))
                continue
            }
            drawPath(part.path, colorOf(part.tint))
            if (part.edged) drawPath(part.path, edge, style = Stroke(1f, join = StrokeJoin.Round))
        }
    }
}

private const val WIDTH = 44f
private const val HEIGHT = 39f
private const val BASE = 38f

/** What the pictures are written down in. Each part has a thin edge, but for lines. */
internal class PenPictureScope {
    val parts = mutableListOf<PenPart>()

    fun box(x: Float, y: Float, width: Float, height: Float, tint: PenTint, corner: Float = 1f, edged: Boolean = true) {
        val radius = CornerRadius(min(corner, min(width, height) / 2f))
        parts += PenPart(Path().apply { addRoundRect(RoundRect(Rect(Offset(x, y), androidx.compose.ui.geometry.Size(width, height)), radius)) }, tint, edged)
    }

    fun circle(x: Float, y: Float, radius: Float, tint: PenTint, edged: Boolean = true) {
        parts += PenPart(Path().apply { addOval(Rect(Offset(x, y), radius)) }, tint, edged)
    }

    fun shape(path: String, tint: PenTint, edged: Boolean = true) {
        parts += PenPart(parsed(path), tint, edged)
    }

    fun line(path: String, tint: PenTint, width: Float, alpha: Float) {
        parts += PenPart(parsed(path), tint, edged = false, lineWidth = width, alpha = alpha)
    }

    private fun parsed(path: String) = PathParser().parsePathString(path).toPath()
}

/** The shapes of docs/milestones/images/M9c-pen-pictures.js, which has them as they were agreed on. */
private val PICTURES: Map<PenKind, List<PenPicture>> = mapOf(
    PenKind.BALLPOINT to listOf(
        PenPicture(Res.string.pen_picture_ballpoint_click_pen) {
            box(20.5f, 1f, 3f, 5f, DARK)
            box(17.5f, 5f, 9f, 18f, BODY, 2f)
            box(17.5f, 16f, 9f, 5f, INK, 0f)
            shape("M17.5 23h9l-3 9h-3z", DARK)
            shape("M20.5 32h3l-1.5 4z", INK)
        },
        PenPicture(Res.string.pen_picture_ballpoint_grip) {
            box(18f, 1f, 8f, 13f, BODY, 3f)
            box(16f, 12f, 12f, 13f, INK, 3.5f)
            line("M17.500 16h9M17 19h10M17.500 22h9", WHITE, 1.1f, 0.6f)
            shape("M18 25h8l-2.500 7h-3z", DARK)
            shape("M20.5 32h3l-1.500 4z", INK)
        },
        PenPicture(Res.string.pen_picture_ballpoint_with_a_clip) {
            shape("M26 3h4.500v13l-2 1.500v-11.500h-2.500z", DARK)
            box(17.5f, 1f, 9f, 23f, INK, 2f)
            box(17.5f, 17f, 9f, 2.5f, BODY, 0f)
            shape("M17.5 24h9l-3 8h-3z", BODY)
            shape("M20.5 32h3l-1.500 4z", INK)
        },
        PenPicture(Res.string.pen_picture_ballpoint_twist) {
            shape("M19.500 1h5l2 15h-9z", INK)
            box(16.7f, 15.5f, 10.6f, 3f, GOLD)
            shape("M17.500 18.500h9l-3 13.500h-3z", BODY)
            shape("M20.500 32h3l-1.500 4z", INK)
        },
        PenPicture(Res.string.pen_picture_ballpoint_chubby) {
            box(14.5f, 2f, 15f, 19f, INK, 6f)
            box(14.5f, 14.5f, 15f, 4f, BODY, 0f)
            line("M18 6.500v5", WHITE, 2f, 0.5f)
            shape("M15 20.500h14l-4.500 9h-5z", DARK)
            shape("M19.500 29.500h5l-2.500 6.500z", INK)
        },
    ),
    PenKind.FOUNTAIN to listOf(
        PenPicture(Res.string.pen_picture_fountain_classic) {
            box(17f, 1f, 10f, 16f, BODY, 3f)
            box(17f, 13f, 10f, 4f, INK, 0f)
            box(18.5f, 17f, 7f, 3f, DARK)
            shape("M17 20h10l1 6-6 10-6-10z", INK)
            line("M22 27v8", CARD, 1f, 1f)
            circle(22f, 26f, 1.5f, CARD, edged = false)
        },
        PenPicture(Res.string.pen_picture_fountain_gold_nib) {
            box(17f, 1f, 10f, 17f, INK, 3f)
            box(17f, 12.5f, 10f, 2f, GOLD, 0f)
            box(18f, 18f, 8f, 2.5f, DARK)
            shape("M17.500 20.500h9l1.500 5-6 10.500-6-10.500z", GOLD)
            line("M22 26v9", SLIT, 1f, 1f)
            circle(22f, 25.5f, 1.4f, SLIT, edged = false)
        },
        PenPicture(Res.string.pen_picture_fountain_hooded_nib) {
            box(17.5f, 1f, 9f, 11f, BODY, 3.5f)
            box(17.5f, 10.5f, 9f, 2f, GOLD, 0f)
            shape("M17 12.500h10c1 8-1.500 14-3.500 18h-3c-2-4-4.500-10-3.500-18z", INK)
            line("M19.700 15v6", WHITE, 1.4f, 0.5f)
            shape("M20.500 30.500h3l-1.500 6z", GOLD)
        },
        PenPicture(Res.string.pen_picture_fountain_dip_pen) {
            shape("M21 1h2l2 21h-6z", WOOD)
            box(18.5f, 20f, 7f, 4.5f, INK)
            shape("M18.500 24.500h7l.5 3.500-4 8-4-8z", DARK)
            line("M22 29v6", CARD, 1f, 1f)
        },
        PenPicture(Res.string.pen_picture_fountain_ink_window) {
            box(18.5f, 1f, 7f, 4f, DARK)
            box(15.5f, 5f, 13f, 15f, BODY, 3f)
            box(18f, 8f, 8f, 9f, CARD)
            box(18.5f, 8.5f, 7f, 4.5f, INK, 0f, edged = false)
            box(17.5f, 20f, 9f, 3f, INK, 0f)
            shape("M17.500 23h9l.5 4-5 9-5-9z", DARK)
            line("M22 28v7", CARD, 1f, 1f)
        },
    ),
    PenKind.CALLIGRAPHY to listOf(
        PenPicture(Res.string.pen_picture_calligraphy_slanted) {
            shape("M19 1q3-1 6 0l1.5 18h-9z", BODY)
            box(17.5f, 16f, 9f, 4f, INK, 0f)
            shape("M17.5 20h9v9l-9 6z", DARK)
            shape("M17.5 31.5l9-6v4l-9 6.5z", INK)
        },
        PenPicture(Res.string.pen_picture_calligraphy_broad) {
            box(18.5f, 1f, 7f, 17f, BODY, 3f)
            box(18.5f, 14f, 7f, 4f, INK, 0f)
            shape("M19 18h6l6 13h-18z", DARK)
            shape("M13 31h18v4.500h-18z", INK)
        },
        PenPicture(Res.string.pen_picture_calligraphy_reed) {
            box(17.5f, 1f, 9f, 10f, TAN, 2f)
            box(17.5f, 11f, 9f, 11f, TAN, 2f)
            box(16.5f, 9.7f, 11f, 2.6f, INK, 1.3f)
            shape("M17.500 22h9v6l-9 6.500z", TAN)
            shape("M17.500 30.500l9-6v4.500l-9 7z", INK)
        },
        PenPicture(Res.string.pen_picture_calligraphy_round_plate) {
            shape("M20.500 1h3l2.500 16h-8z", WOOD)
            box(18f, 15f, 8f, 3.5f, INK)
            shape("M19 18.500h6l-1 7h-4z", DARK)
            circle(22f, 30f, 6.5f, INK)
            line("M19.500 29.500q.5-2 2.500-2.500", WHITE, 1.4f, 0.55f)
        },
        PenPicture(Res.string.pen_picture_calligraphy_flat_plate) {
            shape("M20.500 1h3l3.500 20h-10z", INK)
            box(16f, 20f, 12f, 4f, BODY)
            box(17.5f, 24f, 9f, 8f, DARK, 0f)
            box(17.5f, 32f, 9f, 3.5f, INK, 0f)
        },
    ),
    PenKind.PENCIL to listOf(
        PenPicture(Res.string.pen_picture_pencil_with_eraser) {
            box(17f, 1f, 10f, 4f, PINK, 1.5f)
            box(17f, 5f, 10f, 2.5f, DARK, 0f)
            box(17f, 7.5f, 10f, 16f, INK, 0f)
            line("M20.3 8v15M23.7 8v15", WHITE, 1f, 0.45f)
            shape("M17 23.5h10l-5 13z", WOOD)
            shape("M20.1 31.5h3.8l-1.9 5z", INK)
        },
        PenPicture(Res.string.pen_picture_pencil_mechanical) {
            box(20f, 1f, 4f, 4f, DARK)
            shape("M26 5h4v11l-1.800 1.500v-10h-2.200z", DARK)
            box(18f, 4f, 8f, 20f, INK, 1.5f)
            line("M18.500 18h7M18.500 20h7M18.500 22h7", WHITE, 1f, 0.55f)
            shape("M18 24h8l-2.500 7h-3z", BODY)
            box(21.3f, 31f, 1.4f, 5f, INK, 0f)
        },
        PenPicture(Res.string.pen_picture_pencil_stub) {
            box(16f, 1f, 12f, 10f, INK)
            line("M20 1.500v9M24 1.500v9", WHITE, 1f, 0.45f)
            shape("M16 11h12l-6 13.500z", WOOD)
            shape("M19.700 19.500h4.600l-2.300 5z", INK)
        },
        PenPicture(Res.string.pen_picture_pencil_clear_stick) {
            box(18.5f, 5f, 7f, 19f, BODY, 0f)
            box(19f, 1f, 6f, 4.5f, INK, 1.5f)
            box(20.8f, 7f, 2.4f, 17f, INK, 0f, edged = false)
            shape("M18.5 24h7l-2 8h-3z", GOLD)
            shape("M20.5 32h3l-1.500 4z", INK)
        },
        PenPicture(Res.string.pen_picture_pencil_striped) {
            box(17f, 1f, 10f, 23f, BODY, 3f)
            shape("M17 8l10-5v5l-10 5zM17 17l10-5v5l-10 5z", INK)
            shape("M17 23.500h10l-5 13z", WOOD)
            shape("M20.1 31.5h3.8l-1.9 5z", INK)
        },
    ),
    PenKind.BRUSH to listOf(
        PenPicture(Res.string.pen_picture_brush_round) {
            shape("M20.5 1h3l1.5 17h-6z", BODY)
            box(18f, 16f, 8f, 6f, DARK)
            box(18f, 13.5f, 8f, 3f, INK, 0f)
            shape("M18 22h8c3 5-1 9-4 14.500c-3-5.500-7-9.500-4-14.500z", INK)
        },
        PenPicture(Res.string.pen_picture_brush_flat) {
            shape("M20.500 1h3l2 15h-7z", WOOD)
            shape("M18.500 15h7l3 7h-13z", DARK)
            box(15.5f, 22f, 13f, 13f, INK)
            line("M19 27v8M22 25v10M25 27v8", WHITE, 1f, 0.45f)
        },
        PenPicture(Res.string.pen_picture_brush_fan) {
            shape("M20.800 1h2.400l1.300 18h-5z", WOOD)
            shape("M19.500 18h5l1 5h-7z", DARK)
            shape("M18.500 23h7l8 9q-11.500 8-23 0z", INK)
            line("M20 25l-4 8M22 25v10M24 25l4 8", WHITE, 1f, 0.5f)
        },
        PenPicture(Res.string.pen_picture_brush_painter) {
            shape("M19.500 2q2.500-2 5 0l1 9q5 1 5.500 5h-18q.5-4 5.500-5z", TAN)
            box(12.5f, 16f, 19f, 5.5f, DARK)
            shape("M13 21.500h18l1 12.500q-10 3.500-20 0z", INK)
            line("M17 25v9M22 24v11M27 25v9", WHITE, 1f, 0.45f)
        },
        PenPicture(Res.string.pen_picture_brush_long_hair) {
            box(19f, 1f, 6f, 9f, INK, 2.5f)
            box(20f, 10f, 4f, 6f, DARK)
            shape("M20 16h4c2.500 7 .5 12-2.500 20.500c-1.500-9-3.500-14-1.500-20.500z", INK)
        },
    ),
    PenKind.MARKER to listOf(
        PenPicture(Res.string.pen_picture_marker_round_tip) {
            box(15.5f, 1f, 13f, 21f, BODY, 2.5f)
            box(15.5f, 14f, 13f, 5f, INK, 0f)
            shape("M15.5 22h13l-2.5 6h-8z", DARK)
            shape("M19 28h6v5q-3 4-6 0z", INK)
        },
        PenPicture(Res.string.pen_picture_marker_wedge_tip) {
            box(15f, 1f, 14f, 20f, INK, 2.5f)
            box(15f, 6f, 14f, 8f, BODY, 0f)
            shape("M15 21h14l-2 6h-10z", DARK)
            shape("M18 27h8v3l-8 6.500z", INK)
        },
        PenPicture(Res.string.pen_picture_marker_fineliner) {
            box(18.5f, 1f, 7f, 20f, BODY, 1.5f)
            box(18.5f, 1f, 7f, 5f, INK, 1.5f)
            shape("M18.500 21h7l-1.500 7h-4z", DARK)
            box(20.8f, 28f, 2.4f, 4f, BODY, 0f)
            box(21.2f, 32f, 1.6f, 4.5f, INK, 0f)
        },
        PenPicture(Res.string.pen_picture_marker_two_ends) {
            shape("M20.500 1h3v4h-3z", INK)
            shape("M18 8l2-3h4l2 3z", DARK)
            box(16.5f, 8f, 11f, 16f, BODY)
            box(16.5f, 13f, 11f, 6f, INK, 0f)
            shape("M16.500 24h11l-2 4h-7z", DARK)
            shape("M18.500 28h7v4l-7 4.500z", INK)
        },
        PenPicture(Res.string.pen_picture_marker_jumbo) {
            box(12f, 4f, 20f, 19f, INK, 4f)
            line("M16 8v11", WHITE, 2f, 0.5f)
            shape("M14 23h16l-3 5h-10z", BODY)
            shape("M17 28h10v5q-5 5-10 0z", INK)
        },
    ),
    PenKind.HIGHLIGHTER to listOf(
        PenPicture(Res.string.pen_picture_highlighter_block) {
            box(14f, 1f, 16f, 20f, INK, 3f)
            box(14f, 15f, 16f, 3f, BODY, 0f)
            shape("M14 21h16l-3 6h-10z", DARK)
            shape("M17 27h10v4l-10 5.5z", INK)
        },
        PenPicture(Res.string.pen_picture_highlighter_slim) {
            shape("M25 3h4.500v12l-2 1.500v-10.500h-2.500z", INK)
            box(17.5f, 1f, 8.5f, 22f, BODY, 2f)
            box(17.5f, 17f, 8.5f, 4f, INK, 0f)
            shape("M17.500 23h8.500l-1 5h-6.500z", DARK)
            shape("M18.700 28h6.100v3.500l-6.100 4.500z", INK)
        },
        PenPicture(Res.string.pen_picture_highlighter_pocket) {
            shape("M22 3c9 0 11 5 11 10s-3 10-7 11h-8c-4-1-7-6-7-11s2-10 11-10z", INK)
            shape("M17 12h10v3h-10z", BODY)
            shape("M17 24h10l-1 5h-8z", DARK)
            shape("M18 29h8v3l-8 4.500z", INK)
        },
        PenPicture(Res.string.pen_picture_highlighter_gel_stick) {
            box(16f, 1f, 12f, 5f, DARK, 1.5f)
            box(14.5f, 6f, 15f, 17f, BODY, 1.5f)
            box(14.5f, 11f, 15f, 7f, INK, 0f)
            shape("M16.500 23h11v7q0 6-5.500 6t-5.500-6z", INK)
        },
        PenPicture(Res.string.pen_picture_highlighter_ink_tank) {
            box(15f, 1f, 14f, 20f, CARD, 3f)
            shape("M15.500 14q3.500 2.500 6.500 0t6.500 0v-10q0-2.500-2.500-2.500h-8q-2.500 0-2.500 2.500z", INK, edged = false)
            box(15f, 20f, 14f, 3f, DARK)
            shape("M16 23h12l-2 5h-8z", BODY)
            shape("M18 28h8v3.500l-8 5z", INK)
        },
    ),
)
