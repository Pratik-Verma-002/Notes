package app.notes.secret.cwp.drive.backup

import app.notes.secret.cwp.drive.api.DriveRepository
import app.notes.secret.cwp.drive.api.RemoteBackup
import app.notes.secret.cwp.drive.crypto.BackupCrypto

/** Backup content comes from the app's Room data, e.g. "notes.json", "folders.json", "attachments/<id>". */
fun interface BackupSource { suspend fun collect(): BackupPayload }

data class BackupPayload(val manifest: BackupManifest, val files: Map<String, ByteArray>)

/** What the restore dialog needs before the user confirms. */
data class RestorePreview(val manifest: BackupManifest, val sizeBytes: Int)

/**
 * Encrypts locally, then uploads. The passphrase never leaves this process. The caller must build [BackupSource]
 * from non-private data only (Private Space and Private Chat are excluded by default).
 */
class DriveBackupManager(private val repo: DriveRepository) {

    suspend fun backupNow(source: BackupSource, passphrase: CharArray, name: String = defaultName()): RemoteBackup {
        val payload = source.collect()
        val zip = BackupArchive.write(payload.manifest, payload.files)
        val encrypted = BackupCrypto.encrypt(zip, passphrase)
        return repo.uploadBackup(name, encrypted, payload.manifest.createdAtEpochMs, BackupCrypto.FORMAT_VERSION)
    }

    suspend fun history(): List<RemoteBackup> = repo.listBackups()

    /** Download, decrypt, and verify without touching local data. Show this in the confirmation dialog. */
    suspend fun preview(fileId: String, passphrase: CharArray): Pair<RestorePreview, Map<String, ByteArray>> {
        val blob = repo.downloadBackup(fileId)
        val (manifest, files) = BackupArchive.read(BackupCrypto.decrypt(blob, passphrase))
        return RestorePreview(manifest, blob.size) to files
    }

    suspend fun delete(fileId: String) = repo.deleteBackup(fileId)

    private fun defaultName() = "notes-backup-${System.currentTimeMillis()}.nabk"
}
