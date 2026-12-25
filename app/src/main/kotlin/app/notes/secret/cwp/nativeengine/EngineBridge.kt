package app.notes.secret.cwp.nativeengine

import app.notes.secret.cwp.nativeengine.bindings.CancelToken
import app.notes.secret.cwp.nativeengine.bindings.Engine
import app.notes.secret.cwp.nativeengine.bindings.ImageOp
import app.notes.secret.cwp.nativeengine.bindings.ImageOutputFormat
import app.notes.secret.cwp.nativeengine.bindings.ImageRequest
import app.notes.secret.cwp.nativeengine.bindings.defaultConfig
import java.io.File

/**
 * Java-friendly view of the engine. The generated bindings use Kotlin unsigned types, which Java can't call,
 * so this exposes plain `int`, `long` and `File`. All calls block: use a background thread.
 */
class EngineBridge(workDir: File, lowMemory: Boolean) : AutoCloseable {
    private val engine = Engine(defaultConfig(workDir.path, lowMemory))

    fun sha256(file: File): String = CancelToken().use { engine.sha256File(file.path, it) }

    fun blake3(file: File): String = CancelToken().use { engine.blake3File(file.path, it) }

    fun resizeToJpeg(input: File, output: File, maxSide: Int, quality: Int): Long = CancelToken().use { token ->
        require(maxSide > 0) { "maxSide must be positive" }
        engine.imageTransform(
            ImageRequest(
                input.path, output.path, listOf(ImageOp.FitWithin(maxSide.toUInt(), maxSide.toUInt())),
                ImageOutputFormat.JPEG, quality.coerceIn(1, 100).toUByte(),
            ),
            token, null,
        ).bytesWritten.toLong()
    }

    fun waveform(file: File, buckets: Int): FloatArray = CancelToken().use {
        require(buckets > 0) { "buckets must be positive" }
        engine.audioWaveform(file.path, buckets.toUInt(), it).peaks.toFloatArray()
    }

    override fun close() = engine.close()
}
