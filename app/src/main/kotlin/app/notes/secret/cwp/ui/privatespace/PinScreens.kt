package app.notes.secret.cwp.ui.privatespace

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.auth.AuthException
import app.notes.secret.cwp.auth.AuthRepository
import app.notes.secret.cwp.privatespace.PinCheck
import app.notes.secret.cwp.privatespace.PinPolicy
import app.notes.secret.cwp.privatespace.PinRecord
import app.notes.secret.cwp.privatespace.PinRemote
import app.notes.secret.cwp.privatespace.PinStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import app.notes.secret.cwp.privatespace.PrivateSpaceSession
import app.notes.secret.cwp.ui.AppDialog
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.SuccessGreen
import app.notes.secret.cwp.ui.findActivity
import app.notes.secret.cwp.ui.glass.GlassButton
import app.notes.secret.cwp.ui.glass.GlassTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Hides the window from screenshots and the recent-apps preview while a private screen is showing. */
@Composable
fun SecureWindow() {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        activity?.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private enum class Step { Create, Confirm, Enter }
private enum class DotState { Normal, Error, Success }

private fun formatLock(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * After the fingerprint: create a six-digit passcode (first time) or enter it. Digits are never shown, the keypad
 * is custom, wrong attempts lock the keypad for growing periods, and a forgotten passcode is recovered by
 * re-entering the account password.
 */
@Composable
fun PinFlowScreen(
    store: PinStore,
    session: PrivateSpaceSession,
    auth: AuthRepository,
    onUnlocked: () -> Unit,
    onCancel: () -> Unit,
) {
    SecureWindow()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var step by rememberSaveable { mutableStateOf(if (store.isPinSet()) Step.Enter.name else Step.Create.name) }
    val digits = remember { mutableStateListOf<Int>() }
    var first by remember { mutableStateOf<CharArray?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var dotState by remember { mutableStateOf(DotState.Normal) }
    var busy by remember { mutableStateOf(false) }
    var lockMs by remember { mutableLongStateOf(store.lockRemainingMs()) }
    var showReset by remember { mutableStateOf(false) }
    val remote = remember(store.uid) { PinRemote(store.uid) }
    var resetReason by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    var shakeTick by remember { mutableIntStateOf(0) }

    // New phone or reinstalled app: the passcode lives on the account, so ask for it instead of creating a new one.
    LaunchedEffect(Unit) {
        if (!store.isPinSet()) {
            busy = true
            var record: PinRecord? = null
            var reached = false
            for (attempt in 0 until 3) {
                try {
                    record = kotlinx.coroutines.withTimeout(6000) { remote.fetch() }
                    reached = true
                    break
                } catch (e: kotlinx.coroutines.CancellationException) {
                    if (e is kotlinx.coroutines.TimeoutCancellationException) { if (attempt < 2) delay(1200) } else throw e
                } catch (e: Exception) {
                    if (attempt < 2) delay(1200)
                }
            }
            val found = record
            if (found != null) {
                store.restore(found); step = Step.Enter.name
            } else if (!reached) {
                message = "Couldn't check for your saved passcode (no connection). If you have one, connect to the internet and reopen this page."
            }
            busy = false
        }
    }
    // The PIN page is only reachable right after a successful fingerprint scan.
    LaunchedEffect(Unit) { if (!session.hasBiometric() && !session.unlocked.value) onCancel() }
    // After process recreation the first entry of the "confirm" step is gone: start over.
    LaunchedEffect(Unit) { if (Step.valueOf(step) == Step.Confirm && first == null) step = Step.Create.name }

    LaunchedEffect(lockMs > 0) {
        while (lockMs > 0) {
            delay(1000)
            lockMs = store.lockRemainingMs()
        }
    }
    LaunchedEffect(shakeTick) {
        if (shakeTick > 0) {
            repeat(3) {
                shake.animateTo(16f, tween(40))
                shake.animateTo(-16f, tween(40))
            }
            shake.animateTo(0f, tween(40))
        }
    }
    DisposableEffect(Unit) { onDispose { first?.fill('0') } }

    suspend fun fail(text: String) {
        dotState = DotState.Error
        message = text
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        shakeTick++
        delay(450)
        digits.clear()
        dotState = DotState.Normal
    }

    suspend fun succeed() {
        dotState = DotState.Success
        message = null
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        delay(650)
        session.unlock()
        onUnlocked()
    }

    fun complete() {
        scope.launch {
            val chars = CharArray(PinPolicy.LENGTH) { '0' + digits[it] }
            try {
                when (Step.valueOf(step)) {
                    Step.Create -> {
                        if (PinPolicy.isWeak(String(chars))) {
                            fail("That passcode is too easy to guess. Choose another one.")
                        } else {
                            first = chars.copyOf()
                            digits.clear()
                            step = Step.Confirm.name
                            message = null
                        }
                    }
                    Step.Confirm -> {
                        if (first?.contentEquals(chars) != true) {
                            first?.fill('0'); first = null
                            step = Step.Create.name
                            fail("The two passcodes didn't match. Start again.")
                        } else {
                            busy = true
                            val record = withContext(Dispatchers.Default) { store.setPin(chars.copyOf()) }
                            // Keep a copy on the account. If the phone is offline the write is queued and sent later.
                            runCatching { withTimeoutOrNull(5000) { remote.save(record) } }
                            first?.fill('0'); first = null
                            succeed()
                        }
                    }
                    Step.Enter -> {
                        busy = true
                        val result = withContext(Dispatchers.Default) { store.verify(chars.copyOf()) }
                        busy = false
                        when (result) {
                            PinCheck.Ok -> {
                                // Passcodes set before this update only exist on this phone: copy them to the account once.
                                val uid = store.uid
                                CoroutineScope(Dispatchers.IO).launch {
                                    runCatching {
                                        val rec = store.record()
                                        if (rec != null && withTimeoutOrNull(5000) { remote.fetch() } == null) withTimeoutOrNull(5000) { remote.save(rec) }
                                    }
                                }
                                succeed()
                            }
                            is PinCheck.Wrong -> {
                                lockMs = store.lockRemainingMs()
                                fail(if (result.lockedForMs > 0) "Wrong passcode. Keypad locked for a while." else "Wrong passcode. Try again.")
                            }
                            is PinCheck.Locked -> {
                                lockMs = result.remainingMs
                                digits.clear()
                            }
                            PinCheck.NeedsReset -> {
                                digits.clear()
                                resetReason = "Your saved passcode can't be read on this phone any more (for example after a restore). Verify your account password to set a new one."
                                showReset = true
                            }
                        }
                    }
                }
            } finally {
                chars.fill('0')
                busy = false
            }
        }
    }

    fun onDigit(d: Int) {
        if (busy || lockMs > 0 || dotState == DotState.Success || digits.size >= PinPolicy.LENGTH) return
        digits.add(d)
        message = null
        dotState = DotState.Normal
        if (digits.size == PinPolicy.LENGTH) complete()
    }

    fun onBackspace() {
        if (busy || dotState == DotState.Success) return
        if (digits.isNotEmpty()) digits.removeAt(digits.lastIndex)
    }

    val current = Step.valueOf(step)
    val title = when (current) {
        Step.Create -> "Create your passcode"
        Step.Confirm -> "Confirm passcode"
        Step.Enter -> "Enter your passcode"
    }
    val subtitle = when (current) {
        Step.Create -> "Choose a 6-digit passcode for your Private Space"
        Step.Confirm -> "Enter the same 6 digits again"
        Step.Enter -> "Your Private Space is locked"
    }

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground) }
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier.size(72.dp).clip(CircleShape).background(
                if (dotState == DotState.Success) SuccessGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primaryContainer
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (dotState == DotState.Success) {
                Icon(Icons.Filled.CheckCircle, contentDescription = "Unlocked", tint = SuccessGreen, modifier = Modifier.size(40.dp))
            } else {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            }
        }
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 20.dp))
        Text(subtitle, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))

        Row(
            modifier = Modifier.padding(top = 28.dp).offset { IntOffset(shake.value.roundToInt(), 0) },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(PinPolicy.LENGTH) { i -> PinDot(filled = i < digits.size, state = dotState) }
        }

        val lockText = if (lockMs > 0) "Too many attempts. Try again in ${formatLock(lockMs)}" else null
        Text(
            text = lockText ?: message.orEmpty(),
            color = if (lockText != null || dotState == DotState.Error) DangerRed else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp).heightIn(min = 36.dp),
        )

        Spacer(Modifier.weight(1f))
        PinKeypad(enabled = !busy && lockMs <= 0 && dotState != DotState.Success, onDigit = ::onDigit, onBackspace = ::onBackspace)
        Box(modifier = Modifier.height(56.dp), contentAlignment = Alignment.Center) {
            if (current == Step.Enter) {
                TextButton(onClick = { resetReason = "Verify your account password to set a new Private Space passcode."; showReset = true }) {
                    Text("Forgot passcode?", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    if (showReset) {
        ResetPinDialog(
            reason = resetReason,
            auth = auth,
            onDismiss = { showReset = false },
            onVerified = {
                store.clear()
                showReset = false
                digits.clear()
                first = null
                step = Step.Create.name
                message = "Passcode reset. Create a new one."
            },
        )
    }
}

@Composable
private fun PinDot(filled: Boolean, state: DotState) {
    val scale by animateFloatAsState(if (filled) 1f else 0.78f, tween(120), label = "dot")
    val color = when (state) {
        DotState.Error -> DangerRed
        DotState.Success -> SuccessGreen
        DotState.Normal -> MaterialTheme.colorScheme.primary
    }
    Box(
        modifier = Modifier.size(18.dp).scale(scale).clip(CircleShape)
            .background(if (filled) color else Color.Transparent)
            .border(2.dp, if (filled) color else MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

@Composable
private fun PinKeypad(enabled: Boolean, onDigit: (Int) -> Unit, onBackspace: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                row.forEach { d -> KeyButton(enabled, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onDigit(d) }) { Text("$d", fontSize = 28.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            Spacer(Modifier.size(KEY_SIZE))
            KeyButton(enabled, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onDigit(0) }) { Text("0", fontSize = 28.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface) }
            KeyButton(true, onClick = onBackspace, plain = true) { Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

private val KEY_SIZE = 76.dp

@Composable
private fun KeyButton(enabled: Boolean, onClick: () -> Unit, plain: Boolean = false, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, label = "key")
    Box(
        modifier = Modifier.size(KEY_SIZE).scale(scale).clip(CircleShape)
            .background(if (plain) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 1f else 0.5f))
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun ResetPinDialog(reason: String, auth: AuthRepository, onDismiss: () -> Unit, onVerified: () -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    AppDialog(onDismiss) {
        Text("Reset passcode", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
        Text(reason, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
        GlassTextField(
            value = password, onValueChange = { password = it; error = null }, label = "Account password",
            password = true, passwordVisible = show,
            trailing = { TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show", fontSize = 12.sp) } },
            error = error,
        )
        Row(modifier = Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.width(8.dp))
            GlassButton(
                "Verify & reset", modifier = Modifier.width(160.dp), loading = loading, enabled = password.isNotEmpty(),
                onClick = {
                    scope.launch {
                        loading = true
                        try {
                            auth.reauthenticate(password)
                            onVerified()
                        } catch (e: AuthException) {
                            error = e.message
                        } finally {
                            loading = false
                        }
                    }
                },
            )
        }
    }
}
