package app.notes.secret.cwp.notes

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class NotesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = NotesRepository(File(app.filesDir, "notes.json"))

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** The note currently open in the editor (null = list screen). Lives here so rotation never loses typing. */
    private val _draft = MutableStateFlow<Note?>(null)
    val draft: StateFlow<Note?> = _draft.asStateFlow()

    /** Pinned first, then most recently edited; filtered by the search box. */
    val visibleNotes: StateFlow<List<Note>> = combine(repo.notes, _query) { list, q ->
        val needle = q.trim()
        list.filter { needle.isEmpty() || it.title.contains(needle, ignoreCase = true) || it.content.contains(needle, ignoreCase = true) }
            .sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val noteCount: StateFlow<Int> = combine(repo.notes, _query) { list, _ -> list.size }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    init {
        viewModelScope.launch { repo.load() }
    }

    fun setQuery(q: String) { _query.value = q }

    fun newNote() { _draft.value = Note() }
    fun open(note: Note) { _draft.value = note }

    fun updateDraft(title: String, content: String) {
        _draft.update { it?.copy(title = title, content = content) }
    }

    fun togglePinDraft() {
        _draft.update { it?.copy(pinned = !it.pinned) }
    }

    /** Back from the editor: save (or drop, if empty) and return to the list. */
    fun closeEditor() {
        val d = _draft.value ?: return
        _draft.value = null
        commit(d)
    }

    /** App going to background: persist the draft but keep the editor open. */
    fun persistDraft() {
        _draft.value?.let { commit(it) }
    }

    fun deleteDraft() {
        val d = _draft.value ?: return
        _draft.value = null
        viewModelScope.launch { repo.delete(d.id) }
    }

    private fun commit(d: Note) {
        viewModelScope.launch {
            if (d.title.isBlank() && d.content.isBlank()) {
                repo.delete(d.id)
                return@launch
            }
            val existing = repo.notes.value.firstOrNull { it.id == d.id }
            val unchanged = existing != null && existing.title == d.title &&
                existing.content == d.content && existing.pinned == d.pinned
            if (!unchanged) repo.upsert(d.copy(updatedAt = System.currentTimeMillis()))
        }
    }
}
