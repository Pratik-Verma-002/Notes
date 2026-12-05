package app.notes.secret.cwp.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.drive.auth.AuthStep
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.drive.auth.DriveConnectionState
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.settings.FontSize
import app.notes.secret.cwp.settings.ThemeMode
import kotlinx.coroutines.launch

@Composable
private fun ScreenTitle(title: String, onBack: (() -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Text(
            title,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = if (onBack == null) 8.dp else 0.dp),
        )
    }
}

// ---- Settings tab -----------------------------------------------------------------------------------------------

@Composable
fun SettingsScreen(vm: NotesViewModel, auth: DriveAuthManager, onProfile: () -> Unit, onDrive: () -> Unit) {
    val context = LocalContext.current
    val name by vm.settings.userName.collectAsState()
    val email by vm.settings.userEmail.collectAsState()
    val theme by vm.settings.themeMode.collectAsState()
    val font by vm.settings.fontSize.collectAsState()
    val drive by auth.state.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenTitle("Settings")

        SectionCard(modifier = Modifier.clickable(onClick = onProfile)) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(name, 48.dp)
                Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(email.ifBlank { "Tap to add your email" }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard {
            SettingRow(Icons.Outlined.Palette, "Appearance", theme.label) { dialog = "theme" }
            SettingRow(Icons.Outlined.TextFields, "Font Size", font.label) { dialog = "font" }
            SettingRow(Icons.Outlined.Notifications, "Notifications") {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }
            SettingRow(Icons.Outlined.Backup, "Backup & Restore", onClick = onDrive)
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onDrive).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DriveLogo(Modifier.size(24.dp))
                Text("Google Drive", modifier = Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                val connected = drive is DriveConnectionState.Connected
                Text(
                    if (connected) "Connected" else "Not connected",
                    fontSize = 13.sp,
                    color = if (connected) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 6.dp),
                )
                if (connected) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(100.dp))
    }

    when (dialog) {
        "theme" -> ChoiceDialog("Appearance", ThemeMode.entries, theme, { it.label }, { vm.settings.setThemeMode(it) }) { dialog = null }
        "font" -> ChoiceDialog("Font Size", FontSize.entries, font, { it.label }, { vm.settings.setFontSize(it) }) { dialog = null }
    }
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { o ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(o); onDismiss() }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = o == selected, onClick = { onPick(o); onDismiss() })
                        Text(label(o), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

// ---- Folders tab ------------------------------------------------------------------------------------------------

@Composable
fun FoldersScreen(vm: NotesViewModel, onOpenFolder: (String) -> Unit) {
    val folders by vm.folders.collectAsState()
    val notes by vm.allNotes.collectAsState()
    var adding by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f)) { ScreenTitle("Folders") }
                IconButton(onClick = { adding = true }) { Icon(Icons.Outlined.Add, contentDescription = "New folder", tint = BrandBlue) }
            }
        }
        items(folders, key = { it }) { f ->
            val count = notes.count { it.deletedAt == null && it.folder.equals(f, ignoreCase = true) }
            SectionCard(modifier = Modifier.clickable { onOpenFolder(f) }) {
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = BrandBlue)
                    Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
                        Text(f, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(if (count == 1) "1 note" else "$count notes", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (adding) {
        TextInputDialog("New folder", "Folder name", "Create", onDismiss = { adding = false }, onConfirm = { vm.addFolder(it); adding = false })
    }
}

// ---- Profile ----------------------------------------------------------------------------------------------------

@Composable
fun ProfileScreen(vm: NotesViewModel, onBack: () -> Unit) {
    val savedName by vm.settings.userName.collectAsState()
    val savedEmail by vm.settings.userEmail.collectAsState()
    var name by remember { mutableStateOf(savedName) }
    var email by remember { mutableStateOf(savedEmail) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenTitle("Profile", onBack)
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Avatar(name, 88.dp) }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
        Text(
            "Your name and email are stored on this device only and are used for the greeting and profile card.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = { vm.settings.setProfile(name, email); onBack() },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(18.dp),
        ) { Text("Save", fontWeight = FontWeight.SemiBold) }
    }
}

// ---- Privacy & security -----------------------------------------------------------------------------------------

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenTitle("Privacy & Security", onBack)
        SectionCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrivacyPoint("Your notes stay on this device", "Notes and attachments are saved in the app's private storage. Nothing is uploaded unless you connect Google Drive.")
                PrivacyPoint("Drive uses minimal access", "Google Drive access is limited to files this app creates (the \"drive.file\" permission). The app can't see your other Drive files.")
                PrivacyPoint("Encrypted backups", "Backups are encrypted on your device with your own passphrase before upload. If you lose the passphrase, encrypted backups cannot be recovered.")
                PrivacyPoint("No tracking", "This build contains no analytics or ads.")
            }
        }
    }
}

@Composable
private fun PrivacyPoint(title: String, body: String) {
    Column {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(body, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---- Google Drive -----------------------------------------------------------------------------------------------

@Composable
fun DriveScreen(auth: DriveAuthManager, onBack: () -> Unit) {
    val state by auth.state.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch {
            try {
                auth.completeAuthorization(result.resultCode, result.data)
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Authorization failed."
            }
            busy = false
        }
    }

    fun connect() {
        busy = true
        error = null
        scope.launch {
            try {
                when (val step = auth.authorize()) {
                    is AuthStep.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(step.intentSender).build())
                    is AuthStep.Done -> {
                        busy = false
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Could not connect to Google Drive."
                busy = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenTitle("Google Drive", onBack)
        SectionCard {
            Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DriveLogo(Modifier.size(56.dp))
                when (val s = state) {
                    is DriveConnectionState.Connected -> {
                        Text("Connected", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = SuccessGreen)
                        s.email?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
                    }
                    is DriveConnectionState.NeedsReauthorization -> {
                        Text("Reconnect needed", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.error)
                        Text("Google Drive access expired or was revoked.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DriveConnectionState.Disconnected -> {
                        Text("Not connected", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Back up your notes to your own Google Drive.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                if (state is DriveConnectionState.Connected) {
                    OutlinedButton(
                        onClick = { scope.launch { auth.disconnect(revoke = true) } },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) { Text("Disconnect Google Drive") }
                } else {
                    Button(
                        onClick = { connect() },
                        enabled = !busy,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) { Text(if (busy) "Connecting\u2026" else if (state is DriveConnectionState.NeedsReauthorization) "Reconnect" else "Connect Google Drive") }
                }
            }
        }
        SectionCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How it works", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("\u2022 Only a \"Notes App\" folder created by this app is used.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("\u2022 Backups are encrypted on this device before upload.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("\u2022 Backup, restore and sync controls are not in this build yet; this screen only manages the connection.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
