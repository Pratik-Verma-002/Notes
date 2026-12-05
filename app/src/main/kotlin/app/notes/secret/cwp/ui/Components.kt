package app.notes.secret.cwp.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.notes.Attachment
import app.notes.secret.cwp.notes.CHECK_OFF
import app.notes.secret.cwp.notes.CHECK_ON
import app.notes.secret.cwp.notes.Note
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- small building blocks --------------------------------------------------------------------------------------

@Composable
fun Avatar(name: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF6FB1FF), BrandBlue))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().take(1).uppercase().ifEmpty { "U" },
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}

/** Simplified Google Drive mark: green, blue and yellow wedges of a triangle. */
@Composable
fun DriveLogo(modifier: Modifier = Modifier.size(28.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        fun p(x: Float, y: Float) = Offset(x * w, y * h)
        fun wedge(a: Offset, b: Offset, c: Offset, color: Color) {
            val path = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); close() }
            drawPath(path, color)
        }
        val top = p(0.5f, 0.10f)
        wedge(top, p(0.04f, 0.84f), p(0.35f, 0.84f), Color(0xFF0F9D58))
        wedge(top, p(0.35f, 0.84f), p(0.65f, 0.84f), Color(0xFF4285F4))
        wedge(top, p(0.65f, 0.84f), p(0.96f, 0.84f), Color(0xFFFFCD40))
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
        content = content,
    )
}

@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedColor: Color = BrandBlue,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) selectedColor else MaterialTheme.colorScheme.surface)
            .border(1.dp, if (selected) selectedColor else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

// ---- attachments / images ---------------------------------------------------------------------------------------

private fun decodeSampled(file: File, maxPx: Int): Bitmap? {
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

@Composable
fun AttachmentImage(file: File, modifier: Modifier = Modifier, maxPx: Int = 1024) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, file) {
        value = withContext(Dispatchers.IO) { runCatching { decodeSampled(file, maxPx)?.asImageBitmap() }.getOrNull() }
    }
    val b = bitmap
    if (b != null) {
        Image(bitmap = b, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes B"
}

// ---- dates ------------------------------------------------------------------------------------------------------

fun formatNoteDate(ms: Long, withTime: Boolean = true): String {
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(ms).atZone(zone)
    val today = LocalDate.now(zone)
    val time = dt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
    return when (dt.toLocalDate()) {
        today -> if (withTime) "Today, $time" else "Today"
        today.minusDays(1) -> if (withTime) "Yesterday, $time" else "Yesterday"
        else -> dt.format(DateTimeFormatter.ofPattern(if (withTime) "MMM d, yyyy \u2022 h:mm a" else "MMM d, yyyy", Locale.getDefault()))
    }
}

fun greetingFor(hour: Int): String = when {
    hour < 12 -> "Good morning!"
    hour < 17 -> "Good afternoon!"
    else -> "Good evening!"
}

// ---- note text markup (**bold**, *italic*, __underline__, checklist lines) --------------------------------------

fun markupToAnnotated(line: String): AnnotatedString = buildAnnotatedString {
    var bold = false
    var italic = false
    var underline = false
    val seg = StringBuilder()
    fun flush() {
        if (seg.isEmpty()) return
        withStyle(
            SpanStyle(
                fontWeight = if (bold) FontWeight.Bold else null,
                fontStyle = if (italic) FontStyle.Italic else null,
                textDecoration = if (underline) TextDecoration.Underline else null,
            )
        ) { append(seg.toString()) }
        seg.clear()
    }
    var i = 0
    while (i < line.length) {
        when {
            line.startsWith("**", i) -> { flush(); bold = !bold; i += 2 }
            line.startsWith("__", i) -> { flush(); underline = !underline; i += 2 }
            line[i] == '*' -> { flush(); italic = !italic; i += 1 }
            else -> { seg.append(line[i]); i += 1 }
        }
    }
    flush()
}

/** Text for list cards and sharing: markers removed, checklist boxes kept. */
fun plainText(content: String): String =
    content.replace("**", "").replace("__", "").replace("*", "")

@Composable
fun MarkupContent(content: String, onToggleLine: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        content.split("\n").forEachIndexed { index, line ->
            val checked = line.startsWith(CHECK_ON)
            val isCheck = checked || line.startsWith(CHECK_OFF)
            when {
                isCheck -> Row(
                    modifier = Modifier.fillMaxWidth().clickable { onToggleLine(index) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (checked) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = markupToAnnotated(line.drop(CHECK_ON.length)),
                        modifier = Modifier.padding(start = 10.dp),
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                line.isBlank() -> Spacer(Modifier.height(6.dp))
                else -> Text(markupToAnnotated(line), fontSize = 15.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

// ---- note card --------------------------------------------------------------------------------------------------

@Composable
fun NoteCard(
    note: Note,
    thumbnail: File?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(noteContainerColor(note.colorIndex))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (note.pinned) Icons.Outlined.PushPin else Icons.Outlined.Description,
                    contentDescription = null,
                    tint = if (note.pinned) Color(0xFFF59E0B) else BrandBlue,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = note.title.ifBlank { "Untitled" },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                if (note.favorite) {
                    Icon(Icons.Filled.Star, contentDescription = "Favorite", tint = BrandAmber, modifier = Modifier.size(20.dp))
                }
            }
            if (note.content.isNotBlank()) {
                Text(
                    text = plainText(note.content),
                    fontSize = 14.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Text(
                text = formatNoteDate(note.updatedAt),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (thumbnail != null) {
            AttachmentImage(
                file = thumbnail,
                modifier = Modifier.padding(start = 12.dp).size(68.dp).clip(RoundedCornerShape(14.dp)),
                maxPx = 256,
            )
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 32.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
    }
}

fun firstImage(note: Note): Attachment? = note.attachments.firstOrNull { it.isImage }
