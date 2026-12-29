package com.example.noteapp.sync

import com.example.noteapp.core.settings.CloudService
import java.io.File
import java.util.Properties
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Where the app finds how it is registered with Google and Microsoft: in [folder], where the person puts what
 * they were given, or else in [built], what this build was made with. See docs/SYNC-SETUP.md.
 */
class Registrations(val folder: File, private val built: Properties = Properties()) : AppRegistrations {
    override fun of(service: CloudService): Registration? = when (service) {
        CloudService.GOOGLE_DRIVE -> files().firstNotNullOfOrNull(::fromGoogle) ?: built("google.desktop.clientId")?.let { Registration(it, built("google.desktop.clientSecret")) }
        CloudService.ONEDRIVE -> files().firstNotNullOfOrNull(::fromMicrosoft) ?: built("onedrive.clientId")?.let(::Registration)
        CloudService.NONE, CloudService.NAS -> null
    }

    private fun built(name: String): String? = built.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

    private fun files(): List<File> = folder.listFiles { file -> file.isFile && file.length() in 1..LONGEST }.orEmpty().sortedBy { it.name }

    /** The file that Google offers to download, under whatever name. The one of a web app has "web" in it, and does not work here. */
    private fun fromGoogle(file: File): Registration? = runCatching {
        val installed = (Json.parseToJsonElement(file.readText()) as JsonObject)["installed"] as JsonObject
        fun text(name: String) = (installed[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        text("client_id")?.let { Registration(it, text("client_secret")) }
    }.getOrNull()

    /** A text file with "onedrive" in its name, and the ID in it. Notepad adds an ending and may add a mark at the front. */
    private fun fromMicrosoft(file: File): Registration? =
        file.takeIf { "onedrive" in it.name.lowercase() }?.let { runCatching { it.readText() }.getOrNull() }?.let(ID::find)?.let { Registration(it.value.lowercase()) }

    companion object {
        private const val LONGEST = 100_000L
        private val ID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        private const val BUILT = "registrations.properties"

        fun ofThisBuild(folder: File) = Registrations(
            folder,
            Properties().apply { Registrations::class.java.classLoader.getResourceAsStream(BUILT)?.use(::load) },
        )
    }
}
