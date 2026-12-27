package com.example.noteapp.ui.math

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import com.example.noteapp.core.math.GlyphSize
import com.example.noteapp.core.math.GlyphStyle
import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathGlyphs
import com.example.noteapp.core.math.MathLayout
import com.example.noteapp.core.math.MathPicture
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.Face
import com.example.noteapp.graphics.color
import com.example.noteapp.graphics.drawShape
import com.example.noteapp.graphics.drawText
import com.example.noteapp.graphics.glyphPaint
import com.example.noteapp.graphics.ink
import com.example.noteapp.graphics.inkBounds
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.size
import com.example.noteapp.graphics.strokeWidth
import com.example.noteapp.graphics.widthOf

/** The platform's own serif letters, for [MathLayout] and for drawing what it sets out. */
class FontMathGlyphs : MathGlyphs {
    private val faces = GlyphStyle.entries.associateWith {
        glyphPaint(Face.SERIF, bold = it == GlyphStyle.BOLD, italic = it == GlyphStyle.LETTER, size = 1f)
    }
    private val line = paintOf(stroke = true, round = true)

    private fun set(size: Float, style: GlyphStyle) = faces.getValue(style).also { it.size = size }

    override fun measure(text: String, size: Float, style: GlyphStyle): GlyphSize {
        val paint = set(size, style)
        val (_, top, right, bottom) = paint.inkBounds(text)
        // A slanted letter leans out of its own width, and would touch what follows.
        val width = maxOf(paint.widthOf(text), right + if (style == GlyphStyle.LETTER) size * 0.02f else 0f)
        return GlyphSize(width, -top, bottom)
    }

    fun draw(picture: MathPicture, x: Float, y: Float, color: Int, canvas: Canvas) {
        for (mark in picture.marks) when (mark) {
            is MathPicture.Text -> canvas.drawText(mark.text, x + mark.x, y + mark.y, set(mark.size, mark.style).also { it.ink = color })
            is MathPicture.Line -> {
                line.color = color
                line.strokeWidth = mark.thickness
                val path = Path()
                for (i in mark.x.indices) if (i == 0) path.moveTo(x + mark.x[0], y + mark.y[0]) else path.lineTo(x + mark.x[i], y + mark.y[i])
                canvas.drawShape(path, line)
            }
        }
    }
}

/** Maths as it is printed in a book, several [lines] one under another. Made smaller when it would not fit. */
@Composable
fun MathView(lines: List<MathExpr>, size: TextUnit, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val glyphs = remember { FontMathGlyphs() }
    val said = remember(lines) { lines.joinToString("\n", transform = MathPrinter::latex) }
    BoxWithConstraints(modifier.semantics { contentDescription = said }, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val picture = remember(lines, size, density, constraints) {
            val wanted = with(density) { size.toPx() }
            val layout = MathLayout(glyphs)
            val full = layout.picture(lines, wanted)
            val fits = minOf(1f, constraints.maxWidth / full.width, constraints.maxHeight / full.height)
            // Scripts have a smallest size, so a smaller one is a little wider than its share.
            if (fits < 1f) layout.picture(lines, wanted * fits * 0.97f) else full
        }
        with(density) {
            Canvas(Modifier.size(picture.width.toDp(), picture.height.toDp())) {
                drawIntoCanvas { glyphs.draw(picture, 0f, picture.ascent, color.toArgb(), it.nativeCanvas) }
            }
        }
    }
}
