package app.notes.secret.cwp.call

import android.content.Context
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One LiveKit room connection for one call. Create, [connect], and always [close]. */
class CallSession(context: Context, private val scope: CoroutineScope) {
    private val room: Room = LiveKit.create(context.applicationContext)
    private var events: Job? = null

    private val _remoteVideo = MutableStateFlow<VideoTrack?>(null)
    val remoteVideo: StateFlow<VideoTrack?> = _remoteVideo.asStateFlow()
    private val _localVideo = MutableStateFlow<VideoTrack?>(null)
    val localVideo: StateFlow<VideoTrack?> = _localVideo.asStateFlow()
    private val _remoteJoined = MutableStateFlow(false)
    val remoteJoined: StateFlow<Boolean> = _remoteJoined.asStateFlow()
    private val _ended = MutableStateFlow(false)
    /** True once the other person left or the connection was lost. */
    val ended: StateFlow<Boolean> = _ended.asStateFlow()

    suspend fun connect(creds: LiveKitCredentials, video: Boolean) {
        events = scope.launch {
            room.events.collect { e ->
                when (e) {
                    is RoomEvent.TrackSubscribed -> {
                        _remoteJoined.value = true
                        (e.track as? VideoTrack)?.let { _remoteVideo.value = it }
                    }
                    is RoomEvent.TrackUnsubscribed -> if (e.track is VideoTrack) _remoteVideo.value = null
                    is RoomEvent.ParticipantConnected -> _remoteJoined.value = true
                    is RoomEvent.ParticipantDisconnected -> _ended.value = true
                    is RoomEvent.Disconnected -> _ended.value = true
                    else -> Unit
                }
            }
        }
        room.connect(creds.url, creds.token)
        room.localParticipant.setMicrophoneEnabled(true)
        if (video) {
            room.localParticipant.setCameraEnabled(true)
            _localVideo.value = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
        }
        if (room.remoteParticipants.isNotEmpty()) _remoteJoined.value = true
    }

    suspend fun setMicEnabled(on: Boolean) { room.localParticipant.setMicrophoneEnabled(on) }

    suspend fun setCameraEnabled(on: Boolean) {
        room.localParticipant.setCameraEnabled(on)
        _localVideo.value = if (on) room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack else null
    }

    fun prepareRenderer(renderer: TextureViewRenderer) { room.initVideoRenderer(renderer) }

    fun close() {
        events?.cancel()
        runCatching { room.disconnect() }
        runCatching { room.release() }
    }
}
