package app.notes.secret.cwp.privatespace

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Pure rules for the Private Space passcode (unit-tested, no Android dependencies). */
object PinPolicy {
    const val LENGTH = 6

    /** Rejects the most guessable passcodes: one repeated digit, straight runs and a few classics. */
    fun isWeak(pin: String): Boolean {
        if (pin.length != LENGTH || pin.any { !it.isDigit() }) return true
        if (pin.all { it == pin[0] }) return true
        val digits = pin.map { it - '0' }
        val steps = digits.zipWithNext { a, b -> b - a }
        if (steps.all { it == 1 } || steps.all { it == -1 }) return true
        if (pin.substring(0, 3) == pin.substring(3)) return true            // 123123
        if (pin.substring(0, 2).repeat(3) == pin) return true               // 121212
        return pin in setOf("101010", "112233", "131313", "159753", "112358")
    }

    /** How long the keypad stays locked after [failedAttempts] wrong passcodes in a row. Never permanent. */
    fun lockDelayMs(failedAttempts: Int): Long = when {
        failedAttempts < 3 -> 0L
        failedAttempts == 3 -> 30_000L
        failedAttempts == 4 -> 60_000L
        failedAttempts == 5 -> 5 * 60_000L
        failedAttempts == 6 -> 15 * 60_000L
        else -> 60 * 60_000L
    }
}

/** PBKDF2-HMAC-SHA256 key derivation for the passcode verifier. */
object PinCrypto {
    const val ITERATIONS = 600_000
    const val SALT_BYTES = 16

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

    fun deriveVerifier(pin: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
