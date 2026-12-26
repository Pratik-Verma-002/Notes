package app.notes.secret.cwp.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.abs
import kotlin.math.roundToInt

data class GlassTab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector, val badge: Int = 0)

/**
 * Capsule bottom navigation in Liquid Glass (Kyant backdrop). The whole bar refracts and blurs the screen behind it,
 * and a second glass capsule slides (with a spring and a little stretch while moving) to the selected tab.
 * The capsule can also be dragged with a finger; letting go selects the tab under it.
 *
 * Window blur needs Android 12 (API 31). On Android 8-11 the bar falls back to a frosted translucent capsule with a
 * hairline border, so the layout, sliding pill and behaviour stay identical.
 */
@Composable
fun GlassNavBar(
    backdrop: Backdrop,
    tabs: List<GlassTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    solid: Boolean = false,
) {
    val dark = isDarkColors
    // "solid" (remote setting) uses the frosted fallback look everywhere; glass needs Android 12+ for real blur.
    val glass = !solid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val anim = LocalUiConfig.current.animations
    val barTint = if (dark) Color(0xFF141414).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.55f)
    val barFallback = if (dark) Color(0xFF1A1A1A).copy(alpha = 0.94f) else Color.White.copy(alpha = 0.94f)
    val pillTint = if (dark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val hairline = MaterialTheme.colorScheme.outlineVariant
    // Position (in tab units) of the capsule while a finger is dragging it, otherwise null.
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val position by animateFloatAsState(
        targetValue = dragPosition ?: selectedIndex.coerceAtLeast(0).toFloat(),
        animationSpec = if (anim.enabled && dragPosition == null) spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow * anim.speed) else snap(),
        label = "glassTab",
    )
    val inset = 6.dp

    val barSurface = if (glass) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { CircleShape },
            effects = {
                vibrancy()
                blur(6f.dp.toPx())
                lens(16f.dp.toPx(), 32f.dp.toPx())
            },
            highlight = { Highlight.Default },
            onDrawSurface = { drawRect(barTint) },
        )
    } else {
        Modifier.clip(CircleShape).background(barFallback).border(1.dp, hairline, CircleShape)
    }

    val insetPx = with(LocalDensity.current) { inset.toPx() }
    val drag = Modifier.pointerInput(tabs.size) {
        fun at(x: Float): Float {
            val tab = (size.width - insetPx * 2) / tabs.size
            return ((x - insetPx) / tab - 0.5f).coerceIn(0f, (tabs.size - 1).toFloat())
        }
        detectHorizontalDragGestures(
            onDragStart = { dragPosition = at(it.x) },
            onHorizontalDrag = { change, _ -> change.consume(); dragPosition = at(change.position.x) },
            onDragEnd = { dragPosition?.let { currentOnSelect(it.roundToInt()) }; dragPosition = null },
            onDragCancel = { dragPosition = null },
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth().height(68.dp).then(barSurface).then(drag)) {
        val tabWidth = (maxWidth - inset * 2) / tabs.size
        val tabWidthPx = with(LocalDensity.current) { tabWidth.toPx() }
        val stretch = if (dragPosition != null) 0.08f else abs(selectedIndex.coerceAtLeast(0) - position).coerceAtMost(1.5f) * 0.16f

        val pillSurface = if (glass) {
            Modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    vibrancy()
                    blur(2f.dp.toPx())
                    lens(10f.dp.toPx(), 20f.dp.toPx())
                },
                highlight = { Highlight.Default },
                onDrawSurface = { drawRect(pillTint) },
            )
        } else {
            Modifier.clip(CircleShape).background(pillTint)
        }

        // Sliding glass capsule behind the selected tab.
        Box(
            Modifier
                .padding(inset)
                .offset { IntOffset((position * tabWidthPx).roundToInt(), 0) }
                .width(tabWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = 1f + stretch
                    scaleY = 1f - stretch * 0.35f
                    alpha = if (selectedIndex < 0) 0f else 1f // current screen is not one of the nav tabs
                }
                .then(pillSurface)
        )

        Row(Modifier.padding(inset).fillMaxSize()) {
            tabs.forEachIndexed { i, tab ->
                // While dragging, the tab under the capsule lights up.
                val selected = i == (dragPosition?.roundToInt() ?: selectedIndex)
                val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(24.dp))
                        if (tab.badge > 0) {
                            Text(
                                if (tab.badge > 99) "99+" else tab.badge.toString(), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-5).dp).clip(CircleShape).background(DangerRed).padding(horizontal = 4.dp),
                            )
                        }
                    }
                    if (showLabels) Text(tab.label, fontSize = 11.sp, color = tint, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
