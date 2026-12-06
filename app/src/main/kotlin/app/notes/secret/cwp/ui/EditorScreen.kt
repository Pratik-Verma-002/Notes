package app.notes.secret.cwp.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.notes.Attachment
import app.notes.secret.cwp.notes.CHECK_OFF
import app.notes.secret.cwp.notes.NotesViewModel

private fun wrapSelection(v: TextFieldValue, marker: String): TextFieldValue {
    val s = v.selection
    val t = v.text
    return if (s.collapsed) {
        TextFieldValue(t.substring(0, s.start) + marker + marker + t.substring(s.start), TextRange(s.start + marker.length))
    } else {
        val a = s.min
        val b = s.max
        TextFieldValue(t.substring(0, a) + marker + t.substring(a, b) + marker + t.substring(b), TextRange(b + 2 * marker.length))
    }
}

private fun prefixLine(v: TextFieldValue, prefix: String): TextFieldValue {
    val t = v.text
    val caret = v.selection.start.coerceIn(0, t.length)
    val lineStart = if (caret == 0) 0 else t.lastIndexOf('\n', caret - 1) + 1
    return TextFieldValue(t.substring(0, lineStart) + prefix + t.substring(lineStart), TextRange(caret + prefix.length))
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground)
}

private val DocumentTypes = arrayOf(
    "application/pdf", "text/plain", "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
)

@Composable
fun EditorScreen(vm: NotesViewModel) {
    val draft by vm.draft.collectAsState()
    val isNew by vm.draftIsNew.collectAsState()
    val folders by vm.folders.collectAsState()
    val d = draft ?: return

    var content by remember(d.id) { mutableStateOf(TextFieldValue(d.content)) }
    var showOptions by remember { mutableStateOf(false) }
    var showTag by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }

    BackHandler { vm.closeEditor() }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.addAttachment(uri) }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.addAttachment(uri) }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.addAttachment(uri) }
    val anyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.addAttachment(uri) }

    fun setContent(v: TextFieldValue) {
        content = v
        vm.changeDraft { it.copy(content = v.text) }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
    )
    val hero = firstImage(d)

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        ScreenHeader(title = if (isNew) "Add Note" else "Edit Note", onBack = { vm.closeEditor() }) {
            IconButton(onClick = { vm.closeEditor() }) {
                Icon(Icons.Filled.Check, contentDescription = "Save", tint = MaterialTheme.colorScheme.primary)
            }
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FieldLabel("Note Title")
            OutlinedTextField(
                value = d.title,
                onValueChange = { t -> vm.changeDraft { it.copy(title = t) } },
                placeholder = { Text("My New Note") },
                textStyle = MaterialTheme.typography.bodyLarge,
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            // Formatting toolbar (B I U, lists) + "more" for pin / favourite / colour.
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FormatGlyph("B", FontWeight.Bold, null, null) { setContent(wrapSelection(content, "**")) }
                FormatGlyph("I", FontWeight.Normal, FontStyle.Italic, null) { setContent(wrapSelection(content, "*")) }
                FormatGlyph("U", FontWeight.Normal, null, TextDecoration.Underline) { setContent(wrapSelection(content, "__")) }
                FormatIcon(Icons.Filled.FormatListBulleted, "Bulleted list") { setContent(prefixLine(content, "\u2022 ")) }
                FormatIcon(Icons.Outlined.CheckBoxOutlineBlank, "Checklist") { setContent(prefixLine(content, CHECK_OFF)) }
                FormatIcon(Icons.Filled.FormatListNumbered, "Numbered list") { setContent(prefixLine(content, "1. ")) }
                FormatIcon(Icons.Filled.MoreHoriz, "More options") { showOptions = !showOptions }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            AnimatedVisibility(visible = showOptions) {
                SectionCard {
                    ToggleRow(Icons.Outlined.PushPin, "Pin Note", d.pinned) { on -> vm.changeDraft { it.copy(pinned = on) } }
                    ToggleRow(Icons.Outlined.StarBorder, "Add to Favorites", d.favorite) { on -> vm.changeDraft { it.copy(favorite = on) } }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Colour", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        NoteDotColors.forEachIndexed { i, color ->
                            val index = i + 1
                            val selected = d.colorIndex == index
                            Box(
                                modifier = Modifier.size(28.dp).clip(CircleShape).background(color)
                                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape) else Modifier)
                                    .clickable { vm.changeDraft { it.copy(colorIndex = if (selected) 0 else index) } },
                            )
                        }
                    }
                }
            }

            TextField(
                value = content,
                onValueChange = ::setContent,
                placeholder = { Text("Start writing your note here\u2026", fontSize = 16.sp) },
                textStyle = MaterialTheme.typography.bodyLarge,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            if (hero != null) {
                Box {
                    AttachmentImage(
                        file = vm.attachmentFile(hero),
                        modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(16.dp)),
                        maxPx = 1280,
                    )
                    Box(
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)).clickable { vm.removeAttachment(hero) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, contentDescription = "Remove image", tint = Color.White, modifier = Modifier.size(16.dp)) }
                }
            }

            FieldLabel("Add Tags")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                d.tags.forEachIndexed { i, tag ->
                    val (bg, fg) = tagColors(i)
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg)
                            .clickable { vm.changeDraft { n -> n.copy(tags = n.tags - tag) } }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tag, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Icon(Icons.Filled.Close, contentDescription = "Remove tag", tint = fg.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp).size(13.dp))
                    }
                }
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable { showTag = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Add, contentDescription = "Add tag", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp)) }
            }

            FieldLabel("Choose Folder")
            Box {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .clickable { folderMenu = true }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FolderIcon(d.folder, 26.dp)
                    Text(d.folder, modifier = Modifier.padding(start = 12.dp).weight(1f), fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                }
                DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }) {
                    folders.forEach { f ->
                        DropdownMenuItem(
                            text = { Text(f) },
                            leadingIcon = { FolderIcon(f, 24.dp) },
                            onClick = { vm.changeDraft { it.copy(folder = f) }; folderMenu = false },
                        )
                    }
                    DropdownMenuItem(text = { Text("+ New folder", color = MaterialTheme.colorScheme.primary) }, onClick = { folderMenu = false; newFolder = true })
                }
            }

            FieldLabel("Add Attachment")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AttachTile(Icons.Outlined.Image, "Image", Modifier.weight(1f)) {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                AttachTile(Icons.Outlined.Description, "Document", Modifier.weight(1f)) { documentPicker.launch(DocumentTypes) }
                AttachTile(Icons.Outlined.MusicNote, "Audio", Modifier.weight(1f)) { audioPicker.launch(arrayOf("audio/*")) }
                AttachTile(Icons.Filled.MoreHoriz, "More", Modifier.weight(1f), circled = true) { anyPicker.launch(arrayOf("*/*")) }
            }

            d.attachments.filterNot { it == hero }.forEach { a -> AttachmentRow(a, vm) }
            Spacer(Modifier.height(4.dp))
        }

        Button(
            onClick = { vm.closeEditor() },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).height(54.dp).navigationBarsPadding(),
        ) { Text("Save Note", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }

    if (newFolder) {
        TextInputDialog(
            title = "New folder", label = "Folder name", confirmText = "Create",
            onDismiss = { newFolder = false },
            onConfirm = { name ->
                val n = name.trim()
                if (n.isNotEmpty()) {
                    vm.addFolder(n)
                    vm.changeDraft { it.copy(folder = n) }
                }
                newFolder = false
            },
        )
    }
    if (showTag) {
        TextInputDialog(
            title = "Add tag", label = "Tag", confirmText = "Add",
            onDismiss = { showTag = false },
            onConfirm = { text ->
                val tag = text.trim()
                if (tag.isNotEmpty()) vm.changeDraft { n -> if (n.tags.any { it.equals(tag, true) }) n else n.copy(tags = n.tags + tag) }
                showTag = false
            },
        )
    }
}

@Composable
private fun FormatGlyph(label: String, weight: FontWeight, style: FontStyle?, decoration: TextDecoration?, onClick: () -> Unit) {
    Box(modifier = Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(
            label,
            fontSize = 19.sp,
            fontWeight = weight,
            fontStyle = style,
            textDecoration = decoration,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun FormatIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(modifier = Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun AttachTile(icon: ImageVector, label: String, modifier: Modifier, circled: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier = modifier.height(80.dp).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (circled) {
            Box(Modifier.size(26.dp).border(1.5.dp, MaterialTheme.colorScheme.onBackground, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(16.dp))
            }
        } else {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(26.dp))
        }
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun AttachmentRow(a: Attachment, vm: NotesViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (a.isImage) {
            AttachmentImage(vm.attachmentFile(a), Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)), maxPx = 256)
        } else {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(if (a.mime.startsWith("audio/")) Icons.Outlined.MusicNote else Icons.Outlined.AttachFile, contentDescription = null, tint = BrandBlue)
            }
        }
        Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
            Text(a.name, maxLines = 1, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
            Text(formatSize(a.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { vm.removeAttachment(a) }) { Icon(Icons.Filled.Close, contentDescription = "Remove attachment") }
    }
}

@Composable
fun ToggleRow(icon: ImageVector, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, modifier = Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
