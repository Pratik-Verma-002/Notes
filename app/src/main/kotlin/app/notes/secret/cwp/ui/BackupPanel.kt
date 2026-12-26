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
import app.notes.secret.cwp.drive.DriveException
import app.notes.secret.cwp.drive.api.RemoteBackup
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.drive.backup.BackupFormatException
import app.notes.secret.cwp.drive.backup.BackupRunner
import app.notes.secret.cwp.drive.crypto.BackupDecryptionException
import app.notes.secret.cwp.notes.NotesViewModel
import kotlinx.coroutines.launch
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

/** All parts of one backup share a creation time. */
private fun partNumber(b: RemoteBackup) = Regex("-p(\\d+)\\.nabk$").find(b.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

/** Back up now, list backups, restore or delete them. */
@Composable
fun BackupPanel(auth: DriveAuthManager, vm: NotesViewModel, account: Account) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kit = rememberBackupKit(auth, vm, account)
    val running by BackupRunner.status.collectAsState()

    var backups by remember { mutableStateOf<List<List<RemoteBackup>>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }       // non-null while restoring or deleting
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var askBackup by remember { mutableStateOf(false) }
    var askRestore by remember { mutableStateOf<List<RemoteBackup>?>(null) }
    var confirmDelete by remember { mutableStateOf<List<RemoteBackup>?>(null) }

    fun loadList() {
        scope.launch {
            try {
                backups = kit.manager.history().groupBy { it.createdAtEpochMs }.toSortedMap(reverseOrder())
                    .values.map { parts -> parts.sortedBy { partNumber(it) } }
            } catch (e: Exception) {
                backups = backups ?: emptyList(); message = friendly(e); failed = true
            }
        }
    }
    LaunchedEffect(running.running) { loadList() }

    SectionCard {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Backup", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Saves notes, chats, photos, videos, audio and files to your Google Drive, encrypted with your own passphrase. Text goes first; large media follows in the background.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val work = status ?: running.text.takeIf { running.running }
            if (work != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Text(work, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            (message ?: running.message)?.let {
                Text(it, fontSize = 13.sp, color = if (failed || running.failed) MaterialTheme.colorScheme.error else SuccessGreen)
            }
            Button(
                onClick = { askBackup = true }, enabled = status == null,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text(if (running.running) "View backup" else "Back up now", fontWeight = FontWeight.Bold) }
        }
    }

    SectionCard {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your backups", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
            val list = backups
            when {
                list == null -> Text("Loading\u2026", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> Text("No backups yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> list.forEach { set ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(whenText(set.first().createdAtEpochMs), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(sizeText(set.sumOf { it.sizeBytes ?: 0L }), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { askRestore = set }, enabled = status == null && !running.running) { Text("Restore") }
                        TextButton(onClick = { confirmDelete = set }, enabled = status == null && !running.running) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    if (askBackup) BackupPrompt(auth, vm, account, onDismiss = { askBackup = false })

    askRestore?.let { set ->
        PassphraseDialog(
            title = "Restore backup",
            confirmLabel = "Restore", onDismiss = { askRestore = null },
        ) { pass ->
            askRestore = null
            scope.launch {
                failed = false; message = null
                var notes = 0; var chats = 0; var messages = 0; var files = 0
                try {
                    // One part at a time, so even a large backup fits in memory.
                    for ((i, part) in set.withIndex()) {
                        status = "Restoring part ${i + 1} of ${set.size}\u2026"
                        val (_, content) = kit.manager.preview(part.fileId, pass)
                        val r = kit.service.restore(content)
                        notes += r.notes; chats += r.chats; messages += r.messages; files += r.attachments + r.media
                    }
                    message = "Restored $notes notes, $chats chats ($messages messages) and $files files. Notes that were already newer on this phone were kept."
                    Toast.makeText(context, "Restore complete", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    failed = true; message = friendly(e)
                } catch (e: OutOfMemoryError) {
                    failed = true; message = friendly(e)
                } finally {
                    status = null
                    pass.fill('0')
                }
            }
        }
    }

    confirmDelete?.let { set ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete this backup?", fontWeight = FontWeight.Bold) },
            text = { Text("The backup from ${whenText(set.first().createdAtEpochMs)} will be removed from your Google Drive.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        try { set.forEach { kit.manager.delete(it.fileId) }; loadList() } catch (e: Exception) { failed = true; message = friendly(e) }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PassphraseDialog(
    title: String, confirmLabel: String,
    onDismiss: () -> Unit, onConfirm: (CharArray) -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Enter the passphrase you used for this backup.", fontSize = 13.sp)
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, singleLine = true, label = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = { TextButton(enabled = pass.length >= 8, onClick = { onConfirm(pass.toCharArray()) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
