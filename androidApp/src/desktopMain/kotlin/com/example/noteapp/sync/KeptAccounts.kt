package com.example.noteapp.sync

import com.example.noteapp.core.sync.cloud.CloudUser
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Closes what may be read only by whoever is logged in to this computer. */
interface Seal {
    fun close(text: String): String

    /** Null for what was closed by somebody else or on another computer. */
    fun open(closed: String): String?
}

/** Windows keeps the key, one for each of its users. */
object WindowsSeal : Seal {
    override fun close(text: String): String = Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(text.encodeToByteArray()))
    override fun open(closed: String): String? = runCatching { Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(closed)).decodeToString() }.getOrNull()
}

/** Linux has no one place for secrets that is always there. The file can be read by its owner only, and that is all. */
object NoSeal : Seal {
    override fun close(text: String): String = text
    override fun open(closed: String): String = closed
}

/** Who is signed in where, and what lets the app ask for access again without them. */
class KeptAccounts(private val file: File, private val seal: Seal) : SignIns {
    private fun read(): JsonObject = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    @Synchronized
    override fun account(key: String): SignedIn? = runCatching {
        val entry = read()[key]?.jsonObject ?: return null
        fun text(name: String) = entry.getValue(name).jsonPrimitive.content
        seal.open(text("token"))?.let { SignedIn(CloudUser(text("id"), text("label")), it) }
    }.getOrNull()

    @Synchronized
    override fun keep(key: String, account: SignedIn?) {
        val entries = read().toMutableMap()
        if (account == null) entries -= key
        else entries[key] = buildJsonObject { put("id", account.user.id); put("label", account.user.label); put("token", seal.close(account.refreshToken)) }
        file.parentFile.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp").toPath()
        Files.deleteIfExists(temporary)
        // Nobody else's to read from the moment it exists, not only once it is written.
        runCatching { Files.createFile(temporary, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) }
            .recoverCatching { if (it is UnsupportedOperationException) Files.createFile(temporary) else throw it }.getOrThrow()
        Files.write(temporary, JsonObject(entries).toString().encodeToByteArray())
        Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
