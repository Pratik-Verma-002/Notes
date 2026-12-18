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
import kotlinx.coroutines.launch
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
    fun sendUri(resolver: ContentResolver, uri: Uri) {
        var name = "file"; var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { c.getString(0)?.let { name = it }; if (!c.isNull(1)) size = c.getLong(1) }
            }
        }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        uploadMedia(uri, mime, name, size, 0L, deleteAfter = null)
    }

    /** A recorded voice note (m4a). The temporary file is deleted after the upload. */
    fun sendVoice(file: File, durationMs: Long) =
        uploadMedia(Uri.fromFile(file), "audio/mp4", "Voice message.m4a", file.length(), durationMs, deleteAfter = file)

    private fun uploadMedia(uri: Uri, mime: String, name: String, size: Long, durationMs: Long, deleteAfter: File?) {
        if (size > MAX_MEDIA_BYTES) {
            _error.value = "That file is too large. The limit is 25 MB."
            deleteAfter?.delete()
            return
        }
        val replyTarget = _replyTo.value
        _replyTo.value = null
        _uploading.value += 1
        viewModelScope.launch {
            try {
                repo.sendMedia(chatId, otherUid, uri, mediaKindFor(mime), mime, name, size.coerceAtLeast(0L), durationMs, replyTarget)
            } catch (e: Exception) {
                _error.value = "Couldn't send the attachment. Check your connection and try again."
            } finally {
                _uploading.value -= 1
                deleteAfter?.delete()
            }
        }
    }

    /** Downloads an attachment (cached for this conversation) and returns the file. */
    suspend fun mediaFile(m: ChatMessage): File? {
        archive?.mediaFile(chatId, m.id, mediaDir)?.let { return it }
        return try { repo.downloadMedia(m, mediaDir) } catch (e: Exception) { null }
    }

    override fun onCleared() {
        mediaDir.deleteRecursively()
    }

    fun delete(m: ChatMessage) { viewModelScope.launch { runCatching { repo.delete(chatId, m.id) } } }

    fun react(m: ChatMessage, emoji: String) {
        val mine = m.reactions[myUid]
        viewModelScope.launch { runCatching { repo.react(chatId, m.id, if (mine == emoji) null else emoji) } }
    }

    fun clearError() { _error.value = null }
}
