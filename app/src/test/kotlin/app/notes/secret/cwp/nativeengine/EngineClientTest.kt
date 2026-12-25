package app.notes.secret.cwp.nativeengine

import app.notes.secret.cwp.nativeengine.bindings.Codec
import app.notes.secret.cwp.nativeengine.bindings.Engine
import app.notes.secret.cwp.nativeengine.bindings.EngineException
import app.notes.secret.cwp.nativeengine.bindings.YuvFrame
import app.notes.secret.cwp.nativeengine.bindings.defaultConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Kotlin -> Rust through the generated UniFFI bindings (desktop build of the same library). */
class EngineClientTest {
    @get:Rule val tmp = TemporaryFolder()

    private var engine: Engine? = null

    private fun client(): EngineClient {
        val e = Engine(defaultConfig(tmp.newFolder().path, true))
        engine = e
        return EngineClient(e)
    }

    @After fun close() {
        engine?.close()
    }

    private fun data(size: Int): File = tmp.newFile().apply { writeBytes(ByteArray(size) { (it % 251).toByte() }) }

    @Test fun hashesMatchKnownValues() = runBlocking {
        val c = client()
        val abc = tmp.newFile().apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", c.sha256(abc))
        assertEquals(c.engine.blake3Bytes("abc".toByteArray()), c.blake3(abc))
    }

    @Test fun encryptionRoundTripReportsProgress() = runBlocking {
        val c = client()
        val plain = data(1_000_000)
        val sealed = File(tmp.root, "sealed")
        val opened = File(tmp.root, "opened")
        val key = c.engine.generateKey()
        var progress = 0f
        c.encryptFile(key, plain, sealed) { progress = it }
        c.decryptFile(key, sealed, opened)
        assertEquals(1f, progress)
        assertArrayEquals(plain.readBytes(), opened.readBytes())
    }

    @Test fun errorsArriveAsTypedExceptions() = runBlocking {
        val c = client()
        val sealed = File(tmp.root, "sealed2")
        c.encryptFile(c.engine.generateKey(), data(100), sealed)
        val failure = runCatching { c.decryptFile(c.engine.generateKey(), sealed, File(tmp.root, "never")) }.exceptionOrNull()
        assertTrue(failure is EngineException.Crypto)
        assertFalse(File(tmp.root, "never").exists())
    }

    @Test fun cancellingTheCoroutineStopsNativeWork() = runBlocking {
        val c = client()
        val input = data(30_000_000)
        val output = File(tmp.root, "out.br")
        var failure: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                c.compress(input, output, Codec.BROTLI, 11)
            } catch (e: Throwable) {
                failure = e
                throw e
            }
        }
        delay(200)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue(failure is kotlinx.coroutines.CancellationException)
        assertFalse(output.exists())
    }

    @Test fun videoFrameBecomesJpeg() {
        val c = client()
        val frame = YuvFrame(64u, 48u, ByteArray(64 * 48) { 120 }, ByteArray(32 * 24) { -128 }, ByteArray(32 * 24) { -128 }, 64u, 32u, 1u)
        val jpeg = c.engine.videoFrameToJpeg(frame, 0u, 64u, 80u)
        assertEquals(0xFF.toByte(), jpeg[0])
        assertEquals(0xD8.toByte(), jpeg[1])
    }
}
