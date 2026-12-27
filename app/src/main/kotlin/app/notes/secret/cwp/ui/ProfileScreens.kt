package app.notes.secret.cwp.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.settings.UserProfile
import app.notes.secret.cwp.ui.glass.LocalAppToast
import app.notes.secret.cwp.ui.glass.ToastKind
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ProfileRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(24.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(start = 16.dp).weight(1f))
            ChevronRight()
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    }
}

/** Profile overview (matches the design): photo, name, email, plan chip, live stats, and account shortcuts. */
@Composable
fun ProfileScreen(
    vm: NotesViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onPrivacy: () -> Unit,
    onDrive: () -> Unit,
    onHelp: () -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit,
) {
    val profile by vm.settings.profile.collectAsState()
    val notes by vm.allNotes.collectAsState()
    val folders by vm.folders.collectAsState()
    val photo = rememberProfilePhoto(vm)

    val noteCount = notes.count { it.deletedAt == null }
    val storage = notes.sumOf { n -> n.attachments.sumOf { it.sizeBytes } }
    val since = remember(profile.memberSince) {
        Instant.ofEpochMilli(profile.memberSince).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault()))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader("Profile", onBack = onBack, centered = true) {
            IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, contentDescription = "Edit profile", tint = MaterialTheme.colorScheme.onBackground) }
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Avatar(profile.name, 150.dp, Modifier.border(4.dp, MaterialTheme.colorScheme.background, CircleShape).softShadow(CircleShape), photo = photo)
            Row(modifier = Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(profile.name, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
                VerifiedBadge(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid, 22.dp)
            }
            if (profile.email.isNotBlank()) Text(profile.email, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val role = listOf(profile.title, profile.company).filter { it.isNotBlank() }.joinToString(" \u2022 ")
            if (role.isNotBlank()) Text(role, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 4.dp), textAlign = TextAlign.Center)
            if (profile.location.isNotBlank()) Text(profile.location, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (profile.bio.isNotBlank()) Text(profile.bio, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)

            Row(
                modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFF1CF)).padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
                Text("Member since $since", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFF9A5B00), modifier = Modifier.padding(start = 8.dp))
            }

            Row(modifier = Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("$noteCount", "Notes", Modifier.weight(1f))
                StatCard("${folders.size}", "Folders", Modifier.weight(1f))
                StatCard(formatSize(storage), "Storage", Modifier.weight(1f))
            }

            HorizontalDivider(modifier = Modifier.padding(top = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ProfileRow(Icons.Outlined.Edit, "Edit Profile", onEdit)
            ProfileRow(Icons.Outlined.Lock, "Change Password", onChangePassword)
            ProfileRow(Icons.Outlined.Security, "Privacy Settings", onPrivacy)
            ProfileRow(Icons.Outlined.Link, "Connected Accounts", onDrive)
            ProfileRow(Icons.Outlined.History, "Backup History", onDrive)
            ProfileRow(Icons.Outlined.SupportAgent, "Help & Support", onHelp)

            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 24.dp).height(52.dp).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onLogout),
                contentAlignment = Alignment.Center,
            ) { Text("Logout", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun ProfileField(
    label: String,
    value: String,
    icon: ImageVector,
    onChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    maxLength: Int = 80,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= maxLength) onChange(it) },
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        supportingText = if (!singleLine) ({ Text("${value.length}/$maxLength") }) else null,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Full editor for every profile field plus the photo options (choose from gallery / remove). */
@Composable
fun EditProfileScreen(vm: NotesViewModel, onClose: () -> Unit) {
    val saved by vm.settings.profile.collectAsState()
    val photo = rememberProfilePhoto(vm)
    var p by remember { mutableStateOf<UserProfile>(saved) }
    var photoDialog by remember { mutableStateOf(false) }
    val photoBusy by vm.photoBusy.collectAsState()
    val toast = LocalAppToast.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            vm.setProfilePhoto(uri) { ok ->
                if (ok) toast.show("Profile photo updated", ToastKind.Success)
                else toast.show("Couldn't use that photo. Try a different image.", ToastKind.Error)
            }
        }
    }

    fun saveAndClose() {
        vm.settings.updateProfile(p)
        onClose()
    }

    androidx.activity.compose.BackHandler { saveAndClose() }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        ScreenHeader("Edit Profile", onBack = { saveAndClose() }, centered = true) {
            TextButton(onClick = { saveAndClose() }) { Text("Save", fontWeight = FontWeight.Bold) }
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.padding(top = 6.dp).size(124.dp).clickable(enabled = !photoBusy) { photoDialog = true }) {
                Avatar(p.name, 124.dp, Modifier.softShadow(CircleShape), photo = photo)
                if (photoBusy) {
                    Box(
                        modifier = Modifier.fillMaxSize().clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(36.dp)) }
                }
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd).size(38.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary).border(3.dp, MaterialTheme.colorScheme.background, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.PhotoCamera, contentDescription = "Change photo", tint = Color.White, modifier = Modifier.size(19.dp)) }
            }
            Text(if (photoBusy) "Updating photo\u2026" else "Change profile photo", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.clickable(enabled = !photoBusy) { photoDialog = true })

            Spacer(Modifier.height(4.dp))
            ProfileField("Full name", p.name, Icons.Outlined.Person, { p = p.copy(name = it) })
            ProfileField("Job title", p.title, Icons.Outlined.Work, { p = p.copy(title = it) })
            ProfileField("Company / organisation", p.company, Icons.Outlined.Business, { p = p.copy(company = it) })
            ProfileField("Email", p.email, Icons.Outlined.Email, { p = p.copy(email = it) }, KeyboardType.Email)
            ProfileField("Phone", p.phone, Icons.Outlined.Phone, { p = p.copy(phone = it) }, KeyboardType.Phone, maxLength = 20)
            ProfileField("Location", p.location, Icons.Outlined.LocationOn, { p = p.copy(location = it) })
            ProfileField("About you", p.bio, Icons.Outlined.Info, { p = p.copy(bio = it) }, singleLine = false, maxLength = 160)
            Text(
                "Your details are stored on this device only.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
        }
        Button(
            onClick = { saveAndClose() },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).height(54.dp),
        ) { Text("Save Changes", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }

    if (photoDialog) {
        ProfilePhotoDialog(
            name = p.name,
            photo = photo,
            hasPhoto = saved.photoName != null,
            onChoose = {
                photoDialog = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onRemove = {
                photoDialog = false
                vm.removeProfilePhoto()
                toast.show("Profile photo removed", ToastKind.Info)
            },
            onDismiss = { photoDialog = false },
        )
    }
}

/** Photo options: large preview, then clear action tiles (same look as the other app dialogs). */
@Composable
private fun ProfilePhotoDialog(
    name: String,
    photo: File?,
    hasPhoto: Boolean,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    AppDialog(onDismiss) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Avatar(name, 96.dp, Modifier.softShadow(CircleShape), photo = photo)
        }
        Text("Profile photo", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
        Text(
            "Use a clear picture of yourself. It appears on your profile and in the menu.",
            fontSize = 13.sp, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp),
        )
        PhotoAction(Icons.Outlined.PhotoLibrary, "Choose from gallery", "Pick a picture from your phone", scheme.primary, scheme.primaryContainer, onChoose)
        if (hasPhoto) {
            Spacer(Modifier.height(10.dp))
            PhotoAction(Icons.Outlined.Delete, "Remove photo", "Go back to your initial", scheme.error, scheme.error.copy(alpha = 0.12f), onRemove)
        }
        Box(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
            TextButton(onClick = onDismiss) { Text("Cancel", color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun PhotoAction(icon: ImageVector, title: String, subtitle: String, tint: Color, tile: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier.fillMaxWidth().clip(shape).background(scheme.surfaceVariant.copy(alpha = 0.6f))
            .border(1.dp, scheme.outlineVariant, shape).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tile), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (tint == scheme.error) scheme.error else scheme.onSurface)
            Text(subtitle, fontSize = 13.sp, color = scheme.onSurfaceVariant)
        }
        ChevronRight()
    }
}
