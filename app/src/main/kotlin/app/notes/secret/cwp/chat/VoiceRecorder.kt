package app.notes.secret.cwp.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/** Records a voice note to an AAC .m4a file in the app cache. Main thread only. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    fun elapsedMs(): Long = if (recorder == null) 0L else SystemClock.elapsedRealtime() - startedAt

    /** Current loudness 0..1 for the live waveform (0 when idle). */
    fun amplitude(): Float {
        val r = recorder ?: return 0f
        return try { Math.sqrt((r.maxAmplitude / 32767.0).coerceIn(0.0, 1.0)).toFloat() } catch (e: Exception) { 0f }
    }

    /** @return false when the microphone is unavailable (busy, no permission). */
    fun start(): Boolean {
        if (recorder != null) return true
        val out = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(64_000)
            r.setMaxFileSize(MAX_MEDIA_BYTES - 1024)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
            recorder = r; file = out; startedAt = SystemClock.elapsedRealtime()
            true
        } catch (e: Exception) {
            runCatching { r.release() }
            out.delete()
            false
        }
    }

    /** Stops and returns the recording with its length, or null if it was too short / failed. */
    fun finish(): Pair<File, Long>? {
        val r = recorder ?: return null
        val f = file
        val duration = elapsedMs()
        recorder = null; file = null
        val ok = try { r.stop(); true } catch (e: RuntimeException) { false } // stop() throws if nothing was recorded
        runCatching { r.release() }
        if (!ok || f == null || duration < 600) { f?.delete(); return null }
        return f to duration
    }

    fun cancel() {
        val r = recorder ?: return
        val f = file
        recorder = null; file = null
        runCatching { r.stop() }
        runCatching { r.release() }
        f?.delete()
    }
}
