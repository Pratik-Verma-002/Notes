package app.notes.secret.cwp.splash

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Decodes one frame from the assets folder. Thread-safe; called from the player's decoder threads.
 * Frames are sub-sampled by a power of two when the screen is smaller than the source, and a retired bitmap can be
 * passed in to be decoded into (inBitmap), so playback allocates almost nothing after the first few frames.
 */
class FrameBitmapLoader(
    private val assets: AssetManager,
    private val baseDir: String,
    private val sampleSize: Int,
    private val config: Bitmap.Config,
) {
    fun decode(relativePath: String, reuse: Bitmap?): Bitmap? {
        val path = "$baseDir/$relativePath"
        val first = attempt(path, reuse)
        // A recycled bitmap of the wrong size makes inBitmap throw; retry with a fresh allocation.
        return first ?: if (reuse != null) attempt(path, null) else null
    }

    private fun attempt(path: String, reuse: Bitmap?): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = config
            inMutable = true
            if (reuse != null && !reuse.isRecycled && reuse.isMutable) inBitmap = reuse
        }
        return try {
            assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: IllegalArgumentException) {
            null // inBitmap not compatible
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null // missing or corrupt file
        }
    }

    /** Source dimensions of a frame without decoding it, or null when it cannot be read. */
    fun bounds(relativePath: String): Pair<Int, Int>? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        assets.open("$baseDir/$relativePath").use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    } catch (e: Exception) {
        null
    }
}
