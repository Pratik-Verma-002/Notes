package app.notes.secret.cwp.chat

import android.util.Base64
import app.notes.secret.cwp.drive.api.DriveApiService
import app.notes.secret.cwp.drive.api.DriveFolder
import app.notes.secret.cwp.drive.api.DriveRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** AES-256-GCM for chat attachments: a fresh random key per file, kept only in the chat message. */
object MediaCrypto {
    private const val IV_BYTES = 12

    fun newKey(): ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }

    fun encrypt(src: File, dst: File, key: ByteArray) {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
        dst.outputStream().use { out ->
            out.write(iv)
            CipherOutputStream(out, cipher).use { enc -> src.inputStream().use { it.copyTo(enc, 64 * 1024) } }
        }
    }

    /** Throws if the file was changed or the key is wrong (GCM checks integrity). */
    fun decrypt(src: File, dst: File, key: ByteArray) {
        src.inputStream().use { ins ->
            val iv = ByteArray(IV_BYTES)
            var read = 0
            while (read < IV_BYTES) { val n = ins.read(iv, read, IV_BYTES - read); if (n < 0) throw IOException("The attachment is damaged."); read += n }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
            copyDecrypted(CipherInputStream(ins, cipher), dst)
        }
    }

    private fun copyDecrypted(stream: InputStream, dst: File) {
        try {
            stream.use { dst.outputStream().use { out -> it.copyTo(out, 64 * 1024) } }
        } catch (e: IOException) {
            dst.delete()
            throw IOException("The attachment is damaged or the key doesn't match.", e)
        }
    }
}

/**
 * Photos, videos, audio and files of the chat live in the sender's own Google Drive, never in Firebase.
 * The file is encrypted before it leaves the phone, so the Drive link (which anyone holding it can open) only
 * ever exposes unreadable bytes. The key travels inside the chat message, which only the two people can read.
 */
class ChatMediaTransfer(
    private val repo: DriveRepository,
    private val client: OkHttpClient = DriveApiService.defaultClient(),
) {
    class Uploaded(val fileId: String, val keyBase64: String)

    suspend fun upload(plain: File, onProgress: (Float) -> Unit): Uploaded = withContext(Dispatchers.IO) {
        val key = MediaCrypto.newKey()
        val enc = File(plain.parentFile ?: plain.absoluteFile.parentFile, "enc_${System.nanoTime()}.bin")
        try {
            MediaCrypto.encrypt(plain, enc, key)
            val id = UUID.randomUUID().toString()
            val file = repo.uploadAttachment(DriveFolder.ChatMedia, "$id.bin", "application/octet-stream", enc, id) { sent, total ->
                if (total > 0) onProgress((sent.toFloat() / total).coerceIn(0f, 1f))
            }
            try {
                repo.shareByLink(file.id)
            } catch (e: Exception) {
                runCatching { repo.deleteFile(file.id) }
                throw e
            }
            Uploaded(file.id, Base64.encodeToString(key, Base64.NO_WRAP))
        } finally {
            enc.delete()
        }
    }

    suspend fun download(fileId: String, keyBase64: String, dest: File) = withContext(Dispatchers.IO) {
        val tmp = File(dest.parentFile ?: dest.absoluteFile.parentFile, dest.name + ".enc")
        try {
            val url = "https://drive.usercontent.google.com/download".toHttpUrl().newBuilder()
                .addQueryParameter("id", fileId).addQueryParameter("export", "download").addQueryParameter("confirm", "t").build()
            client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Couldn't download the attachment (HTTP ${resp.code}).")
                if (resp.header("Content-Type").orEmpty().startsWith("text/html")) throw IOException("The attachment is no longer available.")
                resp.body.byteStream().use { input -> tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) } }
            }
            MediaCrypto.decrypt(tmp, dest, Base64.decode(keyBase64, Base64.NO_WRAP))
        } finally {
            tmp.delete()
        }
    }

    /** Removes the encrypted copy from the sender's Drive. Never throws. */
    suspend fun deleteQuietly(fileId: String) {
        runCatching { repo.deleteFile(fileId) }
    }
}
