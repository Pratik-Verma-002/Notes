package app.notes.secret.cwp.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.notes.NotesViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(vm: NotesViewModel) {
    val id by vm.viewingId.collectAsState()
    val notes by vm.allNotes.collectAsState()
    val note = notes.firstOrNull { it.id == id }
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmForever by remember { mutableStateOf(false) }

    BackHandler { vm.closeDetail() }

    if (note == null) {
        // The note was removed (e.g. deleted forever): leave the detail screen.
        LaunchedEffect(id) { vm.closeDetail() }
        return
    }
    val trashed = note.deletedAt != null

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (note.pinned) Icon(Icons.Outlined.PushPin, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(18.dp))
                        Text(
                            note.title.ifBlank { "Untitled" },
                            fontSize = 16.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(start = if (note.pinned) 6.dp else 0.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = MaterialTheme.colorScheme.onBackground),
                navigationIcon = { IconButton(onClick = { vm.closeDetail() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, note.title)
                            putExtra(Intent.EXTRA_TEXT, (if (note.title.isNotBlank()) note.title + "\n\n" else "") + plainText(note.content))
                        }
                        context.startActivity(Intent.createChooser(send, "Share note"))
                    }) { Icon(Icons.Outlined.Share, contentDescription = "Share") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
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
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (trashed) {
                    Button(onClick = { vm.restore(note) }, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Restore", modifier = Modifier.padding(start = 8.dp))
                    }
                    Box(
                        modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)).clickable { confirmForever = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.DeleteForever, contentDescription = "Delete forever", tint = MaterialTheme.colorScheme.error) }
                } else {
                    Row(
                        modifier = Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer).clickable { vm.editNote(note) },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                        Text("Edit", color = BrandBlue, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                    }
                    Box(
                        modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                            .clickable { vm.moveToTrash(note); vm.closeDetail() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Delete, contentDescription = "Move to trash", tint = MaterialTheme.colorScheme.error) }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val hero = firstImage(note)
            if (hero != null) {
                AttachmentImage(
                    file = vm.attachmentFile(hero),
                    modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(20.dp)),
                    maxPx = 1280,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.pinned) Icon(Icons.Outlined.PushPin, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.padding(end = 8.dp).size(24.dp))
                Text(note.title.ifBlank { "Untitled" }, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
            }
            if (note.content.isNotBlank()) {
                MarkupContent(content = note.content, onToggleLine = { line -> if (!trashed) vm.toggleChecklistLine(note, line) })
            }
            note.attachments.filterNot { it == hero }.forEach { a ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (a.isImage) {
                        AttachmentImage(vm.attachmentFile(a), Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)), maxPx = 256)
                    } else {
                        Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = BrandBlue)
                    }
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(a.name, maxLines = 1, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text(formatSize(a.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Text(
                    formatNoteDate(note.updatedAt),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp),
                )
                Text("  \u2022  ${note.folder}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (note.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    note.tags.forEachIndexed { i, tag ->
                        val amber = i % 2 == 1
                        Text(
                            tag,
                            fontSize = 13.sp,
                            color = if (amber) Color(0xFF8A5A00) else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(if (amber) Color(0xFFFFE9B0) else MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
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
