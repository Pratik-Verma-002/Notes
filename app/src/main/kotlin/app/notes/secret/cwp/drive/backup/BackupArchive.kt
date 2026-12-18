package app.notes.secret.cwp.drive.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class ManifestEntry(val path: String, val sizeBytes: Long, val sha256: String)

/** Versioned description of a backup. Contains no secrets and no note content. */
@Serializable
data class BackupManifest(
    val formatVersion: Int = CURRENT_FORMAT,
    val appVersion: String,
    val createdAtEpochMs: Long,
    val deviceLabel: String = "",
    val noteCount: Int = 0,
    val folderCount: Int = 0,
    val attachmentCount: Int = 0,
    val chatCount: Int = 0,
    val messageCount: Int = 0,
    val audioCount: Int = 0,
    val entries: List<ManifestEntry> = emptyList(),
) {
    companion object { const val CURRENT_FORMAT = 1 }
}

class BackupFormatException(message: String) : Exception(message)

/**
 * Zip container: `manifest.json` plus payload entries. Each entry's SHA-256 is recorded in the manifest and
 * checked on read. The zip is encrypted as a whole by [app.notes.secret.cwp.drive.crypto.BackupCrypto].
 */
object BackupArchive {
    const val MANIFEST_PATH = "manifest.json"
    private const val MAX_TOTAL_BYTES = 1L shl 30     // zip-bomb guard
    private const val MAX_ENTRIES = 100_000
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun write(manifest: BackupManifest, payload: Map<String, ByteArray>): ByteArray {
        payload.keys.forEach(::requireSafePath)
        if (MANIFEST_PATH in payload) throw BackupFormatException("Reserved path: $MANIFEST_PATH")
        val full = manifest.copy(
            entries = payload.map { (p, b) -> ManifestEntry(p, b.size.toLong(), sha256(b)) }.sortedBy { it.path },
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_PATH)); zip.write(json.encodeToString(BackupManifest.serializer(), full).toByteArray()); zip.closeEntry()
            payload.toSortedMap().forEach { (p, b) -> zip.putNextEntry(ZipEntry(p)); zip.write(b); zip.closeEntry() }
        }
        return out.toByteArray()
    }

    /** Reads only the manifest (cheap preview for the restore confirmation dialog). */
    fun readManifest(zipBytes: ByteArray): BackupManifest = read(zipBytes).first

    /** Parses and fully verifies the archive. Throws [BackupFormatException] for corrupted or unsupported input. */
    fun read(zipBytes: ByteArray): Pair<BackupManifest, Map<String, ByteArray>> {
        val files = linkedMapOf<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    requireSafePath(e.name)
                    if (files.size >= MAX_ENTRIES) throw BackupFormatException("Backup has too many files.")
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    while (true) {
                        val n = zip.read(chunk); if (n < 0) break
                        total += n
                        if (total > MAX_TOTAL_BYTES) throw BackupFormatException("Backup is too large to restore safely.")
                        buf.write(chunk, 0, n)
                    }
                    files[e.name] = buf.toByteArray()
                }
            }
        } catch (e: BackupFormatException) { throw e } catch (e: Exception) { throw BackupFormatException("Backup archive is damaged.") }

        val manifestBytes = files.remove(MANIFEST_PATH) ?: throw BackupFormatException("Backup manifest is missing.")
        val manifest = try { json.decodeFromString(BackupManifest.serializer(), manifestBytes.decodeToString()) }
        catch (e: Exception) { throw BackupFormatException("Backup manifest is unreadable.") }
        if (manifest.formatVersion > BackupManifest.CURRENT_FORMAT)
            throw BackupFormatException("This backup was made by a newer app version (format ${manifest.formatVersion}). Update the app to restore it.")
        if (manifest.entries.map { it.path }.toSet() != files.keys) throw BackupFormatException("Backup contents do not match its manifest.")
        for (entry in manifest.entries) {
            val data = files.getValue(entry.path)
            if (data.size.toLong() != entry.sizeBytes || sha256(data) != entry.sha256)
                throw BackupFormatException("Integrity check failed for ${entry.path}.")
        }
        return manifest to files
    }

    private fun requireSafePath(path: String) {
        if (path.isBlank() || path.startsWith("/") || path.contains("..") || path.contains("\\"))
            throw BackupFormatException("Unsafe path in backup: $path")
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
