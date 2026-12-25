package app.notes.secret.cwp.chat

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import app.notes.secret.cwp.nativeengine.NativeEngine
import app.notes.secret.cwp.nativeengine.bindings.CancelToken
import app.notes.secret.cwp.nativeengine.bindings.ImageOp
import app.notes.secret.cwp.nativeengine.bindings.ImageOutputFormat
import app.notes.secret.cwp.nativeengine.bindings.ImageRequest
import com.google.firebase.firestore.FirebaseFirestoreException
import app.notes.secret.cwp.drive.DriveException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max

/** What the popup shows while a file is made ready and sent. */
data class UploadUi(
    val name: String,
    val sizeBytes: Long,
    /** True while the file is being copied/shrunk, false while it is being uploaded. */
    val preparing: Boolean,
    val fraction: Float,
    /** Which file of a batch this is (1-based) and how many there are. */
    val index: Int,
    val total: Int,
)

/** A local copy that is safe to upload. */
class PreparedFile(val file: File, val mime: String, val name: String, val size: Long)

/**
 * Copies the picked file into [workDir] (so the upload no longer depends on the file manager) and shrinks big
 * photos. [attempt] 0 is the normal quality, 1 is the small "fallback" copy used when the first send failed.
 * Phones with little memory ([lowRam]) get smaller images from the start.
 */
fun prepareForUpload(
    resolver: ContentResolver?, uri: Uri, mime: String, name: String, size: Long, workDir: File, lowRam: Boolean, attempt: Int,
): PreparedFile {
    workDir.mkdirs()
    // A file we made ourselves (voice message): nothing to copy.
    if (uri.scheme == "file" && resolver == null) {
        val f = File(requireNotNull(uri.path))
        return PreparedFile(f, mime, name, f.length()).also { check(it.size <= MAX_MEDIA_BYTES) { "too large" } }
    }
    val cr = requireNotNull(resolver) { "No file access" }
    val isPhoto = mime.startsWith("image/") && mime != "image/gif"
    val shrink = isPhoto && (attempt > 0 || size < 0 || size > 700 * 1024 && mime != "image/png" && mime != "image/webp" || size > 1_500 * 1024)
    if (shrink) {
        val maxDim = when { attempt > 0 -> 800; lowRam -> 1024; else -> 1600 }
        val quality = when { attempt > 0 -> 55; lowRam -> 70; else -> 82 }
        // Preferred path: the Rust engine (bounded memory, applies camera rotation). Formats it can't read
        // (for example HEIC) fall through to Android's decoder below.
        val engine = NativeEngine.clientOrNull()?.engine
        if (engine != null) {
            val source = File(workDir, "src_${System.nanoTime()}.bin")
            val out = File(workDir, "up_${System.nanoTime()}.jpg")
            try {
                copyLimited(cr, uri, source)
                CancelToken().use { token ->
                    engine.imageTransform(
                        ImageRequest(source.path, out.path, listOf(ImageOp.FitWithin(maxDim.toUInt(), maxDim.toUInt())), ImageOutputFormat.JPEG, quality.toUByte()),
                        token, null,
                    )
                }
                return PreparedFile(out, "image/jpeg", "${name.substringBeforeLast('.', name)}.jpg", out.length())
            } catch (e: FileTooLargeException) {
                throw e
            } catch (e: Exception) {
                out.delete()
            } finally {
                source.delete()
            }
        }
        try {
            val out = File(workDir, "up_${System.nanoTime()}.jpg")
            shrinkPhoto(cr, uri, out, maxDim, quality, lowRam || attempt > 0)
            val base = name.substringBeforeLast('.', name)
            return PreparedFile(out, "image/jpeg", "$base.jpg", out.length())
        } catch (e: OutOfMemoryError) {
            // Not enough memory to decode the photo: send the original file as it is.
        } catch (e: Exception) {
            // Unreadable as a picture: send the original file as it is.
        }
    }
    val out = File(workDir, "up_${System.nanoTime()}.bin")
    val total = copyLimited(cr, uri, out)
    return PreparedFile(out, mime, name, total)
}

/** Streams the picked file into [out], stopping as soon as it is over the size limit. */
private fun copyLimited(cr: ContentResolver, uri: Uri, out: File): Long {
    val input = cr.openInputStream(uri) ?: throw IOException("Couldn't open that file.")
    var total = 0L
    input.use { ins ->
        FileOutputStream(out).use { os ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_MEDIA_BYTES) { out.delete(); throw FileTooLargeException() }
                os.write(buf, 0, n)
            }
        }
    }
    if (total == 0L) { out.delete(); throw IOException("That file is empty.") }
    return total
}

class FileTooLargeException : IOException("File too large")

private fun shrinkPhoto(cr: ContentResolver, uri: Uri, out: File, maxDim: Int, quality: Int, light: Boolean) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: throw IOException("Couldn't open the photo.")
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a readable photo.")
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = if (light) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
    }
    var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: throw IOException("Couldn't read the photo.")
    // Respect the camera's rotation.
    val rotation = runCatching {
        cr.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
    val degrees = when (rotation) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
    val longest = max(bmp.width, bmp.height)
    val scale = if (longest > maxDim) maxDim.toFloat() / longest else 1f
    if (degrees != 0f || scale < 1f) {
        val m = Matrix().apply { if (degrees != 0f) postRotate(degrees); if (scale < 1f) postScale(scale, scale) }
        val moved = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (moved !== bmp) { bmp.recycle(); bmp = moved }
    }
    try {
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    } finally {
        bmp.recycle()
    }
}

/** Worth trying again with a smaller copy: the network or memory failed, not the permissions. */
fun isRetryableWithSmallerFile(e: Throwable, mime: String): Boolean {
    if (e is FileTooLargeException) return false
    if (!mime.startsWith("image/")) return false
    return e is IOException || e is OutOfMemoryError || e is DriveException.Network || e is DriveException.RateLimited
}

/** A short, specific reason instead of always blaming the connection. */
fun describeUploadError(e: Throwable): String = when (e) {
    is FileTooLargeException -> "That file is too large. The limit is 25 MB."
    is OutOfMemoryError -> "This phone ran out of memory for that file. Try a smaller one."
    is DriveException.NotAuthorized, is DriveException.AuthExpired ->
        "Connect Google Drive first (Notes > Settings > Cloud & Backup > Google Drive). Photos, videos, audio and files are sent through your Drive."
    is DriveException.QuotaExceeded -> "Your Google Drive storage is full."
    is DriveException.ApiDisabled -> "The Google Drive API isn't enabled for this app's Cloud project."
    is DriveException -> e.message ?: "Google Drive error. Please try again."
    is FirebaseFirestoreException -> when (e.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> "The message was blocked by the database rules. Publish the latest firestore.rules."
        FirebaseFirestoreException.Code.UNAVAILABLE -> "No connection to the server. Check your internet and try again."
        else -> "Couldn't send the attachment. Please try again."
    }
    is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException ->
        "No internet connection. Check your connection and try again."
    is IOException -> e.message?.takeIf { it.length < 90 } ?: "Couldn't read that file."
    else -> "Couldn't send the attachment. Please try again."
}
