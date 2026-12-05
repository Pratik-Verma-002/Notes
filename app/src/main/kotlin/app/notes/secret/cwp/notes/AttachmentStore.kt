package app.notes.secret.cwp.notes

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/** Copies picked files into app-private storage so notes never depend on the original file or its permissions. */
class AttachmentStore(private val dir: File) {

    fun import(resolver: ContentResolver, uri: Uri): Attachment? {
        val name = displayName(resolver, uri) ?: "file"
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val id = UUID.randomUUID().toString()
        dir.mkdirs()
        val out = File(dir, id)
        val input = resolver.openInputStream(uri) ?: return null
        input.use { src -> out.outputStream().use { dst -> src.copyTo(dst) } }
        return Attachment(id = id, name = name, mime = mime, sizeBytes = out.length())
    }

    fun file(attachment: Attachment): File = File(dir, attachment.id)

    fun delete(attachment: Attachment) {
        file(attachment).delete()
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
}
