package app.notes.secret.cwp.drive

import app.notes.secret.cwp.drive.util.RetryPolicy
import app.notes.secret.cwp.drive.util.withRetry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class RetryTest {
    private val net get() = DriveException.Network(IOException("x"))

    @Test fun retriesRecoverableThenSucceeds() = runBlocking {
        var calls = 0
        val waits = mutableListOf<Long>()
        val result = withRetry(RetryPolicy(5, 1000, 32000), sleep = { waits += it }) { if (++calls < 3) throw net else "ok" }
        assertEquals("ok", result); assertEquals(3, calls); assertEquals(2, waits.size)
        assertTrue(waits[0] in 500..1000); assertTrue(waits[1] in 1000..2000) // exponential with jitter
    }

    @Test fun doesNotRetryAuthOrQuotaErrors() = runBlocking {
        for (e in listOf(DriveException.AuthExpired(), DriveException.QuotaExceeded(), DriveException.NotFound())) {
            var calls = 0
            try { withRetry(sleep = {}) { calls++; throw e }; fail() } catch (_: DriveException) { }
            assertEquals(1, calls)
        }
    }

    @Test fun givesUpAfterMaxAttempts() = runBlocking {
        var calls = 0
        try { withRetry(RetryPolicy(maxAttempts = 3), sleep = {}) { calls++; throw net }; fail() } catch (_: DriveException.Network) { }
        assertEquals(3, calls)
    }

    @Test fun honorsRetryAfter() = runBlocking {
        var waited = 0L; var calls = 0
        withRetry(sleep = { waited = it }) { if (++calls == 1) throw DriveException.RateLimited(7_000) else Unit }
        assertEquals(7_000, waited)
    }

    @Test fun serverErrorsAreRecoverableClientErrorsAreNot() {
        assertTrue(DriveException.Api(503, "").isRecoverable)
        assertTrue(!DriveException.Api(400, "").isRecoverable)
    }
}
