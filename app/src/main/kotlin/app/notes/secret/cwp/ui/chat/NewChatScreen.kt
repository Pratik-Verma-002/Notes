package app.notes.secret.cwp.ui.chat

import app.notes.secret.cwp.ui.VerifiedBadge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.chat.ChatListViewModel
import app.notes.secret.cwp.ui.Avatar
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.ScreenHeader
import app.notes.secret.cwp.ui.glass.GlassButton
import app.notes.secret.cwp.ui.glass.GlassCard
import app.notes.secret.cwp.ui.glass.GlassTextField

@Composable
fun NewChatScreen(vm: ChatListViewModel, onBack: () -> Unit, onOpenChat: (chatId: String, otherUid: String) -> Unit) {
    val state by vm.search.collectAsState()
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.clearSearch() }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState())) {
        ScreenHeader("New chat", onBack = onBack)
        Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                "Find a person by their exact username. They must already have an account.",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GlassTextField(
                value = query, onValueChange = { query = it.lowercase().replace(" ", "") }, label = "Username", placeholder = "e.g. rahul.sharma",
                leadingIcon = Icons.Outlined.AlternateEmail, imeAction = ImeAction.Search, onImeAction = { vm.searchUser(query) }, maxLength = 21,
            )
            GlassButton("Search", onClick = { error = null; vm.searchUser(query) }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.Search, loading = state.loading)

            state.message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
            error?.let { Text(it, color = DangerRed, fontSize = 14.sp) }

            state.result?.let { p ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Avatar(p.fullName, 84.dp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.fullName, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
                            VerifiedBadge(p.uid, 20.dp)
                        }
                        Text("@${p.username}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        GlassButton(
                            "Message", modifier = Modifier.fillMaxWidth(),
                            onClick = { vm.startChat(p, onReady = { id -> onOpenChat(id, p.uid) }, onError = { error = it }) },
                        )
                    }
                }
            }
            if (state.loading) Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}
