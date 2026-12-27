package com.example.noteapp.sync

import com.example.noteapp.together.KeptSecret
import java.io.File

/** Closed with a key that never leaves the device. */
class SecretInFile(private val file: File, private val box: SecretBox) : KeptSecret {
    override fun get(): String? = file.takeIf { it.exists() }?.let { box.open(it.readText()) }
    override fun put(text: String?) {
        if (text == null) { file.delete(); return }
        file.parentFile?.mkdirs()
        file.writeText(box.close(text))
    }
}
