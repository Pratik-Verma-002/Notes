package app.notes.secret.cwp.ui.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.notes.secret.cwp.nativeengine.NativeEngine
import app.notes.secret.cwp.nativeengine.VideoPipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Decodes a picture no larger than about [maxSide], turned the way the camera held it. */
internal fun decodeUpright(file: File, maxSide: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    val degrees = when (runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrNull()) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (bitmap == null || degrees == 0f) bitmap
    else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
} catch (e: OutOfMemoryError) {
    null
}

/** A still from a video: hardware decode + Rust frame picking, with the system retriever as the fallback. */
internal suspend fun videoThumbnail(file: File): Bitmap? = withContext(Dispatchers.IO) {
    val engine = NativeEngine.clientOrNull()?.engine
    if (engine != null) {
        try {
            val jpeg = VideoPipeline(engine).thumbnail(file, 480)
            return@withContext BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Fall through: some codecs don't offer flexible output.
        }
    }
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
            retriever.getFrameAtTime(0)
        } finally {
            retriever.release()
        }
    }.getOrNull()
}

@Composable
private fun ViewerFrame(title: String, onDismiss: () -> Unit, onOpenWith: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            content()
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
                Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = onOpenWith) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open with another app", tint = Color.White) }
            }
        }
    }
}

/** Full-screen photo with pinch zoom, pan and double-tap. */
@Composable
internal fun ImageViewer(file: File, title: String, onDismiss: () -> Unit, onOpenWith: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { decodeUpright(file, 2560) } }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    ViewerFrame(title, onDismiss, onOpenWith) {
        val b = bitmap
        if (b == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        } else {
            Image(
                bitmap = b.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            val maxX = size.width * (scale - 1f) / 2f
                            val maxY = size.height * (scale - 1f) / 2f
                            offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            scale = if (scale > 1f) 1f else 2.5f
                            offset = Offset.Zero
                        })
                    }
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            )
        }
    }
}

/** Plays a video inside the app with play, pause and seek controls. */
@Composable
internal fun VideoViewer(file: File, title: String, onDismiss: () -> Unit, onOpenWith: () -> Unit) {
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    ViewerFrame(title, onDismiss, onOpenWith) {
        if (!failed) {
            AndroidView(
                modifier = Modifier.fillMaxSize().navigationBarsPadding().wrapContentSize(Alignment.Center),
                factory = { context ->
                    VideoView(context).apply {
                        keepScreenOn = true
                        val controls = MediaController(context)
                        controls.setAnchorView(this)
                        setMediaController(controls)
                        setOnPreparedListener { ready = true; start(); controls.show() }
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setVideoPath(file.path)
                    }
                },
                onRelease = { it.stopPlayback() },
            )
        }
        if (failed) {
            Text("This video can't be played here. Try \"Open with\".", color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp))
        } else if (!ready) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        }
    }
}
