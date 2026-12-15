package app.notes.secret.cwp.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.NotesApplication
import app.notes.secret.cwp.R
import app.notes.secret.cwp.ui.glass.GlassButton
import app.notes.secret.cwp.uiconfig.SplashCfg
import app.notes.secret.cwp.uiconfig.UiConfigCodec
import kotlinx.coroutines.delay
import java.time.Instant

/** First screen of a launch. Colours and texts come from the remote configuration (or the cached copy offline). */
@Composable
fun BrandedSplash(cfg: SplashCfg, onDone: () -> Unit) {
    val bg = parseColor(cfg.background, Color.White)
    val fg = if (bg.luminance() > 0.5f) Color(0xFF0B1235) else Color.White
    val fade = remember { Animatable(0f) }
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        fade.animateTo(1f, tween(350))
        delay(cfg.durationMs.toLong())
        currentOnDone()
    }
    Box(modifier = Modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) {
        Column(modifier = Modifier.alpha(fade.value).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painter = painterResource(id = R.drawable.logo), contentDescription = null, modifier = Modifier.size(110.dp).clip(RoundedCornerShape(28.dp)))
            Text(cfg.title, color = fg, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 18.dp), textAlign = TextAlign.Center)
            if (cfg.tagline.isNotBlank()) Text(cfg.tagline, color = fg.copy(alpha = 0.7f), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun GateScreen(title: String, message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painter = painterResource(id = R.drawable.logo), contentDescription = null, modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)))
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 22.dp))
        Text(message, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 26.dp))
        GlassButton("Check again", onClick = onRetry, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun MaintenanceScreen(message: String, onRetry: () -> Unit) =
    GateScreen("We'll be right back", message.ifBlank { "Notes App is being updated. Please try again in a little while." }, onRetry)

@Composable
fun UpdateRequiredScreen(onRetry: () -> Unit) =
    GateScreen("Update required", "This version of Notes App is no longer supported. Please install the latest version to continue.", onRetry)

/** The first announcement banner that is inside its time window and not dismissed. Links open in the browser (https only). */
@Composable
fun AnnouncementBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { (context.applicationContext as NotesApplication).graph.ui }
    val dismissed by repo.dismissedBanners.collectAsState()
    val ui = LocalUiConfig.current
    val now = Instant.now()
    val banner = ui.banners.firstOrNull { b ->
        b.id !in dismissed &&
            (b.startAt?.let { UiConfigCodec.parseTime(it)?.isBefore(now) } ?: true) &&
            (b.endAt?.let { UiConfigCodec.parseTime(it)?.isAfter(now) } ?: true)
    } ?: return

    val tint = when (banner.style) {
        "success" -> SuccessGreen
        "warning" -> BrandAmber
        else -> MaterialTheme.colorScheme.primary
    }
    val shape = RoundedCornerShape(cornerDp(16.dp))
    Row(
        modifier = modifier.fillMaxWidth().clip(shape).background(tint.copy(alpha = 0.14f)).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(banner.message, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            if (banner.actionUrl != null && !banner.actionLabel.isNullOrBlank()) {
                Text(
                    banner.actionLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = tint,
                    modifier = Modifier.padding(top = 4.dp).clickable {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(banner.actionUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                )
            }
        }
        if (banner.dismissible) {
            Icon(
                Icons.Filled.Close, contentDescription = "Dismiss", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp).size(20.dp).clickable { repo.dismissBanner(banner.id) },
            )
        }
    }
}
