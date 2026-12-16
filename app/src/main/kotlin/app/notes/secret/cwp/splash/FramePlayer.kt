package app.notes.secret.cwp.splash

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Choreographer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Plays a frame animation once, in real time, at [FrameAnimationSpec.fps].
 *
 *  - Timing: a [Choreographer] callback runs on every display frame; the frame to show is computed from elapsed
 *    time, so the animation keeps its total duration even when the device cannot decode fast enough (frames are
 *    dropped and the previous picture is held instead of the clock slowing down).
 *  - Decoding: background threads decode a small window of frames ahead of the playhead. Nothing decodes on the
 *    main thread, and only that window is ever in memory (see [FrameMath.plan]).
 *  - Memory: bitmaps that were already shown are recycled into a small pool and decoded into again (inBitmap).
 *    A bitmap is only reused after it has been retired for two display frames, so the render thread can never
 *    still be reading it.
 *
 * Every public method must be called on the main thread. [Listener] callbacks also arrive on the main thread.
 */
class FramePlayer(
    private val spec: FrameAnimationSpec,
    private val loader: FrameBitmapLoader,
    private val plan: FrameMath.DecodePlan,
    private val listener: Listener,
    private val decoderThreads: Int = 1,
    private val prepareTimeoutMs: Long = PREPARE_TIMEOUT_MS,
) {
    interface Listener {
        fun onFrame(bitmap: Bitmap)
        /** The last frame has been shown. Called once. */
        fun onFinished()
        /** Playback is impossible (no frame could be decoded in time). Called at most once; the host should move on. */
        fun onError(message: String)
    }

    enum class State { Idle, Preparing, Playing, Paused, Finished, Released }

    @Volatile var state: State = State.Idle
        private set

    private val main = Handler(Looper.getMainLooper())
    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }

    // ---- shared with decoder threads (guarded by lock) -----------------------------------------------------------
    private val lock = Any()
    private val cache = HashMap<Int, Bitmap>()
    private val inFlight = HashSet<Int>()
    private val failed = HashSet<Int>()
    private val pool = ArrayDeque<Bitmap>()
    @Volatile private var currentIndex = -1
    @Volatile private var generation = 0
    @Volatile private var released = false
    private var executor: ExecutorService? = null

    // ---- main thread only ----------------------------------------------------------------------------------------
    private val retired = ArrayDeque<Bitmap>()
    private var shown: Bitmap? = null
    private var prepared = false
    private var userPaused = false
    private var baseElapsedNanos = 0L
    private var startFrameNanos = -1L
    private var lastFrameNanos = 0L

    private val tick = Choreographer.FrameCallback { onTick(it) }
    private val onTimeout = Runnable {
        if (state == State.Preparing) fail("Animation frames did not load in time")
    }

    // ---- public API ----------------------------------------------------------------------------------------------

    /** Starts (or restarts after [stop]) playback from the first frame. */
    fun start() {
        if (state != State.Idle) return
        state = State.Preparing
        generation++
        prepared = false
        executor = Executors.newFixedThreadPool(decoderThreads.coerceIn(1, 3)) { r ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
                r.run()
            }, "frame-decoder")
        }
        main.postDelayed(onTimeout, prepareTimeoutMs)
        requestWindow(0)
    }

    fun pause() {
        userPaused = true
        if (state == State.Playing) {
            baseElapsedNanos += lastFrameNanos - startFrameNanos
            startFrameNanos = -1L
            choreographer.removeFrameCallback(tick)
            state = State.Paused
        }
    }

    fun resume() {
        userPaused = false
        if (state == State.Paused && prepared) {
            state = State.Playing
            startFrameNanos = -1L
            choreographer.postFrameCallback(tick)
        }
    }

    /** Halts playback and rewinds. The player can be [start]ed again. */
    fun stop() {
        if (state == State.Released) return
        halt()
        resetPlayback()
        state = State.Idle
    }

    /** Frees every bitmap and thread. The player cannot be used again. Safe to call more than once. */
    fun release() {
        if (state == State.Released) return
        halt()
        released = true
        resetPlayback()
        state = State.Released
    }

    // ---- internals -----------------------------------------------------------------------------------------------

    private fun halt() {
        choreographer.removeFrameCallback(tick)
        main.removeCallbacks(onTimeout)
        generation++
        executor?.shutdownNow()
        executor = null
    }

    private fun resetPlayback() {
        val keep = shown // may still be drawn by the view for one more frame; left to the GC instead of recycled
        synchronized(lock) {
            cache.values.forEach { if (it !== keep) it.recycle() }
            pool.forEach { if (it !== keep) it.recycle() }
            cache.clear(); pool.clear(); inFlight.clear(); failed.clear()
        }
        retired.forEach { if (it !== keep) it.recycle() }
        retired.clear()
        if (!released) shown = null
        currentIndex = -1
        prepared = false
        userPaused = false
        baseElapsedNanos = 0L
        startFrameNanos = -1L
    }

    private fun fail(message: String) {
        halt()
        state = State.Finished
        listener.onError(message)
    }

    private fun finish() {
        halt()
        state = State.Finished
        listener.onFinished()
    }

    /** Queues decoding for the frames from [index] to [index] + lookahead that are neither cached nor on their way. */
    private fun requestWindow(index: Int, count: Int = plan.lookahead) {
        val exec = executor ?: return
        val last = minOf(spec.frameCount - 1, index + count)
        val gen = generation
        for (i in index.coerceAtLeast(0)..last) {
            val path = spec.framePaths[i] ?: continue
            val queue = synchronized(lock) {
                if (i in cache || i in inFlight || i in failed) false else inFlight.add(i)
            }
            if (!queue) continue
            try {
                exec.execute { decode(i, path, gen) }
            } catch (e: Exception) {
                synchronized(lock) { inFlight.remove(i) } // executor shut down between the check and the call
            }
        }
    }

    /** Runs on a decoder thread. */
    private fun decode(index: Int, path: String, gen: Int) {
        if (gen != generation || released) { synchronized(lock) { inFlight.remove(index) }; return }
        if (index < currentIndex) { synchronized(lock) { inFlight.remove(index) }; return } // playhead already passed it
        val reuse = synchronized(lock) { pool.removeFirstOrNull() }
        val bitmap = loader.decode(path, reuse)
        if (reuse != null && reuse !== bitmap) reuse.recycle()
        synchronized(lock) {
            inFlight.remove(index)
            when {
                gen != generation || released -> bitmap?.recycle()
                bitmap == null -> failed.add(index)
                index < currentIndex -> poolLocked(bitmap)
                else -> cache[index] = bitmap
            }
        }
        if (gen == generation && !released) main.post { onDecoded(gen) }
    }

    private fun poolLocked(b: Bitmap) {
        if (pool.size < MAX_POOL) pool.addLast(b) else b.recycle()
    }

    private fun onDecoded(gen: Int) {
        if (gen != generation || state != State.Preparing) return
        val window = minOf(PREPARE_FRAMES, spec.frameCount)
        val settled = synchronized(lock) {
            (0 until window).all { spec.framePaths[it] == null || it in cache || it in failed }
        }
        if (!settled) return
        val haveAny = synchronized(lock) { cache.isNotEmpty() }
        if (!haveAny) {
            // The first frames are unreadable. Try later frames once before giving up.
            val ahead = spec.framePaths.indices.firstOrNull { spec.framePaths[it] != null && it !in failedSnapshot() && it >= window }
            if (ahead != null) requestWindow(ahead, PREPARE_FRAMES) else fail("No frame could be decoded")
            return
        }
        main.removeCallbacks(onTimeout)
        prepared = true
        if (userPaused) { state = State.Paused; showFrame(0); return }
        state = State.Playing
        showFrame(0)
        choreographer.postFrameCallback(tick)
    }

    private fun failedSnapshot(): Set<Int> = synchronized(lock) { HashSet(failed) }

    private fun onTick(frameTimeNanos: Long) {
        if (state != State.Playing) return
        if (startFrameNanos < 0) startFrameNanos = frameTimeNanos
        lastFrameNanos = frameTimeNanos
        val elapsed = baseElapsedNanos + (frameTimeNanos - startFrameNanos)
        val index = FrameMath.frameIndexAt(elapsed, spec.fps, spec.frameCount)
        if (index >= spec.frameCount) { finish(); return }
        showFrame(index)
        requestWindow(index)
        choreographer.postFrameCallback(tick)
    }

    /**
     * Shows the newest decoded frame at or before [target] that is newer than the one on screen. When the decoder is
     * behind, nothing new is shown and the previous picture is held (the clock never waits).
     */
    private fun showFrame(target: Int) {
        val next: Bitmap
        val nextIndex: Int
        synchronized(lock) {
            nextIndex = cache.keys.filter { it <= target && it > currentIndex }.maxOrNull() ?: return
            next = cache[nextIndex] ?: return
        }
        currentIndex = nextIndex
        shown = next
        listener.onFrame(next) // the view now holds `next`; everything older can be retired
        val old = synchronized(lock) {
            val keys = cache.keys.filter { it < nextIndex }
            keys.mapNotNull { cache.remove(it) }
        }
        retired.addAll(old)
        while (retired.size > RETIRE_DELAY) {
            val b = retired.removeFirst()
            synchronized(lock) { poolLocked(b) }
        }
    }

    private companion object {
        const val PREPARE_FRAMES = 3
        const val PREPARE_TIMEOUT_MS = 2_000L
        const val MAX_POOL = 3
        /** Retired bitmaps wait this many display frames before being decoded into again (render thread may still read them). */
        const val RETIRE_DELAY = 2
    }
}
