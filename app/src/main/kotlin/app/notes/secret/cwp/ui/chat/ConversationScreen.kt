package app.notes.secret.cwp.ui.chat

import app.notes.secret.cwp.ui.VerifiedBadge
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.ceil
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.notes.secret.cwp.chat.ChatMessage
import app.notes.secret.cwp.chat.ConversationViewModel
import app.notes.secret.cwp.chat.MessageStatus
import app.notes.secret.cwp.chat.QUICK_REACTIONS
import app.notes.secret.cwp.chat.VoiceRecorder
import app.notes.secret.cwp.privatespace.PrivateSpaceSession
import app.notes.secret.cwp.chat.preview
import app.notes.secret.cwp.chat.status
import app.notes.secret.cwp.ui.Avatar
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.formatNoteDate
import app.notes.secret.cwp.ui.glass.GlassContextMenu
import app.notes.secret.cwp.ui.glass.MenuAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun timeOf(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))

private fun dayOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/** Widest a bubble may be: 80% of the screen width, so the chat fits small phones and tablets alike. */
internal val LocalBubbleMax = compositionLocalOf { 280.dp }

/** Lets media bubbles pause the auto-lock while another app is opened. */
internal val LocalPrivateSession = staticCompositionLocalOf<PrivateSpaceSession?> { null }

@Composable
fun ConversationScreen(vm: ConversationViewModel, onBack: () -> Unit, onCall: (video: Boolean) -> Unit = {}, session: PrivateSpaceSession? = null) {
    val messages by vm.messages.collectAsState()
    val profile by vm.profile.collectAsState()
    val replyTo by vm.replyTo.collectAsState()
    val editing by vm.editing.collectAsState()
    val error by vm.error.collectAsState()
    val uploading by vm.uploading.collectAsState()
    val uploadUi by vm.uploadUi.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val loadingOlder by vm.loadingOlderMessages.collectAsState()
    val olderFailed by vm.olderFailed.collectAsState()
    val endReached by vm.endReached.collectAsState()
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

    Column(modifier = Modifier.fillMaxSize().chatWallpaper().systemBarsPadding().imePadding()) {
        ChatHeader(name = name, peerUid = vm.otherUid, username = profile?.username, onBack = onBack, onCall = onCall)

        error?.let {
            Text(
                it, color = DangerRed, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().clickable { vm.clearError() }.background(DangerRed.copy(alpha = 0.08f)).padding(10.dp),
            )
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val bubbleMax = maxWidth * 0.8f
            CompositionLocalProvider(LocalBubbleMax provides bubbleMax, LocalPrivateSession provides session) {
                when {
                    !loaded && messages.isEmpty() -> MessageSkeleton(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
                    loaded && messages.isEmpty() && (endReached || !loadingOlder) && !olderFailed -> Column(
                        Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("\uD83D\uDC4B", fontSize = 42.sp)
                        Text("No messages yet", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 8.dp))
                        Text("Say hello to $name.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        reverseLayout = true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        itemsIndexed(messages, key = { _, m -> m.id }) { index, m ->
                            val older = messages.getOrNull(index + 1)
                            val newer = messages.getOrNull(index - 1)
                            val newDay = older == null || dayOf(older.createdAt) != dayOf(m.createdAt)
                            val firstOfGroup = older == null || newDay || older.senderId != m.senderId
                            Column(modifier = Modifier.fillMaxWidth().padding(top = if (firstOfGroup && !newDay) 6.dp else 0.dp)) {
                                if (newDay) DateChip(formatNoteDate(m.createdAt, withTime = false))
                                MessageRow(
                                    m = m, vm = vm, mine = m.senderId == vm.myUid, myUid = vm.myUid,
                                    onReact = { vm.react(m, it) }, onReply = { vm.reply(m) },
                                    onEdit = { vm.startEdit(m) }, onDelete = { vm.delete(m) },
                                )
                            }
                        }
                        item(key = "older-footer") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                                when {
                                    loadingOlder -> DotsLoader()
                                    olderFailed -> Text(
                                        "Couldn't load older messages \u2022 Tap to retry", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue,
                                        modifier = Modifier.clip(RoundedCornerShape(50)).background(BrandBlue.copy(alpha = 0.10f)).clickable { vm.retryOlder() }.padding(horizontal = 14.dp, vertical = 8.dp),
                                    )
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }
            val showDown by remember { derivedStateOf { listState.firstVisibleItemIndex > 4 } }
            if (showDown) {
                val scope = rememberCoroutineScope()
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(14.dp).size(42.dp).shadow(6.dp, CircleShape, clip = false).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface).clickable { scope.launch { listState.animateScrollToItem(0) } },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.KeyboardArrowDown, "Scroll to latest", tint = BrandBlue) }
            }
        }

        // Reply / edit banner above the composer
        val banner = editing ?: replyTo
        if (banner != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(4.dp).height(34.dp).background(BrandBlue, CircleShape))
                Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(if (editing != null) "Editing message" else "Replying to ${if (banner.senderId == vm.myUid) "yourself" else name}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                    Text(banner.preview(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { if (editing != null) { vm.startEdit(null); draft = "" } else vm.reply(null) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Photos and files get the popup; quick voice messages only get a small "sending" chip.
        uploadUi?.let { UploadDialog(it, onCancel = { vm.cancelUploads() }) }
        if (uploading > 0 && uploadUi == null) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(50)).background(BrandBlue.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrandSpinner(16.dp)
                Text(if (uploading > 1) "Sending $uploading attachments\u2026" else "Sending attachment\u2026", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue)
            }
        }
        Composer(
            text = draft, onChange = { draft = it },
            session = session,
            onSend = { vm.send(draft); draft = "" },
            onPick = { uri ->
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                vm.sendUri(context.contentResolver, uri, lowRam = am.isLowRamDevice || am.memoryClass <= 128)
            },
            onVoice = { file, ms -> vm.sendVoice(file, ms) },
        )
    }
}

@Composable
private fun ChatHeader(name: String, peerUid: String, username: String?, onBack: () -> Unit, onCall: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground) }
        Avatar(name, 42.dp)
        Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                VerifiedBadge(peerUid)
            }
            username?.let { Text("@$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
        HeaderAction(Icons.Outlined.Call, "Voice call") { onCall(false) }
        Spacer(Modifier.width(6.dp))
        HeaderAction(Icons.Outlined.Videocam, "Video call") { onCall(true) }
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
private fun HeaderAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(BrandBlue.copy(alpha = 0.12f)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = BrandBlue, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun DateChip(text: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 5.dp),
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
                    Row(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                        QUICK_REACTIONS.forEach { e ->
                            Text(
                                e, fontSize = 22.sp,
                                modifier = Modifier.clip(CircleShape).clickable { menu = false; onReact(e) }
                                    .background(if (m.reactions[myUid] == e) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(5.dp),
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
            Row(modifier = Modifier.padding(top = 2.dp, start = 6.dp, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                grouped.forEach { (emoji, count) ->
                    Text(
                        if (count > 1) "$emoji $count" else emoji, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, vm: ConversationViewModel, mine: Boolean, modifier: Modifier = Modifier) {
    val look = chatColors()
    val shape = RoundedCornerShape(topStart = if (mine) 14.dp else 4.dp, topEnd = if (mine) 4.dp else 14.dp, bottomEnd = 14.dp, bottomStart = 14.dp)
    val textColor = look.text
    val subtle = look.meta
    val meta: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (m.edited && !m.deleted) Text("edited", fontSize = 10.sp, color = subtle, maxLines = 1)
            Text(timeOf(m.createdAt), fontSize = 11.sp, color = subtle, maxLines = 1)
            if (mine) {
                when (m.status()) {
                    MessageStatus.Sending -> Icon(Icons.Outlined.Schedule, contentDescription = "Sending", tint = subtle, modifier = Modifier.size(13.dp))
                    MessageStatus.Sent -> Icon(Icons.Filled.Done, contentDescription = "Sent", tint = subtle, modifier = Modifier.size(15.dp))
                    MessageStatus.Delivered -> Icon(Icons.Filled.DoneAll, contentDescription = "Delivered", tint = subtle, modifier = Modifier.size(15.dp))
                    MessageStatus.Read -> Icon(Icons.Filled.DoneAll, contentDescription = "Read", tint = Color(0xFF53BDEB), modifier = Modifier.size(15.dp))
                }
            }
        }
    }

    Column(
        modifier = modifier.widthIn(max = LocalBubbleMax.current).shadow(1.dp, shape, clip = false).clip(shape)
            .background(if (mine) look.mine else look.theirs).padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 5.dp),
    ) {
        if (m.replyText != null && !m.deleted) {
            Row(modifier = Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.06f)).padding(7.dp)) {
                Box(Modifier.width(3.dp).height(30.dp).background(BrandBlue, CircleShape))
                Text(m.replyText, fontSize = 12.sp, color = subtle, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (m.isMedia && !m.deleted) {
            MediaContent(m, vm, textColor, subtle)
            Box(Modifier.align(Alignment.End).padding(top = 2.dp)) { meta() }
        } else {
            TextWithMeta(
                text = if (m.deleted) "This message was deleted" else m.text,
                style = TextStyle(
                    fontSize = 16.sp, lineHeight = 21.sp, color = if (m.deleted) subtle else textColor,
                    fontStyle = if (m.deleted) FontStyle.Italic else FontStyle.Normal,
                ),
                meta = meta,
            )
        }
    }
}

/**
 * Message text with the time beside it: on the last line when there is room, otherwise on its own line. The bubble
 * is only as wide as that needs, so short messages aren't squeezed and longer ones aren't stretched.
 */
@Composable
private fun TextWithMeta(text: String, style: TextStyle, meta: @Composable () -> Unit) {
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Layout(
        content = {
            Text(text, style = style, onTextLayout = { textLayout = it })
            Box { meta() }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val body = measurables[0].measure(loose)
        val info = measurables[1].measure(loose)
        val gap = 8.dp.roundToPx()
        val layout = textLayout
        val lastLine = if (layout != null && layout.lineCount > 0) ceil(layout.getLineRight(layout.lineCount - 1)).toInt() else body.width
        val inline = lastLine + gap + info.width <= constraints.maxWidth
        val width = if (inline) maxOf(body.width, lastLine + gap + info.width) else maxOf(body.width, info.width)
        val height = if (inline) maxOf(body.height, info.height) else body.height + info.height
        layout(width, height) {
            body.placeRelative(0, 0)
            // Slightly below the text's middle, like a footnote.
            info.placeRelative(width - info.width, height - info.height)
        }
    }
}

private class ChatColors(val wallpaper: Color, val doodle: Color, val mine: Color, val theirs: Color, val text: Color, val meta: Color)

/** The default chat look: warm paper with a faint pattern, green bubbles for you, white for the other person. */
@Composable
private fun chatColors(): ChatColors =
    if (app.notes.secret.cwp.ui.isDarkColors) {
        ChatColors(Color(0xFF0B141A), Color.White.copy(alpha = 0.035f), Color(0xFF005C4B), Color(0xFF202C33), Color(0xFFE9EDEF), Color(0xFF9DB0BA))
    } else {
        ChatColors(Color(0xFFEFE7DD), Color(0xFF6B5B45).copy(alpha = 0.09f), Color(0xFFD9FDD3), Color.White, Color(0xFF111B21), Color(0xFF667781))
    }

/** Simple original doodles (bubbles, notes, hearts, dots) repeated over the wallpaper colour. */
@Composable
private fun Modifier.chatWallpaper(): Modifier {
    val look = chatColors()
    return this.background(look.wallpaper).drawBehind {
        val cell = 72.dp.toPx()
        val line = Stroke(width = 1.4.dp.toPx())
        val r = 9.dp.toPx()
        var row = 0
        var y = cell / 2
        while (y < size.height) {
            var x = if (row % 2 == 0) cell / 3 else cell * 0.83f
            var col = 0
            while (x < size.width) {
                when ((row * 3 + col) % 4) {
                    0 -> {
                        drawRoundRect(look.doodle, Offset(x - r, y - r * 0.8f), Size(r * 2, r * 1.5f), CornerRadius(r * 0.6f), style = line)
                        drawLine(look.doodle, Offset(x - r * 0.4f, y + r * 0.7f), Offset(x - r * 0.9f, y + r * 1.2f), line.width)
                    }
                    1 -> {
                        drawCircle(look.doodle, r, Offset(x, y), style = line)
                        drawLine(look.doodle, Offset(x, y), Offset(x, y - r * 0.55f), line.width)
                        drawLine(look.doodle, Offset(x, y), Offset(x + r * 0.45f, y), line.width)
                    }
                    2 -> {
                        drawRoundRect(look.doodle, Offset(x - r * 0.75f, y - r), Size(r * 1.5f, r * 2), CornerRadius(r * 0.25f), style = line)
                        for (i in -1..1) drawLine(look.doodle, Offset(x - r * 0.4f, y + i * r * 0.45f), Offset(x + r * 0.4f, y + i * r * 0.45f), line.width)
                    }
                    else -> for (i in -1..1) drawCircle(look.doodle, r * 0.18f, Offset(x + i * r * 0.6f, y))
                }
                x += cell
                col++
            }
            y += cell * 0.82f
            row++
        }
    }
}

/** Live loudness bars while recording: new bars enter on the right and scroll left. */
@Composable
private fun LiveWave(levels: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val barW = 3.dp.toPx()
        val gap = 3.dp.toPx()
        val step = barW + gap
        val fit = (size.width / step).toInt().coerceAtLeast(1)
        val visible = levels.takeLast(fit)
        val startX = size.width - visible.size * step
        visible.forEachIndexed { i, level ->
            val h = (size.height * level.coerceIn(0f, 1f)).coerceAtLeast(4.dp.toPx())
            drawRoundRect(
                color = color, topLeft = Offset(startX + i * step, (size.height - h) / 2f),
                size = Size(barW, h), cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
private fun Composer(text: String, onChange: (String) -> Unit, session: PrivateSpaceSession?, onSend: () -> Unit, onPick: (Uri) -> Unit, onVoice: (File, Long) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var menu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var micError by remember { mutableStateOf<String?>(null) }
    val levels = remember { mutableStateListOf<Float>() }
    // Pickers send this app to the background; the Private Space must not lock while the person is choosing.
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        session?.endExternalPick()
        if (uri != null) onPick(uri)
    }
    // Gallery-style picker (photos and videos, several at once). Falls back to the system picker on older phones.
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        session?.endExternalPick()
        uris.forEach { onPick(it) }
    }
    fun openGallery(kind: androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VisualMediaType) {
        session?.beginExternalPick()
        galleryPicker.launch(androidx.activity.result.PickVisualMediaRequest(kind))
    }
    fun openFiles(mime: String) {
        session?.beginExternalPick()
        filePicker.launch(mime)
    }

    fun startRecording() {
        micError = null
        levels.clear()
        if (recorder.start()) recording = true else micError = "Couldn't start recording. Is the microphone in use?"
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else micError = "Allow the microphone to record voice messages."
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LaunchedEffect(recording) {
        while (recording) {
            elapsed = recorder.elapsedMs()
            levels.add(recorder.amplitude())
            if (levels.size > 120) levels.removeAt(0)
            delay(70)
        }
    }

    micError?.let { Text(it, color = DangerRed, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 16.dp)) }

    val hasText = text.isNotBlank()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (recording) {
            Box(
                modifier = Modifier.size(52.dp).clip(CircleShape).background(scheme.surfaceVariant).clickable { recorder.cancel(); recording = false },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Delete, contentDescription = "Discard recording", tint = DangerRed, modifier = Modifier.size(24.dp)) }
            Row(
                modifier = Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(26.dp)).background(scheme.surfaceVariant)
                    .border(1.5.dp, DangerRed.copy(alpha = 0.5f), RoundedCornerShape(26.dp)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val pulse = rememberInfiniteTransition(label = "rec")
                val dotAlpha by pulse.animateFloat(0.25f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "dot")
                Box(Modifier.size(11.dp).alpha(dotAlpha).background(DangerRed, CircleShape))
                Text(
                    "%d:%02d".format(elapsed / 60000, (elapsed / 1000) % 60), color = scheme.onSurface, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp, end = 12.dp),
                )
                LiveWave(levels, BrandBlue, Modifier.weight(1f).height(34.dp))
            }
        } else {
            Row(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(scheme.surface)
                    .border(1.5.dp, if (focused) BrandBlue else scheme.outlineVariant, RoundedCornerShape(26.dp)).padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = "Attach", tint = scheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(18.dp)) {
                        DropdownMenuItem(text = { Text("Photos & videos", fontWeight = FontWeight.Medium) }, leadingIcon = { Icon(Icons.Outlined.Image, null) }, onClick = { menu = false; openGallery(ActivityResultContracts.PickVisualMedia.ImageAndVideo) })
                        DropdownMenuItem(text = { Text("Audio", fontWeight = FontWeight.Medium) }, leadingIcon = { Icon(Icons.Outlined.Audiotrack, null) }, onClick = { menu = false; openFiles("audio/*") })
                        DropdownMenuItem(text = { Text("File", fontWeight = FontWeight.Medium) }, leadingIcon = { Icon(Icons.Outlined.Description, null) }, onClick = { menu = false; openFiles("*/*") })
                    }
                }
                Box(modifier = Modifier.weight(1f).padding(vertical = 14.dp)) {
                    BasicTextField(
                        value = text, onValueChange = { if (it.length <= 4000) onChange(it) },
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(scheme.primary),
                        maxLines = 6, modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                    )
                    if (text.isEmpty()) Text("Message", color = scheme.onSurfaceVariant, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // One round button that turns from microphone into send (and back) with a pop animation.
        Box(
            modifier = Modifier.size(52.dp).shadow(6.dp, CircleShape, clip = false).clip(CircleShape)
                .background(Brush.linearGradient(listOf(BrandBlue, Color(0xFF3D86FF)))).clickable {
                    when {
                        recording -> {
                            recording = false
                            val r = recorder.finish()
                            if (r != null) onVoice(r.first, r.second) else micError = "Recording was too short."
                        }
                        hasText -> onSend()
                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> startRecording()
                        else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = hasText || recording,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(tween(200), initialScale = 0.3f)) togetherWith (fadeOut(tween(90)) + scaleOut(tween(120), targetScale = 0.3f))
                },
                label = "send-or-mic",
            ) { showSend ->
                if (showSend) Icon(Icons.AutoMirrored.Filled.Send, contentDescription = if (recording) "Send voice message" else "Send", tint = Color.White, modifier = Modifier.size(24.dp))
                else Icon(Icons.Filled.Mic, contentDescription = "Record voice message", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}
