package com.example.noteapp.together

import com.example.noteapp.server.RelayServer
import com.example.noteapp.sync.Seal
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The same server as the program of module `server`, inside the app for whoever does not want to run another. */
class OwnServer(private val book: TogetherBook, private val port: Int = RelayServer.DEFAULT_PORT) : MeetingPlace, AutoCloseable {
    private var server: RelayServer? = null
    private val current = MutableStateFlow(MeetingPlace.State())
    override val state: StateFlow<MeetingPlace.State> = current.asStateFlow()

    override val password: String
        get() = book.content.value.ownPassword.ifEmpty {
            RelayServer.newPassword().also { made -> book.update { it.copy(ownPassword = made) } }
        }

    init { if (book.content.value.isServer) start() }

    @Synchronized
    override fun set(on: Boolean) {
        if (on) start() else close()
        // Not switched off by a port that is taken just today.
        book.update { it.copy(isServer = on) }
    }

    private fun start() {
        if (server != null) return
        val made = RelayServer(port, password)
        current.value = runCatching { made.start() }.fold(
            onSuccess = { server = made; MeetingPlace.State(isOn = true, addresses = RelayServer.addresses()) },
            onFailure = { runCatching { made.stop() }; MeetingPlace.State(isPortTaken = true) },
        )
    }

    @Synchronized
    override fun close() {
        server?.stop()
        server = null
        current.value = MeetingPlace.State()
    }
}

/** Read by its owner only, and on Windows closed with a key of the system's. */
class SecretInSealedFile(private val file: File, private val seal: Seal) : KeptSecret {
    override fun get(): String? = file.takeIf { it.exists() }?.let { seal.open(it.readText()) }
    override fun put(text: String?) {
        file.delete()
        if (text == null) return
        file.parentFile.mkdirs()
        file.createNewFile()
        file.setReadable(false, false); file.setReadable(true, true); file.setWritable(false, false); file.setWritable(true, true)
        file.writeText(seal.close(text))
    }
}
