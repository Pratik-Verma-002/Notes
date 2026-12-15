package app.notes.secret.cwp.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.launch

/** Rounded white card used by every input dialog, so they all look the same. */
@Composable
fun AppDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        // Gentle fade + scale-in so every dialog opens the same way.
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { visible = true }
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(animMs(160))) + scaleIn(initialScale = 0.92f, animationSpec = tween(animMs(220))),
        ) {
            Surface(
                shape = RoundedCornerShape(cornerDp(28.dp)),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp,
            ) {
                Column(modifier = Modifier.padding(24.dp), content = content)
            }
        }
    }
}

/** Rounded square used as the leading icon of dialog rows. */
@Composable
fun OptionTile(background: Color, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(background),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * Single-choice dialog (theme, font size, backup frequency). Each option is a card with an optional leading icon,
 * a description and an animated selection mark. Tapping applies the choice and closes the dialog.
 */
@Composable
fun <T> OptionDialog(
    title: String,
    subtitle: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    description: (T) -> String? = { null },
    leading: (@Composable (T) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(selected) }
    val scheme = MaterialTheme.colorScheme
    AppDialog(onDismiss) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onSurface)
        Text(subtitle, fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        Column(modifier = Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            options.forEach { option ->
                val isSelected = option == chosen
                val background by animateColorAsState(
                    if (isSelected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.6f), tween(180), label = "optionBg",
                )
                val border by animateColorAsState(if (isSelected) scheme.primary else scheme.outlineVariant, tween(180), label = "optionBorder")
                val mark by animateColorAsState(if (isSelected) scheme.primary else Color.Transparent, tween(180), label = "optionMark")
                val shape = RoundedCornerShape(18.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().clip(shape).background(background)
                        .border(if (isSelected) 1.5.dp else 1.dp, border, shape)
                        .clickable {
                            if (chosen != option) {
                                chosen = option
                                onPick(option)
                            }
                            scope.launch { delay(220); onDismiss() }
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leading != null) Box(modifier = Modifier.padding(end = 14.dp)) { leading(option) }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label(option), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        description(option)?.let { Text(it, fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
                    }
                    Box(
                        modifier = Modifier.size(24.dp).clip(CircleShape).background(mark)
                            .border(1.5.dp, if (isSelected) scheme.primary else scheme.outlineVariant, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (isSelected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(15.dp)) }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Close", color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium) }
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
