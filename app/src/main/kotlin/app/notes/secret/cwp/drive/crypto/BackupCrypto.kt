package app.notes.secret.cwp.drive.crypto

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Wrong passphrase or tampered/corrupted data. AES-GCM cannot tell these apart, by design. */
class BackupDecryptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Portable, passphrase-based encryption for backups (works on any device, unlike a Keystore-bound key).
 *
 * File layout:
 *   magic "NABK" | version(1) | pbkdf2Iterations(4, BE) | salt(16) | iv(12) | ciphertext+GCM tag
 * The whole header is passed as GCM associated data, so header tampering fails authentication.
 * The passphrase is never stored and the key is never uploaded. A lost passphrase means unrecoverable backups.
 * Keep this separate from the app login password and the Private Space PIN.
 */
object BackupCrypto {
    private val MAGIC = byteArrayOf('N'.code.toByte(), 'A'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
    const val FORMAT_VERSION: Int = 1
    const val DEFAULT_ITERATIONS = 600_000   // OWASP guidance for PBKDF2-HMAC-SHA256
    private const val MIN_ITERATIONS = 100_000
    private const val MAX_ITERATIONS = 5_000_000 // refuse absurd values from a hostile file
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val HEADER_LEN = 4 + 1 + 4 + SALT_LEN + IV_LEN
    private val secureRandom = SecureRandom()

    fun encrypt(plain: ByteArray, passphrase: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "iterations out of range" }
        val salt = ByteArray(SALT_LEN).also(secureRandom::nextBytes)
        val iv = ByteArray(IV_LEN).also(secureRandom::nextBytes)
        val header = ByteBuffer.allocate(HEADER_LEN)
            .put(MAGIC).put(FORMAT_VERSION.toByte()).putInt(iterations).put(salt).put(iv).array()
        val keyBytes = deriveKey(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            return header + cipher.doFinal(plain)
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(blob: ByteArray, passphrase: CharArray): ByteArray {
        if (blob.size < HEADER_LEN + TAG_BITS / 8) throw BackupDecryptionException("Backup file is too short or corrupted.")
        val buf = ByteBuffer.wrap(blob)
        val magic = ByteArray(4).also(buf::get)
        if (!magic.contentEquals(MAGIC)) throw BackupDecryptionException("This is not a Notes App backup.")
        val version = buf.get().toInt()
        if (version != FORMAT_VERSION) throw BackupDecryptionException("Unsupported backup version $version. Update the app and try again.")
        val iterations = buf.int
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupDecryptionException("Backup header is invalid.")
        val salt = ByteArray(SALT_LEN).also(buf::get)
        val iv = ByteArray(IV_LEN).also(buf::get)
        val keyBytes = deriveKey(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(blob, 0, HEADER_LEN)
            return cipher.doFinal(blob, HEADER_LEN, blob.size - HEADER_LEN)
        } catch (e: GeneralSecurityException) {
            throw BackupDecryptionException("Wrong passphrase, or the backup is damaged.", e)
        } finally {
            keyBytes.fill(0)
        }
    }

    /** True if [blob] looks like one of our backups; does not need the passphrase. */
    fun looksLikeBackup(blob: ByteArray): Boolean =
        blob.size >= HEADER_LEN && blob.copyOfRange(0, 4).contentEquals(MAGIC)

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
