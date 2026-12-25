package app.notes.secret.cwp.nativeengine

import app.notes.secret.cwp.nativeengine.bindings.CancelToken
import app.notes.secret.cwp.nativeengine.bindings.Codec
import app.notes.secret.cwp.nativeengine.bindings.Engine
import app.notes.secret.cwp.nativeengine.bindings.EngineException
import app.notes.secret.cwp.nativeengine.bindings.ImageOp
import app.notes.secret.cwp.nativeengine.bindings.ImageOutput
import app.notes.secret.cwp.nativeengine.bindings.ImageOutputFormat
import app.notes.secret.cwp.nativeengine.bindings.ImageRequest
import app.notes.secret.cwp.nativeengine.bindings.ProgressListener
import app.notes.secret.cwp.nativeengine.bindings.Waveform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File

/**
 * Coroutine front end of the Rust engine. Cancelling the coroutine cancels the native work, and progress arrives
 * as a 0..1 fraction. Android-free, so it is tested on the JVM against a desktop build of the library.
 */
class EngineClient(val engine: Engine, private val dispatcher: CoroutineDispatcher = Dispatchers.Default) {

    /** Runs blocking native work off the caller's thread with a [CancelToken] tied to the coroutine. */
    suspend fun <T> run(block: (CancelToken) -> T): T {
        val token = CancelToken()
        try {
            return coroutineScope {
                val work = async(dispatcher) {
                    try {
                        block(token)
                    } catch (e: EngineException.Cancelled) {
                        // The native side stopped because of us: report it as ordinary coroutine cancellation.
                        throw CancellationException("Native work cancelled")
                    }
                }
                try {
                    work.await()
                } catch (e: CancellationException) {
                    token.cancel()
                    throw e
                }
            }
        } finally {
            token.close()
        }
    }

    suspend fun resizeToJpeg(
        input: File, output: File, maxSide: Int, quality: Int, onProgress: (Float) -> Unit = {},
    ): ImageOutput = run { token ->
        engine.imageTransform(
            ImageRequest(
                inputPath = input.path, outputPath = output.path,
                ops = listOf(ImageOp.FitWithin(maxSide.toUInt(), maxSide.toUInt())),
                format = ImageOutputFormat.JPEG, quality = quality.coerceIn(1, 100).toUByte(),
            ),
            token, listener(onProgress),
        )
    }

    suspend fun waveform(file: File, buckets: Int): Waveform = run { engine.audioWaveform(file.path, buckets.toUInt(), it) }

    suspend fun sha256(file: File): String = run { engine.sha256File(file.path, it) }

    suspend fun blake3(file: File): String = run { engine.blake3File(file.path, it) }

    suspend fun compress(input: File, output: File, codec: Codec, level: Int, onProgress: (Float) -> Unit = {}): Long = run {
        engine.compressFile(input.path, output.path, codec, level.toUByte(), it, listener(onProgress)).toLong()
    }

    suspend fun decompress(input: File, output: File, codec: Codec, maxBytes: Long, onProgress: (Float) -> Unit = {}): Long = run {
        engine.decompressFile(input.path, output.path, codec, maxBytes.toULong(), it, listener(onProgress)).toLong()
    }

    suspend fun encryptFile(key: ByteArray, input: File, output: File, onProgress: (Float) -> Unit = {}): Long = run {
        engine.encryptFile(key, input.path, output.path, it, listener(onProgress)).toLong()
    }

    suspend fun decryptFile(key: ByteArray, input: File, output: File, onProgress: (Float) -> Unit = {}): Long = run {
        engine.decryptFile(key, input.path, output.path, it, listener(onProgress)).toLong()
    }

    companion object {
        fun listener(onProgress: (Float) -> Unit): ProgressListener = object : ProgressListener {
            override fun onProgress(done: ULong, total: ULong) {
                if (total > 0uL) onProgress((done.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f))
            }
        }
    }
}
