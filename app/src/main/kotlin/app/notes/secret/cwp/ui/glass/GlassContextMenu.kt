package app.notes.secret.cwp.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.isDarkColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

data class MenuAction(val label: String, val icon: ImageVector, val danger: Boolean = false, val onClick: () -> Unit)

/** Puts the menu above the pressed item (or below if there is no room), aligned to the item's left or right edge. */
private class AnchoredAbove(private val alignEnd: Boolean, private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val rawX = if (alignEnd) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val x = rawX.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top - popupContentSize.height - gapPx
        val y = if (above >= 0) above else (anchorBounds.bottom + gapPx).coerceAtMost((windowSize.height - popupContentSize.height).coerceAtLeast(0))
        return IntOffset(x, y)
    }
}

/**
 * Floating contextual toolbar: rounded translucent card that scales and fades in from the pressed item, with an
 * optional [header] row (used for quick reactions) above the list of actions. Place it inside the Box that wraps the
 * pressed item so it is positioned relative to that item.
 */
@Composable
fun GlassContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    alignEnd: Boolean,
    actions: List<MenuAction>,
    header: (@Composable () -> Unit)? = null,
) {
    if (!expanded) return
    val scale = remember { Animatable(0.88f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { scale.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
            launch { alpha.animateTo(1f, tween(140)) }
        }
    }
    val dark = isDarkColors
    val cardColor = if (dark) Color(0xFF242427) else Color.White
    val borderColor = if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFFE3E8F2)
    val actionShape = RoundedCornerShape(18.dp)
    val headerShape = RoundedCornerShape(28.dp)
    Popup(
        popupPositionProvider = AnchoredAbove(alignEnd, gapPx = 4),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // The outer padding leaves room inside the popup window for the shadow, so it is not cut off into square corners.
        Column(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale.value; scaleY = scale.value; this.alpha = alpha.value
                    transformOrigin = TransformOrigin(if (alignEnd) 1f else 0f, 1f)
                }
                .padding(12.dp)
                .widthIn(max = 244.dp),
            horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (header != null) {
                Box(
                    modifier = Modifier.shadow(6.dp, headerShape, clip = false).clip(headerShape).background(cardColor)
                        .border(1.dp, borderColor, headerShape).padding(horizontal = 4.dp, vertical = 2.dp),
                ) { header() }
            }
            Column(
                modifier = Modifier.width(IntrinsicSize.Max).widthIn(min = 176.dp)
                    .shadow(8.dp, actionShape, clip = false).clip(actionShape).background(cardColor)
                    .border(1.dp, borderColor, actionShape).padding(vertical = 4.dp),
            ) {
                actions.forEachIndexed { i, a ->
                    val tint = if (a.danger) DangerRed else MaterialTheme.colorScheme.onSurface
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onDismiss(); a.onClick() }.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(a.icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
                        Text(a.label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 12.dp))
                    }
                    if (i < actions.lastIndex) HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}
