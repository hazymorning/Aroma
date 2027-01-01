package app.aroma.data.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

class Documents(private val resolver: ContentResolver) {
    fun read(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    fun write(uri: Uri): OutputStream = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())

    fun delete(uri: Uri) {
        DocumentsContract.deleteDocument(resolver, uri)
    }
}
