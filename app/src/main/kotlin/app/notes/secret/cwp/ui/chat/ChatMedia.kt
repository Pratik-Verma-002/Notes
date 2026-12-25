package app.notes.secret.cwp.ui.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.notes.secret.cwp.chat.ChatMessage
import app.notes.secret.cwp.chat.ConversationViewModel
import app.notes.secret.cwp.nativeengine.NativeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun sizeText(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

private fun clock(ms: Long): String { val s = (ms / 1000).toInt(); return "%d:%02d".format(s / 60, s % 60) }

internal fun openWithApp(context: Context, file: File, mime: String?) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Open with").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No app can open this file.", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Couldn't open the file.", Toast.LENGTH_SHORT).show()
    }
}

/** The body of a bubble for image, video, audio/voice and file messages. */
@Composable
internal fun MediaContent(m: ChatMessage, vm: ConversationViewModel, textColor: Color, subtle: Color) {
    when (m.type) {
        "image" -> ImageContent(m, vm)
        "video" -> VideoContent(m, vm)
        "audio" -> AudioContent(m, vm, textColor, subtle)
        else -> FileContent(m, vm, textColor, subtle)
    }
}

/** Opening another app sends this one to the background; the Private Space waits instead of locking at once. */
@Composable
private fun rememberOpenWith(): (File, String?) -> Unit {
    val context = LocalContext.current
    val session = LocalPrivateSession.current
    return { file, mime ->
        session?.beginExternalPick()
        openWithApp(context, file, mime)
    }
}

@Composable
private fun ImageContent(m: ChatMessage, vm: ConversationViewModel) {
    var failed by remember(m.id) { mutableStateOf(false) }
    var file by remember(m.id) { mutableStateOf<File?>(null) }
    var viewing by remember(m.id) { mutableStateOf(false) }
    val openWith = rememberOpenWith()
    val bitmap by produceState<Bitmap?>(null, m.id) {
        val f = vm.mediaFile(m)
        if (f == null) { failed = true; return@produceState }
        file = f
        value = withContext(Dispatchers.IO) { decodeUpright(f, 1280) }
        if (value == null) failed = true
    }
    val shape = RoundedCornerShape(12.dp)
    val b = bitmap
    if (b != null) {
        Image(
            bitmap = b.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Fit,
            modifier = Modifier.widthIn(max = LocalBubbleMax.current - 26.dp).heightIn(max = 340.dp).clip(shape).clickable { viewing = true },
        )
    } else {
        val shimmer = shimmerBrush()
        Box(modifier = Modifier.size(width = minOf(220.dp, LocalBubbleMax.current - 26.dp), height = 150.dp).clip(shape).background(if (failed) SolidColor(Color.Black.copy(alpha = 0.08f)) else shimmer), contentAlignment = Alignment.Center) {
            if (failed) Text("Photo unavailable", fontSize = 13.sp, color = Color.Gray)
        }
    }
    val f = file
    if (viewing && f != null) {
        ImageViewer(f, m.mediaName ?: "Photo", onDismiss = { viewing = false }, onOpenWith = { openWith(f, m.mediaMime) })
    }
}

/** A video message: preview picture with a play button; tapping plays it inside the app. */
@Composable
private fun VideoContent(m: ChatMessage, vm: ConversationViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openWith = rememberOpenWith()
    var file by remember(m.id) { mutableStateOf<File?>(null) }
    var thumb by remember(m.id) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(m.id) { mutableStateOf(false) }
    var viewing by remember(m.id) { mutableStateOf(false) }
    // Small videos are fetched right away so they show a preview; big ones wait for a tap to save data.
    LaunchedEffect(m.id) { if (m.mediaSize in 1..(8L * 1024 * 1024)) file = vm.mediaFile(m) }
    LaunchedEffect(file) { file?.let { thumb = videoThumbnail(it) } }

    Box(
        modifier = Modifier.width(minOf(250.dp, LocalBubbleMax.current - 26.dp)).height(170.dp).clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF15171C)).clickable(enabled = !loading) {
                if (file != null) {
                    viewing = true
                } else {
                    loading = true
                    scope.launch {
                        file = vm.mediaFile(m)
                        loading = false
                        if (file != null) viewing = true
                        else Toast.makeText(context, "Couldn't load this video.", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        thumb?.let { Image(it.asImageBitmap(), contentDescription = "Video", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            if (loading) BrandSpinner(24.dp, Color.White)
            else Icon(Icons.Filled.PlayArrow, contentDescription = "Play video", tint = Color.White, modifier = Modifier.size(32.dp))
        }
        val label = if (m.durationMs > 0) clock(m.durationMs) else if (m.mediaSize > 0) "%.1f MB".format(m.mediaSize / 1048576f) else "Video"
        Text(
            label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
    val f = file
    if (viewing && f != null) {
        VideoViewer(f, m.mediaName ?: "Video", onDismiss = { viewing = false }, onOpenWith = { openWith(f, m.mediaMime) })
    }
}

@Composable
private fun AudioContent(m: ChatMessage, vm: ConversationViewModel, textColor: Color, subtle: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember(m.id) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(m.id) { mutableStateOf(false) }
    var loading by remember(m.id) { mutableStateOf(false) }
    var position by remember(m.id) { mutableIntStateOf(0) }
    var peaks by remember(m.id) { mutableStateOf<List<Float>?>(null) }
    val total = if (m.durationMs > 0) m.durationMs.toInt() else (player?.duration ?: 0)
    DisposableEffect(m.id) { onDispose { player?.release(); player = null } }
    LaunchedEffect(playing) { while (playing) { position = player?.currentPosition ?: 0; delay(200) } }

    val rowWidth = minOf(250.dp, LocalBubbleMax.current - 26.dp)
    Row(modifier = Modifier.width(rowWidth), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(42.dp).clip(CircleShape).background(textColor.copy(alpha = 0.18f)).clickable(enabled = !loading) {
                val p = player
                if (p != null) {
                    if (p.isPlaying) { p.pause(); playing = false } else { p.start(); playing = true }
                } else {
                    loading = true
                    scope.launch {
                        val file = vm.mediaFile(m)
                        val mp = file?.let { f ->
                            withContext(Dispatchers.IO) { runCatching { MediaPlayer().apply { setDataSource(f.path); prepare() } }.getOrNull() }
                        }
                        loading = false
                        if (mp == null) { Toast.makeText(context, "Couldn't play this audio.", Toast.LENGTH_SHORT).show(); return@launch }
                        mp.setOnCompletionListener { playing = false; position = 0; it.seekTo(0) }
                        player = mp; mp.start(); playing = true
                        // Draw the recording's real loudness (computed by the Rust engine).
                        NativeEngine.clientOrNull()?.let { engine ->
                            try { file?.let { peaks = engine.waveform(it, 34).peaks } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
                        }
                    }
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            if (loading) BrandSpinner(20.dp, textColor)
            else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (playing) "Pause" else "Play", tint = textColor, modifier = Modifier.size(26.dp))
        }
        Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
            WaveBars(
                seed = m.id, peaks = peaks, progress = if (total > 0) (position.toFloat() / total).coerceIn(0f, 1f) else 0f,
                played = textColor, idle = textColor.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth().height(30.dp).pointerInput(player) {
                    detectTapGestures { off ->
                        val p = player ?: return@detectTapGestures
                        val f = (off.x / size.width).coerceIn(0f, 1f)
                        runCatching { p.seekTo((f * p.duration).toInt()); position = p.currentPosition }
                    }
                },
            )
            Text(
                if (playing || position > 0) "${clock(position.toLong())} / ${clock(total.toLong())}" else if (total > 0) clock(total.toLong()) else (m.mediaName ?: "Audio"),
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = subtle, modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Fixed pseudo-random bars (stable per message) that fill with the playback position, like a voice-note waveform. */
@Composable
private fun WaveBars(seed: String, peaks: List<Float>?, progress: Float, played: Color, idle: Color, modifier: Modifier) {
    val bars = remember(seed, peaks) {
        if (peaks != null && peaks.isNotEmpty()) {
            val loudest = peaks.max().coerceAtLeast(0.05f)
            peaks.map { (it / loudest).coerceIn(0.12f, 1f) }
        } else {
            // Placeholder shape until the audio has been downloaded and analysed.
            val r = java.util.Random(seed.hashCode().toLong())
            List(34) { 0.22f + r.nextFloat() * 0.78f }
        }
    }
    Canvas(modifier) {
        val n = bars.size
        val gap = 2.dp.toPx()
        val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
        bars.forEachIndexed { i, h ->
            val frac = (i + 0.5f) / n
            val bh = size.height * h
            drawRoundRect(
                color = if (frac <= progress) played else idle,
                topLeft = Offset(i * (barW + gap), (size.height - bh) / 2f),
                size = Size(barW, bh), cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
private fun FileContent(m: ChatMessage, vm: ConversationViewModel, textColor: Color, subtle: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(m.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier.widthIn(min = minOf(200.dp, LocalBubbleMax.current - 26.dp)).clip(RoundedCornerShape(10.dp)).clickable(enabled = !busy) {
            busy = true
            scope.launch {
                val f = vm.mediaFile(m)
                busy = false
                if (f != null) openWithApp(context, f, m.mediaMime) else Toast.makeText(context, "Couldn't download the file.", Toast.LENGTH_SHORT).show()
            }
        }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (m.type == "video") Icons.Outlined.PlayCircle else Icons.Outlined.Description, contentDescription = null, tint = textColor, modifier = Modifier.size(36.dp))
        Column(modifier = Modifier.padding(start = 10.dp)) {
            Text(m.mediaName ?: if (m.type == "video") "Video" else "File", color = textColor, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
            Text(if (busy) "Downloading…" else sizeText(m.mediaSize) + if (m.type == "video") " • tap to play" else " • tap to open", color = subtle, fontSize = 11.sp)
        }
    }
}
