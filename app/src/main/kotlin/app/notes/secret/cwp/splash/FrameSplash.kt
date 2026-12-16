package app.notes.secret.cwp.splash

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.notes.secret.cwp.ui.findActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "FrameSplash"

/** Everything needed to build a [FramePlayer] for the animation bundled in `assets/splash/`. */
internal class LoadedSplash(
    val spec: FrameAnimationSpec,
    val loader: FrameBitmapLoader,
    val plan: FrameMath.DecodePlan,
    val decoderThreads: Int,
)

internal object FrameSplashAssets {
    const val DIR = "splash"
    const val JSON = "animation.json"

    /** Blocking (reads assets). Returns null, after logging why, when the animation cannot be played. */
    fun load(context: Context): LoadedSplash? {
        val assets = context.assets
        val text = try {
            assets.open("$DIR/$JSON").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "assets/$DIR/$JSON cannot be read", e)
            return null
        }
        val existing = HashSet<String>()
        try {
            assets.list("$DIR/frames")?.forEach { existing += "frames/$it" }
        } catch (e: Exception) {
            Log.w(TAG, "assets/$DIR/frames cannot be listed", e)
        }
        val spec = when (val r = FrameAnimationParser.parse(text) { it in existing }) {
            is SpecResult.Invalid -> { Log.w(TAG, "Invalid animation: ${r.reason}"); return null }
            is SpecResult.Valid -> { r.warnings.forEach { Log.w(TAG, it) }; r.spec }
        }

        val lowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
        val probe = FrameBitmapLoader(assets, DIR, 1, Bitmap.Config.ARGB_8888)
        val firstPath = spec.framePaths.firstOrNull { it != null } ?: return null
        val (srcW, srcH) = probe.bounds(firstPath) ?: (spec.width to spec.height).takeIf { it.first > 0 && it.second > 0 } ?: return null

        val dm = context.resources.displayMetrics
        val (fitW, fitH) = FrameMath.fitSize(srcW, srcH, dm.widthPixels, dm.heightPixels)
        val plan = FrameMath.plan(srcW, srcH, fitW, fitH, Runtime.getRuntime().maxMemory(), lowRam)
        val config = if (plan.bytesPerPixel == 2) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val threads = if (!lowRam && Runtime.getRuntime().availableProcessors() >= 4) 2 else 1
        return LoadedSplash(spec, FrameBitmapLoader(assets, DIR, plan.sampleSize, config), plan, threads)
    }
}

/**
 * The app's launch splash: plays `assets/splash/animation.json` once with [FramePlayer], then calls [onFinished].
 * If the animation is missing, invalid, or too slow to load, [onFailed] is called instead (no crash, no stuck screen),
 * so the caller can fall back to another splash or go straight to the app.
 *
 * Playback pauses while the app is in the background and resumes when it returns.
 */
@Composable
fun FrameSplash(onFinished: () -> Unit, onFailed: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val finished by rememberUpdatedState(onFinished)
    val failed by rememberUpdatedState(onFailed)
    val view = remember { FrameAnimationView(context) }
    val playerHolder = remember { arrayOfNulls<FramePlayer>(1) }
    val owner = remember { context.findActivity() as? LifecycleOwner }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> playerHolder[0]?.pause()
                Lifecycle.Event.ON_START -> playerHolder[0]?.resume()
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            view.setFrame(null)
            playerHolder[0]?.release()
            playerHolder[0] = null
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { FrameSplashAssets.load(context.applicationContext) }
        if (loaded == null) { failed(); return@LaunchedEffect }
        val player = FramePlayer(
            loaded.spec, loaded.loader, loaded.plan,
            object : FramePlayer.Listener {
                override fun onFrame(bitmap: Bitmap) = view.setFrame(bitmap)
                override fun onFinished() = finished()
                override fun onError(message: String) { Log.w(TAG, message); failed() }
            },
            decoderThreads = loaded.decoderThreads,
        )
        playerHolder[0] = player
        player.start()
        if (owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false) player.pause()
    }

    AndroidView(factory = { view }, modifier = modifier.fillMaxSize())
}
