package app.notes.secret.cwp.drive.util

import app.notes.secret.cwp.drive.DriveException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.random.Random

data class RetryPolicy(
    val maxAttempts: Int = 5,
    val baseDelayMs: Long = 1_000,
    val maxDelayMs: Long = 32_000,
)

/** Exponential backoff with jitter. [sleep] is injectable for tests. */
suspend fun <T> withRetry(
    policy: RetryPolicy = RetryPolicy(),
    sleep: suspend (Long) -> Unit = { delay(it) },
    random: Random = Random.Default,
    block: suspend (attempt: Int) -> T,
): T {
    var attempt = 0
    while (true) {
        try {
            return block(attempt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveException) {
            attempt++
            if (!e.isRecoverable || attempt >= policy.maxAttempts) throw e
            val exp = (policy.baseDelayMs shl (attempt - 1)).coerceAtMost(policy.maxDelayMs)
            val wait = (e as? DriveException.RateLimited)?.retryAfterMs ?: random.nextLong(exp / 2, exp + 1)
            sleep(wait)
        }
    }
}
