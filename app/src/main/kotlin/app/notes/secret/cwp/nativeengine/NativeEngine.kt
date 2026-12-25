package app.notes.secret.cwp.nativeengine

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import app.notes.secret.cwp.nativeengine.bindings.Engine
import app.notes.secret.cwp.nativeengine.bindings.defaultConfig
import java.io.File

/**
 * The one engine instance of the app. If the native library can't be loaded on some device, [clientOrNull]
 * returns null and callers use their Kotlin fallback instead of crashing.
 */
object NativeEngine {
    private var appContext: Context? = null

    private val client: EngineClient? by lazy {
        val context = appContext ?: return@lazy null
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            // 4 GB phones report a bit less than 4 GiB of total memory.
            val lowMemory = am.isLowRamDevice || memory.totalMem <= 4L * 1024 * 1024 * 1024
            val engine = Engine(defaultConfig(File(context.cacheDir, "native_engine").path, lowMemory))
            engine.cleanTempFiles(24uL * 60uL * 60uL)
            EngineClient(engine)
        } catch (e: Throwable) {
            // UnsatisfiedLinkError on an unsupported ABI, or a full disk: the app keeps working without it.
            Log.w("NativeEngine", "Native engine unavailable: ${e.javaClass.simpleName}")
            null
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun clientOrNull(): EngineClient? = client
}
