package com.example.noteapp.recognition

import com.example.noteapp.language.languageName

/** The languages the app offers handwriting recognition in. Their names come from the platform. */
object RecognitionLanguages {
    val SUPPORTED: List<String> = listOf("en", "cs", "de", "sk")

    fun nameOf(tag: String): String = if (tag in SUPPORTED) languageName(tag) else tag
}

/** Downloading, checking and removing the on-device model of a language. */
interface RecognitionModels {
    suspend fun isDownloaded(tag: String): Boolean

    /** Downloads the model; false when it could not be (no network, no Google Play services). */
    suspend fun download(tag: String): Boolean

    suspend fun delete(tag: String)
}
