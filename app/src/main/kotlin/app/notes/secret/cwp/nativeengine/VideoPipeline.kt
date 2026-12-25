package app.notes.secret.cwp.nativeengine

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import app.notes.secret.cwp.nativeengine.bindings.Engine
import app.notes.secret.cwp.nativeengine.bindings.FrameOp
import app.notes.secret.cwp.nativeengine.bindings.YuvFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.CoroutineContext

/**
 * Video work: Android's hardware decoder and encoder (MediaExtractor / MediaCodec / MediaMuxer) move the video,
 * and the Rust engine does the pixel work on each frame. One frame is in memory at a time.
 */
class VideoPipeline(private val engine: Engine) {

    private class Track(val extractor: MediaExtractor, val index: Int, val format: MediaFormat)

    private fun openTrack(file: File, prefix: String): Track? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true) {
                    extractor.selectTrack(i)
                    return Track(extractor, i, format)
                }
            }
        } catch (e: Exception) {
            extractor.release()
            throw IOException("Unreadable video", e)
        }
        extractor.release()
        return null
    }

    private fun MediaFormat.intOr(key: String, fallback: Int) = if (containsKey(key)) getInteger(key) else fallback

    private fun decoderFor(format: MediaFormat): MediaCodec {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Unknown video type")
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        return MediaCodec.createDecoderByType(mime).apply { configure(format, null, null, 0); start() }
    }

    private fun plane(image: Image, index: Int): ByteArray {
        val buffer = image.planes[index].buffer.duplicate()
        return ByteArray(buffer.remaining()).also { buffer.get(it) }
    }

    /** Copies the visible part of a decoded frame (honouring the crop rectangle) into the engine's frame type. */
    private fun toFrame(image: Image): YuvFrame {
        val crop = image.cropRect
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        val yBytes = plane(image, 0).from(crop.top * y.rowStride + crop.left * y.pixelStride)
        val uvOffset = (crop.top / 2) * u.rowStride + (crop.left / 2) * u.pixelStride
        return YuvFrame(
            width = crop.width().toUInt(), height = crop.height().toUInt(),
            y = yBytes, u = plane(image, 1).from(uvOffset), v = plane(image, 2).from((crop.top / 2) * v.rowStride + (crop.left / 2) * v.pixelStride),
            yRowStride = y.rowStride.toUInt(), uvRowStride = u.rowStride.toUInt(), uvPixelStride = u.pixelStride.toUInt(),
        )
    }

    private fun ByteArray.from(offset: Int): ByteArray = if (offset <= 0) this else copyOfRange(offset.coerceAtMost(size), size)

    /**
     * Decodes the track and hands each frame to [onFrame] until it returns false or the stream ends.
     * Gives up if the hardware decoder stops making progress for ten seconds.
     */
    private fun decode(track: Track, job: CoroutineContext, onFrame: (Image, Long) -> Boolean) {
        val codec = decoderFor(track.format)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var lastProgress = System.nanoTime()
        try {
            while (true) {
                job.ensureActive()
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buffer = codec.getInputBuffer(i) ?: throw IOException("No decoder buffer")
                        val size = track.extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, track.extractor.sampleTime, 0)
                            track.extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    lastProgress = System.nanoTime()
                    var more = true
                    if (info.size > 0) codec.getOutputImage(o)?.use { more = onFrame(it, info.presentationTimeUs) }
                    codec.releaseOutputBuffer(o, false)
                    if (!more || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (System.nanoTime() - lastProgress > STALL_NANOS) {
                    throw IOException("The video decoder stopped responding")
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    /** A JPEG of a good frame near the start: the sharpest of a few that are not black. */
    suspend fun thumbnail(file: File, maxSide: Int): ByteArray = withContext(Dispatchers.Default) {
        val track = openTrack(file, "video/") ?: throw IOException("No video track")
        try {
            val rotation = track.format.intOr("rotation-degrees", 0)
            var best: YuvFrame? = null
            var bestScore = -1f
            var seen = 0
            decode(track, coroutineContext) { image, _ ->
                // Every 6th frame of the first second or two is enough to skip fades from black.
                if (seen % 6 == 0) {
                    val frame = toFrame(image)
                    val stats = engine.videoAnalyzeFrame(frame)
                    val score = if (stats.isBlack) 0f else 1f + stats.sharpness
                    if (score > bestScore) {
                        best = frame
                        bestScore = score
                    }
                }
                ++seen < 48
            }
            val chosen = best ?: throw IOException("No frame could be decoded")
            engine.videoFrameToJpeg(chosen, (rotation / 90).toUByte(), maxSide.toUInt(), 82u)
        } finally {
            track.extractor.release()
        }
    }

    /**
     * Re-encodes to H.264 with the longer side at most [maxSide]; the audio track is copied unchanged.
     * Throws if this phone's codecs can't do it, so the caller can send the original instead.
     */
    suspend fun transcode(input: File, output: File, maxSide: Int, bitRate: Int, onProgress: (Float) -> Unit = {}) =
        withContext(Dispatchers.Default) {
            val video = openTrack(input, "video/") ?: throw IOException("No video track")
            var audio: Track? = null
            var encoder: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var finished = false
            try {
                audio = openTrack(input, "audio/")
                if (audio != null && audio.format.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC) {
                    throw IOException("This audio format can't be copied into an MP4")
                }
                val duration = if (video.format.containsKey(MediaFormat.KEY_DURATION)) video.format.getLong(MediaFormat.KEY_DURATION) else 0L
                val frameRate = video.format.intOr(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(10, 60)
                val out = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
                out.setOrientationHint(video.format.intOr("rotation-degrees", 0))
                var videoOut = -1
                var audioOut = -1
                val info = MediaCodec.BufferInfo()

                fun drain(endOfStream: Boolean) {
                    val enc = encoder ?: return
                    var lastProgress = System.nanoTime()
                    while (true) {
                        val o = enc.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
                        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            videoOut = out.addTrack(enc.outputFormat)
                            audio?.let { audioOut = out.addTrack(it.format) }
                            out.start()
                        } else if (o >= 0) {
                            lastProgress = System.nanoTime()
                            val buffer = enc.getOutputBuffer(o) ?: throw IOException("No encoder buffer")
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && videoOut >= 0) {
                                out.writeSampleData(videoOut, buffer, info)
                            }
                            enc.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        } else if (!endOfStream) {
                            return
                        } else if (System.nanoTime() - lastProgress > STALL_NANOS) {
                            throw IOException("The video encoder stopped responding")
                        }
                    }
                }

                fun inputBuffer(enc: MediaCodec): Int {
                    val start = System.nanoTime()
                    while (true) {
                        val i = enc.dequeueInputBuffer(10_000)
                        if (i >= 0) return i
                        drain(false)
                        if (System.nanoTime() - start > STALL_NANOS) throw IOException("The video encoder stopped responding")
                    }
                }

                var lastPts = 0L
                decode(video, coroutineContext) { image, pts ->
                    val frame = engine.videoProcessFrame(toFrame(image), listOf(FrameOp.ScaleDown(maxSide.toUInt())))
                    val enc = encoder ?: startEncoder(frame.width.toInt(), frame.height.toInt(), bitRate, frameRate).also { encoder = it }
                    val i = inputBuffer(enc)
                    val target = enc.getInputImage(i) ?: throw IOException("This encoder has no flexible input")
                    fill(target, frame)
                    lastPts = pts
                    enc.queueInputBuffer(i, 0, frame.width.toInt() * frame.height.toInt() * 3 / 2, pts, 0)
                    drain(false)
                    if (duration > 0) onProgress((pts.toFloat() / duration).coerceIn(0f, 1f))
                    true
                }
                val enc = encoder ?: throw IOException("No frames in the video")
                enc.queueInputBuffer(inputBuffer(enc), 0, 0, lastPts + 1, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(true)
                audio?.let { copyAudio(it, out, audioOut) }
                out.stop()
                finished = true
                onProgress(1f)
            } finally {
                encoder?.let { runCatching { it.stop() }; it.release() }
                muxer?.let { runCatching { it.release() } }
                video.extractor.release()
                audio?.extractor?.release()
                if (!finished) output.delete()
            }
        }

    private fun startEncoder(width: Int, height: Int, bitRate: Int, frameRate: Int): MediaCodec {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw IOException("This phone can't encode that video size", e)
        }
        return codec
    }

    private fun fill(image: Image, frame: YuvFrame) {
        val w = frame.width.toInt()
        val h = frame.height.toInt()
        write(image.planes[0], frame.y, w, h)
        write(image.planes[1], frame.u, (w + 1) / 2, (h + 1) / 2)
        write(image.planes[2], frame.v, (w + 1) / 2, (h + 1) / 2)
    }

    private fun write(plane: Image.Plane, source: ByteArray, width: Int, height: Int) {
        val buffer = plane.buffer
        for (row in 0 until height) {
            val start = row * plane.rowStride
            if (plane.pixelStride == 1) {
                buffer.position(start)
                buffer.put(source, row * width, width)
            } else {
                for (col in 0 until width) buffer.put(start + col * plane.pixelStride, source[row * width + col])
            }
        }
    }

    private fun copyAudio(track: Track, muxer: MediaMuxer, outIndex: Int) {
        if (outIndex < 0) return
        val buffer = ByteBuffer.allocate(track.format.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024).coerceAtLeast(64 * 1024))
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = track.extractor.readSampleData(buffer, 0)
            if (size < 0) return
            val key = if (track.extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, size, track.extractor.sampleTime, key)
            muxer.writeSampleData(outIndex, buffer, info)
            track.extractor.advance()
        }
    }

    private companion object {
        const val STALL_NANOS = 10_000_000_000L
    }
}
