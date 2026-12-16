package app.notes.secret.cwp.ui.call

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.notes.secret.cwp.call.CallInfo
import app.notes.secret.cwp.call.CallRepository
import app.notes.secret.cwp.call.CallSession
import app.notes.secret.cwp.ui.Avatar
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the UI was asked to show: a call I am placing, or a ringing call [incoming] for me. */
data class CallRequest(val chatId: String, val peerUid: String, val peerName: String, val video: Boolean, val incoming: CallInfo? = null)

private enum class Phase { Starting, Ringing, Connecting, Connected, Ended }

@Composable
fun CallScreen(repo: CallRepository, myUid: String, request: CallRequest, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val outgoing = request.incoming == null
    var callId by remember { mutableStateOf(request.incoming?.id) }
    var phase by remember { mutableStateOf(if (outgoing) Phase.Starting else Phase.Ringing) }
    var note by remember { mutableStateOf("") }
    var micOn by remember { mutableStateOf(true) }
    var camOn by remember { mutableStateOf(request.video) }
    var seconds by remember { mutableIntStateOf(0) }
    val session = remember { CallSession(context, scope) }
    var joined by remember { mutableStateOf(false) }
    var permissionsAsked by remember { mutableStateOf(false) }
    var havePermissions by remember { mutableStateOf(false) }

    val needed = remember { buildList { add(Manifest.permission.RECORD_AUDIO); if (request.video) add(Manifest.permission.CAMERA) }.toTypedArray() }
    fun allGranted() = needed.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        havePermissions = allGranted()
        if (!havePermissions) note = "Microphone${if (request.video) " and camera" else ""} permission is needed for calls."
    }
    fun ensurePermissions() { if (allGranted()) havePermissions = true else if (!permissionsAsked) { permissionsAsked = true; permLauncher.launch(needed) } }

    fun hangUp(status: String) {
        val id = callId
        scope.launch {
            if (id != null) runCatching { repo.setStatus(id, status) }
            phase = Phase.Ended
            onClose()
        }
    }

    // Always release the camera, microphone and connection when the screen goes away.
    DisposableEffect(Unit) { onDispose { session.close() } }

    // Outgoing: place the call once the microphone (and camera) are allowed.
    LaunchedEffect(Unit) { if (outgoing) ensurePermissions() }
    LaunchedEffect(havePermissions) {
        if (outgoing && havePermissions && callId == null) {
            try {
                val info = repo.startCall(request.chatId, request.peerUid, request.video)
                callId = info.id
                phase = Phase.Ringing
            } catch (e: Exception) {
                note = "Couldn't start the call."; delay(1500); onClose()
            }
        }
    }

    // Follow the call document: both sides join the LiveKit room once it is accepted.
    LaunchedEffect(callId) {
        val id = callId ?: return@LaunchedEffect
        repo.observe(id).collect { info ->
            when {
                info == null -> Unit
                info.status == "accepted" && !joined && havePermissions -> {
                    joined = true
                    phase = Phase.Connecting
                    try {
                        session.connect(repo.credentials(id), request.video)
                        phase = Phase.Connected
                    } catch (e: Exception) {
                        note = "Couldn't connect the call."
                        runCatching { repo.setStatus(id, "ended") }
                        delay(1500); onClose()
                    }
                }
                info.status == "declined" -> { note = "Call declined"; phase = Phase.Ended; delay(1200); onClose() }
                info.status == "missed" -> { note = "No answer"; phase = Phase.Ended; delay(1200); onClose() }
                info.status == "ended" -> { phase = Phase.Ended; onClose() }
            }
        }
    }
    // Caller gives up after the ring timeout.
    LaunchedEffect(phase) {
        if (outgoing && phase == Phase.Ringing) { delay(CallRepository.RING_TIMEOUT_MS); if (phase == Phase.Ringing) hangUp("missed") }
    }
    // The other person hung up.
    val ended by session.ended.collectAsState()
    LaunchedEffect(ended) { if (ended && phase == Phase.Connected) hangUp("ended") }
    LaunchedEffect(phase) { if (phase == Phase.Connected) { while (true) { delay(1000); seconds++ } } }

    val remoteVideo by session.remoteVideo.collectAsState()
    val localVideo by session.localVideo.collectAsState()

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0B1235)).systemBarsPadding().clickable(enabled = false) {}) {
        if (request.video && remoteVideo != null) VideoSurface(session, remoteVideo, Modifier.fillMaxSize())
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!(request.video && remoteVideo != null)) {
                Spacer(Modifier.height(72.dp))
                Avatar(request.peerName, 120.dp)
            }
            Text(request.peerName, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
            Text(
                note.ifBlank {
                    when (phase) {
                        Phase.Starting -> "Starting…"
                        Phase.Ringing -> if (outgoing) "Ringing…" else if (request.video) "Incoming video call" else "Incoming call"
                        Phase.Connecting -> "Connecting…"
                        Phase.Connected -> "%d:%02d".format(seconds / 60, seconds % 60)
                        Phase.Ended -> "Call ended"
                    }
                },
                color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.weight(1f))

            if (request.video && localVideo != null && camOn) {
                VideoSurface(session, localVideo, Modifier.align(Alignment.End).size(width = 110.dp, height = 160.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)))
                Spacer(Modifier.height(16.dp))
            }

            if (!outgoing && phase == Phase.Ringing) {
                Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                    RoundAction(Icons.Filled.CallEnd, "Decline", Color(0xFFE5484D)) { hangUp("declined") }
                    RoundAction(if (request.video) Icons.Filled.Videocam else Icons.Filled.Call, "Accept", Color(0xFF2EB67D)) {
                        if (!allGranted()) { ensurePermissions(); return@RoundAction }
                        havePermissions = true
                        scope.launch { callId?.let { runCatching { repo.setStatus(it, "accepted") } } }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (phase == Phase.Connected) {
                        RoundAction(if (micOn) Icons.Filled.Mic else Icons.Filled.MicOff, "Mute", Color.White.copy(alpha = 0.18f)) {
                            micOn = !micOn; scope.launch { runCatching { session.setMicEnabled(micOn) } }
                        }
                        if (request.video) RoundAction(if (camOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff, "Camera", Color.White.copy(alpha = 0.18f)) {
                            camOn = !camOn; scope.launch { runCatching { session.setCameraEnabled(camOn) } }
                        }
                    }
                    RoundAction(Icons.Filled.CallEnd, "End call", Color(0xFFE5484D)) { hangUp(if (phase == Phase.Ringing || phase == Phase.Starting) (if (outgoing) "ended" else "declined") else "ended") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, description: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(64.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(28.dp)) }
}

/** Renders a LiveKit video track. The renderer is detached from the track when it changes or the view goes away. */
@Composable
private fun VideoSurface(session: CallSession, track: VideoTrack?, modifier: Modifier) {
    var renderer by remember { mutableStateOf<TextureViewRenderer?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx -> TextureViewRenderer(ctx).also { session.prepareRenderer(it); renderer = it } },
    )
    DisposableEffect(track, renderer) {
        val r = renderer
        if (track != null && r != null) track.addRenderer(r)
        onDispose { if (track != null && r != null) runCatching { track.removeRenderer(r) } }
    }
}
