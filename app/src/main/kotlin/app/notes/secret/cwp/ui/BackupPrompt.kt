package app.notes.secret.cwp.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.notes.secret.cwp.auth.Account
import app.notes.secret.cwp.chat.ChatArchive
import app.notes.secret.cwp.chat.ChatMediaTransfer
import app.notes.secret.cwp.chat.ChatRepository
import app.notes.secret.cwp.drive.api.DriveApiService
import app.notes.secret.cwp.drive.api.DriveRepository
import app.notes.secret.cwp.drive.auth.AuthStep
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.drive.auth.DriveConnectionState
import app.notes.secret.cwp.drive.backup.AppBackupService
import app.notes.secret.cwp.drive.backup.BackupOptions
import app.notes.secret.cwp.drive.backup.BackupRunner
import app.notes.secret.cwp.drive.backup.DriveBackupManager
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.privatespace.PinCheck
import app.notes.secret.cwp.privatespace.PinRemote
import app.notes.secret.cwp.privatespace.PinStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Drive objects one screen needs for backup and restore. */
class BackupKit(val manager: DriveBackupManager, val service: AppBackupService)

@Composable
fun rememberBackupKit(auth: DriveAuthManager, vm: NotesViewModel, account: Account): BackupKit {
    val context = LocalContext.current.applicationContext
    return remember(account.uid) {
        val drive = DriveRepository(DriveApiService(tokenProvider = { auth.accessToken() }))
        val service = AppBackupService(
            context = context, uid = account.uid,
            notes = { vm.allNotes.value }, attachmentsDir = vm.attachmentsDirectory,
            chatRepo = ChatRepository(account.uid, ChatMediaTransfer(drive)),
            archive = ChatArchive(File(context.filesDir, "users/${account.uid}/chat_archive"), "chat_archive_key_${account.uid}"),
            mergeNotes = { vm.mergeRestoredNotes(it) },
        )
        BackupKit(DriveBackupManager(drive), service)
    }
}

/**
 * "Back up your data": choose the Google account and what to include, then start. Used when the app is opened and
 * from Cloud & Backup. [onRestore] is offered only where it leads somewhere.
 */
@Composable
fun BackupPrompt(
    auth: DriveAuthManager,
    vm: NotesViewModel,
    account: Account,
    onDismiss: () -> Unit,
    onRestore: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kit = rememberBackupKit(auth, vm, account)
    val connection by auth.state.collectAsState()
    val status by BackupRunner.status.collectAsState()
    var options by remember { mutableStateOf(BackupOptions()) }
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var passcode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lastBackup by remember { mutableStateOf<String?>(null) }
    val connected = connection is DriveConnectionState.Connected

    // Chats are private: if a Private Space passcode exists, it is needed to copy them out.
    val pinStore = remember(account.uid) { PinStore(context, account.uid) }
    var pinNeeded by remember { mutableStateOf(pinStore.isPinSet()) }
    LaunchedEffect(Unit) {
        if (!pinStore.isPinSet()) {
            val remote = try { withTimeoutOrNull(6000) { PinRemote(account.uid).fetch() } } catch (e: Exception) { null }
            if (remote != null) { pinStore.restore(remote); pinNeeded = true }
        }
    }
    LaunchedEffect(connected, status.running) {
        if (connected && !status.running) {
            lastBackup = try {
                val newest = kit.manager.history().maxByOrNull { it.createdAtEpochMs }
                newest?.let { Instant.ofEpochMilli(it.createdAtEpochMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault())) } ?: "Never"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch {
            try { auth.completeAuthorization(result.resultCode, result.data); error = null }
            catch (e: Exception) { error = e.message ?: "Couldn't connect to Google." }
            busy = false
        }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun connect(switching: Boolean) {
        busy = true
        error = null
        scope.launch {
            try {
                // Removing the grant first makes Google show the account chooser again.
                if (switching) auth.disconnect(revoke = true)
                when (val step = auth.authorize()) {
                    is AuthStep.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(step.intentSender).build())
                    is AuthStep.Done -> busy = false
                }
            } catch (e: Exception) {
                error = e.message ?: "Couldn't connect to Google."
                busy = false
            }
        }
    }

    val needsPin = pinNeeded && (options.chats || options.anyMedia)
    val ready = connected && options.anything && pass.length >= 8 && pass == again && (!needsPin || passcode.length == 6) && !status.running && !busy

    fun startBackup() {
        busy = true
        error = null
        scope.launch {
            if (needsPin) {
                val check = withContext(Dispatchers.Default) { pinStore.verify(passcode.toCharArray()) }
                if (check != PinCheck.Ok) {
                    error = "That Private Space passcode isn't right (too many wrong tries will lock it for a while)."
                    busy = false
                    return@launch
                }
            }
            if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            BackupRunner.start(context, kit.service, kit.manager, options, pass.toCharArray())
            pass = ""; again = ""; passcode = ""
            busy = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Back up your data", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
            Text("Keep your notes and chats safe in your own Google Drive, so you can bring them back after reinstalling.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Google account", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        (connection as? DriveConnectionState.Connected)?.let { it.email ?: "Connected" } ?: "Not connected",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                    )
                    lastBackup?.let { Text("Last backup: $it", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                TextButton(onClick = { connect(switching = connected) }, enabled = !busy && !status.running) { Text(if (connected) "Change" else "Connect") }
            }

            if (status.running) {
                Text(status.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                if (status.total > 0) LinearProgressIndicator(progress = { status.done.toFloat() / status.total }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("You can close this and keep using the app. The backup continues in the background.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { BackupRunner.cancel() }) { Text("Cancel backup", color = MaterialTheme.colorScheme.error) }
            } else {
                Text("Include", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Row(Modifier.fillMaxWidth()) {
                    Choice("Notes", options.notes, Modifier.weight(1f)) { options = options.copy(notes = it) }
                    Choice("Chats", options.chats, Modifier.weight(1f)) { options = options.copy(chats = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    Choice("Photos", options.photos, Modifier.weight(1f)) { options = options.copy(photos = it) }
                    Choice("Videos", options.videos, Modifier.weight(1f)) { options = options.copy(videos = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    Choice("Audio", options.audio, Modifier.weight(1f)) { options = options.copy(audio = it) }
                    Choice("Files", options.files, Modifier.weight(1f)) { options = options.copy(files = it) }
                }
                SecretField("Backup passphrase (8+ characters)", pass, KeyboardType.Password) { pass = it }
                SecretField("Repeat passphrase", again, KeyboardType.Password) { again = it }
                if (needsPin) SecretField("Private Space passcode (6 digits)", passcode, KeyboardType.NumberPassword) { if (it.length <= 6) passcode = it }
                Text("Remember the passphrase: a backup can't be opened without it.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                status.message?.let { Text(it, fontSize = 13.sp, color = if (status.failed) MaterialTheme.colorScheme.error else SuccessGreen) }
            }
            error?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error) }

            if (!status.running) {
                Button(onClick = { startBackup() }, enabled = ready, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text("Back up now", fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (onRestore != null) TextButton(onClick = onRestore) { Text("Restore a backup") } else Spacer(Modifier)
                TextButton(onClick = onDismiss) { Text(if (status.running) "Hide" else "Not now") }
            }
        }
    }
}

@Composable
private fun Choice(label: String, checked: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(10.dp)).clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SecretField(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label, fontSize = 13.sp) },
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = type),
        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
    )
}
