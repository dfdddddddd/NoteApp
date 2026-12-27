@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.core.platform

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.NoteLock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDate
import platform.Foundation.NSRecursiveLock
import platform.Foundation.timeIntervalSince1970
import platform.zlib.Z_BEST_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.ZLIB_VERSION
import platform.zlib.deflateBound
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

/**
 * Raw DEFLATE by the zlib that comes with the system.
 *
 * The same as `JavaDeflate`: a negative window means no zlib header, which is what a ZIP holds, and the
 * level is the one that Java is told to use.
 */
object AppleDeflate : Deflate {
    private const val RAW = -15
    private const val MEMORY_LEVEL = 8

    override fun deflate(data: ByteArray): ByteArray? {
        if (data.isEmpty()) return null
        return memScoped {
            val stream = alloc<z_stream>()
            check(
                deflateInit2_(stream.ptr, Z_BEST_COMPRESSION, Z_DEFLATED, RAW, MEMORY_LEVEL, Z_DEFAULT_STRATEGY, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK,
            ) { "zlib does not start" }
            try {
                // As long as it can get, so that one call does it.
                val out = ByteArray(deflateBound(stream.ptr, data.size.toULong()).toInt())
                data.usePinned { from ->
                    out.usePinned { to ->
                        stream.next_in = from.addressOf(0).reinterpret()
                        stream.avail_in = data.size.toUInt()
                        stream.next_out = to.addressOf(0).reinterpret()
                        stream.avail_out = out.size.toUInt()
                        check(platform.zlib.deflate(stream.ptr, Z_FINISH) == Z_STREAM_END) { "zlib did not finish" }
                    }
                }
                out.copyOf(out.size - stream.avail_out.toInt())
            } finally {
                deflateEnd(stream.ptr)
            }
        }
    }

    override fun inflate(data: ByteArray, uncompressedSize: Int): ByteArray {
        if (data.isEmpty() || uncompressedSize == 0) return ByteArray(0)
        return memScoped {
            val stream = alloc<z_stream>()
            check(inflateInit2_(stream.ptr, RAW, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK) { "zlib does not start" }
            try {
                val out = ByteArray(uncompressedSize)
                val end = data.usePinned { from ->
                    out.usePinned { to ->
                        stream.next_in = from.addressOf(0).reinterpret()
                        stream.avail_in = data.size.toUInt()
                        stream.next_out = to.addressOf(0).reinterpret()
                        stream.avail_out = out.size.toUInt()
                        platform.zlib.inflate(stream.ptr, Z_NO_FLUSH)
                    }
                }
                val written = out.size - stream.avail_out.toInt()
                // Java says so with an exception of its own, and whoever reads a package expects one for a damaged file.
                check(end == Z_OK || end == Z_STREAM_END || written == uncompressedSize) { "damaged: zlib says $end" }
                if (written == uncompressedSize) out else out.copyOf(written)
            } finally {
                inflateEnd(stream.ptr)
            }
        }
    }
}

object AppleClock : Clock {
    override fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
}

/** Whoever holds it may take it again, as the contract asks: see `JvmNoteLock`. */
class AppleNoteLock : NoteLock {
    private val lock = NSRecursiveLock()
    override fun lock() = lock.lock()
    override fun unlock() = lock.unlock()
}
