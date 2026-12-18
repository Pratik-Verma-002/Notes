package app.notes.secret.cwp.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.notes.secret.cwp.notes.isBuiltInFolder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.R
import app.notes.secret.cwp.drive.auth.AuthStep
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.drive.auth.DriveConnectionState
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.settings.BackupFrequency
import app.notes.secret.cwp.settings.FontSize
import app.notes.secret.cwp.settings.ThemeMode
import app.notes.secret.cwp.ui.glass.LocalAppToast
import kotlinx.coroutines.launch

// ---- Settings tab -----------------------------------------------------------------------------------------------

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
private fun IconTile(
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.onBackground,
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(background), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SettingsRow(
    title: String,
    tile: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tile()
            Text(title, modifier = Modifier.padding(start = 14.dp).weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground)
            trailing()
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    }
}

@Composable
private fun ValueChevron(value: String) {
    Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 2.dp))
    ChevronRight()
}

@Composable
fun SettingsScreen(
    vm: NotesViewModel,
    auth: DriveAuthManager,
    onProfile: () -> Unit,
    onPrivacy: () -> Unit,
    onDrive: () -> Unit,
    onAbout: () -> Unit,
) {
    val context = LocalContext.current
    val theme by vm.settings.themeMode.collectAsState()
    val font by vm.settings.fontSize.collectAsState()
    val autoSync by vm.settings.autoSync.collectAsState()
    val frequency by vm.settings.backupFrequency.collectAsState()
    val drive by auth.state.collectAsState()
    val toast = LocalAppToast.current
    val ui = LocalUiConfig.current
    var query by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<String?>(null) }

    fun show(vararg titles: String) = titles.any { query.isBlank() || it.contains(query.trim(), ignoreCase = true) }
    fun matches(title: String) = query.isBlank() || title.contains(query.trim(), ignoreCase = true)

    val version = remember {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    ) {
        Text("Settings", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 16.dp))
        if (ui.visibility.settingsSearch) SoftSearchField(value = query, onChange = { query = it }, placeholder = "Search settings\u2026", modifier = Modifier.padding(top = 14.dp))

        if (show("Profile & Account", "Privacy & Security", "Notifications")) {
            SectionLabel("Account")
            if (matches("Profile & Account")) SettingsRow("Profile & Account", { IconTile(Icons.Filled.Person) }, onProfile) { ChevronRight() }
            if (matches("Privacy & Security")) SettingsRow("Privacy & Security", { IconTile(Icons.Filled.Lock) }, onPrivacy) { ChevronRight() }
            if (matches("Notifications")) SettingsRow(
                "Notifications", { IconTile(Icons.Filled.Notifications) },
                {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                },
            ) { ChevronRight() }
        }

        if (show("Appearance", "Language", "Font Size")) {
            SectionLabel("App Settings")
            if (matches("Appearance")) SettingsRow(
                "Appearance",
                {
                    if (theme == ThemeMode.Dark) IconTile(Icons.Outlined.DarkMode, tint = Color(0xFF8FB4FF), background = Color(0xFF1B2F7A))
                    else IconTile(Icons.Filled.WbSunny, tint = Color(0xFFFFA000), background = Color(0xFFFFF1D6))
                },
                { dialog = "theme" },
            ) { ValueChevron(theme.label) }
            if (matches("Language")) SettingsRow(
                "Language", { IconTile(Icons.Outlined.Language) },
                {
                    if (Build.VERSION.SDK_INT >= 33) {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${context.packageName}")))
                        }
                    } else {
                        toast.show("English is the only language in this version.")
                    }
                },
            ) { ValueChevron("English") }
            if (matches("Font Size")) SettingsRow("Font Size", { IconTile(Icons.Outlined.TextFields) }, { dialog = "font" }) { ValueChevron(font.label) }
        }

        if (show("Google Drive", "Auto Sync", "Backup Frequency") && ui.visibility.settingsCloudBackup && ui.flags.driveBackup) {
            SectionLabel("Cloud & Backup")
            if (matches("Google Drive")) SettingsRow(
                "Google Drive",
                { Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { DriveLogo(Modifier.size(24.dp)) } },
                onDrive,
            ) {
                val connected = drive is DriveConnectionState.Connected
                if (connected) {
                    Text(
                        "Connected", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = SuccessGreen,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(SuccessGreen.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                } else {
                    Text("Not connected", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ChevronRight()
            }
            if (matches("Auto Sync")) SettingsRow("Auto Sync", { IconTile(Icons.Outlined.Sync) }) {
                Switch(checked = autoSync, onCheckedChange = vm.settings::setAutoSync)
            }
            if (matches("Backup Frequency")) SettingsRow("Backup Frequency", { IconTile(Icons.Outlined.Schedule) }, { dialog = "frequency" }) { ValueChevron(frequency.label) }
        }

        if (show("About App") && ui.visibility.settingsAbout) {
            SectionLabel("About")
            SettingsRow("About App", { IconTile(Icons.Outlined.Info) }, onAbout) {
                Text("Version $version", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(150.dp))
    }

    when (dialog) {
        "theme" -> OptionDialog(
            title = "Appearance", subtitle = "Choose how the app looks",
            options = ThemeMode.entries, selected = theme, label = { it.label },
            description = { if (it == ThemeMode.Dark) "Pure black, easier on the eyes at night" else "Bright, clean white interface" },
            leading = { mode ->
                if (mode == ThemeMode.Dark) OptionTile(Color(0xFF1C1C1E)) { Icon(Icons.Outlined.DarkMode, contentDescription = null, tint = Color(0xFF8FB4FF)) }
                else OptionTile(Color(0xFFFFF1D6)) { Icon(Icons.Filled.WbSunny, contentDescription = null, tint = Color(0xFFFFA000)) }
            },
            onPick = { vm.settings.setThemeMode(it) }, onDismiss = { dialog = null },
        )
        "font" -> OptionDialog(
            title = "Font Size", subtitle = "Changes text size across the app",
            options = FontSize.entries, selected = font, label = { it.label },
            description = { when (it) { FontSize.Small -> "Compact text, more on screen"; FontSize.Medium -> "The default size"; FontSize.Large -> "Bigger text, easier to read" } },
            leading = { size ->
                OptionTile(MaterialTheme.colorScheme.surfaceVariant) {
                    Text("Aa", fontSize = when (size) { FontSize.Small -> 13.sp; FontSize.Medium -> 16.sp; FontSize.Large -> 20.sp }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }
            },
            onPick = { vm.settings.setFontSize(it) }, onDismiss = { dialog = null },
        )
        "frequency" -> OptionDialog(
            title = "Backup Frequency", subtitle = "How often Auto Sync backs up your notes",
            options = BackupFrequency.entries, selected = frequency, label = { it.label },
            description = { when (it) { BackupFrequency.Daily -> "Every day"; BackupFrequency.Weekly -> "Once a week"; BackupFrequency.Monthly -> "Once a month" } },
            leading = { f ->
                OptionTile(MaterialTheme.colorScheme.primaryContainer) {
                    Icon(
                        when (f) { BackupFrequency.Daily -> Icons.Outlined.Schedule; BackupFrequency.Weekly -> Icons.Outlined.DateRange; BackupFrequency.Monthly -> Icons.Outlined.CalendarMonth },
                        contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            onPick = { vm.settings.setBackupFrequency(it) }, onDismiss = { dialog = null },
        )
    }
}

// ---- Folders tab ------------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FoldersScreen(vm: NotesViewModel, onOpenFolder: (String) -> Unit) {
    val folders by vm.folders.collectAsState()
    val notes by vm.allNotes.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 150.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Folders", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable { adding = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Add, contentDescription = "New folder", tint = MaterialTheme.colorScheme.primary) }
            }
        }
        items(folders, key = { it }) { f ->
            val inFolder = notes.filter { it.deletedAt == null && it.folder.equals(f, ignoreCase = true) }
            val shape = RoundedCornerShape(22.dp)
            Box {
                Column(
                    modifier = Modifier.fillMaxWidth().softShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                        .combinedClickable(
                            onClick = { onOpenFolder(f) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuFor = f
                            },
                        ).padding(16.dp),
                ) {
                    FolderIcon(f, 52.dp)
                    Text(f, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 14.dp), maxLines = 1)
                    Text(if (inFolder.size == 1) "1 note" else "${inFolder.size} notes", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FolderContextMenu(
                    folder = f,
                    builtIn = isBuiltInFolder(f),
                    expanded = menuFor == f,
                    onDismiss = { menuFor = null },
                    onOpen = { onOpenFolder(f) },
                    onRename = { renaming = f },
                    onDelete = { deleting = f },
                )
            }
        }
    }
    if (adding) {
        NewFolderDialog(existing = folders, onDismiss = { adding = false }, onCreate = { vm.addFolder(it); adding = false })
    }
    renaming?.let { old ->
        NewFolderDialog(
            existing = folders.filterNot { it.equals(old, ignoreCase = true) },
            onDismiss = { renaming = null },
            onCreate = { vm.renameFolder(old, it); renaming = null },
            title = "Rename folder",
            subtitle = "Notes inside keep working as before",
            confirmText = "Save",
            initial = old,
        )
    }
    deleting?.let { name ->
        val count = notes.count { it.deletedAt == null && it.folder.equals(name, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"$name\"?") },
            text = { Text(if (count == 0) "This folder is empty." else "$count ${if (count == 1) "note" else "notes"} will be moved to Personal. No notes are deleted.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteFolder(name); deleting = null }) { Text("Delete folder", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

// ---- Privacy & security -----------------------------------------------------------------------------------------

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Privacy & Security", onBack)
        Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    InfoPoint("Your notes stay on this device", "Notes and attachments are saved in the app's private storage. Nothing is uploaded unless you connect Google Drive.")
                    InfoPoint("Drive uses minimal access", "Google Drive access is limited to files this app creates (the \"drive.file\" permission). The app can't see your other Drive files.")
                    InfoPoint("Encrypted backups", "Backups are encrypted on your device with your own passphrase before upload. If you lose the passphrase, encrypted backups cannot be recovered.")
                    InfoPoint("No tracking", "This build contains no analytics or ads.")
                }
            }
        }
    }
}

@Composable
private fun InfoPoint(title: String, body: String) {
    Column {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(body, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---- Help & About -----------------------------------------------------------------------------------------------

private val Faq = listOf(
    "How do I create a note?" to "Tap the blue + button on Home, add a title and your text, then tap Save Note (or the check mark).",
    "How do I pin or favorite a note?" to "Tap the pin icon on a note card to pin it. Open a note and use the \u22EE menu to add it to Favorites or Archive it.",
    "Can I add photos and files?" to "Yes. In Add Note, use the Image, Document, Audio or More tiles. Attachments are copied into the app's private storage.",
    "I deleted a note by mistake." to "Open Menu \u2192 Trash, open the note and tap Restore. Notes stay in Trash until you delete them forever.",
    "How do checklists work?" to "Tap the checklist button in the editor to add a box to a line. In Note Details, tap a box to tick it.",
    "How do I back up to Google Drive?" to "Open Settings \u2192 Google Drive and connect your account. Backups are encrypted on your device before upload.",
)

@Composable
fun HelpScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Help & Support", onBack)
        Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Faq.forEach { (q, a) ->
                var open by remember { mutableStateOf(false) }
                SectionCard(modifier = Modifier.clickable { open = !open }) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(q, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        if (open) Text(a, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("About App", onBack)
        Column(modifier = Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.foundation.Image(
                painter = painterResource(id = R.drawable.logo),
                contentDescription = "Notes App logo",
                modifier = Modifier.size(110.dp).clip(RoundedCornerShape(28.dp)),
            )
            Text("Notes App", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
            Text("Capture \u2022 Organize \u2022 Sync \u2022 Secure", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Version $version", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Package", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text(context.packageName, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Open source", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
                    Text("Liquid Glass navigation uses the Backdrop library by Kyant (Apache 2.0).", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---- Google Drive -----------------------------------------------------------------------------------------------

@Composable
fun DriveScreen(auth: DriveAuthManager, vm: NotesViewModel, account: app.notes.secret.cwp.auth.Account, onBack: () -> Unit) {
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

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Cloud & Backup", onBack)
        Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionCard {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DriveLogo(Modifier.size(64.dp))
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
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                        ) { Text("Disconnect Google Drive") }
                    } else {
                        Button(
                            onClick = { connect() },
                            enabled = !busy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                        ) { Text(if (busy) "Connecting\u2026" else if (state is DriveConnectionState.NeedsReauthorization) "Reconnect" else "Connect Google Drive") }
                    }
                }
            }
            if (state is DriveConnectionState.Connected) BackupPanel(auth, vm, account)
            SectionCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("How it works", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text("\u2022 Only a \"Notes App\" folder created by this app is used.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("\u2022 Backups are encrypted on this device before upload.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("\u2022 Backups include notes, all attachments and audio files, and (if you choose) your private chat history.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("\u2022 Keep your passphrase safe: without it a backup can't be opened, not even by us.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
