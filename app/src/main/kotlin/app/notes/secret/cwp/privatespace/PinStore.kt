package app.notes.secret.cwp.privatespace

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

sealed interface PinCheck {
    data object Ok : PinCheck
    data class Wrong(val failedAttempts: Int, val lockedForMs: Long) : PinCheck
    data class Locked(val remainingMs: Long) : PinCheck
    /** The stored verifier can no longer be read (for example after restoring to a new phone). The user must reset it. */
    data object NeedsReset : PinCheck
}

/**
 * Stores only a verifier of the passcode, never the passcode itself and never on a server:
 *   verifier = PBKDF2-HMAC-SHA256(pin, random salt, 600k rounds)
 *   stored   = AES-256-GCM(verifier) under a non-exportable Android Keystore key
 * so the stored blob is useless on any other device. Wrong attempts trigger growing lock-outs (never permanent).
 * Recovery is done by re-entering the account password (see PinFlowScreen), which clears this store.
 */
class PinStore(context: Context, val uid: String) {
    private val prefs = context.applicationContext.getSharedPreferences("private_space_$uid", Context.MODE_PRIVATE)
    private val alias = "private_space_key_$uid"

    fun isPinSet(): Boolean = prefs.getString(K_BLOB, null) != null

    /** Stores the verifier on this phone and returns it, so the caller can also keep a copy on the server. */
    fun setPin(pin: CharArray): PinRecord {
        val salt = PinCrypto.newSalt()
        val verifier = PinCrypto.deriveVerifier(pin, salt)
        val record = PinRecord(b64(salt), b64(verifier), PinCrypto.ITERATIONS)
        seal(salt, verifier)
        verifier.fill(0)
        return record
    }

    /** Re-installs a verifier fetched from the server (new phone, or the app was reinstalled). */
    fun restore(record: PinRecord) {
        val salt = Base64.decode(record.salt, Base64.NO_WRAP)
        val verifier = Base64.decode(record.verifier, Base64.NO_WRAP)
        seal(salt, verifier)
        verifier.fill(0)
    }

    /** The verifier currently stored on this phone, or null if there is none or it cannot be read. */
    fun record(): PinRecord? {
        return try {
            val salt = prefs.getString(K_SALT, null)
            val ivText = prefs.getString(K_IV, null)
            val blobText = prefs.getString(K_BLOB, null)
            if (salt == null || ivText == null || blobText == null) {
                null
            } else {
                val iv = Base64.decode(ivText, Base64.NO_WRAP)
                val sealed = Base64.decode(blobText, Base64.NO_WRAP)
                val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
                val stored = cipher.doFinal(sealed)
                val record = PinRecord(salt, b64(stored), PinCrypto.ITERATIONS)
                stored.fill(0)
                record
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun seal(salt: ByteArray, verifier: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.doFinal(verifier)
        prefs.edit()
            .putString(K_SALT, b64(salt)).putString(K_IV, b64(cipher.iv)).putString(K_BLOB, b64(sealed))
            .putInt(K_FAILS, 0).putLong(K_LOCK_UNTIL, 0L)
            .apply()
    }

    fun verify(pin: CharArray): PinCheck {
        val now = System.currentTimeMillis()
        // If the clock was set back, treat "now" as the latest time we have seen, so a lock-out cannot be skipped.
        val effectiveNow = maxOf(now, prefs.getLong(K_SEEN, 0L))
        val lockUntil = prefs.getLong(K_LOCK_UNTIL, 0L)
        if (effectiveNow < lockUntil) return PinCheck.Locked(lockUntil - effectiveNow)
        prefs.edit().putLong(K_SEEN, effectiveNow).apply()

        val ok = try {
            val salt = Base64.decode(prefs.getString(K_SALT, null) ?: return PinCheck.NeedsReset, Base64.NO_WRAP)
            val iv = Base64.decode(prefs.getString(K_IV, null) ?: return PinCheck.NeedsReset, Base64.NO_WRAP)
            val sealed = Base64.decode(prefs.getString(K_BLOB, null) ?: return PinCheck.NeedsReset, Base64.NO_WRAP)
            val stored = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }.doFinal(sealed)
            val derived = PinCrypto.deriveVerifier(pin, salt)
            val same = MessageDigest.isEqual(stored, derived)
            stored.fill(0); derived.fill(0)
            same
        } catch (e: Exception) {
            return PinCheck.NeedsReset
        }

        if (ok) {
            prefs.edit().putInt(K_FAILS, 0).putLong(K_LOCK_UNTIL, 0L).apply()
            return PinCheck.Ok
        }
        val fails = prefs.getInt(K_FAILS, 0) + 1
        val delay = PinPolicy.lockDelayMs(fails)
        prefs.edit().putInt(K_FAILS, fails).putLong(K_LOCK_UNTIL, if (delay > 0) effectiveNow + delay else 0L).apply()
        return PinCheck.Wrong(fails, delay)
    }

    fun lockRemainingMs(): Long {
        val effectiveNow = maxOf(System.currentTimeMillis(), prefs.getLong(K_SEEN, 0L))
        return (prefs.getLong(K_LOCK_UNTIL, 0L) - effectiveNow).coerceAtLeast(0L)
    }

    /** Forgets the passcode and its Keystore key. Chats live on the server, so nothing else is lost. */
    fun clear() {
        prefs.edit().remove(K_SALT).remove(K_IV).remove(K_BLOB).putInt(K_FAILS, 0).putLong(K_LOCK_UNTIL, 0L).apply()
        runCatching { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(alias) }
    }

    /** Auto-lock after this much inactivity inside the Private Space. */
    var timeoutMs: Long
        get() = prefs.getLong(K_TIMEOUT, DEFAULT_TIMEOUT_MS)
        set(v) { prefs.edit().putLong(K_TIMEOUT, v).apply() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
        val TIMEOUT_CHOICES = listOf(30_000L to "30 seconds", 60_000L to "1 minute", 5 * 60_000L to "5 minutes")
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val K_SALT = "salt"
        private const val K_IV = "iv"
        private const val K_BLOB = "blob"
        private const val K_FAILS = "fails"
        private const val K_LOCK_UNTIL = "lock_until"
        private const val K_SEEN = "seen"
        private const val K_TIMEOUT = "timeout_ms"
    }
}
