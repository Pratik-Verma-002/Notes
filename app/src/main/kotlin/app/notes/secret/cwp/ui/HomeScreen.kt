package app.notes.secret.cwp.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.notes.HomeFilter
import app.notes.secret.cwp.notes.Note
import app.notes.secret.cwp.notes.NotesViewModel
import java.time.LocalTime

/** Home tab: greeting, search, filter chips and the note list (matches the mockup's first screen). */
@Composable
fun HomeScreen(vm: NotesViewModel, onMenu: () -> Unit, onProfile: () -> Unit) {
    val notes by vm.visibleNotes.collectAsState()
    val query by vm.query.collectAsState()
    val filter by vm.filter.collectAsState()
    val name by vm.settings.userName.collectAsState()
    val focus = remember { FocusRequester() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, contentDescription = "Menu") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { focus.requestFocus() }) { Icon(Icons.Outlined.Search, contentDescription = "Search") }
                Avatar(name = name, size = 36.dp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onProfile))
            }
            Text(
                text = "Hello, $name \uD83D\uDC4B",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                text = greetingFor(LocalTime.now().hour),
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            SearchField(
                value = query,
                onChange = vm::setQuery,
                modifier = Modifier.padding(top = 16.dp).focusRequester(focus),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HomeFilter.entries.forEach { f ->
                    Pill(text = f.label, selected = filter == f, onClick = { vm.setFilter(f) })
                }
            }
        }
        if (notes.isEmpty()) {
            item {
                EmptyState(
                    if (query.isNotBlank()) "No notes match your search."
                    else when (filter) {
                        HomeFilter.All -> "No notes yet.\nTap + to write your first note."
                        HomeFilter.Pinned -> "No pinned notes."
                        HomeFilter.Favorites -> "No favorite notes."
                        HomeFilter.Archived -> "Nothing archived."
                    }
                )
            }
        } else {
            items(notes, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    thumbnail = firstImage(note)?.let(vm::attachmentFile),
                    onClick = { vm.openDetail(note) },
                )
            }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text("Search your notes\u2026") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Plain titled list (Favorites tab, Recently Deleted, a folder's notes). */
@Composable
fun SimpleListScreen(
    title: String,
    notes: List<Note>,
    vm: NotesViewModel,
    emptyText: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
                Column(modifier = Modifier.padding(start = if (onBack == null) 8.dp else 0.dp, top = 8.dp, bottom = 8.dp)) {
                    Text(title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
                    if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (notes.isEmpty()) {
            item { EmptyState(emptyText) }
        } else {
            items(notes, key = { it.id }) { note ->
                NoteCard(note = note, thumbnail = firstImage(note)?.let(vm::attachmentFile), onClick = { vm.openDetail(note) })
            }
        }
    }
}
