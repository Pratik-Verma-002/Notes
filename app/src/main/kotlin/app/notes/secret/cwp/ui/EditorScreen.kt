package app.notes.secret.cwp.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: NotesViewModel) {
    val draft by vm.draft.collectAsState()
    val isNew by vm.draftIsNew.collectAsState()
    val folders by vm.folders.collectAsState()
    val d = draft ?: return

    var content by remember(d.id) { mutableStateOf(TextFieldValue(d.content)) }
    var showFolders by remember { mutableStateOf(false) }
    var showTag by remember { mutableStateOf(false) }

    BackHandler { vm.closeEditor() }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addAttachment(uri)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addAttachment(uri)
    }

    fun setContent(v: TextFieldValue) {
        content = v
        vm.changeDraft { it.copy(content = v.text) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(if (isNew) "Add Note" else "Edit Note", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = MaterialTheme.colorScheme.onBackground),
                navigationIcon = {
                    IconButton(onClick = { vm.closeEditor() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    Box(
                        modifier = Modifier.padding(end = 12.dp).size(36.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary).clickable { vm.closeEditor() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Check, contentDescription = "Save", tint = Color.White, modifier = Modifier.size(20.dp)) }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(
                value = d.title,
                onValueChange = { t -> vm.changeDraft { it.copy(title = t) } },
                placeholder = { Text("Note Title\u2026", fontSize = 18.sp) },
                textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = content,
                onValueChange = ::setContent,
                placeholder = { Text("Write your note here\u2026") },
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                minLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            // Formatting toolbar: inserts simple markers that the detail screen renders.
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ToolbarButton(Icons.Filled.FormatBold, "Bold") { setContent(wrapSelection(content, "**")) }
                ToolbarButton(Icons.Filled.FormatItalic, "Italic") { setContent(wrapSelection(content, "*")) }
                ToolbarButton(Icons.Filled.FormatUnderlined, "Underline") { setContent(wrapSelection(content, "__")) }
                ToolbarButton(Icons.Filled.FormatListBulleted, "Bulleted list") { setContent(prefixLine(content, "\u2022 ")) }
                ToolbarButton(Icons.Filled.FormatListNumbered, "Numbered list") { setContent(prefixLine(content, "1. ")) }
                ToolbarButton(Icons.Outlined.CheckBoxOutlineBlank, "Checklist") { setContent(prefixLine(content, CHECK_OFF)) }
            }

            // Colour dots
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                NoteDotColors.forEachIndexed { i, color ->
                    val index = i + 1
                    val selected = d.colorIndex == index
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(color)
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape) else Modifier)
                            .clickable { vm.changeDraft { it.copy(colorIndex = if (selected) 0 else index) } },
                    )
                }
            }

            SectionCard {
                SettingRow(icon = Icons.Outlined.Folder, title = "Folder", onClick = null)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showFolders = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = BrandBlue)
                    Text(d.folder, modifier = Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            SectionCard {
                Text("Tags", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 14.dp), color = MaterialTheme.colorScheme.onSurface)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    d.tags.forEach { tag ->
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable { vm.changeDraft { n -> n.copy(tags = n.tags - tag) } }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tag, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp)
                            Icon(Icons.Filled.Close, contentDescription = "Remove tag", tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                        }
                    }
                    Box(
                        modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clickable { showTag = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Add, contentDescription = "Add tag", tint = BrandBlue, modifier = Modifier.size(18.dp)) }
                }
            }

            SectionCard {
                ToggleRow(Icons.Outlined.PushPin, "Pin Note", d.pinned) { on -> vm.changeDraft { it.copy(pinned = on) } }
                ToggleRow(Icons.Outlined.StarBorder, "Add to Favorites", d.favorite) { on -> vm.changeDraft { it.copy(favorite = on) } }
                SettingRow(Icons.Outlined.Image, "Add Image") {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                SettingRow(Icons.Outlined.AttachFile, "Add Attachment") { filePicker.launch(arrayOf("*/*")) }
            }

            d.attachments.forEach { a ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (a.isImage) {
                        AttachmentImage(vm.attachmentFile(a), Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)), maxPx = 256)
                    } else {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = BrandBlue)
                        }
                    }
                    Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(a.name, maxLines = 1, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                        Text(formatSize(a.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.removeAttachment(a) }) { Icon(Icons.Filled.Close, contentDescription = "Remove attachment") }
                }
            }

            Button(
                onClick = { vm.closeEditor() },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) { Text("Save Note", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showFolders) {
        FolderPickerDialog(
            folders = folders,
            selected = d.folder,
            onPick = { f -> vm.changeDraft { it.copy(folder = f) }; showFolders = false },
            onNew = { f -> vm.addFolder(f); vm.changeDraft { it.copy(folder = f.trim().ifEmpty { it.folder }) }; showFolders = false },
            onDismiss = { showFolders = false },
        )
    }
    if (showTag) {
        TextInputDialog(
            title = "Add tag",
            label = "Tag",
            confirmText = "Add",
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
private fun ToolbarButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onSurface) }
}

@Composable
fun ToggleRow(icon: ImageVector, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, modifier = Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Row with leading icon, title and chevron. Pass `onClick = null` to render a plain section header row. */
@Composable
fun SettingRow(icon: ImageVector, title: String, value: String? = null, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, modifier = Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        if (value != null) Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
        if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun FolderPickerDialog(
    folders: List<String>,
    selected: String,
    onPick: (String) -> Unit,
    onNew: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog("New folder", "Folder name", "Create", onDismiss = { creating = false }, onConfirm = { name ->
            if (name.isNotBlank()) {
                onNew(name)
            } else {
                creating = false
            }
        })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose folder") },
        text = {
            Column {
                folders.forEach { f ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(f) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = f == selected, onClick = { onPick(f) })
                        Text(f, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                TextButton(onClick = { creating = true }) { Text("+ New folder") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
