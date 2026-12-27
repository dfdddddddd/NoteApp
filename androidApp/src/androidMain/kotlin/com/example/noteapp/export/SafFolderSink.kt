package com.example.noteapp.export

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import okio.Sink
import okio.sink

/** A folder chosen with the system picker, reached through the storage access framework. */
class SafFolderSink(
    private val resolver: ContentResolver,
    private val tree: Uri,
) : FolderSink {
    private val parent: Uri = DocumentsContract.buildDocumentUriUsingTree(
        tree, DocumentsContract.getTreeDocumentId(tree),
    )

    override fun create(displayName: String, mimeType: String): Sink? {
        val document = DocumentsContract.createDocument(resolver, parent, mimeType, displayName) ?: return null
        return resolver.openOutputStream(document)?.sink()
    }
}
