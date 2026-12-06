package app.aroma.data.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/** Files picked through Android's file pickers, for manual backups and restores. */
interface Documents {
    fun read(uri: Uri): InputStream

    fun write(uri: Uri): OutputStream

    /** Used to remove a partially written backup. */
    fun delete(uri: Uri)
}

class ContentDocuments(private val resolver: ContentResolver) : Documents {
    override fun read(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    // "wt" truncates; "w" can leave old bytes after the end of the new content.
    override fun write(uri: Uri): OutputStream = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())

    override fun delete(uri: Uri) {
        DocumentsContract.deleteDocument(resolver, uri)
    }
}
