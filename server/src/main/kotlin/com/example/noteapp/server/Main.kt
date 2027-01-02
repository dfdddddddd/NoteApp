package com.example.noteapp.server

import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.system.exitProcess

private const val HELP = """noteapp-server: the meeting place for writing in a NoteApp note together.

  --port <number>      where it listens (8474)
  --password <words>   who knows it can begin a meeting; NOTEAPP_PASSWORD does the same and is not seen by others on
                       this computer. Without either, one is made up and shown.
  --open               no password: whoever reaches this computer can begin one
  --passes <file>      for a server many use: only who has a pass from this file can begin one. The key the passes are
                       made with is in NOTEAPP_PASS_KEY, at least 32 letters. See docs/INTERNET-SERVER.md.
  --behind-proxy       a proxy such as Caddy is in front, on the same computer: only it is let in

  noteapp-server pass <file> new <days> [note]     makes a pass and shows it
  noteapp-server pass <file> list
  noteapp-server pass <file> show|stop <id>
  noteapp-server pass <file> extend <id> <days>

What is written passes through sealed: this program cannot read it, and keeps nothing."""

private fun wrong(what: String): Nothing { System.err.println("$what\n\n$HELP"); exitProcess(2) }

private fun passBook(file: String): PassBook = try {
    PassBook(File(file), System.getenv("NOTEAPP_PASS_KEY") ?: wrong("NOTEAPP_PASS_KEY is not set"))
} catch (failure: IllegalArgumentException) { wrong("NOTEAPP_PASS_KEY: ${failure.message}") }

private fun changePasses(words: List<String>) {
    if (words.size < 2) wrong("pass needs a file and what to do")
    val book = passBook(words[0])
    fun id() = words.getOrNull(2)?.takeIf { book.find(it) != null } ?: wrong("there is no such pass")
    fun days(at: Int) = words.getOrNull(at)?.toLongOrNull()?.takeIf { it in 1..3660 }?.let(Duration::ofDays) ?: wrong("that is not a number of days")
    when (words[1]) {
        "new" -> println(book.add(days(2), words.drop(3).joinToString(" ")))
        "list" -> for (pass in book.all()) println("${pass.id}  ${pass.validUntil}  ${if (pass.isStopped) "stopped" else if (pass.validUntil <= Instant.now()) "run out" else "on"}  ${pass.note}")
        "show" -> println(book.textOf(id()))
        "stop" -> book.stop(id())
        "extend" -> book.extend(id(), days(3))
        else -> wrong("unknown: ${words[1]}")
    }
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "pass") return changePasses(args.drop(1))
    var port = RelayServer.DEFAULT_PORT
    var password = System.getenv("NOTEAPP_PASSWORD")?.takeIf { it.isNotBlank() }
    var isOpen = false
    var passes: PassBook? = null
    var isBehindProxy = false
    val rest = args.iterator()
    fun value(of: String) = if (rest.hasNext()) rest.next() else wrong("$of needs a value")
    while (rest.hasNext()) when (val word = rest.next()) {
        "--port" -> port = value(word).toIntOrNull()?.takeIf { it in 1..65535 } ?: wrong("that is not a port")
        "--password" -> password = value(word).takeIf { it.isNotBlank() } ?: wrong("the password is empty")
        "--open" -> isOpen = true
        "--passes" -> passes = passBook(value(word))
        "--behind-proxy" -> isBehindProxy = true
        "--help", "-h" -> { println(HELP); return }
        else -> wrong("unknown: $word")
    }
    val isMadeUp = password == null && !isOpen && passes == null
    if (isMadeUp) password = RelayServer.newPassword()
    val door = passes?.let(::PassDoor) ?: PasswordDoor(password.takeUnless { isOpen })
    val server = RelayServer(
        port, door, if (passes == null) RelayLimits() else RelayLimits(rooms = 2_000),
        host = if (isBehindProxy) "127.0.0.1" else "0.0.0.0",
        visitors = if (passes != null || isBehindProxy) VisitorLimits(isBehindProxy = isBehindProxy) else null,
    )
    try {
        server.start()
    } catch (failure: Exception) {
        System.err.println("It cannot listen on port $port: ${failure.message}")
        exitProcess(1)
    }
    println("Meeting place for NoteApp. Enter this in the app, in a note's menu, Write together:")
    println("  Server:   " + RelayServer.addresses().joinToString(" or ") { if (port == RelayServer.DEFAULT_PORT) it else "$it:$port" }.ifEmpty { "this computer's address" })
    println("  Password: " + if (passes != null) "a pass from ${passes.all().size} in the file" else if (isOpen) "none, so anyone who reaches this computer can use it" else if (isMadeUp) "$password (new each time; choose your own with NOTEAPP_PASSWORD)" else "the one you chose")
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    Thread.currentThread().join()
}
