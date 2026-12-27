package com.example.noteapp.core.platform

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Deflate
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Raw DEFLATE via `java.util.zip`, shared by the Android and JVM targets.
 *
 * `nowrap = true` on both sides is essential: ZIP stores raw DEFLATE streams with no zlib header,
 * and getting this wrong produces archives that this app reads happily and every other tool
 * rejects.
 *
 * The compression level is pinned rather than left to the platform default so that packing the
 * same note on Android and on desktop produces identical bytes - which is what lets sync treat a
 * package hash as an identity.
 */
object JavaDeflate : Deflate {

    private const val LEVEL = Deflater.BEST_COMPRESSION

    override fun deflate(data: ByteArray): ByteArray? {
        if (data.isEmpty()) return null
        val deflater = Deflater(LEVEL, true)
        return try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size / 2 + 32)
            val buffer = ByteArray(16 * 1024)
            while (!deflater.finished()) {
                val produced = deflater.deflate(buffer)
                if (produced <= 0) break
                out.write(buffer, 0, produced)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    override fun inflate(data: ByteArray, uncompressedSize: Int): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(data)
            val out = ByteArray(uncompressedSize)
            var written = 0
            while (written < uncompressedSize && !inflater.finished()) {
                val produced = inflater.inflate(out, written, uncompressedSize - written)
                if (produced <= 0) break
                written += produced
            }
            if (written == uncompressedSize) out else out.copyOf(written)
        } finally {
            inflater.end()
        }
    }
}

/** Wall-clock time from the platform. */
object SystemClock : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}
