package app.notes.secret.cwp.ui.chat

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.notes.secret.cwp.chat.UploadUi
import app.notes.secret.cwp.ui.BrandBlue

private fun sizeLabel(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes >= 1024 * 1024 -> " \u00B7 %.1f MB".format(bytes / 1024f / 1024f)
    else -> " \u00B7 ${(bytes / 1024).coerceAtLeast(1)} KB"
}

/**
 * The popup shown while a picked file is made ready and sent. It stays until the file is sent (or the person
 * cancels), and is removed completely afterwards: no spinner is left on the chat.
 */
@Composable
fun UploadDialog(state: UploadUi, onCancel: () -> Unit) {
    val animated by animateFloatAsState(state.fraction, tween(250), label = "upload")
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 340.dp).clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface).padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(58.dp).clip(CircleShape).background(BrandBlue.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (state.name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic", "gif")) Icons.Outlined.Image else Icons.Outlined.AttachFile, null, tint = BrandBlue, modifier = Modifier.size(28.dp))
            }
            Text(
                if (state.preparing) "Preparing your file" else "Sending your file",
                fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 14.dp),
            )
            Text(
                state.name + sizeLabel(state.sizeBytes), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.preparing) {
                    LinearProgressIndicator(
                        modifier = Modifier.weight(1f).height(10.dp).clip(CircleShape), color = BrandBlue,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { animated }, modifier = Modifier.weight(1f).height(10.dp).clip(CircleShape), color = BrandBlue,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                        gapSize = 0.dp, drawStopIndicator = {},
                    )
                    Text("${(animated * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 12.dp))
                }
            }
            Text(
                when {
                    state.total > 1 -> "File ${state.index} of ${state.total}" + if (state.preparing) " \u2022 getting it ready\u2026" else " \u2022 sending\u2026"
                    state.preparing -> "Getting it ready to send\u2026"
                    else -> "Sending\u2026 keep this screen open"
                },
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp),
            )
            Box(
                Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onCancel).padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Cancel", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}
