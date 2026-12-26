package app.notes.secret.cwp.splash

import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.notes.secret.cwp.R
import kotlinx.coroutines.delay

/** The video's own background colour, so the square picture blends into the screen. */
private val SplashWhite = Color(0xFFFCFCFC)

/** From here the video is a full-bleed blue animation, so it is zoomed to cover the whole screen. */
private const val FULL_SCREEN_FROM_MS = 5_450

/**
 * Colour of the video's top and bottom edge over time (measured from splash.mp4), so the area around the square
 * picture always matches it: (milliseconds, top, bottom). Re-measure if the video is replaced.
 */
private val EdgeColors: List<Triple<Int, Color, Color>> = listOf(
    Triple(0, SplashWhite, SplashWhite), Triple(5400, SplashWhite, SplashWhite),
    Triple(5500, Color(0xFF03227A), Color(0xFF3C4467)), Triple(5700, Color(0xFF0A2460), Color(0xFF011046)),
    Triple(5900, Color(0xFF021E56), Color(0xFF000B3E)), Triple(6100, Color(0xFF00052C), Color(0xFF01175B)),
    Triple(6200, Color(0xFF00052A), Color(0xFF0134C4)), Triple(6300, Color(0xFF00052C), Color(0xFF000341)),
    Triple(6700, Color(0xFF00062D), Color(0xFF000636)), Triple(6800, Color(0xFF0A163A), Color(0xFF0A27A6)),
    Triple(6900, Color(0xFF60698A), Color(0xFF1767ED)), Triple(7000, Color(0xFFBAC8EF), Color(0xFFA1B4FA)),
    Triple(7200, SplashWhite, SplashWhite),
)

private fun edgesAt(ms: Int): Pair<Color, Color> {
    val next = EdgeColors.indexOfFirst { it.first > ms }
    if (next <= 0) return EdgeColors[if (next == 0) 0 else EdgeColors.lastIndex].let { it.second to it.third }
    val a = EdgeColors[next - 1]
    val b = EdgeColors[next]
    val f = (ms - a.first).toFloat() / (b.first - a.first)
    return lerp(a.second, b.second, f) to lerp(a.third, b.third, f)
}

/**
 * The launch splash: res/raw/splash.mp4 with its sound, played once. [onFinished] is called the moment it ends;
 * [onFailed] if this phone can't play it, so launch never gets stuck.
 */
@Composable
fun VideoSplash(onFinished: () -> Unit, onFailed: () -> Unit, onDarkChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val finished by rememberUpdatedState(onFinished)
    val failed by rememberUpdatedState(onFailed)
    val player = remember { MediaPlayer() }
    val state = remember { PlayerState() }

    fun end(ok: Boolean) {
        if (!state.ended) {
            state.ended = true
            if (ok) finished() else failed()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            state.ended = true
            runCatching { player.release() }
            state.surface?.release()
        }
    }
    // Pause (and silence) when the app is in the background, continue when it returns.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (state.prepared && !state.ended) {
                if (event == Lifecycle.Event.ON_STOP) runCatching { player.pause() }
                if (event == Lifecycle.Event.ON_START) runCatching { player.start() }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Safety net in case a broken codec never reports completion (the clip is under 8 seconds).
    LaunchedEffect(Unit) {
        delay(6_000)
        if (!state.prepared) end(false)
        delay(9_000)
        end(true)
    }

    var position by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (!state.ended) {
            withFrameMillis { }
            if (state.prepared) position = runCatching { player.currentPosition }.getOrDefault(position)
        }
    }
    val (top, bottom) = edgesAt(position)
    val dark = top.luminance() < 0.4f
    LaunchedEffect(dark) { onDarkChange(dark) }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to top, 0.3f to top, 0.7f to bottom, 1f to bottom)),
        contentAlignment = Alignment.Center,
    ) {
        val side = minOf(maxWidth, maxHeight)
        // Grow until the square video covers the whole screen.
        val cover = if (side.value > 0f) maxOf(maxWidth, maxHeight).value / side.value else 1f
        val zoom by animateFloatAsState(if (position >= FULL_SCREEN_FROM_MS) cover else 1f, tween(320), label = "splashZoom")
        AndroidView(
            modifier = Modifier.size(side).graphicsLayer { scaleX = zoom; scaleY = zoom },
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            if (state.ended) return
                            try {
                                val surface = Surface(texture)
                                state.surface?.release()
                                state.surface = surface
                                player.setSurface(surface)
                                if (state.configured) return
                                state.configured = true
                                player.setAudioAttributes(
                                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
                                )
                                context.resources.openRawResourceFd(R.raw.splash).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                                player.setOnPreparedListener { state.prepared = true; it.start() }
                                player.setOnCompletionListener { end(true) }
                                player.setOnErrorListener { _, _, _ -> end(false); true }
                                player.prepareAsync()
                            } catch (e: Exception) {
                                end(false)
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean = true
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                }
            },
        )
    }
}

private class PlayerState {
    var configured = false
    var prepared = false
    var ended = false
    var surface: Surface? = null
}

/** Shown right after the video, while the app gets the first screen ready. */
@Composable
fun LaunchLoadingScreen() {
    Column(
        Modifier.fillMaxSize().background(SplashWhite),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(190.dp))
        CircularProgressIndicator(Modifier.size(34.dp), color = Color(0xFF1E6BFF), strokeWidth = 3.dp)
        Text("Loading\u2026", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF51607A), modifier = Modifier.padding(top = 14.dp))
    }
}
