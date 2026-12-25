package app.notes.secret.cwp.ui.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.AddIcCall
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.notes.secret.cwp.call.CallInfo
import app.notes.secret.cwp.chat.CallsViewModel
import app.notes.secret.cwp.chat.ChatListViewModel
import app.notes.secret.cwp.chat.ChatSummary
import app.notes.secret.cwp.chat.PublicProfile
import app.notes.secret.cwp.chat.StatusPost
import app.notes.secret.cwp.chat.UpdatesViewModel
import app.notes.secret.cwp.ui.Avatar
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.glass.GlassIconButton
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class HomeTab(val label: String) { Chats("Chats"), Updates("Updates"), Calls("Calls") }

/** The Private Space home: Chats, Updates and Calls behind a bottom bar. */
@Composable
fun PrivateHomeShell(
    listVm: ChatListViewModel,
    callsVm: CallsViewModel,
    updatesVm: UpdatesViewModel,
    onOpenChat: (ChatSummary) -> Unit,
    onNewChat: () -> Unit,
    onSettings: () -> Unit,
    onExitToNotes: () -> Unit,
    onCall: (chatId: String, peerUid: String, name: String, video: Boolean) -> Unit,
) {
    var tabName by rememberSaveable { mutableStateOf(HomeTab.Chats.name) }
    val tab = HomeTab.valueOf(tabName)
    val chats by listVm.chats.collectAsState()
    val unreadTotal = chats.filter { !it.archived && !it.muted }.sumOf { it.unread }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                HomeTab.Chats -> ChatHomeScreen(
                    vm = listVm, onOpenChat = onOpenChat, onNewChat = onNewChat, onSettings = onSettings,
                    onExitToNotes = onExitToNotes, embedded = true,
                )
                HomeTab.Updates -> UpdatesTab(updatesVm, listVm, onExitToNotes)
                HomeTab.Calls -> CallsTab(callsVm, listVm, onCall, onExitToNotes)
            }
        }
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
            HomeTab.values().forEach { t ->
                val selected = t == tab
                NavigationBarItem(
                    selected = selected,
                    onClick = { tabName = t.name },
                    icon = {
                        val icon = when (t) {
                            HomeTab.Chats -> if (selected) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline
                            HomeTab.Updates -> if (selected) Icons.Filled.DonutLarge else Icons.Outlined.DonutLarge
                            HomeTab.Calls -> if (selected) Icons.Filled.Call else Icons.Outlined.Call
                        }
                        if (t == HomeTab.Chats && unreadTotal > 0) {
                            BadgedBox(badge = { Badge { Text(if (unreadTotal > 99) "99+" else "$unreadTotal") } }) { Icon(icon, contentDescription = t.label) }
                        } else Icon(icon, contentDescription = t.label)
                    },
                    label = { Text(t.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White, selectedTextColor = BrandBlue, indicatorColor = BrandBlue,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

private fun nameOf(p: PublicProfile?) = p?.fullName?.ifBlank { null } ?: p?.username ?: "Unknown"

// ---- Calls -------------------------------------------------------------------------------------------------------

private fun callTime(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(ms).atZone(zone)
    val today = LocalDate.now(zone)
    val clock = dt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
    return when {
        dt.toLocalDate() == today -> "Today, $clock"
        dt.toLocalDate() == today.minusDays(1) -> "Yesterday, $clock"
        else -> dt.format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.getDefault()))
    }
}

@Composable
private fun CallsTab(vm: CallsViewModel, listVm: ChatListViewModel, onCall: (String, String, String, Boolean) -> Unit, onExit: () -> Unit) {
    val calls by vm.calls.collectAsState()
    val profiles by listVm.profiles.collectAsState()
    val chats by listVm.chats.collectAsState()
    var picker by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Calls", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Outlined.AddIcCall, "New call", { picker = true }, tint = BrandBlue)
        }
        val list = calls
        when {
            list == null -> SkeletonList()
            list.isEmpty() -> EmptyTab(Icons.Outlined.Call, "No calls yet", "Tap the call button to ring someone you chat with.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(list, key = { it.id }) { c ->
                    val outgoing = c.callerId == listVm.myUid
                    val peer = if (outgoing) c.calleeId else c.callerId
                    val name = nameOf(profiles[peer])
                    val answered = c.answeredAt > 0L
                    val missed = !outgoing && !answered
                    val tint = if (missed) DangerRed else MaterialTheme.colorScheme.onSurfaceVariant
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { onCall(c.chatId, peer, name, c.video) }.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(name, 50.dp)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (missed) DangerRed else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                                Icon(
                                    when { outgoing -> Icons.AutoMirrored.Filled.CallMade; missed -> Icons.AutoMirrored.Filled.CallMissed; else -> Icons.AutoMirrored.Filled.CallReceived },
                                    contentDescription = null, tint = if (missed) DangerRed else Color(0xFF25A55F), modifier = Modifier.size(15.dp),
                                )
                                val extra = when {
                                    c.talkSeconds > 0 -> " · %d:%02d".format(c.talkSeconds / 60, c.talkSeconds % 60)
                                    outgoing && !answered -> " · No answer"
                                    else -> ""
                                }
                                Text(" " + callTime(c.createdAt) + extra, fontSize = 13.sp, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Icon(
                            if (c.video) Icons.Outlined.Videocam else Icons.Outlined.Call, contentDescription = "Call back",
                            tint = BrandBlue, modifier = Modifier.padding(end = 8.dp).size(24.dp),
                        )
                    }
                }
            }
        }
    }

    if (picker) {
        AlertDialog(
            onDismissRequest = { picker = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("New call", fontWeight = FontWeight.Bold) },
            text = {
                val people = chats.filter { !it.archived }.sortedByDescending { it.updatedAt }
                if (people.isEmpty()) Text("Start a chat first, then you can call that person.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(people, key = { it.id }) { c ->
                        val name = nameOf(profiles[c.otherUid])
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(name, 42.dp)
                            Text(name, Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { picker = false; onCall(c.id, c.otherUid, name, false) }) { Icon(Icons.Outlined.Call, "Voice call", tint = BrandBlue) }
                            IconButton(onClick = { picker = false; onCall(c.id, c.otherUid, name, true) }) { Icon(Icons.Outlined.Videocam, "Video call", tint = BrandBlue) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = false }) { Text("Close") } },
        )
    }
}

// ---- Updates -----------------------------------------------------------------------------------------------------

private val StatusColors = listOf(
    Color(0xFF1E6BFF), Color(0xFF7B3FE4), Color(0xFFE5484D), Color(0xFFF08A24),
    Color(0xFF12A594), Color(0xFF2E7D32), Color(0xFFD6409F), Color(0xFF2B2F36),
)

private fun statusColor(i: Int) = StatusColors[i.coerceIn(0, StatusColors.lastIndex)]

@Composable
private fun UpdatesTab(vm: UpdatesViewModel, listVm: ChatListViewModel, onExit: () -> Unit) {
    val mine by vm.mine.collectAsState()
    val others by vm.others.collectAsState()
    val loading by vm.loading.collectAsState()
    val message by vm.message.collectAsState()
    val profiles by listVm.profiles.collectAsState()
    var composing by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Triple<String, List<StatusPost>, Boolean>?>(null) }
    LaunchedEffect(Unit) { vm.refresh() }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Updates", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            if (loading) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 2.dp), strokeWidth = 2.5.dp, color = BrandBlue)
            else GlassIconButton(Icons.Outlined.Refresh, "Refresh", { vm.refresh() })
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                        .clickable { if (mine.isEmpty()) composing = true else viewing = Triple("My status", mine, true) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        StatusRing(active = mine.isNotEmpty(), seen = false) { Avatar("Me", 48.dp) }
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(BrandBlue).border(2.dp, MaterialTheme.colorScheme.background, CircleShape).clickable { composing = true },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                    }
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text("My status", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            if (mine.isEmpty()) "Tap to add a status update" else "${mine.size} update${if (mine.size > 1) "s" else ""} · ${chatTime(mine.last().createdAt)}",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (message != null) item { Text(message.orEmpty(), color = DangerRed, fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
            item {
                Text("RECENT UPDATES", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp))
            }
            if (others.isEmpty()) {
                item { Text("No recent updates from your chats.\nUpdates disappear after 24 hours.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
            } else {
                items(others.entries.sortedByDescending { it.value.last().createdAt }.toList(), key = { it.key }) { (uid, posts) ->
                    val name = nameOf(profiles[uid])
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                            .clickable { viewing = Triple(name, posts, false) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusRing(active = true, seen = false) { Avatar(name, 48.dp) }
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(chatTime(posts.last().createdAt), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    // Round pencil button: write a status update.
    Box(
        Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp).size(58.dp).shadow(10.dp, CircleShape, clip = false).clip(CircleShape)
            .background(BrandBlue).clickable { composing = true },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Edit, contentDescription = "Write status", tint = Color.White, modifier = Modifier.size(26.dp)) }
    }

    if (composing) StatusComposer(onDismiss = { composing = false }, onPost = { text, color, done -> vm.post(text, color) { ok -> if (ok) composing = false; done(ok) } })
    viewing?.let { (title, posts, isMine) ->
        StatusViewer(
            title = title, posts = posts,
            onDismiss = { viewing = null },
            onDelete = if (isMine) ({ p: StatusPost -> vm.delete(p) }) else null,
        )
    }
}

@Composable
private fun StatusRing(active: Boolean, seen: Boolean, content: @Composable () -> Unit) {
    val ringColor = if (!active) Color.Transparent else if (seen) Color(0xFF9AA3B2) else BrandBlue
    Box(Modifier.size(58.dp).border(2.5.dp, ringColor, CircleShape).padding(4.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun StatusComposer(onDismiss: () -> Unit, onPost: (String, Int, (Boolean) -> Unit) -> Unit) {
    var text by remember { mutableStateOf("") }
    var colorIdx by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(statusColor(colorIdx)).systemBarsPadding().imePadding()) {
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
            TextField(
                value = text, onValueChange = { if (it.length <= 500) text = it },
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 28.dp),
                textStyle = TextStyle(color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                placeholder = { Text("Type a status", color = Color.White.copy(alpha = 0.6f), fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Color.White,
                ),
            )
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (failed) Text("Couldn't post. Check your connection and the Firestore rules.", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusColors.forEachIndexed { i, c ->
                            Box(Modifier.size(if (i == colorIdx) 30.dp else 24.dp).clip(CircleShape).background(c).border(2.dp, Color.White.copy(alpha = if (i == colorIdx) 1f else 0.35f), CircleShape).clickable { colorIdx = i })
                        }
                    }
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(Color.White).clickable(enabled = text.isNotBlank() && !busy) {
                            busy = true; failed = false
                            onPost(text.trim(), colorIdx) { ok -> busy = false; failed = !ok }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = statusColor(colorIdx))
                        else Icon(Icons.AutoMirrored.Filled.Send, "Post", tint = statusColor(colorIdx))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusViewer(title: String, posts: List<StatusPost>, onDismiss: () -> Unit, onDelete: ((StatusPost) -> Unit)?) {
    var index by remember { mutableIntStateOf(0) }
    val total = posts.size
    val current = posts.getOrNull(index)
    val anim = remember(index) { Animatable(0f) }
    val animated = anim.value
    LaunchedEffect(index, total) {
        if (total == 0) { onDismiss(); return@LaunchedEffect }
        anim.animateTo(1f, tween(5000, easing = LinearEasing))
        if (index < total - 1) index++ else onDismiss()
    }
    if (current == null) return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(statusColor(current.colorIndex)).clickable { if (index < total - 1) index++ else onDismiss() }) {
            Column(Modifier.fillMaxWidth().systemBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    posts.forEachIndexed { i, _ ->
                        LinearProgressIndicator(
                            progress = { if (i < index) 1f else if (i == index) animated else 0f },
                            modifier = Modifier.weight(1f).height(3.dp).clip(CircleShape), color = Color.White, trackColor = Color.White.copy(alpha = 0.3f),
                        )
                    }
                }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(title, 36.dp)
                    Column(Modifier.padding(start = 10.dp).weight(1f)) {
                        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(chatTime(current.createdAt), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                    if (onDelete != null) IconButton(onClick = { onDelete(current); onDismiss() }) { Icon(Icons.Outlined.Delete, "Delete", tint = Color.White) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
                }
            }
            Text(
                current.text, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            )
        }
    }
}

// ---- shared bits -----------------------------------------------------------------------------------------------

@Composable
private fun EmptyTab(icon: ImageVector, title: String, hint: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = BrandBlue, modifier = Modifier.size(38.dp))
        }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 16.dp))
        Text(hint, fontSize = 14.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun SkeletonList() {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 8.dp)) {
        repeat(6) { SkeletonRow() }
    }
}
