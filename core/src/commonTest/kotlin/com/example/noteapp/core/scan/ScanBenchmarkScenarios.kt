package com.example.noteapp.core.scan

import com.example.noteapp.core.scan.RealisticPhotos.Desk
import com.example.noteapp.core.scan.RealisticPhotos.Scene

/** The scenes the detector is measured on, each with the page it should find. */
object ScanBenchmarkScenarios {
    private fun quad(vararg p: Float) = Quad(ScanPoint(p[0], p[1]), ScanPoint(p[2], p[3]), ScanPoint(p[4], p[5]), ScanPoint(p[6], p[7]))

    private val upright = quad(110f, 50f, 370f, 50f, 370f, 320f, 110f, 320f)
    private val perspective = quad(130f, 60f, 360f, 45f, 420f, 330f, 70f, 315f)
    private val turned = SyntheticPhotos.rotated(quad(140f, 70f, 340f, 70f, 340f, 300f, 140f, 300f), 25f)
    private val big = quad(40f, 20f, 445f, 30f, 460f, 345f, 25f, 335f)

    val ALL: List<Pair<String, Scene>> = buildList {
        for (desk in Desk.entries) {
            add("upright on ${desk.name}" to Scene(upright, desk))
            add("perspective on ${desk.name}" to Scene(perspective, desk, seed = 2))
            add("turned on ${desk.name}" to Scene(turned, desk, seed = 3))
        }
        add("strong shadow, dark wood" to Scene(perspective, Desk.DARK_WOOD, seed = 4, falloff = 0.55f))
        add("glare, light wood" to Scene(perspective, Desk.LIGHT_WOOD, seed = 5, glare = true))
        add("bright phone beside it, grey desk" to Scene(upright, Desk.GREY_LAMINATE, seed = 6, distractor = quad(390f, 200f, 470f, 200f, 470f, 350f, 390f, 350f)))
        add("another sheet touching, dark cloth" to Scene(upright, Desk.DARK_CLOTH, seed = 7, distractor = quad(375f, 40f, 478f, 40f, 478f, 200f, 375f, 200f)))
        add("page filling the frame, stone" to Scene(big, Desk.SPECKLED_STONE, seed = 8))
        add("heavy noise, laminate" to Scene(perspective, Desk.GREY_LAMINATE, seed = 9, noise = 18f))
        add("dense text, light wood" to Scene(upright, Desk.LIGHT_WOOD, seed = 10, textLines = 9))
        add("running off the bottom, dark wood" to Scene(quad(110f, 80f, 370f, 70f, 390f, 420f, 95f, 430f), Desk.DARK_WOOD, seed = 11))
    }

    /** True when every found corner is within [tolerance] pixels of the page's. */
    fun matches(expected: Quad, found: Quad?, tolerance: Float = 8f, width: Float = 480f, height: Float = 360f): Boolean {
        if (found == null) return false
        // A corner past the frame is expected where the frame cuts it off.
        fun clamp(p: ScanPoint) = ScanPoint(p.x.coerceIn(0f, width), p.y.coerceIn(0f, height))
        val visible = Quad(clamp(expected.topLeft), clamp(expected.topRight), clamp(expected.bottomRight), clamp(expected.bottomLeft))
        if (expected != visible) {
            // Only the sides inside the frame can be checked against the photo.
            return visible.corners.filter { it.y < height && it.x < width && it.x > 0f && it.y > 0f }
                .all { corner -> found.corners.any { SyntheticPhotos.closeTo(it, corner, tolerance) } } &&
                found.corners.count { it.y >= height - 1f } >= 2
        }
        return expected.corners.all { corner -> found.corners.any { SyntheticPhotos.closeTo(it, corner, tolerance) } }
    }
}
