package app.notes.secret.cwp.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.cornerDp
import app.notes.secret.cwp.ui.isDarkColors
import app.notes.secret.cwp.ui.softShadow

/** Translucent rounded surface with a hairline border and a soft shadow. */
@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(cornerDp(24.dp))
    val dark = isDarkColors
    Column(
        modifier = modifier
            .softShadow(shape)
            .clip(shape)
            .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.78f))
            .border(1.dp, if (dark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.9f), shape),
        content = content,
    )
}

enum class GlassButtonStyle { Primary, Soft, Danger }

/** Pill button with a gentle press-scale, optional icon and an inline loading spinner. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: GlassButtonStyle = GlassButtonStyle.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "buttonScale")
    val shape = RoundedCornerShape(cornerDp(18.dp))
    val scheme = MaterialTheme.colorScheme
    val (background, foreground) = when (style) {
        GlassButtonStyle.Primary -> Brush.horizontalGradient(listOf(BrandBlue, Color(0xFF3D86FF))) to Color.White
        GlassButtonStyle.Soft -> SolidColor(scheme.primaryContainer) to scheme.primary
        GlassButtonStyle.Danger -> SolidColor(DangerRed.copy(alpha = 0.12f)) to DangerRed
    }
    Row(
        modifier = modifier
            .scale(scale)
            .height(54.dp)
            .clip(shape)
            .background(background, alpha = if (enabled) 1f else 0.45f)
            .clickable(interactionSource = source, indication = null, enabled = enabled && !loading, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = foreground)
        } else {
            if (icon != null) Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(20.dp))
            Text(text, color = foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = if (icon != null) 8.dp else 0.dp))
        }
    }
}

/** Round icon-only button with the same press feedback. */
@Composable
fun GlassIconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "iconScale")
    Box(
        modifier = modifier.scale(scale).size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** Labelled text field built from scratch (no stock Material field). */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    password: Boolean = false,
    passwordVisible: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    error: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    maxLength: Int = 200,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val borderColor = when {
        error != null -> DangerRed
        focused -> scheme.primary
        else -> scheme.outlineVariant
    }
    val shape = RoundedCornerShape(16.dp)
    Column(modifier = modifier) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = scheme.onBackground, modifier = Modifier.padding(bottom = 6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(shape)
                .background(if (focused) scheme.surface else scheme.surfaceVariant.copy(alpha = 0.7f))
                .border(BorderStroke(if (focused || error != null) 1.5.dp else 1.dp, borderColor), shape)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = if (focused) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.padding(end = 10.dp).size(20.dp))
            }
            Box(modifier = Modifier.weight(1f).padding(vertical = 14.dp)) {
                BasicTextField(
                    value = value,
                    onValueChange = { if (it.length <= maxLength) onValueChange(it) },
                    enabled = enabled,
                    singleLine = singleLine,
                    textStyle = TextStyle(color = scheme.onSurface, fontSize = 16.sp),
                    cursorBrush = SolidColor(scheme.primary),
                    visualTransformation = if (password && !passwordVisible) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, imeAction = imeAction),
                    keyboardActions = KeyboardActions(onNext = { onImeAction() }, onDone = { onImeAction() }, onGo = { onImeAction() }, onSend = { onImeAction() }),
                    interactionSource = source,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(placeholder, color = scheme.onSurfaceVariant, fontSize = 16.sp)
                }
            }
            trailing?.invoke()
        }
        if (error != null) {
            Text(error, color = DangerRed, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
    }
}
