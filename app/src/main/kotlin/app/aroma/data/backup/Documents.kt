package app.aroma.data.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/** The files the user picks through Android's file pickers, to read a backup from or write one to. */
interface Documents {
    fun read(uri: Uri): InputStream

    fun write(uri: Uri): OutputStream

    /** Removes the file [uri], as one written only in part. */
    fun delete(uri: Uri)
}

/** [Documents] as Android's [resolver] opens them. */
class ContentDocuments(private val resolver: ContentResolver) : Documents {
    override fun read(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    // "wt" empties a file picked to be overwritten, which "w" leaves longer than what is written.
    override fun write(uri: Uri): OutputStream = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())

    override fun delete(uri: Uri) {
        DocumentsContract.deleteDocument(resolver, uri)
    }
}
