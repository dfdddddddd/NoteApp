package com.example.noteapp.core.format

import kotlin.math.PI
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeCodecTest {

    /** Quantisation tolerance: half a step of the 1/32 pt position grid. */
    private val positionTolerance = 1f / (2 * StrokeCodec.POSITION_SCALE)

    private fun sampleStroke(
        count: Int = 50,
        random: Random = Random(1),
        withPressure: Boolean = true,
        withTilt: Boolean = true,
        withOrientation: Boolean = true,
        withTime: Boolean = true,
    ): StrokePoints {
        var x = 120f
        var y = 200f
        var time = 0
        return StrokePoints(
            x = FloatArray(count) { x += random.nextFloat() * 6f - 2f; x },
            y = FloatArray(count) { y += random.nextFloat() * 6f - 2f; y },
            pressure = if (withPressure) FloatArray(count) { random.nextFloat() } else null,
            tilt = if (withTilt) FloatArray(count) { random.nextFloat() * (PI / 2).toFloat() } else null,
            orientation = if (withOrientation) {
                FloatArray(count) { random.nextFloat() * 2f * PI.toFloat() - PI.toFloat() }
            } else {
                null
            },
            timeOffsetsMillis = if (withTime) IntArray(count) { time += random.nextInt(1, 12); time } else null,
            startTimeMillis = 1_700_000_000_000,
        )
    }

    private fun assertRoundTrips(original: StrokePoints) {
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))

        assertEquals(original.size, decoded.size)
        assertEquals(original.startTimeMillis, decoded.startTimeMillis)

        for (i in 0 until original.size) {
            assertTrue(
                abs(original.x[i] - decoded.x[i]) <= positionTolerance,
                "x[$i]: ${original.x[i]} -> ${decoded.x[i]}",
            )
            assertTrue(
                abs(original.y[i] - decoded.y[i]) <= positionTolerance,
                "y[$i]: ${original.y[i]} -> ${decoded.y[i]}",
            )
        }

        if (original.pressure != null) {
            val tolerance = 1f / (2 * StrokeCodec.PRESSURE_STEPS)
            for (i in 0 until original.size) {
                assertTrue(
                    abs(original.pressure!![i] - decoded.pressure!![i]) <= tolerance,
                    "pressure[$i]: ${original.pressure!![i]} -> ${decoded.pressure!![i]}",
                )
            }
        } else {
            assertNull(decoded.pressure)
        }

        if (original.tilt != null) {
            val tolerance = (PI / 2).toFloat() / (2 * StrokeCodec.TILT_STEPS) + 1e-6f
            for (i in 0 until original.size) {
                assertTrue(
                    abs(original.tilt!![i] - decoded.tilt!![i]) <= tolerance,
                    "tilt[$i]: ${original.tilt!![i]} -> ${decoded.tilt!![i]}",
                )
            }
        } else {
            assertNull(decoded.tilt)
        }

        if (original.orientation != null) {
            val tolerance = 2f * PI.toFloat() / (2 * StrokeCodec.ORIENTATION_STEPS) + 1e-5f
            for (i in 0 until original.size) {
                assertTrue(
                    abs(original.orientation!![i] - decoded.orientation!![i]) <= tolerance,
                    "orientation[$i]: ${original.orientation!![i]} -> ${decoded.orientation!![i]}",
                )
            }
        } else {
            assertNull(decoded.orientation)
        }

        assertEquals(
            original.timeOffsetsMillis?.toList(),
            decoded.timeOffsetsMillis?.toList(),
            "timestamps must round-trip exactly - audio sync depends on them",
        )
    }

    @Test
    fun fullChannelStrokeRoundTrips() = assertRoundTrips(sampleStroke())

    @Test
    fun positionOnlyStrokeRoundTrips() = assertRoundTrips(
        sampleStroke(
            withPressure = false,
            withTilt = false,
            withOrientation = false,
            withTime = false,
        ),
    )

    /** A finger reports no tilt; the file must say so rather than inventing zeros. */
    @Test
    fun absentChannelsStayAbsent() {
        val fingerStroke = sampleStroke(withTilt = false, withOrientation = false)
        val decoded = StrokeCodec.decode(StrokeCodec.encode(fingerStroke))
        assertNull(decoded.tilt)
        assertNull(decoded.orientation)
        assertTrue(decoded.hasPressure)
    }

    @Test
    fun singlePointStrokeRoundTrips() = assertRoundTrips(sampleStroke(count = 1))

    @Test
    fun emptyStrokeRoundTrips() = assertRoundTrips(sampleStroke(count = 0))

    @Test
    fun longStrokeRoundTrips() = assertRoundTrips(sampleStroke(count = 5_000, random = Random(9)))

    @Test
    fun negativeAndLargeCoordinatesRoundTrip() {
        val stroke = StrokePoints(
            x = floatArrayOf(-5000f, -1f, 0f, 1f, 5000f, 100_000f),
            y = floatArrayOf(100_000f, 5000f, 1f, 0f, -1f, -5000f),
        )
        assertRoundTrips(stroke)
    }

    @Test
    fun fuzzRoundTrip() {
        repeat(60) { seed ->
            val random = Random(seed)
            assertRoundTrips(
                sampleStroke(
                    count = random.nextInt(0, 400),
                    random = random,
                    withPressure = random.nextBoolean(),
                    withTilt = random.nextBoolean(),
                    withOrientation = random.nextBoolean(),
                    withTime = random.nextBoolean(),
                ),
            )
        }
    }

    /**
     * A stroke shaped like real pen input: samples about a point apart, pressure drifting slowly,
     * tilt nearly constant, a steady ~8 ms sampling interval.
     *
     * [sampleStroke] deliberately uses white noise to stress the codec's correctness, but white
     * noise is the *worst* case for delta encoding and says nothing about real file sizes.
     */
    private fun penShapedStroke(count: Int): StrokePoints {
        var x = 100f
        var y = 150f
        return StrokePoints(
            x = FloatArray(count) { x += 1.1f; x },
            y = FloatArray(count) { i -> y += if (i % 7 == 0) -0.9f else 0.7f; y },
            pressure = FloatArray(count) { i -> 0.45f + 0.004f * (i % 40) },
            tilt = FloatArray(count) { 0.6f },
            orientation = FloatArray(count) { 0.2f },
            timeOffsetsMillis = IntArray(count) { it * 8 },
            startTimeMillis = 1_700_000_000_000,
        )
    }

    /**
     * Delta encoding has to actually pay off, or the two-second open budget for a 10 000-stroke
     * note is out of reach. With all five channels present, real pen input should cost well under
     * 8 bytes per sample.
     */
    @Test
    fun realisticInkIsCompact() {
        val stroke = penShapedStroke(2_000)
        val perPoint = StrokeCodec.encode(stroke).size.toDouble() / stroke.size
        assertTrue(
            perPoint < 8.0,
            "all five channels cost $perPoint bytes per sample, expected under 8",
        )

        // A 10 000-stroke note of ~200-sample strokes must stay in the low tens of megabytes.
        val wholeNoteBytes = perPoint * 200 * 10_000
        assertTrue(
            wholeNoteBytes < 32L * 1024 * 1024,
            "a 10 000-stroke note would weigh ${wholeNoteBytes / 1024 / 1024} MiB of geometry",
        )
    }

    /** Even pathological input must stay bounded; this pins the worst case. */
    @Test
    fun whiteNoiseStaysBounded() {
        val stroke = sampleStroke(count = 1_000, random = Random(3))
        val perPoint = StrokeCodec.encode(stroke).size.toDouble() / stroke.size
        assertTrue(perPoint < 12.0, "white noise cost $perPoint bytes per sample")
    }

    @Test
    fun corruptedBytesAreRejected() {
        val encoded = StrokeCodec.encode(sampleStroke(count = 30))
        val corrupted = encoded.copyOf()
        corrupted[encoded.size / 2] = (corrupted[encoded.size / 2].toInt() xor 0x5A).toByte()
        assertFailsWith<CorruptStrokeException> { StrokeCodec.decode(corrupted) }
    }

    @Test
    fun truncatedBytesAreRejected() {
        val encoded = StrokeCodec.encode(sampleStroke(count = 30))
        assertFailsWith<CorruptStrokeException> {
            StrokeCodec.decode(encoded.copyOf(encoded.size - 5))
        }
    }

    @Test
    fun wrongMagicIsRejected() {
        assertFailsWith<CorruptStrokeException> {
            StrokeCodec.decode("NOPE".encodeToByteArray() + ByteArray(20))
        }
    }

    @Test
    fun boundsMatchTheSamples() {
        val stroke = StrokePoints(
            x = floatArrayOf(10f, 30f, 20f),
            y = floatArrayOf(5f, 15f, 25f),
        )
        val bounds = stroke.bounds()
        assertEquals(10f, bounds.left)
        assertEquals(5f, bounds.top)
        assertEquals(30f, bounds.right)
        assertEquals(25f, bounds.bottom)
    }
}
