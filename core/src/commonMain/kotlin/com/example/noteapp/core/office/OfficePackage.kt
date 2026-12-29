package com.example.noteapp.core.office

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.format.zip.ZipReader

/** Why a file of Office cannot be taken in. */
enum class OfficeProblem {
    /** Something else altogether, or the other of the two kinds. */
    NOT_THIS_KIND,
    PASSWORD,

    /** `.xls` and `.ppt`, from before 2007. */
    OLD_FORMAT,
    DAMAGED,
    TOO_LARGE,
}

class OfficeException(val problem: OfficeProblem, message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * A `.xlsx` or `.pptx` file: a zip of XML parts that refer to each other.
 *
 * What a part unpacks to is looked at before it is unpacked. A zip of a few kilobytes can claim gigabytes,
 * and a file from the internet is not to be trusted about that.
 */
class OfficePackage private constructor(private val zip: ZipReader) {
    /** Some programs write names with other capitals than they refer to them by. */
    private val names: Map<String, String> = zip.names.associateBy { it.replace('\\', '/').trimStart('/').lowercase() }

    class Relation(val type: String, val target: String)

    operator fun contains(part: String): Boolean = part.lowercase() in names

    fun bytes(part: String): ByteArray? {
        val name = names[part.lowercase()] ?: return null
        val size = zip.entry(name)?.uncompressedSize ?: return null
        if (size !in 0..MOST_BYTES) throw OfficeException(OfficeProblem.TOO_LARGE, "$part has $size bytes")
        return zip.read(name)
    }

    fun text(part: String): String? = bytes(part)?.decodeToString()?.removePrefix("\uFEFF")

    fun xml(part: String): XmlNode? = text(part)?.let(XmlNode::parse)

    /** What [part] refers to, by the ids it uses for it. Addresses on the internet are left out. */
    fun relationsOf(part: String): Map<String, Relation> {
        val folder = part.substringBeforeLast('/', "")
        val file = part.substringAfterLast('/')
        val listed = xml(if (folder.isEmpty()) "_rels/$file.rels" else "$folder/_rels/$file.rels") ?: return emptyMap()
        return listed.all("Relationship").filter { it["TargetMode"] != "External" }.mapNotNull { node ->
            val id = node["Id"] ?: return@mapNotNull null
            val target = node["Target"] ?: return@mapNotNull null
            id to Relation(node["Type"].orEmpty().substringAfterLast('/'), resolved(folder, target))
        }.toMap()
    }

    /** The part everything starts from. */
    fun main(): String = relationsOf("").values.firstOrNull { it.type == "officeDocument" }?.target
        ?: throw OfficeException(OfficeProblem.NOT_THIS_KIND, "no document in it")

    companion object {
        /** Of one part unpacked. A sheet of a million cells is about thirty. */
        const val MOST_BYTES: Int = 64 * 1024 * 1024

        fun open(bytes: ByteArray, deflate: Deflate): OfficePackage {
            if (bytes.startsWith(OLE)) {
                // The old formats and a file with a password are both kept in this older kind of container.
                val locked = bytes.has("EncryptedPackage".flatMap { listOf(it.code.toByte(), 0) }.toByteArray())
                throw if (locked) OfficeException(OfficeProblem.PASSWORD, "encrypted") else OfficeException(OfficeProblem.OLD_FORMAT, "from before 2007")
            }
            if (!bytes.startsWith(ZIP)) throw OfficeException(OfficeProblem.NOT_THIS_KIND, "no zip")
            return OfficePackage(ZipReader.open(bytes, deflate))
        }

        /** Runs [read], so that whatever a broken file makes go wrong comes out as [OfficeProblem.DAMAGED]. */
        internal fun <T> guarded(read: () -> T): T = try {
            read()
        } catch (known: OfficeException) {
            throw known
        } catch (failure: Exception) {
            throw OfficeException(OfficeProblem.DAMAGED, failure.message ?: "unreadable", failure)
        }

        internal fun resolved(folder: String, target: String): String {
            if (target.startsWith("/")) return target.trimStart('/')
            val way = ArrayList(folder.split('/').filter { it.isNotEmpty() })
            for (step in target.split('/')) when (step) {
                "", "." -> Unit
                ".." -> way.removeLastOrNull()
                else -> way += step
            }
            return way.joinToString("/")
        }

        private val ZIP = byteArrayOf(0x50, 0x4B)
        private val OLE = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())

        private fun ByteArray.startsWith(other: ByteArray): Boolean = size >= other.size && other.indices.all { this[it] == other[it] }

        private fun ByteArray.has(piece: ByteArray): Boolean {
            outer@ for (start in 0..size - piece.size) {
                for (i in piece.indices) if (this[start + i] != piece[i]) continue@outer
                return true
            }
            return false
        }
    }
}
