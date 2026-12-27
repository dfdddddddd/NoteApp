package com.example.noteapp.server

import kotlin.system.exitProcess

private const val HELP = """noteapp-server: the meeting place for writing in a NoteApp note together.

  --port <number>      where it listens (8474)
  --password <words>   who knows it can begin a meeting; NOTEAPP_PASSWORD does the same and is not seen by others on
                       this computer. Without either, one is made up and shown.
  --open               no password: whoever reaches this computer can begin one

What is written passes through sealed: this program cannot read it, and keeps nothing."""

fun main(args: Array<String>) {
    var port = RelayServer.DEFAULT_PORT
    var password = System.getenv("NOTEAPP_PASSWORD")?.takeIf { it.isNotBlank() }
    var isOpen = false
    val rest = args.iterator()
    fun wrong(what: String): Nothing { System.err.println("$what\n\n$HELP"); exitProcess(2) }
    fun value(of: String) = if (rest.hasNext()) rest.next() else wrong("$of needs a value")
    while (rest.hasNext()) when (val word = rest.next()) {
        "--port" -> port = value(word).toIntOrNull()?.takeIf { it in 1..65535 } ?: wrong("that is not a port")
        "--password" -> password = value(word).takeIf { it.isNotBlank() } ?: wrong("the password is empty")
        "--open" -> isOpen = true
        "--help", "-h" -> { println(HELP); return }
        else -> wrong("unknown: $word")
    }
    val isMadeUp = password == null && !isOpen
    if (isMadeUp) password = RelayServer.newPassword()
    val server = RelayServer(port, password.takeUnless { isOpen })
    try {
        server.start()
    } catch (failure: Exception) {
        System.err.println("It cannot listen on port $port: ${failure.message}")
        exitProcess(1)
    }
    println("Meeting place for NoteApp. Enter this in the app, in a note's menu, Write together:")
    println("  Server:   " + RelayServer.addresses().joinToString(" or ") { if (port == RelayServer.DEFAULT_PORT) it else "$it:$port" }.ifEmpty { "this computer's address" })
    println("  Password: " + if (isOpen) "none, so anyone who reaches this computer can use it" else if (isMadeUp) "$password (new each time; choose your own with NOTEAPP_PASSWORD)" else "the one you chose")
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    Thread.currentThread().join()
}
