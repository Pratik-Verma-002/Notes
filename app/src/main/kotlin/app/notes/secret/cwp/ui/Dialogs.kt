package app.notes.secret.cwp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

/** Rounded white card used by every input dialog, so they all look the same. */
@Composable
fun AppDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 12.dp,
        ) {
            Column(modifier = Modifier.padding(24.dp), content = content)
        }
    }
}

@Composable
private fun DialogButtons(confirmText: String, enabled: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 22.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onDismiss) { Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onConfirm, enabled = enabled, shape = RoundedCornerShape(14.dp)) {
            Text(confirmText, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** New folder: live icon preview (colour and glyph follow the typed name), length limit and duplicate check. */
@Composable
fun NewFolderDialog(
    existing: List<String>,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    title: String = "New folder",
    subtitle: String = "Organize your notes into folders",
    confirmText: String = "Create folder",
    initial: String = "",
) {
    var name by remember { mutableStateOf(initial) }
    val trimmed = name.trim()
    val duplicate = trimmed.isNotEmpty() && existing.any { it.equals(trimmed, ignoreCase = true) }
    val canCreate = trimmed.isNotEmpty() && !duplicate
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { focus.requestFocus() }
    }

    AppDialog(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FolderIcon(trimmed.ifEmpty { "Folder" }, 58.dp)
            Column(modifier = Modifier.padding(start = 16.dp)) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 24) name = it },
            label = { Text("Folder name") },
            singleLine = true,
            isError = duplicate,
            supportingText = { Text(if (duplicate) "A folder with this name already exists" else "${name.length}/24") },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (canCreate) onCreate(trimmed) }),
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp).focusRequester(focus),
        )
        DialogButtons(confirmText, canCreate, onDismiss) { onCreate(trimmed) }
    }
}

/** Single-line text prompt (used for tags). Same look as the other dialogs. */
@Composable
fun TextInputDialog(
    title: String,
    label: String,
    confirmText: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { focus.requestFocus() }
    }
    AppDialog(onDismiss) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= 24) text = it },
            label = { Text(label) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onConfirm(text) }),
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp).focusRequester(focus),
        )
        DialogButtons(confirmText, text.isNotBlank(), onDismiss) { onConfirm(text) }
    }
}
