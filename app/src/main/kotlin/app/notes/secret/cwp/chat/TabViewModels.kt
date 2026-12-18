package app.notes.secret.cwp.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.notes.secret.cwp.call.CallInfo
import app.notes.secret.cwp.call.CallRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Recent calls for the Calls tab. */
class CallsViewModel(callRepo: CallRepository) : ViewModel() {
    val calls: StateFlow<List<CallInfo>?> = callRepo.history()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

/** Everyone's live statuses (mine first) for the Updates tab. */
class UpdatesViewModel(private val repo: ChatRepository, private val chats: StateFlow<List<ChatSummary>>, val myUid: String) : ViewModel() {
    private val _mine = MutableStateFlow<List<StatusPost>>(emptyList())
    val mine: StateFlow<List<StatusPost>> = _mine.asStateFlow()
    private val _others = MutableStateFlow<Map<String, List<StatusPost>>>(emptyMap())
    /** Partner uid -> their live statuses. */
    val others: StateFlow<Map<String, List<StatusPost>>> = _others.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch {
            try {
                _mine.value = runCatching { repo.statusesOf(myUid) }.getOrElse { throw it }
                val map = mutableMapOf<String, List<StatusPost>>()
                for (c in chats.value.map { it.otherUid }.distinct()) {
                    val list = runCatching { repo.statusesOf(c) }.getOrDefault(emptyList())
                    if (list.isNotEmpty()) map[c] = list
                }
                _others.value = map
                _message.value = null
            } catch (e: Exception) {
                _message.value = "Updates aren't available yet. Publish the latest firebase/firestore.rules, then pull to refresh."
            } finally {
                _loading.value = false
            }
        }
    }

    fun post(text: String, colorIndex: Int, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = try {
                kotlinx.coroutines.withTimeout(10_000) { repo.postStatus(text, colorIndex) }
                true
            } catch (e: Exception) { false }
            if (ok) refresh()
            onDone(ok)
        }
    }

    fun delete(s: StatusPost) {
        viewModelScope.launch {
            runCatching { repo.deleteStatus(s.id) }
            _mine.value = _mine.value.filter { it.id != s.id }
        }
    }
}
