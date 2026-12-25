package app.notes.secret.cwp.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.notes.secret.cwp.AppGraph
import app.notes.secret.cwp.auth.Account
import app.notes.secret.cwp.chat.ChatListViewModel
import app.notes.secret.cwp.chat.ChatRepository
import app.notes.secret.cwp.chat.ConversationViewModel
import app.notes.secret.cwp.privatespace.PinStore
import app.notes.secret.cwp.ui.ScreenHeader
import app.notes.secret.cwp.ui.SectionCard
import app.notes.secret.cwp.ui.glass.GlassButton
import app.notes.secret.cwp.ui.glass.GlassButtonStyle
import app.notes.secret.cwp.ui.privatespace.SecureWindow
import app.notes.secret.cwp.call.CallRepository
import app.notes.secret.cwp.ui.call.CallRequest
import app.notes.secret.cwp.chat.CallsViewModel
import app.notes.secret.cwp.chat.ChatSummary
import app.notes.secret.cwp.chat.ChatArchive
import app.notes.secret.cwp.chat.ChatMediaTransfer
import app.notes.secret.cwp.chat.UpdatesViewModel
import app.notes.secret.cwp.ui.call.CallScreen
import kotlinx.coroutines.delay
import java.io.File

/**
 * The Private Space: a separate app inside the app with its own back stack (routes: "home", "new", "settings",
 * "chat:<chatId>:<otherUid>"). It only renders while [AppGraph.privateSession] is unlocked, it locks on inactivity,
 * and every chat ViewModel lives in a store that is cleared when this screen leaves, so no message data is kept in
 * memory after the session ends.
 */
@Composable
fun PrivateSpaceHost(graph: AppGraph, account: Account, pinStore: PinStore, driveAuth: app.notes.secret.cwp.drive.auth.DriveAuthManager, onExit: () -> Unit) {
    val session = graph.privateSession
    val unlocked by session.unlocked.collectAsState()
    SecureWindow()

    LaunchedEffect(unlocked) { if (!unlocked) onExit() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            if (session.idleMs() > pinStore.timeoutMs) {
                session.lock()
                break
            }
        }
    }
    // Never draw private content while locked (also covers restored/deep-linked states).
    if (!unlocked) return

    val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }

    // Firebase carries only sign-in and the live chat. Photos, videos, audio and files go through the sender's Google Drive.
    val repo = remember(account.uid) {
        val drive = app.notes.secret.cwp.drive.api.DriveRepository(app.notes.secret.cwp.drive.api.DriveApiService(tokenProvider = { driveAuth.accessToken() }))
        ChatRepository(account.uid, ChatMediaTransfer(drive))
    }
    val listVm: ChatListViewModel = viewModel(
        viewModelStoreOwner = owner, key = "chat-list",
        factory = viewModelFactory { initializer { ChatListViewModel(repo, account.uid) } },
    )

    // ---- calls: the ringing listener and the call screen live here, above the chat back stack ----------------------
    val appContext = LocalContext.current.applicationContext
    val callRepo = remember(account.uid) { CallRepository(account.uid) }
    var activeCall by remember { mutableStateOf<CallRequest?>(null) }
    val callsVm: CallsViewModel = viewModel(
        viewModelStoreOwner = owner, key = "calls",
        factory = viewModelFactory { initializer { CallsViewModel(callRepo) } },
    )
    val updatesVm: UpdatesViewModel = viewModel(
        viewModelStoreOwner = owner, key = "updates",
        factory = viewModelFactory { initializer { UpdatesViewModel(repo, listVm.chats, account.uid) } },
    )
    val archive = remember(account.uid) { ChatArchive(File(appContext.filesDir, "users/${account.uid}/chat_archive"), "chat_archive_key_${account.uid}") }
    LaunchedEffect(callRepo) {
        callRepo.incoming().collect { info ->
            if (info != null && activeCall == null) {
                val caller = runCatching { repo.profile(info.callerId) }.getOrNull()
                val name = caller?.fullName?.ifBlank { null } ?: caller?.username ?: "Someone"
                activeCall = CallRequest(info.chatId, info.callerId, name, info.video, info)
            }
        }
    }
    // A call can last longer than the inactivity timeout; it must not lock the space (and drop the call) while it is open.
    LaunchedEffect(activeCall) { while (activeCall != null) { session.touch(); delay(5000) } }

    var stack by rememberSaveable { mutableStateOf("home") }
    val routes = stack.split("|")
    fun push(route: String) { stack = "$stack|$route" }
    fun pop() { stack = routes.dropLast(1).joinToString("|").ifEmpty { "home" } }

    BackHandler(enabled = routes.size > 1) { pop() }
    BackHandler(enabled = routes.size == 1) { onExit() }

    val route = routes.last()
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    session.touch()
                }
            }
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Tablets and wide windows: the chat list stays on the left and the open chat fills the right.
            val wide = maxWidth >= 840.dp
            val isChat = route.startsWith("chat:")
            val openChat: (ChatSummary) -> Unit = { c ->
                if (wide) stack = "home|chat:${c.id}:${c.otherUid}" else push("chat:${c.id}:${c.otherUid}")
            }
            val homeShell: @Composable () -> Unit = {
                PrivateHomeShell(
                    listVm = listVm, callsVm = callsVm, updatesVm = updatesVm,
                    onOpenChat = openChat,
                    onNewChat = { push("new") },
                    onSettings = { push("settings") },
                    onExitToNotes = onExit,
                    onCall = { chatId, peerUid, name, video -> if (activeCall == null) activeCall = CallRequest(chatId, peerUid, name, video) },
                )
            }
            val conversation: @Composable () -> Unit = {
                val parts = route.split(":")
                if (parts.size >= 3) {
                    val chatId = parts[1]
                    val otherUid = parts[2]
                    val convVm: ConversationViewModel = viewModel(
                        viewModelStoreOwner = owner, key = "chat-$chatId",
                        factory = viewModelFactory {
                            initializer { ConversationViewModel(repo, chatId, otherUid, account.uid, File(appContext.cacheDir, "chat_media/$chatId"), archive) }
                        },
                    )
                    key(chatId) {
                        ConversationScreen(
                            vm = convVm, onBack = { pop() }, session = session,
                            onCall = { video ->
                                if (activeCall == null) {
                                    val p = convVm.profile.value
                                    val name = p?.fullName?.ifBlank { null } ?: p?.username ?: "Chat"
                                    activeCall = CallRequest(chatId, otherUid, name, video)
                                }
                            },
                        )
                    }
                } else {
                    LaunchedEffect(route) { pop() }
                }
            }
            when {
                wide && (route == "home" || isChat) -> Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(380.dp).fillMaxHeight()) { homeShell() }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        if (isChat) conversation() else Column(
                            Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("Private Chat", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
                            Text("Pick a chat on the left to start talking.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                route == "home" -> homeShell()
                route == "new" -> NewChatScreen(
                    vm = listVm,
                    onBack = { pop() },
                    onOpenChat = { id, uid -> stack = "home|chat:$id:$uid" },
                )
                route == "settings" -> ChatSettingsScreen(pinStore = pinStore, onBack = { pop() }, onLockNow = onExit)
                isChat -> conversation()
                else -> LaunchedEffect(route) { pop() }
            }
        }
        activeCall?.let { req ->
            // key(): a new call always gets a fresh screen (and a fresh LiveKit session).
            key(req) { CallScreen(callRepo, account.uid, req, onClose = { activeCall = null }) }
        }
    }
}

@Composable
private fun ChatSettingsScreen(pinStore: PinStore, onBack: () -> Unit, onLockNow: () -> Unit) {
    var timeout by remember { mutableLongStateOf(pinStore.timeoutMs) }
    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
        ScreenHeader("Chat settings", onBack = onBack)
        Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Auto-lock", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            SectionCard {
                PinStore.TIMEOUT_CHOICES.forEach { (ms, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { timeout = ms; pinStore.timeoutMs = ms }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = timeout == ms, onClick = { timeout = ms; pinStore.timeoutMs = ms })
                        Text("After $label of inactivity", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
            Text("The Private Space also locks the moment the app goes to the background.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GlassButton("Lock now and return to Notes", onClick = onLockNow, modifier = Modifier.fillMaxWidth(), style = GlassButtonStyle.Soft)

            Text("How your chats are protected", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 10.dp))
            SectionCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("\u2022 Opening this space needs your fingerprint and your 6-digit passcode.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("\u2022 Your passcode is never stored as text. Only a scrambled (hashed) check value is kept, on this phone and on your account, so it survives a reinstall.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("\u2022 Messages and attachments are sent over an encrypted connection and stored in Firebase, readable only by the two people in the chat. Calls are encrypted in transit.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("\u2022 Messages are NOT end-to-end encrypted yet, so they are not hidden from the service provider.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
