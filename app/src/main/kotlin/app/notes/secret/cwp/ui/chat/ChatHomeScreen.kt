package app.notes.secret.cwp.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.chat.ChatListViewModel
import app.notes.secret.cwp.chat.ChatSummary
import app.notes.secret.cwp.ui.Avatar
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.EmptyState
import app.notes.secret.cwp.ui.Pill
import app.notes.secret.cwp.ui.SoftSearchField
import app.notes.secret.cwp.ui.formatNoteDate
import app.notes.secret.cwp.ui.glass.GlassContextMenu
import app.notes.secret.cwp.ui.glass.GlassIconButton
import app.notes.secret.cwp.ui.glass.MenuAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun chatTime(ms: Long): String {
    if (ms <= 0L) return ""
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(ms).atZone(zone)
    val today = LocalDate.now(zone)
    return when {
        dt.toLocalDate() == today -> dt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
        dt.toLocalDate() == today.minusDays(1) -> "Yesterday"
        else -> dt.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatHomeScreen(
    vm: ChatListViewModel,
    onOpenChat: (ChatSummary) -> Unit,
    onNewChat: () -> Unit,
    onSettings: () -> Unit,
    onExitToNotes: () -> Unit,
    /** True when shown as a tab above the bottom bar: it then only pads for the status bar. */
    embedded: Boolean = false,
) {
    val chats by vm.chats.collectAsState()
    val profiles by vm.profiles.collectAsState()
    val error by vm.error.collectAsState()
    var query by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current

    val visible = chats
        .filter { it.archived == showArchived }
        .filter {
            val p = profiles[it.otherUid]
            query.isBlank() || p?.fullName.orEmpty().contains(query, true) || p?.username.orEmpty().contains(query, true) || it.lastText.contains(query, true)
        }
        .sortedWith(compareByDescending<ChatSummary> { it.pinned }.thenByDescending { it.updatedAt })

    Column(modifier = Modifier.fillMaxSize().then(if (embedded) Modifier.statusBarsPadding() else Modifier.systemBarsPadding()).padding(horizontal = 16.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Private Chat", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Outlined.Add, "New chat", onNewChat, tint = BrandBlue)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Outlined.Settings, "Chat settings", onSettings)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.AutoMirrored.Outlined.ExitToApp, "Lock and return to Notes", onExitToNotes)
        }
        SoftSearchField(value = query, onChange = { query = it }, placeholder = "Search chats\u2026")
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Pill("Chats", !showArchived, { showArchived = false })
            Pill("Archived", showArchived, { showArchived = true })
        }
        if (error != null) {
            Text(error.orEmpty(), color = DangerRed, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (visible.isEmpty()) {
            EmptyState(
                if (query.isNotBlank()) "No chats match your search."
                else if (showArchived) "No archived chats."
                else "No chats yet.\nTap + and find someone by their exact username."
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible, key = { it.id }) { c ->
                    val p = profiles[c.otherUid]
                    val name = p?.fullName?.ifBlank { null } ?: p?.username ?: "Loading\u2026"
                    Box {
                        ChatRow(
                            name = name,
                            preview = if (c.lastText.isEmpty()) "No messages yet" else (if (c.lastSenderId == vm.myUid) "You: " else "") + c.lastText,
                            time = chatTime(c.updatedAt),
                            unread = c.unread,
                            pinned = c.pinned,
                            muted = c.muted,
                            onClick = { onOpenChat(c) },
                            onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menuFor = c.id },
                        )
                        GlassContextMenu(
                            expanded = menuFor == c.id,
                            onDismiss = { menuFor = null },
                            alignEnd = false,
                            actions = listOf(
                                MenuAction(if (c.pinned) "Unpin chat" else "Pin chat", if (c.pinned) Icons.Outlined.PushPin else Icons.Filled.PushPin) { vm.setPinned(c, !c.pinned) },
                                MenuAction(if (c.muted) "Unmute" else "Mute", if (c.muted) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff) { vm.setMuted(c, !c.muted) },
                                MenuAction(if (c.archived) "Unarchive" else "Archive", if (c.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive) { vm.setArchived(c, !c.archived) },
                            ),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(
    name: String,
    preview: String,
    time: String,
    unread: Int,
    pinned: Boolean,
    muted: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, 52.dp)
        Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                preview, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (unread > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (unread > 0) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
            Text(time, fontSize = 12.sp, color = if (unread > 0) BrandBlue else MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (muted) Icon(Icons.Outlined.NotificationsOff, contentDescription = "Muted", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                if (pinned) Icon(Icons.Filled.PushPin, contentDescription = "Pinned", tint = Color(0xFFF59E0B), modifier = Modifier.size(15.dp))
                if (unread > 0) {
                    Box(
                        modifier = Modifier.defaultMinSize(minWidth = 22.dp, minHeight = 22.dp).clip(CircleShape).background(if (muted) MaterialTheme.colorScheme.onSurfaceVariant else BrandBlue),
                        contentAlignment = Alignment.Center,
                    ) { Text(if (unread > 99) "99+" else "$unread", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp)) }
                }
            }
        }
    }
}
