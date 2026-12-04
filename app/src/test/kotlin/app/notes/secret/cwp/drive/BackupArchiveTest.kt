package app.notes.secret.cwp.drive

import app.notes.secret.cwp.drive.backup.BackupArchive
import app.notes.secret.cwp.drive.backup.BackupFormatException
import app.notes.secret.cwp.drive.backup.BackupManifest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    private val manifest = BackupManifest(appVersion = "1.0", createdAtEpochMs = 1_700_000_000_000, noteCount = 1)
    private val files = mapOf("notes.json" to "[]".toByteArray(), "attachments/a1" to byteArrayOf(1, 2, 3))

    @Test fun roundTripPreservesFilesAndRecordsChecksums() {
        val (m, f) = BackupArchive.read(BackupArchive.write(manifest, files))
        assertEquals(2, m.entries.size)
        assertEquals(files.keys, f.keys)
        assertArrayEquals(files["attachments/a1"], f["attachments/a1"])
    }

    @Test fun manifestPreviewMatches() {
        assertEquals(1, BackupArchive.readManifest(BackupArchive.write(manifest, files)).noteCount)
    }

    @Test fun rejectsReservedAndUnsafePaths() {
        expectFormatError { BackupArchive.write(manifest, mapOf("manifest.json" to ByteArray(1))) }
        expectFormatError { BackupArchive.write(manifest, mapOf("../evil" to ByteArray(1))) }
        expectFormatError { BackupArchive.write(manifest, mapOf("/abs" to ByteArray(1))) }
    }

    @Test fun detectsTamperedEntry() {
        val good = BackupArchive.read(BackupArchive.write(manifest, files)).first
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("manifest.json"))
            z.write(kotlinx.serialization.json.Json.encodeToString(BackupManifest.serializer(), good).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("notes.json")); z.write("[tampered]".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("attachments/a1")); z.write(byteArrayOf(1, 2, 3)); z.closeEntry()
        }
        expectFormatError { BackupArchive.read(out.toByteArray()) }
    }

    @Test fun rejectsNewerFormat() {
        val newer = manifest.copy(formatVersion = BackupManifest.CURRENT_FORMAT + 1)
        expectFormatError { BackupArchive.read(BackupArchive.write(newer, files)) }
    }

    @Test fun rejectsGarbage() = expectFormatError { BackupArchive.read(ByteArray(50) { 7 }) }

    private fun expectFormatError(block: () -> Unit) {
        try { block(); fail("expected BackupFormatException") } catch (_: BackupFormatException) { }
    }
}
