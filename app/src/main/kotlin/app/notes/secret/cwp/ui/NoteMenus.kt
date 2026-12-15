package app.notes.secret.cwp.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.notes.secret.cwp.notes.Note
import app.notes.secret.cwp.notes.NotesViewModel

fun shareNote(context: Context, note: Note) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, note.title)
        putExtra(Intent.EXTRA_TEXT, (if (note.title.isNotBlank()) note.title + "\n\n" else "") + plainText(note.content))
    }
    context.startActivity(Intent.createChooser(send, "Share note"))
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, onDismiss: () -> Unit, danger: Boolean = false, action: () -> Unit) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(label, color = tint) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp)) },
        onClick = { onDismiss(); action() },
    )
}

/** Long-press menu for a note card. Notes in the trash get Restore / Delete forever instead. */
@Composable
fun NoteContextMenu(
    note: Note,
    expanded: Boolean,
    onDismiss: () -> Unit,
    vm: NotesViewModel,
    onDeleteForever: () -> Unit,
) {
    val context = LocalContext.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (note.deletedAt == null) {
            MenuRow("Edit", Icons.Outlined.Edit, onDismiss) { vm.editNote(note) }
            MenuRow(if (note.pinned) "Unpin" else "Pin", Icons.Outlined.PushPin, onDismiss) { vm.togglePin(note) }
            MenuRow(
                if (note.favorite) "Remove from favorites" else "Add to favorites",
                if (note.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                onDismiss,
            ) { vm.toggleFavorite(note) }
            MenuRow(
                if (note.archived) "Unarchive" else "Archive",
                if (note.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                onDismiss,
            ) { vm.toggleArchive(note) }
            if (LocalUiConfig.current.flags.sharing) MenuRow("Share", Icons.Outlined.Share, onDismiss) { shareNote(context, note) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MenuRow("Move to trash", Icons.Outlined.Delete, onDismiss, danger = true) { vm.moveToTrash(note) }
        } else {
            MenuRow("Restore", Icons.Outlined.Restore, onDismiss) { vm.restore(note) }
            MenuRow("Delete forever", Icons.Outlined.DeleteForever, onDismiss, danger = true) { onDeleteForever() }
        }
    }
}

/** Long-press menu for a folder card. Built-in folders (Personal, Work) can only be opened. */
@Composable
fun FolderContextMenu(
    folder: String,
    builtIn: Boolean,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        MenuRow("Open", Icons.Outlined.OpenInNew, onDismiss) { onOpen() }
        if (builtIn) {
            DropdownMenuItem(
                text = { Text("Default folder, can't be changed", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) },
                enabled = false,
                onClick = {},
            )
        } else {
            MenuRow("Rename", Icons.Outlined.Edit, onDismiss) { onRename() }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MenuRow("Delete folder", Icons.Outlined.Delete, onDismiss, danger = true) { onDelete() }
        }
    }
}
