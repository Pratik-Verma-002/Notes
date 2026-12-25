package app.notes.secret.cwp.splash

import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

/**
 * The launch splash: res/raw/splash.mp4 with its sound, played once. [onFinished] is called the moment it ends;
 * [onFailed] if this phone can't play it, so launch never gets stuck.
 */
@Composable
fun VideoSplash(onFinished: () -> Unit, onFailed: () -> Unit) {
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

    BoxWithConstraints(Modifier.fillMaxSize().background(SplashWhite), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        AndroidView(
            modifier = Modifier.size(side),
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
