package com.example.noteapp.core.format

import com.example.noteapp.core.common.Crc32
import com.example.noteapp.core.common.buildBytes
import com.example.noteapp.core.common.readBytes
import com.example.noteapp.core.common.readVarInt
import com.example.noteapp.core.common.readVarLong
import com.example.noteapp.core.common.readVarULong
import com.example.noteapp.core.common.writeVarInt
import com.example.noteapp.core.common.writeVarLong
import com.example.noteapp.core.common.writeVarULong
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import okio.BufferedSink
import okio.BufferedSource

class CorruptStrokeException(message: String) : RuntimeException(message)

/**
 * Binary codec for one stroke's samples: `strokes/<dataId>.stroke`.
 *
 * ## Why a custom format
 *
 * JSON would cost roughly 40 bytes per sample. A long note is millions of samples, so that is the
 * difference between a note that opens in well under the two-second budget and one that does not.
 * Each channel is quantised to a step finer than any pen can resolve, then stored as zig-zag
 * varint deltas; consecutive samples differ by very little, so a typical sample costs 3-5 bytes
 * for all channels together.
 *
 * ## Quantisation is lossy, deliberately and boundedly
 *
 * Positions land on a 1/32 pt grid - about 0.009 mm, two orders of magnitude finer than a digitiser
 * reports. Pressure gets 12 bits where hardware supplies 8-10. The loss is below the noise floor
 * of the input, and in exchange the file is small enough to sync over a home connection.
 *
 * ## Layout
 *
 * ```
 * "INKS"                      4 bytes, magic
 * version                     varint
 * flags                       varint   bit0 pressure, bit1 tilt, bit2 orientation, bit3 time
 * pointCount                  varint
 * startTimeMillis             varint   zig-zag
 * x[]                         zig-zag varint deltas of round(x * 32)
 * y[]                         same
 * pressure[]                  present if bit0: deltas of round(p * 4095)
 * tilt[]                      present if bit1: deltas of round(t / (PI/2) * 1023)
 * orientation[]               present if bit2: deltas of round((o + PI) / (2 PI) * 2047)
 * timeOffsets[]               present if bit3: unsigned varint deltas, milliseconds
 * crc32                       4 bytes big-endian over everything above
 * ```
 *
 * Channels are stored channel-major rather than interleaved because deltas within one channel are
 * small and regular, which both shrinks the varints and compresses better afterwards.
 */
object StrokeCodec {

    const val MAGIC: String = "INKS"
    const val VERSION: Int = 1

    /** Position grid: 1/32 pt. */
    const val POSITION_SCALE: Float = 32f

    const val PRESSURE_STEPS: Int = 4095
    const val TILT_STEPS: Int = 1023
    const val ORIENTATION_STEPS: Int = 2047

    private const val FLAG_PRESSURE = 1
    private const val FLAG_TILT = 2
    private const val FLAG_ORIENTATION = 4
    private const val FLAG_TIME = 8

    private const val MAX_TILT = (PI / 2).toFloat()

    fun encode(points: StrokePoints): ByteArray {
        val payload = buildBytes { writePayload(points) }
        return buildBytes {
            write(payload)
            writeInt(Crc32.compute(payload))
        }
    }

    fun decode(bytes: ByteArray): StrokePoints {
        if (bytes.size < MAGIC.length + 4) {
            throw CorruptStrokeException("stroke file is only ${bytes.size} bytes")
        }
        val payloadLength = bytes.size - 4
        val expected = Crc32.compute(bytes, 0, payloadLength)
        val actual = bytes.readBytes {
            skip(payloadLength.toLong())
            readInt()
        }
        if (expected != actual) {
            throw CorruptStrokeException(
                "stroke checksum mismatch: computed $expected, stored $actual",
            )
        }
        return bytes.readBytes { readPayload() }
    }

    private fun BufferedSink.writePayload(points: StrokePoints) {
        writeUtf8(MAGIC)
        writeVarInt(VERSION)

        var flags = 0
        if (points.hasPressure) flags = flags or FLAG_PRESSURE
        if (points.hasTilt) flags = flags or FLAG_TILT
        if (points.hasOrientation) flags = flags or FLAG_ORIENTATION
        if (points.hasTimestamps) flags = flags or FLAG_TIME
        writeVarInt(flags)

        writeVarInt(points.size)
        writeVarLong(points.startTimeMillis)

        writeQuantised(points.x, POSITION_SCALE)
        writeQuantised(points.y, POSITION_SCALE)
        points.pressure?.let { writeNormalised(it, PRESSURE_STEPS, 0f, 1f) }
        points.tilt?.let { writeNormalised(it, TILT_STEPS, 0f, MAX_TILT) }
        points.orientation?.let {
            writeNormalised(it, ORIENTATION_STEPS, -PI.toFloat(), PI.toFloat())
        }
        points.timeOffsetsMillis?.let { offsets ->
            // Monotonic, so plain unsigned deltas; no zig-zag overhead.
            var previous = 0L
            for (value in offsets) {
                writeVarULong(value.toLong() - previous)
                previous = value.toLong()
            }
        }
    }

    private fun BufferedSource.readPayload(): StrokePoints {
        val magic = readUtf8(MAGIC.length.toLong())
        if (magic != MAGIC) throw CorruptStrokeException("bad stroke magic '$magic'")

        val version = readVarInt()
        if (version > VERSION) {
            // A newer writer may have added channels we cannot interpret. Refusing is right here:
            // unlike document fields, a partially-read stroke would draw wrongly rather than just
            // lack a property, and silently drawing the wrong thing is worse than declining.
            throw CorruptStrokeException(
                "stroke format version $version is newer than supported ($VERSION)",
            )
        }

        val flags = readVarInt()
        val count = readVarInt()
        if (count < 0) throw CorruptStrokeException("negative point count $count")
        val startTime = readVarLong()

        val x = readQuantised(count, POSITION_SCALE)
        val y = readQuantised(count, POSITION_SCALE)
        val pressure = if (flags and FLAG_PRESSURE != 0) {
            readNormalised(count, PRESSURE_STEPS, 0f, 1f)
        } else {
            null
        }
        val tilt = if (flags and FLAG_TILT != 0) {
            readNormalised(count, TILT_STEPS, 0f, MAX_TILT)
        } else {
            null
        }
        val orientation = if (flags and FLAG_ORIENTATION != 0) {
            readNormalised(count, ORIENTATION_STEPS, -PI.toFloat(), PI.toFloat())
        } else {
            null
        }
        val times = if (flags and FLAG_TIME != 0) {
            val out = IntArray(count)
            var previous = 0L
            for (i in 0 until count) {
                previous += readVarULong()
                out[i] = previous.toInt()
            }
            out
        } else {
            null
        }

        return StrokePoints(
            x = x,
            y = y,
            pressure = pressure,
            tilt = tilt,
            orientation = orientation,
            timeOffsetsMillis = times,
            startTimeMillis = startTime,
        )
    }

    private fun BufferedSink.writeQuantised(values: FloatArray, scale: Float) {
        var previous = 0L
        for (value in values) {
            val quantised = (value * scale).roundToLong()
            writeVarLong(quantised - previous)
            previous = quantised
        }
    }

    private fun BufferedSource.readQuantised(count: Int, scale: Float): FloatArray {
        val out = FloatArray(count)
        var previous = 0L
        for (i in 0 until count) {
            previous += readVarLong()
            out[i] = previous.toFloat() / scale
        }
        return out
    }

    private fun BufferedSink.writeNormalised(
        values: FloatArray,
        steps: Int,
        min: Float,
        max: Float,
    ) {
        val span = max - min
        var previous = 0L
        for (value in values) {
            val clamped = value.coerceIn(min, max)
            val quantised = (((clamped - min) / span) * steps).roundToInt().toLong()
            writeVarLong(quantised - previous)
            previous = quantised
        }
    }

    private fun BufferedSource.readNormalised(
        count: Int,
        steps: Int,
        min: Float,
        max: Float,
    ): FloatArray {
        val span = max - min
        val out = FloatArray(count)
        var previous = 0L
        for (i in 0 until count) {
            previous += readVarLong()
            out[i] = min + (previous.toFloat() / steps) * span
        }
        return out
    }
}
