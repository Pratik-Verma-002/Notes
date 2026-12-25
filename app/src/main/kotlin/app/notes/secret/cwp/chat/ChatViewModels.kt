package app.notes.secret.cwp.chat

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import app.notes.secret.cwp.nativeengine.NativeEngine
import app.notes.secret.cwp.nativeengine.VideoPipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class SearchState(
    val loading: Boolean = false,
    val result: PublicProfile? = null,
    val message: String? = null,
)

/** Chat list, profiles of the people in it, and "new chat" search. */
class ChatListViewModel(private val repo: ChatRepository, val myUid: String) : ViewModel() {
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val chats: StateFlow<List<ChatSummary>> = repo.chats()
        .catch { _error.value = "Couldn't load your chats. Check your connection and that the Firestore rules are deployed."; emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _profiles = MutableStateFlow<Map<String, PublicProfile>>(emptyMap())
    val profiles: StateFlow<Map<String, PublicProfile>> = _profiles.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val deliveredChecked = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            chats.collect { list ->
                for (c in list) {
                    if (!_profiles.value.containsKey(c.otherUid)) {
                        runCatching { repo.profile(c.otherUid) }.getOrNull()?.let { p -> _profiles.value = _profiles.value + (c.otherUid to p) }
                    }
                    // New messages from the other person reached this phone: tell them (the double tick).
                    val key = "${c.id}:${c.updatedAt}"
                    if (c.unread > 0 && c.lastSenderId.isNotEmpty() && c.lastSenderId != myUid && deliveredChecked.add(key)) {
                        runCatching { repo.markDeliveredLatest(c.id) }
                    }
                }
            }
        }
    }

    fun searchUser(query: String) {
        val q = query.trim().lowercase().removePrefix("@")
        if (q.isEmpty()) { _search.value = SearchState(); return }
        viewModelScope.launch {
            _search.value = SearchState(loading = true)
            _search.value = try {
                val p = repo.findByUsername(q)
                when {
                    p == null -> SearchState(message = "No user found with that exact username.")
                    p.uid == myUid -> SearchState(message = "That's your own username.")
                    else -> SearchState(result = p)
                }
            } catch (e: Exception) {
                SearchState(message = "Search failed. Check your connection and try again.")
            }
        }
    }

    fun clearSearch() { _search.value = SearchState() }

    /** Creates the chat if needed and returns its id through [onReady]. */
    fun startChat(profile: PublicProfile, onReady: (String) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                _profiles.value = _profiles.value + (profile.uid to profile)
                onReady(repo.ensureChat(profile.uid))
            } catch (e: Exception) {
                onError("Couldn't start the chat. Please try again.")
            }
        }
    }

    fun setPinned(c: ChatSummary, on: Boolean) = flag(c, "pinnedBy", on)
    fun setMuted(c: ChatSummary, on: Boolean) = flag(c, "mutedBy", on)
    fun setArchived(c: ChatSummary, on: Boolean) = flag(c, "archivedBy", on)

    private fun flag(c: ChatSummary, field: String, on: Boolean) {
        viewModelScope.launch { runCatching { repo.setFlag(c.id, field, on) } }
    }
}

/** One open conversation. */
class ConversationViewModel(
    private val repo: ChatRepository,
    val chatId: String,
    val otherUid: String,
    val myUid: String,
    /** Cache folder for downloaded attachments. Wiped when the conversation closes so no private media stays on disk. */
    private val mediaDir: File,
    /** History restored from a Drive backup (optional). */
    private val archive: ChatArchive? = null,
) : ViewModel() {
    private val _uploading = MutableStateFlow(0)
    /** Number of attachments currently uploading. */
    val uploading: StateFlow<Int> = _uploading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    /** False until the first page has arrived (or failed), so the screen can show a loading skeleton. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val live: StateFlow<List<ChatMessage>> = repo.latestMessages(chatId)
        .onEach { _loaded.value = true }
        .catch { _error.value = "Couldn't load messages."; _loaded.value = true; emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private var prefetched = false

    private val older = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val archived = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val _endReached = MutableStateFlow(false)
    private var loadingOlder = false

    private val _loadingOlderState = MutableStateFlow(false)
    val loadingOlderMessages: StateFlow<Boolean> = _loadingOlderState.asStateFlow()

    private val _olderFailed = MutableStateFlow(false)
    /** Loading older messages failed: the list shows a "Tap to retry" row instead of an error message. */
    val olderFailed: StateFlow<Boolean> = _olderFailed.asStateFlow()

    val endReached: StateFlow<Boolean> = _endReached.asStateFlow()

    /** Newest first. */
    val messages: StateFlow<List<ChatMessage>> = combine(live, older, archived) { l, o, a ->
        val seen = HashSet<String>()
        (l + o + a).filter { seen.add(it.id) }.sortedByDescending { it.createdAt }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _profile = MutableStateFlow<PublicProfile?>(null)
    val profile: StateFlow<PublicProfile?> = _profile.asStateFlow()

    private val _replyTo = MutableStateFlow<ChatMessage?>(null)
    val replyTo: StateFlow<ChatMessage?> = _replyTo.asStateFlow()
    private val _editing = MutableStateFlow<ChatMessage?>(null)
    val editing: StateFlow<ChatMessage?> = _editing.asStateFlow()

    init {
        viewModelScope.launch { _profile.value = runCatching { repo.profile(otherUid) }.getOrNull() }
        if (archive != null) {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { archived.value = runCatching { archive.messages(chatId) }.getOrDefault(emptyList()) }
        }
        viewModelScope.launch {
            // The conversation is open: everything from the other person is delivered and read.
            live.collect { list ->
                if (!prefetched && _loaded.value && list.isNotEmpty()) {
                    prefetched = true
                    // The first page is in (possibly from the cache): quietly fetch the next one too.
                    loadOlder()
                }
                runCatching { repo.markIncoming(chatId, list, read = true) }
                if (list.any { it.senderId != myUid }) runCatching { repo.resetUnread(chatId) }
            }
        }
    }

    fun loadOlder() {
        val oldest = live.value.lastOrNull { !it.pending } ?: messages.value.lastOrNull { !it.pending } ?: return
        val from = (older.value.lastOrNull() ?: oldest)
        if (loadingOlder || _endReached.value) return
        loadingOlder = true
        _loadingOlderState.value = true
        _olderFailed.value = false
        viewModelScope.launch {
            try {
                val page = repo.older(chatId, from)
                if (page.size < CHAT_PAGE_SIZE) _endReached.value = true
                older.value = older.value + page
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _olderFailed.value = true
            } finally {
                loadingOlder = false
                _loadingOlderState.value = false
            }
        }
    }

    fun retryOlder() {
        _olderFailed.value = false
        loadOlder()
    }

    fun reply(m: ChatMessage?) { _replyTo.value = m; if (m != null) _editing.value = null }
    fun startEdit(m: ChatMessage?) { _editing.value = m; if (m != null) _replyTo.value = null }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val editTarget = _editing.value
        val replyTarget = _replyTo.value
        _editing.value = null
        _replyTo.value = null
        viewModelScope.launch {
            try {
                if (editTarget != null) repo.edit(chatId, editTarget.id, t) else repo.send(chatId, otherUid, t, replyTarget)
            } catch (e: Exception) {
                _error.value = "Message couldn't be sent. It will retry when you're online."
            }
        }
    }

    /** An attachment picked from the phone. Mime type, name and size come from the content resolver. */
    private val _uploadUi = MutableStateFlow<UploadUi?>(null)
    /** What the "Preparing your file" popup shows. Null when nothing is being sent: the popup is then gone. */
    val uploadUi: StateFlow<UploadUi?> = _uploadUi.asStateFlow()

    private val uploadMutex = Mutex()
    private val uploadJobs = mutableSetOf<Job>()
    private var batchTotal = 0
    private var batchDone = 0

    /**
     * A file the person picked. It is first copied into this app (the picker's temporary access can end, and slow
     * file managers stall the upload), images are shrunk, and only then uploaded. [lowRam] picks smaller images
     * and a lighter decoder for weak phones.
     */
    fun sendUri(resolver: ContentResolver, uri: Uri, lowRam: Boolean = false) {
        var name = "file"; var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { c.getString(0)?.let { name = it }; if (!c.isNull(1)) size = c.getLong(1) }
            }
        }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        enqueueUpload(resolver, uri, mime, name, size, 0L, lowRam, showPopup = true, deleteAfter = null)
    }

    /** A recorded voice note (m4a). The temporary file is deleted after the upload. */
    fun sendVoice(file: File, durationMs: Long) =
        enqueueUpload(null, Uri.fromFile(file), "audio/mp4", "Voice message.m4a", file.length(), durationMs, false, showPopup = false, deleteAfter = file)

    /** Re-encodes a large video with the hardware codecs; null keeps the original (unsupported phone or format). */
    private suspend fun compressVideo(source: PreparedFile, work: File, lowRam: Boolean): PreparedFile? {
        val engine = NativeEngine.clientOrNull()?.engine ?: return null
        val out = File(work, "tc_${System.nanoTime()}.mp4")
        return try {
            VideoPipeline(engine).transcode(source.file, out, if (lowRam) 640 else 1280, if (lowRam) 1_200_000 else 2_500_000) { f ->
                _uploadUi.value = _uploadUi.value?.copy(fraction = f)
            }
            if (out.length() in 1 until source.size) {
                PreparedFile(out, "video/mp4", "${source.name.substringBeforeLast('.', source.name)}.mp4", out.length())
            } else {
                out.delete()
                null
            }
        } catch (e: CancellationException) {
            out.delete()
            throw e
        } catch (e: Exception) {
            out.delete()
            null
        }
    }

    fun cancelUploads() {
        uploadJobs.toList().forEach { it.cancel() }
    }

    private fun enqueueUpload(
        resolver: ContentResolver?, uri: Uri, mime: String, name: String, size: Long, durationMs: Long,
        lowRam: Boolean, showPopup: Boolean, deleteAfter: File?,
    ) {
        if (size > MAX_MEDIA_BYTES) {
            _error.value = "That file is too large. The limit is 25 MB."
            deleteAfter?.delete()
            return
        }
        val replyTarget = _replyTo.value
        _replyTo.value = null
        _uploading.value += 1
        if (showPopup) batchTotal += 1
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val work = File(mediaDir, "upload_tmp").apply { mkdirs() }
            val made = mutableListOf<File>()
            try {
                uploadMutex.withLock {
                    if (showPopup) _uploadUi.value = UploadUi(name, size, preparing = true, fraction = 0f, index = batchDone + 1, total = batchTotal)
                    // Attempt 1: normal quality. Attempt 2 (after a failure): a much smaller copy, for weak phones or slow networks.
                    var attempt = 0
                    while (true) {
                        var prepared = withContext(Dispatchers.IO) {
                            prepareForUpload(resolver, uri, mime, name, size, work, lowRam, attempt)
                        }
                        made += prepared.file
                        if (prepared.mime.startsWith("video/") && prepared.size > COMPRESS_VIDEO_ABOVE) {
                            compressVideo(prepared, work, lowRam)?.let { smaller ->
                                made += smaller.file
                                prepared = smaller
                            }
                        }
                        if (showPopup) _uploadUi.value = UploadUi(prepared.name, prepared.size, preparing = false, fraction = 0f, index = batchDone + 1, total = batchTotal)
                        try {
                            repo.sendMedia(
                                chatId, otherUid, prepared.file, mediaKindFor(prepared.mime), prepared.mime, prepared.name,
                                prepared.size, durationMs, replyTarget,
                            ) { f -> if (showPopup) _uploadUi.value = _uploadUi.value?.copy(fraction = f) }
                            break
                        } catch (e: Throwable) {
                            if (e is CancellationException) throw e
                            if (attempt >= 1 || !isRetryableWithSmallerFile(e, prepared.mime)) throw e
                            attempt++
                        }
                    }
                }
            } catch (e: Throwable) {
                if (e is CancellationException) { /* the person pressed Cancel */ }
                else _error.value = describeUploadError(e)
            } finally {
                made.forEach { it.delete() }
                deleteAfter?.delete()
                uploadJobs.remove(coroutineContext[Job])
                _uploading.value -= 1
                if (showPopup) {
                    batchDone += 1
                    if (batchDone >= batchTotal || uploadJobs.none { it.isActive }) { batchDone = 0; batchTotal = 0; _uploadUi.value = null }
                }
            }
        }
        uploadJobs.add(job)
        job.start()
    }

    /** Downloads an attachment (cached for this conversation) and returns the file. */
    suspend fun mediaFile(m: ChatMessage): File? {
        archive?.mediaFile(chatId, m.id, mediaDir)?.let { return it }
        return try { repo.downloadMedia(m, mediaDir) } catch (e: Exception) { null }
    }

    override fun onCleared() {
        mediaDir.deleteRecursively()
    }

    fun delete(m: ChatMessage) {
        viewModelScope.launch {
            runCatching { repo.delete(chatId, m.id) }
            // The encrypted copy of a photo/file/voice message is also removed from the sender's Drive.
            if (m.senderId == myUid && m.mediaKey != null) m.mediaPath?.let { repo.deleteDriveCopy(it.substringAfterLast('/')) }
        }
    }

    fun react(m: ChatMessage, emoji: String) {
        val mine = m.reactions[myUid]
        viewModelScope.launch { runCatching { repo.react(chatId, m.id, if (mine == emoji) null else emoji) } }
    }

    fun clearError() { _error.value = null }
}

/** Videos bigger than this are compressed before sending. */
private const val COMPRESS_VIDEO_ABOVE = 8L * 1024 * 1024
