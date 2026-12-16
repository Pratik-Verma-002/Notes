package app.notes.secret.cwp.splash

/** Pure timing / memory arithmetic for the frame player. No Android classes, so it is unit-tested on the JVM. */
object FrameMath {
    /** Which frame should be on screen after [elapsedNanos] of playback. Returns [frameCount] when playback is over. */
    fun frameIndexAt(elapsedNanos: Long, fps: Float, frameCount: Int): Int {
        if (elapsedNanos <= 0L || frameCount <= 0) return 0
        val idx = (elapsedNanos / 1_000_000_000.0 * fps).toLong()
        return if (idx >= frameCount) frameCount else idx.toInt()
    }

    /** The largest power-of-two inSampleSize that still keeps the decoded image at least the target size. */
    fun sampleSizeFor(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Int {
        if (srcW <= 0 || srcH <= 0 || targetW <= 0 || targetH <= 0) return 1
        var sample = 1
        while (srcW / (sample * 2) >= targetW && srcH / (sample * 2) >= targetH) sample *= 2
        return sample
    }

    /** Size of the picture scaled to fit (never stretched) inside the box. */
    fun fitSize(srcW: Int, srcH: Int, boxW: Int, boxH: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0 || boxW <= 0 || boxH <= 0) return 0 to 0
        val scale = minOf(boxW.toFloat() / srcW, boxH.toFloat() / srcH)
        return (srcW * scale).toInt().coerceAtLeast(1) to (srcH * scale).toInt().coerceAtLeast(1)
    }

    class DecodePlan(val sampleSize: Int, val bytesPerPixel: Int, val lookahead: Int)

    /**
     * Chooses how frames are decoded so the whole working set stays inside a fraction of the app heap.
     * Order of preference: full quality (ARGB_8888) -> RGB_565 (half the memory) -> smaller bitmaps.
     */
    fun plan(srcW: Int, srcH: Int, targetW: Int, targetH: Int, maxHeapBytes: Long, lowRam: Boolean): DecodePlan {
        val budget = minOf(maxHeapBytes / 4, 96L * 1024 * 1024)
        val perFrameCap = budget / 8
        var sample = sampleSizeFor(srcW, srcH, targetW, targetH)
        var bpp = if (lowRam) 2 else 4
        fun bytes() = (srcW / sample).toLong().coerceAtLeast(1) * (srcH / sample).coerceAtLeast(1) * bpp
        if (bytes() > perFrameCap && bpp == 4) bpp = 2
        while (bytes() > perFrameCap && sample < 16) sample *= 2
        val lookahead = ((budget / bytes()).toInt() - 4).coerceIn(2, 8)
        return DecodePlan(sample, bpp, lookahead)
    }
}
