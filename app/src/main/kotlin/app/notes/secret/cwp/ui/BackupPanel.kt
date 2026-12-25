package app.notes.secret.cwp.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.auth.Account
import app.notes.secret.cwp.chat.ChatArchive
import app.notes.secret.cwp.chat.ChatRepository
import app.notes.secret.cwp.drive.DriveException
import app.notes.secret.cwp.drive.api.DriveApiService
import app.notes.secret.cwp.drive.api.DriveRepository
import app.notes.secret.cwp.drive.api.RemoteBackup
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.drive.backup.AppBackupService
import app.notes.secret.cwp.drive.backup.BackupFormatException
import app.notes.secret.cwp.drive.backup.DriveBackupManager
import app.notes.secret.cwp.drive.backup.RestorePreview
import app.notes.secret.cwp.drive.crypto.BackupDecryptionException
import app.notes.secret.cwp.notes.NotesViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun friendly(e: Throwable): String = when (e) {
    is DriveException -> e.message ?: "Google Drive error."
    is BackupDecryptionException -> e.message ?: "Couldn't open the backup."
    is BackupFormatException -> e.message ?: "The backup is damaged."
    is OutOfMemoryError -> "Not enough memory to handle this backup. Close other apps and try again."
    else -> e.message?.takeIf { it.length < 140 } ?: "Something went wrong. Please try again."
}

private fun whenText(ms: Long) =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault()))

private fun sizeText(bytes: Long?): String = when {
    bytes == null -> ""
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    else -> "${(bytes / 1024).coerceAtLeast(1)} KB"
}

/** Back up now, list backups, restore or delete them. Shown once Google Drive is connected. */
@Composable
fun BackupPanel(auth: DriveAuthManager, vm: NotesViewModel, account: Account) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { DriveRepository(DriveApiService(tokenProvider = { auth.accessToken() })) }
    val manager = remember { DriveBackupManager(repo) }
    val service = remember(account.uid) {
        AppBackupService(
            context.applicationContext, account.uid, vm, ChatRepository(account.uid, app.notes.secret.cwp.chat.ChatMediaTransfer(repo)),
            ChatArchive(File(context.filesDir, "users/${account.uid}/chat_archive"), "chat_archive_key_${account.uid}"),
        )
    }

    var backups by remember { mutableStateOf<List<RemoteBackup>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }       // non-null while working
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var askBackup by remember { mutableStateOf(false) }
    var askRestore by remember { mutableStateOf<RemoteBackup?>(null) }
    var confirmRestore by remember { mutableStateOf<Triple<RemoteBackup, RestorePreview, Map<String, ByteArray>>?>(null) }
    var confirmDelete by remember { mutableStateOf<RemoteBackup?>(null) }

    fun loadList() {
        scope.launch {
            try { backups = manager.history().sortedByDescending { it.createdAtEpochMs } }
            catch (e: Exception) { backups = backups ?: emptyList(); message = friendly(e); failed = true }
        }
    }
    LaunchedEffect(Unit) { loadList() }

    SectionCard {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Backup", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Saves your notes, attachments, audio files and (optionally) your private chat history to your Google Drive, encrypted with your own passphrase.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Text(status.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            message?.let { Text(it, fontSize = 13.sp, color = if (failed) MaterialTheme.colorScheme.error else SuccessGreen) }
            Button(
                onClick = { askBackup = true }, enabled = status == null,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text("Back up now", fontWeight = FontWeight.Bold) }
        }
    }

    SectionCard {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your backups", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
            val list = backups
            when {
                list == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Loading\u2026", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                list.isEmpty() -> Text("No backups yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> list.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(whenText(b.createdAtEpochMs), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(sizeText(b.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { askRestore = b }, enabled = status == null) { Text("Restore") }
                        TextButton(onClick = { confirmDelete = b }, enabled = status == null) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    if (askBackup) {
        PassphraseDialog(
            title = "Back up to Google Drive", confirmNeeded = true, offerChats = true,
            confirmLabel = "Back up", onDismiss = { askBackup = false },
        ) { pass, includeChats ->
            askBackup = false
            scope.launch {
                failed = false; message = null; status = "Preparing\u2026"
                try {
                    val source = service.source(includeChats) { status = it }
                    status = "Collecting your data\u2026"
                    // Collecting happens inside backupNow; the progress callback keeps the status text current.
                    manager.backupNow(source, pass)
                    status = null
                    val extra = service.warnings.joinToString(" ")
                    message = "Backup complete." + if (extra.isNotBlank()) " $extra" else ""
                    loadList()
                } catch (e: Exception) {
                    status = null; failed = true; message = friendly(e)
                } catch (e: OutOfMemoryError) {
                    status = null; failed = true; message = friendly(e)
                } finally {
                    pass.fill('0')
                }
            }
        }
    }

    askRestore?.let { b ->
        PassphraseDialog(
            title = "Restore backup", confirmNeeded = false, offerChats = false,
            confirmLabel = "Check backup", onDismiss = { askRestore = null },
        ) { pass, _ ->
            askRestore = null
            scope.launch {
                failed = false; message = null; status = "Downloading and checking the backup\u2026"
                try {
                    val (preview, files) = manager.preview(b.fileId, pass)
                    confirmRestore = Triple(b, preview, files)
                    status = null
                } catch (e: Exception) {
                    status = null; failed = true; message = friendly(e)
                } catch (e: OutOfMemoryError) {
                    status = null; failed = true; message = friendly(e)
                } finally {
                    pass.fill('0')
                }
            }
        }
    }

    confirmRestore?.let { (b, preview, files) ->
        val m = preview.manifest
        AlertDialog(
            onDismissRequest = { confirmRestore = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Restore this backup?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Made on ${whenText(m.createdAtEpochMs)}${if (m.deviceLabel.isNotBlank()) " (${m.deviceLabel})" else ""}.\n\n" +
                        "\u2022 ${m.noteCount} notes, ${m.attachmentCount} attachments\n" +
                        "\u2022 ${m.chatCount} chats, ${m.messageCount} messages, ${m.audioCount} audio files\n\n" +
                        "Notes already on this phone are kept; restored notes are added, and a note is only replaced if the backup copy is newer.",
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = null
                    scope.launch {
                        failed = false; message = null; status = "Restoring\u2026"
                        try {
                            val r = service.restore(files)
                            status = null
                            message = "Restored ${r.notes} notes, ${r.attachments} new attachments, ${r.chats} chats (${r.messages} messages) and ${r.audio} audio files."
                            Toast.makeText(context, "Restore complete", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            status = null; failed = true; message = friendly(e)
                        }
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text("Cancel") } },
        )
    }

    confirmDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete this backup?", fontWeight = FontWeight.Bold) },
            text = { Text("The backup from ${whenText(b.createdAtEpochMs)} will be removed from your Google Drive.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        try { manager.delete(b.fileId); loadList() } catch (e: Exception) { failed = true; message = friendly(e) }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PassphraseDialog(
    title: String, confirmNeeded: Boolean, offerChats: Boolean, confirmLabel: String,
    onDismiss: () -> Unit, onConfirm: (CharArray, Boolean) -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var includeChats by remember { mutableStateOf(true) }
    val tooShort = pass.length < 8
    val mismatch = confirmNeeded && pass != again
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (confirmNeeded) "Choose a passphrase (at least 8 characters). You need it to restore. It can't be recovered if you forget it."
                    else "Enter the passphrase you used for this backup.",
                    fontSize = 13.sp,
                )
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, singleLine = true, label = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (confirmNeeded) {
                    OutlinedTextField(
                        value = again, onValueChange = { again = it }, singleLine = true, label = { Text("Repeat passphrase") },
                        visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp),
                        isError = again.isNotEmpty() && mismatch, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
                if (offerChats) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeChats, onCheckedChange = { includeChats = it })
                        Column {
                            Text("Include private chats", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Messages and voice/audio files", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !tooShort && !mismatch, onClick = { onConfirm(pass.toCharArray(), includeChats) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
