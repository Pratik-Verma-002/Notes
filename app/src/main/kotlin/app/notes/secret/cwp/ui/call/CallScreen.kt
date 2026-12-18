package app.notes.secret.cwp.ui.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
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
import app.notes.secret.cwp.call.describeCallError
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
    var videoMode by remember { mutableStateOf(request.video) }
    var camOn by remember { mutableStateOf(request.video) }
    var speakerOn by remember { mutableStateOf(request.video) }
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

    // Turning the camera on during a voice call needs the camera permission first.
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            videoMode = true; camOn = true; speakerOn = true
            scope.launch { runCatching { session.setCameraEnabled(true) } }
        } else note = "Camera permission is needed for video."
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    LaunchedEffect(speakerOn, phase) {
        if (phase == Phase.Connecting || phase == Phase.Connected) {
            @Suppress("DEPRECATION")
            runCatching { audioManager.isSpeakerphoneOn = speakerOn }
        }
    }
    DisposableEffect(Unit) {
        onDispose { @Suppress("DEPRECATION") runCatching { audioManager.isSpeakerphoneOn = false } }
    }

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
                note = describeCallError(e, "Couldn't start the call.")
                delay(3500); onClose()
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
                        note = describeCallError(e, "Couldn't connect the call.")
                        runCatching { repo.setStatus(id, "ended") }
                        delay(3500); onClose()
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

    val status = note.ifBlank {
        when (phase) {
            Phase.Starting -> "Starting…"
            Phase.Ringing -> if (outgoing) "Ringing…" else if (request.video) "Incoming video call" else "Incoming call"
            Phase.Connecting -> "Connecting…"
            Phase.Connected -> "%02d:%02d".format(seconds / 60, seconds % 60)
            Phase.Ended -> "Call ended"
        }
    }
    val incomingRinging = !outgoing && phase == Phase.Ringing
    val videoLayout = (videoMode || remoteVideo != null) && !incomingRinging

    val onEnd: () -> Unit = { hangUp(if (phase == Phase.Ringing || phase == Phase.Starting) (if (outgoing) "ended" else "declined") else "ended") }
    val onVideoButton: () -> Unit = {
        when {
            !videoMode && phase == Phase.Connected -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    videoMode = true; camOn = true; speakerOn = true
                    scope.launch { runCatching { session.setCameraEnabled(true) } }
                } else cameraLauncher.launch(Manifest.permission.CAMERA)
            }
            videoMode && phase == Phase.Connected -> { camOn = !camOn; scope.launch { runCatching { session.setCameraEnabled(camOn) } } }
            else -> Unit
        }
    }
    val onMic: () -> Unit = { micOn = !micOn; scope.launch { runCatching { session.setMicEnabled(micOn) } } }

    if (videoLayout) {
        VideoCallLayout(
            session = session, name = request.peerName, status = status,
            remoteVideo = remoteVideo, localVideo = if (camOn) localVideo else null,
            micOn = micOn, camOn = camOn, speakerOn = speakerOn, ready = phase == Phase.Connected,
            onSpeaker = { speakerOn = !speakerOn }, onVideo = onVideoButton, onMic = onMic, onEnd = onEnd,
            onMinimize = null,
        )
    } else {
        VoiceCallLayout(
            name = request.peerName, status = status, phase = phase, incomingRinging = incomingRinging,
            incomingVideo = request.video, micOn = micOn, speakerOn = speakerOn, ready = phase == Phase.Connected,
            onSpeaker = { speakerOn = !speakerOn }, onVideo = onVideoButton, onMic = onMic, onEnd = onEnd,
            onAccept = {
                if (!allGranted()) { ensurePermissions() } else {
                    havePermissions = true
                    scope.launch { callId?.let { runCatching { repo.setStatus(it, "accepted") } } }
                }
            },
        )
    }
}

private val CallBg = Color(0xFF262B2B)
private val CallPanel = Color(0xFF1B1F1F)
private val CallBtn = Color(0xFF5B6161)
private val EndRed = Color(0xFFF03A3A)

/** Voice call: charcoal screen, big avatar, rounded control panel (speaker, video, mute, end). */
@Composable
private fun VoiceCallLayout(
    name: String, status: String, phase: Phase, incomingRinging: Boolean, incomingVideo: Boolean,
    micOn: Boolean, speakerOn: Boolean, ready: Boolean,
    onSpeaker: () -> Unit, onVideo: () -> Unit, onMic: () -> Unit, onEnd: () -> Unit, onAccept: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().background(CallBg).systemBarsPadding().clickable(enabled = false) {}) {
        Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 20.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(12.dp))
                Text("  Encrypted in transit", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            }
            Text(name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.padding(top = 12.dp, start = 24.dp, end = 24.dp))
            Text(status, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp), maxLines = 3)
            Spacer(Modifier.weight(1f))
            PulsingAvatar(name, pulsing = phase == Phase.Ringing || phase == Phase.Starting || phase == Phase.Connecting)
            Spacer(Modifier.weight(1.2f))
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(CallPanel)
                    .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
                Spacer(Modifier.height(18.dp))
                if (incomingRinging) {
                    Row(horizontalArrangement = Arrangement.spacedBy(64.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        LabeledAction(Icons.Filled.CallEnd, "Decline", EndRed, Color.White, onEnd)
                        LabeledAction(if (incomingVideo) Icons.Filled.Videocam else Icons.Filled.Call, "Accept", Color(0xFF25D366), Color.White, onAccept)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        CallRoundButton(Icons.AutoMirrored.Filled.VolumeUp, "Speaker", if (speakerOn) Color.White else CallBtn, if (speakerOn) Color(0xFF111515) else Color.White, onSpeaker)
                        CallRoundButton(Icons.Filled.Videocam, "Video", CallBtn, Color.White, onVideo, enabled = ready)
                        CallRoundButton(if (micOn) Icons.Filled.Mic else Icons.Filled.MicOff, "Mute", if (micOn) CallBtn else Color.White, if (micOn) Color.White else Color(0xFF111515), onMic, enabled = ready)
                        CallRoundButton(Icons.Filled.CallEnd, "End call", EndRed, Color.White, onEnd)
                    }
                }
            }
        }
    }
}

/** Video call: full-screen picture, name on top, floating pill of controls at the bottom. */
@Composable
private fun VideoCallLayout(
    session: CallSession, name: String, status: String, remoteVideo: VideoTrack?, localVideo: VideoTrack?,
    micOn: Boolean, camOn: Boolean, speakerOn: Boolean, ready: Boolean,
    onSpeaker: () -> Unit, onVideo: () -> Unit, onMic: () -> Unit, onEnd: () -> Unit, onMinimize: (() -> Unit)?,
) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0A)).clickable(enabled = false) {}) {
        if (remoteVideo != null) {
            VideoSurface(session, remoteVideo, Modifier.fillMaxSize())
        } else {
            Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                PulsingAvatar(name, pulsing = !ready)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().systemBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable(enabled = onMinimize != null) { onMinimize?.invoke() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimise", tint = Color.White)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(status, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 2)
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
            }
        }
        if (localVideo != null) {
            VideoSurface(
                session, localVideo,
                Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(top = 64.dp, end = 14.dp)
                    .size(width = 104.dp, height = 148.dp).clip(RoundedCornerShape(16.dp)),
            )
        }
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp, start = 16.dp, end = 16.dp)
                .clip(RoundedCornerShape(32.dp)).background(Color(0xFF1C1C1E).copy(alpha = 0.92f)).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            CallRoundButton(Icons.Filled.MoreHoriz, "More", CallBtn.copy(alpha = 0.7f), Color.White, {}, size = 50.dp, enabled = false)
            CallRoundButton(Icons.Filled.Videocam, "Camera", if (camOn) CallBtn.copy(alpha = 0.7f) else Color.White, if (camOn) Color.White else Color(0xFF111515), onVideo, size = 50.dp, enabled = ready)
            CallRoundButton(Icons.AutoMirrored.Filled.VolumeUp, "Speaker", if (speakerOn) Color.White else CallBtn.copy(alpha = 0.7f), if (speakerOn) Color(0xFF111515) else Color.White, onSpeaker, size = 50.dp)
            CallRoundButton(if (micOn) Icons.Filled.Mic else Icons.Filled.MicOff, "Mute", if (micOn) CallBtn.copy(alpha = 0.7f) else Color.White, if (micOn) Color.White else Color(0xFF111515), onMic, size = 50.dp, enabled = ready)
            CallRoundButton(Icons.Filled.CallEnd, "End call", EndRed, Color.White, onEnd, size = 50.dp)
        }
    }
}

@Composable
private fun PulsingAvatar(name: String, pulsing: Boolean) {
    val t = rememberInfiniteTransition(label = "pulse")
    val ring by t.animateFloat(1f, 1.45f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "ring")
    val fade by t.animateFloat(0.35f, 0f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "fade")
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(210.dp)) {
        if (pulsing) Box(Modifier.size(150.dp).scale(ring).alpha(fade).clip(CircleShape).background(Color.White))
        Box(Modifier.size(158.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
            Avatar(name, 144.dp)
        }
    }
}

@Composable
private fun CallRoundButton(
    icon: ImageVector, description: String, background: Color, tint: Color, onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 60.dp, enabled: Boolean = true,
) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(background).alpha(if (enabled) 1f else 0.5f).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size * 0.45f)) }
}

@Composable
private fun LabeledAction(icon: ImageVector, label: String, background: Color, tint: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CallRoundButton(icon, label, background, tint, onClick, size = 68.dp)
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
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
