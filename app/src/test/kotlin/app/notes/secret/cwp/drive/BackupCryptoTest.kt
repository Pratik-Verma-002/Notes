package app.notes.secret.cwp.drive

import app.notes.secret.cwp.drive.crypto.BackupCrypto
import app.notes.secret.cwp.drive.crypto.BackupDecryptionException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCryptoTest {
    private val pass = "correct horse battery staple".toCharArray()
    private val plain = "secret note body".toByteArray()
    private val fastIter = 100_000

    @Test fun roundTrip() {
        val blob = BackupCrypto.encrypt(plain, pass, fastIter)
        assertTrue(BackupCrypto.looksLikeBackup(blob))
        assertArrayEquals(plain, BackupCrypto.decrypt(blob, pass))
    }

    @Test fun plaintextIsNotVisibleInOutput() {
        val blob = BackupCrypto.encrypt(plain, pass, fastIter)
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("secret note body"))
    }

    @Test fun eachEncryptionUsesFreshSaltAndIv() {
        val a = BackupCrypto.encrypt(plain, pass, fastIter)
        val b = BackupCrypto.encrypt(plain, pass, fastIter)
        assertFalse(a.contentEquals(b))
    }

    @Test fun wrongPassphraseFailsSafely() = expectFailure { BackupCrypto.decrypt(BackupCrypto.encrypt(plain, pass, fastIter), "nope".toCharArray()) }

    @Test fun tamperedCiphertextFails() {
        val blob = BackupCrypto.encrypt(plain, pass, fastIter)
        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 1).toByte()
        expectFailure { BackupCrypto.decrypt(blob, pass) }
    }

    @Test fun tamperedHeaderFails() {
        val blob = BackupCrypto.encrypt(plain, pass, fastIter)
        blob[10] = (blob[10].toInt() xor 1).toByte() // salt byte; also covered by AAD
        expectFailure { BackupCrypto.decrypt(blob, pass) }
    }

    @Test fun rejectsForeignAndTruncatedInput() {
        expectFailure { BackupCrypto.decrypt(ByteArray(10), pass) }
        expectFailure { BackupCrypto.decrypt(ByteArray(100), pass) }
    }

    @Test fun rejectsUnsupportedVersion() {
        val blob = BackupCrypto.encrypt(plain, pass, fastIter)
        blob[4] = 99
        expectFailure { BackupCrypto.decrypt(blob, pass) }
    }

    private fun expectFailure(block: () -> Unit) {
        try { block(); fail("expected BackupDecryptionException") } catch (_: BackupDecryptionException) { }
    }
}
