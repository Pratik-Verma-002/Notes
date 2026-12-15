package app.notes.secret.cwp.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.notes.Attachment
import app.notes.secret.cwp.notes.NotesViewModel

@Composable
fun DetailScreen(vm: NotesViewModel) {
    val id by vm.viewingId.collectAsState()
    val notes by vm.allNotes.collectAsState()
    val note = notes.firstOrNull { it.id == id }
    val context = LocalContext.current
    val sharing = LocalUiConfig.current.flags.sharing
    var menu by remember { mutableStateOf(false) }
    var confirmForever by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Attachment?>(null) }

    BackHandler { vm.closeDetail() }

    if (note == null) {
        // The note was removed (e.g. deleted forever): leave the detail screen.
        LaunchedEffect(id) { vm.closeDetail() }
        return
    }
    val trashed = note.deletedAt != null
    val hero = firstImage(note)

    fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, note.title)
            putExtra(Intent.EXTRA_TEXT, (if (note.title.isNotBlank()) note.title + "\n\n" else "") + plainText(note.content))
        }
        context.startActivity(Intent.createChooser(send, "Share note"))
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenHeader(title = "Note Details", onBack = { vm.closeDetail() }) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = MaterialTheme.colorScheme.onBackground) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!trashed) {
                        DropdownMenuItem(text = { Text(if (note.pinned) "Unpin" else "Pin") }, onClick = { menu = false; vm.togglePin(note) })
                        DropdownMenuItem(text = { Text(if (note.favorite) "Remove from favorites" else "Add to favorites") }, onClick = { menu = false; vm.toggleFavorite(note) })
                        DropdownMenuItem(text = { Text(if (note.archived) "Unarchive" else "Archive") }, onClick = { menu = false; vm.toggleArchive(note) })
                        DropdownMenuItem(text = { Text("Move to trash") }, onClick = { menu = false; vm.moveToTrash(note); vm.closeDetail() })
                    } else {
                        DropdownMenuItem(text = { Text("Restore") }, onClick = { menu = false; vm.restore(note) })
                        DropdownMenuItem(text = { Text("Delete forever") }, onClick = { menu = false; confirmForever = true })
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (hero != null) {
                AttachmentImage(
                    file = vm.attachmentFile(hero),
                    modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(18.dp)).clickable { preview = hero },
                    maxPx = 1280,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.pinned) Icon(Icons.Filled.PushPin, contentDescription = "Pinned", tint = Color(0xFFF59E0B), modifier = Modifier.padding(end = 8.dp).size(24.dp))
                Text(note.title.ifBlank { "Untitled" }, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
            }
            Text(formatAbsolute(note.updatedAt), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (note.tags.isNotEmpty()) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    note.tags.forEachIndexed { i, tag ->
                        val (bg, fg) = tagColors(i + 1)
                        Text(
                            tag, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (note.content.isNotBlank()) {
                MarkupContent(content = note.content, onToggleLine = { line -> if (!trashed) vm.toggleChecklistLine(note, line) })
            }

            if (note.attachments.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Attachments (${note.attachments.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                    Text("View All", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.clickable { showAll = true })
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(note.attachments, key = { it.id }) { a ->
                        Box(
                            modifier = Modifier.size(112.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { if (a.isImage) preview = a else showAll = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (a.isImage) {
                                AttachmentImage(vm.attachmentFile(a), Modifier.fillMaxSize(), maxPx = 400)
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
                                    Icon(if (a.mime.startsWith("audio/")) Icons.Outlined.MusicNote else Icons.Outlined.AttachFile, contentDescription = null, tint = BrandBlue)
                                    Text(a.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (trashed) {
                ActionPill("Restore", Icons.Outlined.Restore, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { vm.restore(note) }
                ActionPill("Delete forever", Icons.Outlined.DeleteForever, MaterialTheme.colorScheme.error.copy(alpha = 0.12f), MaterialTheme.colorScheme.error, Modifier.weight(1f)) { confirmForever = true }
            } else {
                ActionPill("Edit", Icons.Outlined.Edit, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { vm.editNote(note) }
                if (sharing) ActionPill("Share", Icons.Outlined.Share, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)) { share() }
                ActionPill("Delete", Icons.Filled.Delete, MaterialTheme.colorScheme.error.copy(alpha = 0.12f), MaterialTheme.colorScheme.error, Modifier.weight(1f)) { vm.moveToTrash(note); vm.closeDetail() }
            }
        }
    }

    if (showAll) {
        AlertDialog(
            onDismissRequest = { showAll = false },
            title = { Text("Attachments") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    note.attachments.forEach { a ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { if (a.isImage) { showAll = false; preview = a } }) {
                            if (a.isImage) AttachmentImage(vm.attachmentFile(a), Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)), maxPx = 200)
                            else Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(44.dp))
                            Column(modifier = Modifier.padding(start = 12.dp)) {
                                Text(a.name, maxLines = 1, fontSize = 14.sp)
                                Text(formatSize(a.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAll = false }) { Text("Close") } },
        )
    }
    preview?.let { a ->
        AlertDialog(
            onDismissRequest = { preview = null },
            text = { AttachmentImage(vm.attachmentFile(a), Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(12.dp)), maxPx = 1600) },
            confirmButton = { TextButton(onClick = { preview = null }) { Text("Close") } },
        )
    }
    if (confirmForever) {
        AlertDialog(
            onDismissRequest = { confirmForever = false },
            title = { Text("Delete forever?") },
            text = { Text("This note and its attachments will be permanently deleted. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmForever = false; vm.deleteForever(note); vm.closeDetail() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmForever = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActionPill(label: String, icon: ImageVector, container: Color, content: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.height(50.dp).clip(RoundedCornerShape(14.dp)).background(container).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(label, color = content, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
    }
}
