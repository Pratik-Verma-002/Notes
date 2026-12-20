package app.notes.secret.cwp.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.R
import app.notes.secret.cwp.notes.Note
import app.notes.secret.cwp.notes.NotesViewModel

/** Two-column masonry grid. Notes with an image take the full width, like the "Beautiful Nature" card in the design. */
@Composable
fun NotesGrid(vm: NotesViewModel, notes: List<Note>, emptyText: String, emptyContent: (@Composable () -> Unit)? = null, header: @Composable () -> Unit) {
    val ui = LocalUiConfig.current
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirmForever by remember { mutableStateOf<Note?>(null) }
    val haptic = LocalHapticFeedback.current
    // Phones keep 1 (list) or 2 columns; tablets and landscape get as many as fit the width.
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val gridColumns = if (ui.home.layout == "list") (widthDp / 560).coerceAtLeast(1) else (widthDp / 180).coerceAtLeast(2)

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(gridColumns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = spaceDp(16.dp), end = spaceDp(16.dp), bottom = 150.dp),
        verticalItemSpacing = spaceDp(12.dp),
        horizontalArrangement = Arrangement.spacedBy(spaceDp(12.dp)),
    ) {
        item(span = StaggeredGridItemSpan.FullLine) { header() }
        if (notes.isEmpty()) {
            item(span = StaggeredGridItemSpan.FullLine) { if (emptyContent != null) emptyContent() else EmptyState(emptyText) }
        } else {
            items(
                items = notes,
                key = { it.id },
                span = { if (firstImage(it) != null) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
            ) { note ->
                Box(modifier = Modifier.fillMaxWidth()) {
                    NoteCard(
                        note = note,
                        thumbnail = firstImage(note)?.let(vm::attachmentFile),
                        onClick = { vm.openDetail(note) },
                        onTogglePin = { if (note.deletedAt == null) vm.togglePin(note) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuFor = note.id
                        },
                    )
                    NoteContextMenu(
                        note = note,
                        expanded = menuFor == note.id,
                        onDismiss = { menuFor = null },
                        vm = vm,
                        onDeleteForever = { confirmForever = note },
                    )
                }
            }
        }
    }

    confirmForever?.let { n ->
        AlertDialog(
            onDismissRequest = { confirmForever = null },
            title = { Text("Delete forever?") },
            text = { Text("\"${n.title.ifBlank { "Untitled" }}\" and its attachments will be permanently deleted. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteForever(n); confirmForever = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmForever = null }) { Text("Cancel") } },
        )
    }
}

/** Home tab: "Notes" title, search, folder chips and the masonry grid. */
@Composable
fun HomeScreen(vm: NotesViewModel, onMenu: () -> Unit) {
    val notes by vm.visibleNotes.collectAsState()
    val query by vm.query.collectAsState()
    val folderFilter by vm.folderFilter.collectAsState()
    val folders by vm.folders.collectAsState()
    val ui = LocalUiConfig.current
    // A hidden chip row must not leave a folder filter switched on.
    LaunchedEffect(ui.home.showFolderChips) { if (!ui.home.showFolderChips) vm.setFolderFilter(null) }

    NotesGrid(
        vm = vm,
        notes = notes,
        emptyText = if (query.isNotBlank()) "No notes match your search." else "No notes yet.\nTap + to write your first note.",
        emptyContent = if (query.isBlank() && folderFilter == null) ({ EmptyNotesIllustration() }) else null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AnnouncementBanner(modifier = Modifier.padding(top = 12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    ui.home.title,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (ui.home.showLogo) {
                    androidx.compose.foundation.Image(
                        painter = painterResource(id = R.drawable.logo),
                        contentDescription = "Open menu",
                        modifier = Modifier.size(38.dp).clip(RoundedCornerShape(cornerDp(11.dp))).clickable(onClick = onMenu),
                    )
                } else {
                    IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, contentDescription = "Open menu") }
                }
            }
            if (ui.home.showSearch) SoftSearchField(value = query, onChange = vm::setQuery, placeholder = ui.home.searchPlaceholder)
            if (ui.home.showFolderChips) Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Pill(text = "All", selected = folderFilter == null, onClick = { vm.setFolderFilter(null) })
                folders.forEach { f ->
                    Pill(text = f, selected = folderFilter.equals(f, ignoreCase = true), onClick = { vm.setFolderFilter(f) })
                }
            }
        }
    }
}

/** Plain titled grid (Favorites tab, Archive, Trash, one folder's notes). */
@Composable
fun SimpleListScreen(
    title: String,
    notes: List<Note>,
    vm: NotesViewModel,
    emptyText: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
) {
    NotesGrid(vm = vm, notes = notes, emptyText = emptyText) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            if (onBack != null) {
                ScreenHeader(title = title, onBack = onBack)
            } else {
                Text(
                    title,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
            if (subtitle != null) {
                Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = if (onBack != null) 20.dp else 0.dp, top = 2.dp))
            }
        }
    }
}

/** Shown on the home screen until the first note exists: the black-and-white notepad and a bold prompt. */
@Composable
private fun EmptyNotesIllustration() {
    val ink = MaterialTheme.colorScheme.onBackground
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(id = R.drawable.empty_notes),
            contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(ink),
            modifier = Modifier.fillMaxWidth(0.55f).widthIn(max = 220.dp).aspectRatio(1f),
        )
        Text(
            "+ To create notes",
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            color = ink,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}
