package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.lock.Crypto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Another device this one was paired with. It opens no note: it is what an invitation can be sent by.
 */
@Serializable
data class KnownDevice(
    val id: String,
    /** What the person at it calls themselves. */
    val name: String,
    /** Known to these two devices and nobody else. */
    val secret: String,
    /** Where it was last reached, the likeliest first. */
    val addresses: List<String> = emptyList(),
    /** What it may do with the notes of this device, if anything. */
    val access: NoteAccess = NoteAccess.NOTHING,
    /** Whether it can be the place where the two meet. */
    val canHost: Boolean = true,
)

/** What a remembered device may do with one's notes. Locked ones it never sees. */
@Serializable
enum class NoteAccess { NOTHING, READ, EDIT }

/** Who may edit one note from another device. Works together with [NoteAccess]: the stricter of the two decides. */
@Serializable
data class NoteRule(val who: Who = Who.ALL, /** Counts for [Who.CHOSEN]. */ val devices: Set<String> = emptySet()) {
    @Serializable
    enum class Who { NOBODY, CHOSEN, ALL }

    fun allows(device: KnownDevice): Boolean = device.access == NoteAccess.EDIT && when (who) {
        Who.NOBODY -> false
        Who.CHOSEN -> device.id in devices
        Who.ALL -> true
    }
}

/** What two devices are paired with. Shown as a QR code, by itself or behind the invitation to a note. */
data class PairLink(val server: String, val secret: String) {
    fun text(): String = "$SCHEME${LiveInvite.withoutScheme(server)}/$secret"

    /** An invitation that pairs those who scan it, too. An app that knows nothing of this reads the invitation. */
    fun after(invite: LiveInvite): String = "${invite.text()}/$secret"

    companion object {
        const val SCHEME: String = "noteapp-pair://"
        private val ALONE = Regex("""noteapp-pair://([A-Za-z0-9.:\[\]-]+)/([a-km-np-z2-9]{26})""")
        private val BEHIND = Regex("""noteapp-live://([A-Za-z0-9.:\[\]-]+)/[A-Za-z0-9]{6,40}/[a-km-np-z2-9]{26}/([a-km-np-z2-9]{26})""")

        fun parse(text: String): PairLink? {
            val (server, secret) = (ALONE.find(text) ?: BEHIND.find(text) ?: return null).destructured
            return PairLink(if (server.startsWith("wss:")) "wss://" + server.removePrefix("wss:") else server, secret).takeIf { LiveInvite.isServer(it.server) }
        }
    }
}

/**
 * What stands for an invitation where there is no camera: letters to type, good for minutes and once.
 *
 * They hold the address on the network and [SECRET] random letters. Those are far fewer than a key should have, so
 * they are stretched as a password is, and all they lead to is a place where the real invitation is handed over.
 */
class ShortCode private constructor(val server: String, /** Without gaps. */ val letters: String) {
    /** As it is read out: in fours. */
    fun text(): String = letters.uppercase().chunked(4).joinToString(" ")

    /** Takes a moment, on purpose. */
    fun key(crypto: Crypto): MeetingKey = MeetingKey.of(crypto.stretch(letters, "noteapp short code".encodeToByteArray(), ROUNDS), crypto)

    companion object {
        private const val SECRET = 8
        private const val ROUNDS = 300_000
        private const val LETTERS = MeetingKey.LETTERS

        /** How much of an address is written down, by the first two bits. Nearly every home has the first. */
        private val KINDS = listOf(0xC0A80000L to 16, 0xAC100000L to 20, 0x0A000000L to 24, 0L to 32)

        /** Null when [server] is not a plain address of four numbers. */
        fun new(server: String, crypto: Crypto): ShortCode? {
            val (ip, port) = addressOf(server) ?: return null
            val kind = KINDS.indexOfFirst { (start, bits) -> ip shr bits == start shr bits }
            val size = KINDS[kind].second
            var bits = kind.toString(2).padStart(2, '0') + (if (port == LiveInvite.DEFAULT_PORT) "0" else "1") + (ip and ((1L shl size) - 1)).toString(2).padStart(size, '0')
            if (port != LiveInvite.DEFAULT_PORT) bits += port.toString(2).padStart(16, '0')
            val address = bits.chunked(5).joinToString("") { LETTERS[it.padEnd(5, '0').toInt(2)].toString() }
            return ShortCode(server.trim(), address + MeetingKey.newSecret(crypto, SECRET))
        }

        /** Null when [text] is not one. In large or small letters, with or without gaps. */
        fun read(text: String): ShortCode? {
            val letters = text.lowercase().filterNot { it.isWhitespace() || it == '-' }
            if (letters.length <= SECRET || letters.any { it !in LETTERS }) return null
            val bits = letters.dropLast(SECRET).map { LETTERS.indexOf(it).toString(2).padStart(5, '0') }.joinToString("")
            val (start, size) = KINDS[bits.take(2).toInt(2)]
            val hasPort = bits[2] == '1'
            val needed = 3 + size + if (hasPort) 16 else 0
            if (bits.length != (needed + 4) / 5 * 5 || '1' in bits.drop(needed)) return null
            val ip = start or bits.substring(3, 3 + size).toLong(2)
            val address = (3 downTo 0).joinToString(".") { ((ip shr (8 * it)) and 0xFF).toString() }
            return ShortCode(if (hasPort) "$address:${bits.substring(3 + size, needed).toInt(2)}" else address, letters)
        }

        private fun addressOf(server: String): Pair<Long, Int>? {
            val match = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?""").matchEntire(server.trim()) ?: return null
            val parts = match.groupValues.drop(1).take(4).map { it.toLong() }
            val port = match.groupValues[5].ifEmpty { "${LiveInvite.DEFAULT_PORT}" }.toInt()
            if (parts.any { it > 255 } || port !in 1..65535) return null
            return parts.fold(0L) { all, part -> (all shl 8) or part } to port
        }
    }
}

/** What two devices say to each other apart from any note. */
@Serializable
sealed interface DeviceMessage {
    /** Said on coming, and back to whoever came. */
    @Serializable
    @SerialName("hello")
    data class Hello(val id: String, val name: String, val addresses: List<String> = emptyList(), val answer: Boolean = false, val canHost: Boolean = true) : DeviceMessage

    /** Come and write in a note. [text] is a [LiveInvite]. */
    @Serializable
    @SerialName("invite")
    data class Invite(val text: String, val title: String) : DeviceMessage

    @Serializable
    @SerialName("answer")
    data class Answer(val note: String, val isComing: Boolean) : DeviceMessage

    /** This device was taken off the other's list. */
    @Serializable
    @SerialName("forgotten")
    data object Forgotten : DeviceMessage

    /** Asks to be remembered, by whoever has the [PairLink]. */
    @Serializable
    @SerialName("enter")
    data class Enter(val id: String, val name: String, val addresses: List<String> = emptyList(), val canHost: Boolean = true) : DeviceMessage

    /** The answer to [Enter], with the secret of these two. */
    @Serializable
    @SerialName("welcome")
    data class Welcome(val id: String, val name: String, val secret: String) : DeviceMessage

    /** Asks for what a [ShortCode] stands for. */
    @Serializable
    @SerialName("ask")
    data object Ask : DeviceMessage

    @Serializable
    @SerialName("handed")
    data class Handed(val text: String) : DeviceMessage

    /** What the one it is said to may do with the notes of the one who says it. */
    @Serializable
    @SerialName("access")
    data class Access(val access: NoteAccess) : DeviceMessage

    /** Asks for the names of the notes. */
    @Serializable
    @SerialName("look")
    data object Look : DeviceMessage

    @Serializable
    @SerialName("shelf")
    data class Shelf(val folders: List<Folder>, val notes: List<Note>) : DeviceMessage {
        @Serializable
        data class Folder(val id: String, val name: String, val parent: String? = null)
        @Serializable
        data class Note(val id: String, val title: String, val folder: String? = null, val modified: Long = 0, val mayEdit: Boolean = false)
    }

    /** Looks no longer. */
    @Serializable
    @SerialName("leave")
    data object Leave : DeviceMessage

    /** Asks for one note. */
    @Serializable
    @SerialName("open")
    data class Open(val note: String) : DeviceMessage

    /** The note can be had with [secret], where these two are talking. Said again when [mayEdit] changes. */
    @Serializable
    @SerialName("lent")
    data class Lent(val note: String, val secret: String, val mayEdit: Boolean) : DeviceMessage

    /** Not, or not any more. */
    @Serializable
    @SerialName("withheld")
    data class Withheld(val note: String) : DeviceMessage

    /** Has put the note away. */
    @Serializable
    @SerialName("returned")
    data class Returned(val note: String) : DeviceMessage
}

/** The way to those with the same secret, for [DeviceMessage]s. */
class DeviceLine private constructor(private val connection: LiveConnection, private val key: MeetingKey, private val crypto: Crypto) {
    sealed interface Heard {
        data class Said(val from: Int, val message: DeviceMessage) : Heard
        data class Left(val number: Int) : Heard
    }

    /** To everyone with 0. */
    suspend fun say(message: DeviceMessage, to: Int = 0) =
        connection.send(to, key.seal(crypto, NoteJson.encodeToString(DeviceMessage.serializer(), message).encodeToByteArray()))

    /** Null when the connection is over. What cannot be read is passed over. */
    suspend fun hear(): Heard? {
        while (true) when (val event = connection.incoming.receiveCatching().getOrNull() ?: return null) {
            is LiveEvent.Left -> return Heard.Left(event.number)
            is LiveEvent.Frame -> {
                val plain = key.open(crypto, event.bytes) ?: continue
                runCatching { NoteJson.decodeFromString(DeviceMessage.serializer(), plain.decodeToString()) }.getOrNull()?.let { return Heard.Said(event.from, it) }
            }
        }
    }

    suspend fun close() = connection.close()

    companion object {
        /** Throws [LiveRefused]. */
        suspend fun open(connector: LiveConnector, crypto: Crypto, server: String, key: MeetingKey): DeviceLine =
            DeviceLine(connector.connect(LiveInvite.urlOf(server), key.room), key, crypto)
    }
}

/**
 * How a device lets those it knows find it on a network, and nobody else learn who it is: a number that is another
 * each time, and for each device it knows a mark that only that one can make out.
 */
data class Beacon(val nonce: String, val marks: List<String>) {
    fun isFor(device: KnownDevice, crypto: Crypto): Boolean = mark(device, nonce, crypto) in marks

    companion object {
        /** What fits into an announcement. */
        const val MOST: Int = 20
        fun of(devices: List<KnownDevice>, crypto: Crypto): Beacon {
            val nonce = crypto.randomBytes(8).toHex()
            return Beacon(nonce, devices.take(MOST).map { mark(it, nonce, crypto) }.sorted())
        }
        private fun mark(device: KnownDevice, nonce: String, crypto: Crypto) = crypto.hmacSha256(device.secret.encodeToByteArray(), "here $nonce".encodeToByteArray()).toHex().take(10)
    }
}
