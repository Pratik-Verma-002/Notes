package app.notes.secret.cwp.notes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Local notes store: one JSON file, written atomically (temp file + move) so a crash never leaves a half-written file.
 * A corrupt file is kept as `notes.corrupt.json` instead of being overwritten, so nothing is silently lost.
 * Nothing leaves the device from here; Drive backup/sync (see the `drive` package) is a separate, opt-in layer.
 */
class NotesRepository(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Note.serializer())
    private val mutex = Mutex()
    private var loaded = false

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    suspend fun load() {
        withContext(Dispatchers.IO) { mutex.withLock { ensureLoaded() } }
    }

    suspend fun upsert(note: Note) {
        update { list ->
            val i = list.indexOfFirst { it.id == note.id }
            if (i >= 0) list.toMutableList().also { it[i] = note } else list + note
        }
    }

    suspend fun delete(id: String) {
        update { list -> list.filterNot { it.id == id } }
    }

    /** Applies a change to every note in one atomic write (used for folder rename/delete). */
    suspend fun mutate(transform: (List<Note>) -> List<Note>) = update(transform)

    private suspend fun update(transform: (List<Note>) -> List<Note>) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoaded() // never write before the existing file has been read
                val next = transform(_notes.value)
                write(next)
                _notes.value = next
            }
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        _notes.value = read()
        loaded = true
    }

    private fun read(): List<Note> {
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (e: Exception) {
            runCatching { file.copyTo(File(file.parentFile, "notes.corrupt.json"), overwrite = true) }
            emptyList()
        }
    }

    private fun write(list: List<Note>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, list))
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
