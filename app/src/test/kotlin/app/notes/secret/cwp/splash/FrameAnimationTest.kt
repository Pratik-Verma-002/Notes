package app.notes.secret.cwp.splash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameAnimationTest {
    private fun json(n: Int, fps: String = "\"fps\": 40,", extra: String = "") =
        """{ $fps "width":1080,"height":1920,"totalFrames":$n $extra, "frames":[""" +
            (0 until n).joinToString(",") { """{"index":$it,"timestamp":${it * 0.025},"file":"frames/frame_${"%05d".format(it)}.jpg"}""" } + "]}"

    @Test fun validAnimation() {
        val r = FrameAnimationParser.parse(json(5)) { true } as SpecResult.Valid
        assertEquals(5, r.spec.frameCount); assertEquals(40f, r.spec.fps, 0f); assertTrue(r.warnings.isEmpty())
        assertEquals(0.125f, r.spec.durationSeconds, 1e-6f)
    }

    @Test fun defaultsFpsTo40() {
        val r = FrameAnimationParser.parse(json(3, fps = "")) { true } as SpecResult.Valid
        assertEquals(40f, r.spec.fps, 0f)
        val bad = FrameAnimationParser.parse(json(3, fps = "\"fps\": -5,")) { true } as SpecResult.Valid
        assertEquals(40f, bad.spec.fps, 0f); assertTrue(bad.warnings.isNotEmpty())
    }

    @Test fun invalidJsonAndShapes() {
        assertTrue(FrameAnimationParser.parse("not json") { true } is SpecResult.Invalid)
        assertTrue(FrameAnimationParser.parse("{}") { true } is SpecResult.Invalid)
        assertTrue(FrameAnimationParser.parse("""{"frames":[]}""") { true } is SpecResult.Invalid)
        assertTrue(FrameAnimationParser.parse("""{"frames":[{"index":0}]}""") { true } is SpecResult.Invalid)
    }

    @Test fun missingFramesAreHeldNotFatal() {
        val r = FrameAnimationParser.parse(json(4)) { !it.endsWith("00002.jpg") } as SpecResult.Valid
        assertNull(r.spec.framePaths[2]); assertEquals(4, r.spec.frameCount); assertTrue(r.warnings.any { "missing" in it })
    }

    @Test fun allFramesMissingIsInvalid() {
        assertTrue(FrameAnimationParser.parse(json(3)) { false } is SpecResult.Invalid)
    }

    @Test fun unsafePathsRejected() {
        val j = """{"frames":[{"index":0,"file":"../secret.jpg"},{"index":1,"file":"/etc/x"},{"index":2,"file":"frames/ok.jpg"}]}"""
        val r = FrameAnimationParser.parse(j) { true } as SpecResult.Valid
        assertEquals(listOf<String?>("frames/ok.jpg"), r.spec.framePaths)
    }

    @Test fun sortsByIndex() {
        val j = """{"frames":[{"index":1,"file":"frames/b.jpg"},{"index":0,"file":"frames/a.jpg"}]}"""
        val r = FrameAnimationParser.parse(j) { true } as SpecResult.Valid
        assertEquals(listOf<String?>("frames/a.jpg", "frames/b.jpg"), r.spec.framePaths)
    }

    @Test fun frameIndexFollowsClock() {
        assertEquals(0, FrameMath.frameIndexAt(0, 40f, 200))
        assertEquals(0, FrameMath.frameIndexAt(24_000_000, 40f, 200))
        assertEquals(1, FrameMath.frameIndexAt(25_000_000, 40f, 200))
        assertEquals(100, FrameMath.frameIndexAt(2_500_000_000, 40f, 200))
        assertEquals(200, FrameMath.frameIndexAt(5_000_000_000, 40f, 200)) // finished
        assertEquals(200, FrameMath.frameIndexAt(9_000_000_000, 40f, 200))
    }

    @Test fun fitKeepsAspectRatio() {
        assertEquals(1080 to 1920, FrameMath.fitSize(1080, 1920, 1080, 2400))
        assertEquals(1350 to 2400, FrameMath.fitSize(1080, 1920, 1500, 2400).let { (w, h) -> if (w in 1349..1350) 1350 to h else w to h })
        val (w, h) = FrameMath.fitSize(1080, 1920, 2000, 1000)
        assertEquals(1080f / 1920f, w.toFloat() / h, 0.01f)
    }

    @Test fun sampleSizeNeverGoesBelowTarget() {
        assertEquals(1, FrameMath.sampleSizeFor(1080, 1920, 1080, 1920))
        assertEquals(2, FrameMath.sampleSizeFor(1080, 1920, 540, 960))
        assertEquals(1, FrameMath.sampleSizeFor(1080, 1920, 700, 1200))
    }

    @Test fun planStaysInsideMemoryBudget() {
        val big = FrameMath.plan(1080, 1920, 1080, 1920, 512L shl 20, lowRam = false)
        assertEquals(4, big.bytesPerPixel); assertEquals(1, big.sampleSize); assertTrue(big.lookahead in 2..8)
        val low = FrameMath.plan(1080, 1920, 720, 1280, 128L shl 20, lowRam = true)
        assertEquals(2, low.bytesPerPixel)
        val frame = (1080L / low.sampleSize) * (1920L / low.sampleSize) * low.bytesPerPixel
        assertTrue("working set ${frame * (low.lookahead + 4)}", frame * (low.lookahead + 4) <= 128L shl 20)
    }
}
