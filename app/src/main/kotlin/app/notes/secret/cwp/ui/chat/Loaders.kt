package app.notes.secret.cwp.ui.chat

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.notes.secret.cwp.ui.BrandBlue

/** A soft light sweep that moves across placeholder shapes while content loads. */
@Composable
internal fun shimmerBrush(): Brush {
    val base = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val light = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-300f, 1100f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
    return Brush.linearGradient(listOf(base, light, base), start = androidx.compose.ui.geometry.Offset(x, 0f), end = androidx.compose.ui.geometry.Offset(x + 300f, 120f))
}

@Composable
internal fun SkeletonRow() {
    val brush = shimmerBrush()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(brush))
        Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.45f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.75f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(brush))
        }
    }
}

/** Placeholder chat bubbles shown while the first page of a conversation loads. */
@Composable
internal fun MessageSkeleton(modifier: Modifier = Modifier) {
    val brush = shimmerBrush()
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(0.55f to false, 0.7f to false, 0.4f to true, 0.62f to true, 0.5f to false, 0.35f to true).forEach { (w, mine) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                Box(Modifier.fillMaxWidth(w).height(if (w > 0.6f) 54.dp else 40.dp).clip(RoundedCornerShape(18.dp)).background(brush))
            }
        }
    }
}

/** Three bouncing dots, for "sending…" and "loading older messages". */
@Composable
internal fun DotsLoader(color: Color = BrandBlue, dot: Dp = 7.dp) {
    val t = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until 3) {
            val a by t.animateFloat(
                0.25f, 1f,
                infiniteRepeatable(keyframes<Float> { durationMillis = 900; 0.25f at (i * 150); 1f at (i * 150 + 250); 0.25f at (i * 150 + 500) }, RepeatMode.Restart),
                label = "d$i",
            )
            Box(Modifier.size(dot).alpha(a).clip(CircleShape).background(color))
        }
    }
}

@Composable
internal fun BrandSpinner(size: Dp = 22.dp, color: Color = BrandBlue) {
    CircularProgressIndicator(Modifier.size(size), strokeWidth = 2.5.dp, color = color, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
}
