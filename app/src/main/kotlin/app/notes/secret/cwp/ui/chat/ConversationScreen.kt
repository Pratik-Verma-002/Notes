package app.notes.secret.cwp.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.notes.secret.cwp.chat.VoiceRecorder
import app.notes.secret.cwp.chat.preview
import kotlinx.coroutines.delay
import java.io.File
import app.notes.secret.cwp.chat.ChatMessage
import app.notes.secret.cwp.chat.ConversationViewModel
import app.notes.secret.cwp.chat.MessageStatus
import app.notes.secret.cwp.chat.QUICK_REACTIONS
import app.notes.secret.cwp.chat.status
import app.notes.secret.cwp.ui.Avatar
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.formatNoteDate
import app.notes.secret.cwp.ui.glass.GlassContextMenu
import app.notes.secret.cwp.ui.glass.MenuAction
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun timeOf(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))

private fun dayOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
fun ConversationScreen(vm: ConversationViewModel, onBack: () -> Unit, onCall: (video: Boolean) -> Unit = {}) {
    val messages by vm.messages.collectAsState()
    val profile by vm.profile.collectAsState()
    val replyTo by vm.replyTo.collectAsState()
    val editing by vm.editing.collectAsState()
    val error by vm.error.collectAsState()
    val uploading by vm.uploading.collectAsState()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var draft by rememberSaveable { mutableStateOf("") }
    val name = profile?.fullName?.ifBlank { null } ?: profile?.username ?: "Chat"

    // Editing a message puts its text in the composer.
    LaunchedEffect(editing?.id) { editing?.let { draft = it.text } }

    // Keep the newest message in view when a new one arrives and the user is already near the bottom.
    LaunchedEffect(messages.firstOrNull()?.id) {
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
    // Infinite scroll upwards: reaching the oldest loaded message fetches the next page.
    LaunchedEffect(listState, messages.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collect { last ->
            if (last != null && last >= messages.lastIndex && messages.isNotEmpty()) vm.loadOlder()
        }
    }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground) }
            Avatar(name, 42.dp)
            Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                profile?.username?.let { Text("@$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            IconButton(onClick = { onCall(false) }) { Icon(Icons.Outlined.Call, contentDescription = "Voice call", tint = BrandBlue) }
            IconButton(onClick = { onCall(true) }) { Icon(Icons.Outlined.Videocam, contentDescription = "Video call", tint = BrandBlue) }
        }

        error?.let {
            Text(
                it, color = DangerRed, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().clickable { vm.clearError() }.background(DangerRed.copy(alpha = 0.08f)).padding(10.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(messages, key = { it.id }) { m ->
                val index = messages.indexOf(m)
                val older = messages.getOrNull(index + 1)
                val newDay = older == null || dayOf(older.createdAt) != dayOf(m.createdAt)
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (newDay) DateChip(formatNoteDate(m.createdAt, withTime = false))
                    MessageRow(
                        m = m, vm = vm, mine = m.senderId == vm.myUid, myUid = vm.myUid,
                        onReact = { vm.react(m, it) }, onReply = { vm.reply(m) },
                        onEdit = { vm.startEdit(m) }, onDelete = { vm.delete(m) },
                    )
                }
            }
        }

        // Reply / edit banner above the composer
        val banner = editing ?: replyTo
        if (banner != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).height(32.dp).background(BrandBlue, CircleShape))
                Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(if (editing != null) "Editing message" else "Replying to ${if (banner.senderId == vm.myUid) "yourself" else name}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue)
                    Text(banner.preview(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { if (editing != null) { vm.startEdit(null); draft = "" } else vm.reply(null) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (uploading > 0) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        Composer(
            text = draft, onChange = { draft = it },
            onSend = { vm.send(draft); draft = "" },
            onPick = { uri -> vm.sendUri(context.contentResolver, uri) },
            onVoice = { file, ms -> vm.sendVoice(file, ms) },
        )
    }
}

@Composable
private fun DateChip(text: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    m: ChatMessage,
    vm: ConversationViewModel,
    mine: Boolean,
    myUid: String,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val canAct = !m.deleted && !m.pending

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Box {
            Bubble(
                m = m, vm = vm, mine = mine,
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = { if (canAct) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true } },
                ),
            )
            GlassContextMenu(
                expanded = menu,
                onDismiss = { menu = false },
                alignEnd = mine,
                header = {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        QUICK_REACTIONS.forEach { e ->
                            Text(
                                e, fontSize = 24.sp,
                                modifier = Modifier.clip(CircleShape).clickable { menu = false; onReact(e) }
                                    .background(if (m.reactions[myUid] == e) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(6.dp),
                            )
                        }
                    }
                },
                actions = buildList {
                    add(MenuAction("Reply", Icons.AutoMirrored.Outlined.Reply) { onReply() })
                    if (!m.isMedia) add(MenuAction("Copy", Icons.Outlined.ContentCopy) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("message", m.text))
                    })
                    if (mine) {
                        if (!m.isMedia) add(MenuAction("Edit", Icons.Outlined.Edit) { onEdit() })
                        add(MenuAction("Delete for everyone", Icons.Outlined.Delete, danger = true) { onDelete() })
                    }
                },
            )
        }
        if (m.reactions.isNotEmpty()) {
            val grouped = m.reactions.values.groupingBy { it }.eachCount()
            Row(modifier = Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                grouped.forEach { (emoji, count) ->
                    Text(
                        if (count > 1) "$emoji $count" else emoji, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, vm: ConversationViewModel, mine: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = if (mine) 4.dp else 18.dp, bottomStart = if (mine) 18.dp else 4.dp)
    val textColor = if (mine) Color.White else MaterialTheme.colorScheme.onSurface
    val subtle = if (mine) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    val base = modifier.widthIn(max = 300.dp).clip(shape)
    val styled = if (mine) base.background(Brush.linearGradient(listOf(BrandBlue, Color(0xFF3D86FF))))
    else base.background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

    Column(modifier = styled.padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (m.replyText != null && !m.deleted) {
            Row(
                modifier = Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (mine) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.background.copy(alpha = 0.6f)).padding(8.dp),
            ) {
                Box(Modifier.width(3.dp).height(30.dp).background(if (mine) Color.White else BrandBlue, CircleShape))
                Text(m.replyText, fontSize = 12.sp, color = subtle, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (m.deleted) {
            Text("This message was deleted", fontSize = 14.sp, fontStyle = FontStyle.Italic, color = subtle)
        } else if (m.isMedia) {
            MediaContent(m, vm, textColor, subtle)
        } else {
            Text(m.text, fontSize = 16.sp, lineHeight = 22.sp, color = textColor)
        }
        Row(modifier = Modifier.align(Alignment.End).padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (m.edited && !m.deleted) Text("edited", fontSize = 10.sp, color = subtle)
            Text(timeOf(m.createdAt), fontSize = 10.sp, color = subtle)
            if (mine) {
                when (m.status()) {
                    MessageStatus.Sending -> Icon(Icons.Outlined.Schedule, contentDescription = "Sending", tint = subtle, modifier = Modifier.size(13.dp))
                    MessageStatus.Sent -> Icon(Icons.Filled.Done, contentDescription = "Sent", tint = subtle, modifier = Modifier.size(14.dp))
                    MessageStatus.Delivered -> Icon(Icons.Filled.DoneAll, contentDescription = "Delivered", tint = subtle, modifier = Modifier.size(14.dp))
                    MessageStatus.Read -> Icon(Icons.Filled.DoneAll, contentDescription = "Read", tint = Color(0xFF9BE7FF), modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun Composer(text: String, onChange: (String) -> Unit, onSend: () -> Unit, onPick: (Uri) -> Unit, onVoice: (File, Long) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var menu by remember { mutableStateOf(false) }
    var micError by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) onPick(uri) }

    fun startRecording() {
        micError = null
        if (recorder.start()) recording = true else micError = "Couldn't start recording. Is the microphone in use?"
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else micError = "Allow the microphone to record voice messages."
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LaunchedEffect(recording) { while (recording) { elapsed = recorder.elapsedMs(); delay(200) } }

    micError?.let { Text(it, color = DangerRed, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp)) }

    if (recording) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(scheme.surfaceVariant).clickable { recorder.cancel(); recording = false }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Delete, contentDescription = "Discard recording", tint = DangerRed)
            }
            Row(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(scheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(DangerRed, CircleShape))
                Text("Recording  %d:%02d".format(elapsed / 60000, (elapsed / 1000) % 60), color = scheme.onSurface, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).background(BrandBlue).clickable {
                    recording = false
                    val r = recorder.finish()
                    if (r != null) onVoice(r.first, r.second) else micError = "Recording was too short."
                },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice message", tint = Color.White, modifier = Modifier.size(22.dp)) }
        }
        return
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).background(scheme.surfaceVariant).clickable { menu = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.AttachFile, contentDescription = "Attach", tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Photo") }, onClick = { menu = false; picker.launch("image/*") })
                DropdownMenuItem(text = { Text("Video") }, onClick = { menu = false; picker.launch("video/*") })
                DropdownMenuItem(text = { Text("Audio") }, onClick = { menu = false; picker.launch("audio/*") })
                DropdownMenuItem(text = { Text("File") }, onClick = { menu = false; picker.launch("*/*") })
            }
        }
        Box(
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(scheme.surfaceVariant)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            BasicTextField(
                value = text, onValueChange = { if (it.length <= 4000) onChange(it) },
                textStyle = TextStyle(color = scheme.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(scheme.primary),
                maxLines = 5, modifier = Modifier.fillMaxWidth(),
            )
            if (text.isEmpty()) Text("Message", color = scheme.onSurfaceVariant, fontSize = 16.sp)
        }
        val hasText = text.isNotBlank()
        Box(
            modifier = Modifier.size(48.dp).clip(CircleShape).background(BrandBlue).clickable {
                if (hasText) onSend()
                else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                else micPermission.launch(Manifest.permission.RECORD_AUDIO)
            },
            contentAlignment = Alignment.Center,
        ) {
            if (hasText) Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(22.dp))
            else Icon(Icons.Filled.Mic, contentDescription = "Record voice message", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}
