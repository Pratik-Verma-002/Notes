package app.notes.secret.cwp.privatespace

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory authentication state for the Private Space (never persisted).
 * Fingerprint first -> passcode -> unlocked. Locked again on background, timeout, or when returning to Notes.
 */
class PrivateSpaceSession {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    @Volatile private var biometricPassed = false
    @Volatile private var lastTouch = SystemClock.elapsedRealtime()

    /** Called by the fingerprint screen after the system confirmed the user's fingerprint. */
    fun markBiometricPassed() { biometricPassed = true }
    fun hasBiometric(): Boolean = biometricPassed

    fun unlock() {
        biometricPassed = false
        touch()
        _unlocked.value = true
    }

    /** Clears everything: used on background, timeout, exit to Notes, logout. */
    fun lock() {
        biometricPassed = false
        _unlocked.value = false
    }

    fun touch() { lastTouch = SystemClock.elapsedRealtime() }
    fun idleMs(): Long = SystemClock.elapsedRealtime() - lastTouch
}
