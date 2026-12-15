package app.notes.secret.cwp.ui.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.SuccessGreen
import app.notes.secret.cwp.ui.animMs
import app.notes.secret.cwp.ui.cornerDp
import app.notes.secret.cwp.ui.isDarkColors
import app.notes.secret.cwp.ui.softShadow
import kotlinx.coroutines.delay

enum class ToastKind { Success, Error, Info }

data class ToastMessage(val id: Long, val text: String, val kind: ToastKind)

/** In-app notification. Use `LocalAppToast.current.show("...")` from any screen of the signed-in app. */
class AppToastState {
    var current by mutableStateOf<ToastMessage?>(null)
        internal set
    private var seq = 0L

    fun show(text: String, kind: ToastKind = ToastKind.Info) {
        current = ToastMessage(++seq, text, kind)
    }

    fun dismiss() { current = null }
}

val LocalAppToast = staticCompositionLocalOf { AppToastState() }

/** Draws the current toast at the top of the screen: slides in, stays about 3 seconds, slides out; tap to dismiss. */
@Composable
fun AppToastHost(state: AppToastState) {
    val message = state.current
    var last by remember { mutableStateOf<ToastMessage?>(null) }
    LaunchedEffect(message?.id) {
        if (message != null) {
            last = message
            delay(3000)
            if (state.current?.id == message.id) state.dismiss()
        }
    }
    Box(
        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 10.dp, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = message != null,
            enter = slideInVertically(tween(animMs(280))) { -it } + fadeIn(tween(animMs(200))),
            exit = slideOutVertically(tween(animMs(220))) { -it } + fadeOut(tween(animMs(180))),
        ) {
            val shown = message ?: last
            if (shown != null) ToastCard(shown, onClick = state::dismiss)
        }
    }
}

@Composable
private fun ToastCard(message: ToastMessage, onClick: () -> Unit) {
    val dark = isDarkColors
    val shape = RoundedCornerShape(cornerDp(22.dp))
    val (icon, tint) = when (message.kind) {
        ToastKind.Success -> Icons.Filled.CheckCircle to SuccessGreen
        ToastKind.Error -> Icons.Filled.Error to DangerRed
        ToastKind.Info -> Icons.Filled.Info to BrandBlue
    }
    Row(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .softShadow(shape)
            .clip(shape)
            .background(if (dark) Color(0xFF1C1C1E).copy(alpha = 0.97f) else Color.White.copy(alpha = 0.96f))
            .border(1.dp, if (dark) Color.White.copy(alpha = 0.1f) else Color(0xFFE3E8F2), shape)
            .clickable(onClick = onClick)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(
            message.text,
            fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
        )
    }
}
