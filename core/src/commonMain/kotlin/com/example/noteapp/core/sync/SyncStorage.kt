package com.example.noteapp.core.sync

import okio.Path

/**
 * Somewhere files can be kept: Google Drive, OneDrive, or a NAS.
 *
 * This is all a service has to be able to do. In particular nothing asks it for "write only if
 * nobody else has": every file is written once, by one device, under a name no other device uses,
 * so there is nothing for it to arbitrate. Paths are plain, `/`-separated and case-sensitive.
 *
 * Every function throws a [SyncProblem] when it cannot do what it is asked, and nothing else.
 */
interface SyncStorage {
    /** What is new since [cursor], or everything there is when it is null or no longer good. */
    suspend fun changes(cursor: String?): StorageChanges

    /** Fetches a file to [into]. [SyncProblem.Gone] when it is not there. */
    suspend fun read(path: String, into: Path)

    /** Stores the file at [from]. Not visible to anyone, under any name, until it is whole. */
    suspend fun write(path: String, from: Path)

    /** Removes a file. One that is not there is already removed. */
    suspend fun delete(path: String)
}

data class StorageChanges(
    /** New files, by path, with their sizes. */
    val files: Map<String, Long>,
    val removed: Set<String>,
    /** Where to go on from next time. */
    val cursor: String?,
    /** [files] is all there is: whatever is not in it is gone. */
    val isEverything: Boolean,
)

/** Why a storage could not do something, in the terms that decide what to do about it. */
sealed class SyncProblem(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No connection, or one that broke. Nothing is wrong; try again later. */
    class Offline(cause: Throwable? = null) : SyncProblem("no connection", cause)

    /** The person has to sign in again. */
    class SignInNeeded(message: String = "signed out", cause: Throwable? = null) : SyncProblem(message, cause)

    class StorageFull : SyncProblem("the storage is full")

    /** The service asked for a pause. */
    class TryLater(val seconds: Long) : SyncProblem("asked to wait $seconds s")

    /** That one file is not there. */
    class Gone(val path: String) : SyncProblem("not there: $path")

    /** Anything else the service said no to. */
    class Refused(message: String) : SyncProblem(message)

    /** The person's own server is not as it has to be, and only they can put that right. */
    class ServerNotReady(val fault: ServerFault, val detail: String = "") : SyncProblem("$fault $detail".trim())

    /** Whether going on to the next note is pointless. */
    val stopsEverything: Boolean get() = this !is Gone && this !is Refused
}

/** What can be wrong with a server of the person's own. */
enum class ServerFault {
    /** The address cannot be understood. */
    BAD_ADDRESS,

    /** `http://` to somewhere outside the person's own network: the password would travel for all to read. */
    NOT_PRIVATE,

    /** Something answers there, but it does not speak WebDAV. */
    NOT_WEBDAV,

    /** It sends the app on to another address, which is the detail. */
    ELSEWHERE,

    /** The certificate is not one that is trusted. The detail is its fingerprint. */
    CERTIFICATE,

    /** It only takes the password in a way the app does not know. */
    SIGN_IN_KIND,

    /** The folder for the notes is not there (any more). It is never made again behind the person's back. */
    NO_FOLDER,

    /** The person's account may not write there. */
    NOT_ALLOWED,

    /** It cannot rename a file, or says a file is there that is not whole: notes would not be safe on it. */
    NOT_RELIABLE,
}

/** How much may be fetched and sent on the connection there is. */
data class NetworkAllowance(
    /** The largest picture, PDF or recording that may go over it; null for any. Notes always may. */
    val largestFile: Long? = null,
) {
    fun permits(size: Long): Boolean = largestFile == null || size <= largestFile

    companion object {
        val EVERYTHING = NetworkAllowance()
        const val BIG_FILE_BYTES: Long = 5L * 1024 * 1024
        val SMALL_FILES_ONLY = NetworkAllowance(BIG_FILE_BYTES)
    }
}
