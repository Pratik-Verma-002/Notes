package app.notes.secret.cwp.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import app.notes.secret.cwp.R
import app.notes.secret.cwp.notes.Attachment
import app.notes.secret.cwp.notes.CHECK_OFF
import app.notes.secret.cwp.notes.CHECK_ON
import app.notes.secret.cwp.notes.Note
import app.notes.secret.cwp.notes.NotesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- avatar / logos / icons -------------------------------------------------------------------------------------

/** Round avatar: the user's photo when set, otherwise the first letter of their name. */
@Composable
fun Avatar(name: String, size: Dp, modifier: Modifier = Modifier, photo: File? = null) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF6FB1FF), BrandBlue))),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            AttachmentImage(photo, Modifier.fillMaxSize(), maxPx = 512)
        } else {
            Text(
                text = name.trim().take(1).uppercase().ifEmpty { "U" },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.42f).sp,
            )
        }
    }
}

@Composable
fun rememberProfilePhoto(vm: NotesViewModel): File? {
    val profile by vm.settings.profile.collectAsState()
    return profile.photoName?.let { vm.profileFile(it) }
}

/** The Google Drive mark supplied with the project. */
@Composable
fun DriveLogo(modifier: Modifier = Modifier.size(28.dp)) {
    Image(painter = painterResource(id = R.drawable.drive_logo), contentDescription = "Google Drive", modifier = modifier)
}

private val FolderPalette = listOf(
    listOf(Color(0xFF5B9BFF), Color(0xFF1B5FEA)),
    listOf(Color(0xFFFFD04D), Color(0xFFFFA000)),
    listOf(Color(0xFFFF8AC0), Color(0xFFE5368B)),
    listOf(Color(0xFF5BE3B5), Color(0xFF14A97A)),
    listOf(Color(0xFFB48CFF), Color(0xFF6E3FE0)),
    listOf(Color(0xFFFF9E6B), Color(0xFFE8552B)),
    listOf(Color(0xFF6FD6FF), Color(0xFF0C8CE0)),
)

private fun folderGlyph(name: String): ImageVector = when (name.trim().lowercase()) {
    "personal" -> Icons.Filled.Person
    "work" -> Icons.Filled.Work
    "ideas" -> Icons.Filled.Lightbulb
    "travel" -> Icons.Filled.Flight
    "shopping" -> Icons.Filled.ShoppingCart
    "health" -> Icons.Filled.Favorite
    "study", "school" -> Icons.Filled.School
    "finance", "money" -> Icons.Filled.AccountBalanceWallet
    else -> Icons.Filled.Folder
}

/** Gradient tile with a glyph that fits the folder name; colour is stable per name. */
@Composable
fun FolderIcon(name: String, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    val colors = FolderPalette[(name.trim().lowercase().hashCode() and Int.MAX_VALUE) % FolderPalette.size]
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.align(Alignment.TopStart).offset(x = -(size * 0.15f), y = -(size * 0.2f))
                .size(size * 0.7f).background(Color.White.copy(alpha = 0.18f), CircleShape)
        )
        Icon(folderGlyph(name), contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
    }
}

// ---- generic building blocks ------------------------------------------------------------------------------------

@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    centered: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp, bottom = 6.dp).height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground) }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            fontSize = if (onBack == null) 28.sp else 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f).padding(start = if (centered) 0.dp else 8.dp),
            textAlign = if (centered) androidx.compose.ui.text.style.TextAlign.Center else null,
        )
        trailing()
        if (centered && onBack != null) Spacer(Modifier.width(0.dp))
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(cornerDp(20.dp))
    Column(
        modifier = modifier
            .fillMaxWidth()
            .softShadow(shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        content = content,
    )
}

@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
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

/** Soft grey rounded search box used on Home and Settings. */
@Composable
fun SoftSearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface) },
        shape = RoundedCornerShape(cornerDp(16.dp)),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            unfocusedBorderColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 32.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
    }
}

@Composable
fun ChevronRight() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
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
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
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

/** "Apr 26, 2025 • 2:30 PM" (always the full date, as in Note Details). */
fun formatAbsolute(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MMM d, yyyy \u2022 h:mm a", Locale.getDefault()))

fun relativeTime(ms: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = ((now - ms).coerceAtLeast(0L)) / 60_000L
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 120 -> "1 hour ago"
        minutes < 60 * 24 -> "${minutes / 60} hours ago"
        minutes < 60 * 48 -> "Yesterday"
        else -> formatNoteDate(ms, withTime = false)
    }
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

/** Text for list cards and sharing: markers removed, bullets and checklist boxes kept. */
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
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                line.isBlank() -> Spacer(Modifier.height(6.dp))
                else -> Text(markupToAnnotated(line), fontSize = 16.sp, lineHeight = 24.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

// ---- note card (Home grid) --------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(
    note: Note,
    thumbnail: File?,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: () -> Unit = {},
) {
    // Card look comes from the remote configuration: style (elevated / outlined / flat), corner scale, elevation, layout.
    val ui = LocalUiConfig.current
    val style = ui.home.cardStyle
    val compact = ui.home.layout == "compact"
    val shape = RoundedCornerShape(cornerDp(18.dp))
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (style == "elevated") Modifier.softShadow(shape, ui.shapes.cardElevation.dp) else Modifier)
            .clip(shape)
            .background(noteContainerColor(note.colorIndex))
            .then(if (style != "flat") Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), shape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        if (thumbnail != null) {
            AttachmentImage(file = thumbnail, modifier = Modifier.fillMaxWidth().height(150.dp), maxPx = 720)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (thumbnail != null) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier)
                .padding(if (compact) spaceDp(10.dp) else spaceDp(14.dp)),
        ) {
            Text(
                text = note.title.ifBlank { "Untitled" },
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (note.content.isNotBlank()) {
                Text(
                    text = plainText(note.content),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = if (thumbnail != null || compact) 2 else 4,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Text(
                    text = relativeTime(note.updatedAt),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp).weight(1f),
                    maxLines = 1,
                )
                Icon(
                    imageVector = if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (note.pinned) "Unpin" else "Pin",
                    tint = if (note.pinned) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).clip(CircleShape).clickable(onClick = onTogglePin),
                )
            }
        }
    }
}

fun firstImage(note: Note): Attachment? = note.attachments.firstOrNull { it.isImage }
