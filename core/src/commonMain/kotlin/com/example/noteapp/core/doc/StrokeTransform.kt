package com.example.noteapp.core.doc

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/**
 * An affine transform applied to a stroke after it was drawn.
 *
 * ## Why a transform rather than rewriting the samples
 *
 * Moving a selection could be done by rewriting every point and saving new geometry files. That
 * would be simpler to render and wrong in three ways: dragging a page of handwriting would rewrite
 * megabytes, it would break the property that a geometry file is immutable and therefore shareable
 * between a page and its duplicate, and every nudge would be a new file rather than a changed
 * field. Storing the transform instead makes a move one small operation - which is also exactly
 * what a future CRDT merge needs to reconcile two people nudging the same stroke.
 *
 * ## Where it is applied
 *
 * Once, in [com.example.noteapp.core.ink.PageInkCache], when a stroke is loaded. Everything downstream - the renderer, the
 * eraser, hit-testing, bounds, export - sees transformed samples and needs no knowledge of this
 * type at all. That is the reason the transform is baked at load rather than carried through the
 * draw path: one place to get right instead of a dozen.
 *
 * Laid out as the usual 2x3 matrix: `x' = a*x + c*y + tx`, `y' = b*x + d*y + ty`.
 */
@Serializable
data class StrokeTransform(
    val a: Float = 1f,
    val b: Float = 0f,
    val c: Float = 0f,
    val d: Float = 1f,
    val tx: Float = 0f,
    val ty: Float = 0f,
) {
    val isIdentity: Boolean
        get() = a == 1f && b == 0f && c == 0f && d == 1f && tx == 0f && ty == 0f

    val determinant: Float get() = a * d - b * c

    /**
     * How much a stroke's drawn width should change under this transform.
     *
     * The square root of the area scale, which is the only sensible single answer for a
     * non-uniform scale: a stroke stretched twice as wide and left the same height has to thicken
     * by something, and the geometric mean is what keeps a resized block of handwriting looking
     * like the same pen rather than like a different one.
     */
    val widthScale: Float get() = sqrt(abs(determinant)).coerceAtLeast(MIN_WIDTH_SCALE)

    fun mapX(x: Float, y: Float): Float = a * x + c * y + tx

    fun mapY(x: Float, y: Float): Float = b * x + d * y + ty

    /** Bounds of a transformed rectangle. All four corners, since rotation tilts it. */
    fun apply(rect: RectPt): RectPt {
        if (isIdentity) return rect
        val xs = floatArrayOf(
            mapX(rect.left, rect.top),
            mapX(rect.right, rect.top),
            mapX(rect.right, rect.bottom),
            mapX(rect.left, rect.bottom),
        )
        val ys = floatArrayOf(
            mapY(rect.left, rect.top),
            mapY(rect.right, rect.top),
            mapY(rect.right, rect.bottom),
            mapY(rect.left, rect.bottom),
        )
        return RectPt.ofPoints(xs, ys)
    }

    /** This transform followed by [next]. */
    fun then(next: StrokeTransform): StrokeTransform = StrokeTransform(
        a = next.a * a + next.c * b,
        b = next.b * a + next.d * b,
        c = next.a * c + next.c * d,
        d = next.b * c + next.d * d,
        tx = next.a * tx + next.c * ty + next.tx,
        ty = next.b * tx + next.d * ty + next.ty,
    )

    /** The inverse, or null when the transform collapses the plane. */
    fun inverse(): StrokeTransform? {
        val det = determinant
        if (abs(det) < 1e-9f) return null
        return StrokeTransform(
            a = d / det,
            b = -b / det,
            c = -c / det,
            d = a / det,
            tx = (c * ty - d * tx) / det,
            ty = (b * tx - a * ty) / det,
        )
    }

    companion object {
        val IDENTITY = StrokeTransform()

        /**
         * Floor on the width scale.
         *
         * A selection squashed to nothing would otherwise leave strokes with zero width, which is
         * invisible and unrecoverable by eye. Keeping a hairline means the user can always see
         * what they did and undo it.
         */
        const val MIN_WIDTH_SCALE: Float = 0.05f

        fun translate(dx: Float, dy: Float): StrokeTransform = StrokeTransform(tx = dx, ty = dy)

        fun scaleAbout(
            centreX: Float,
            centreY: Float,
            scaleX: Float,
            scaleY: Float = scaleX,
        ): StrokeTransform = StrokeTransform(
            a = scaleX,
            d = scaleY,
            tx = centreX - centreX * scaleX,
            ty = centreY - centreY * scaleY,
        )

        fun rotateAbout(centreX: Float, centreY: Float, degrees: Float): StrokeTransform {
            val radians = degrees * PI.toFloat() / 180f
            val cosAngle = cos(radians)
            val sinAngle = sin(radians)
            return StrokeTransform(
                a = cosAngle,
                b = sinAngle,
                c = -sinAngle,
                d = cosAngle,
                tx = centreX - centreX * cosAngle + centreY * sinAngle,
                ty = centreY - centreX * sinAngle - centreY * cosAngle,
            )
        }

        /**
         * The transform that takes one rectangle onto another.
         *
         * What a resize handle produces: the selection's bounds before the drag, and where the
         * handle has dragged them to.
         */
        fun between(from: RectPt, to: RectPt): StrokeTransform {
            val scaleX = if (from.width == 0f) 1f else to.width / from.width
            val scaleY = if (from.height == 0f) 1f else to.height / from.height
            return StrokeTransform(
                a = scaleX,
                d = scaleY,
                tx = to.left - from.left * scaleX,
                ty = to.top - from.top * scaleY,
            )
        }
    }
}
