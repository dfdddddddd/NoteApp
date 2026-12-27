package com.example.noteapp.core.scan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The page finder against photographs made to look like a phone's: textured and coloured desks,
 * light falling off across the frame, glare, sensor noise, soft edges, text that follows the page
 * through perspective, a bright object beside it, a page running off the frame - each scene in four
 * random variations. Before the edge-based finder, the same scenes found 68 pages of 100: none on a
 * light grey or a white desk, none beside a bright phone, none in heavy noise.
 *
 * Synthetic all the same. Passing here is necessary, not sufficient: see KNOWN_ISSUES.
 */
class ScanBenchmarkTest {

    private fun detect(photo: ArgbImage): Quad? = PageDetector.detect(photo.toGray(480).first)

    private fun variation(scene: RealisticPhotos.Scene, seed: Int) = RealisticPhotos.Scene(
        scene.page, scene.desk, seed * 97 + scene.seed, scene.falloff, scene.noise, scene.glare,
        scene.distractor, scene.textLines, scene.paper,
    )

    @Test
    fun everyScenePageIsFoundInEveryVariation() {
        val missed = ArrayList<String>()
        for ((name, scene) in ScanBenchmarkScenarios.ALL) for (seed in 1..4) {
            val found = detect(RealisticPhotos.render(variation(scene, seed)))
            if (!ScanBenchmarkScenarios.matches(scene.page, found)) missed += "$name (variation $seed): $found"
        }
        assertTrue(missed.isEmpty(), "missed ${missed.size}:\n" + missed.joinToString("\n"))
    }

    /** With no page in the photo, the finder must say so rather than outline the desk or the frame. */
    @Test
    fun anEmptyDeskHasNoPage() {
        for (desk in RealisticPhotos.Desk.entries) for (seed in 1..3) {
            val nowhere = Quad(ScanPoint(-50f, -50f), ScanPoint(-40f, -50f), ScanPoint(-40f, -40f), ScanPoint(-50f, -40f))
            val empty = RealisticPhotos.render(RealisticPhotos.Scene(nowhere, desk, seed, textLines = 0))
            assertNull(detect(empty), "a page was found on an empty ${desk.name} desk")
        }
    }

    /** The phone is brighter than the paper; the paper is still the page. */
    @Test
    fun aBrighterObjectBesideThePageIsNotTakenForIt() {
        val (_, scene) = ScanBenchmarkScenarios.ALL.first { it.first.startsWith("bright phone") }
        val found = detect(RealisticPhotos.render(scene))
        assertTrue(ScanBenchmarkScenarios.matches(scene.page, found), "found $found")
    }

    @Test
    fun theWholePipelineFindsThePageInAColourPhoto() {
        val (_, scene) = ScanBenchmarkScenarios.ALL.first { it.first == "perspective on WHITE_TABLE" }
        val photo = RealisticPhotos.render(scene)
        val corners = ScanPipeline.initialCorners(photo)
        assertTrue(ScanBenchmarkScenarios.matches(scene.page, corners), "the pipeline started from $corners")
        assertEquals(4, corners.corners.size)
    }

    /**
     * Not only the right page but its corners within a few pixels: a corner a few pixels out leaves a
     * sliver of desk along an edge of the finished scan. Measured at the finder's working size.
     */
    @Test
    fun theCornersAreAccurateToAFewPixels() {
        val off = ArrayList<String>()
        for ((name, scene) in ScanBenchmarkScenarios.ALL) for (seed in 1..4) {
            val found = detect(RealisticPhotos.render(variation(scene, seed)))
            if (!ScanBenchmarkScenarios.matches(scene.page, found, tolerance = 3f)) off += "$name ($seed): $found"
        }
        assertTrue(off.isEmpty(), "${off.size} outlines more than 3 px out:\n" + off.joinToString("\n"))
    }
}
