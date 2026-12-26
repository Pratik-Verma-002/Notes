package app.notes.secret.cwp.notes

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.notes.secret.cwp.auth.Account
import app.notes.secret.cwp.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.roundToInt

private const val PROFILE_MAX_SIDE = 1024
private const val PROFILE_MAX_BYTES = 40_000_000

enum class HomeFilter(val label: String) { All("All"), Pinned("Pinned"), Favorites("Favorites"), Archived("Archived") }

/** Notes, attachments, photos and settings live in `files/users/<uid>/`, so each account has its own data. */
private fun prepareUserDir(app: Application, uid: String): File {
    val dir = File(app.filesDir, "users/$uid").apply { mkdirs() }
    val legacyNotes = File(app.filesDir, "notes.json")
    val mine = File(dir, "notes.json")
    if (legacyNotes.exists() && !mine.exists()) {
        // The first account on a device that already had notes adopts them.
        legacyNotes.renameTo(mine)
        File(app.filesDir, "attachments").takeIf { it.exists() }?.renameTo(File(dir, "attachments"))
        File(app.filesDir, "profile").takeIf { it.exists() }?.renameTo(File(dir, "profile"))
    }
    return dir
}

class NotesViewModel(app: Application, account: Account) : AndroidViewModel(app) {
    private val userDir = prepareUserDir(app, account.uid)
    private val repo = NotesRepository(File(userDir, "notes.json"))
    private val attachmentStore = AttachmentStore(File(userDir, "attachments"))
    val settings = AppSettings(app, account.uid).also { it.seedProfile(account.name, account.email) }

    /** Folder that holds this account's attachment files (used by backup and restore). */
    val attachmentsDirectory: File get() = File(userDir, "attachments")

    /** Adds notes from a restored backup: new ones are added, existing ones are replaced only if the backup copy is newer. */
    suspend fun mergeRestoredNotes(restored: List<Note>) {
        repo.mutate { current ->
            val byId = current.associateBy { it.id }
            val merged = current.toMutableList()
            for (n in restored) {
                val existing = byId[n.id]
                if (existing == null) merged += n
                else if (n.updatedAt > existing.updatedAt) merged[merged.indexOfFirst { it.id == n.id }] = n
            }
            merged
        }
    }

    /** Every note, including archived and trashed. Screens filter what they need. */
    val allNotes: StateFlow<List<Note>> = repo.notes

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(HomeFilter.All)
    val filter: StateFlow<HomeFilter> = _filter.asStateFlow()

    /** Folder chip selected on Home (null = "All"). */
    private val _folderFilter = MutableStateFlow<String?>(null)
    val folderFilter: StateFlow<String?> = _folderFilter.asStateFlow()

    /** Note open in the detail screen (by id, so the screen always shows the latest saved version). */
    private val _viewingId = MutableStateFlow<String?>(null)
    val viewingId: StateFlow<String?> = _viewingId.asStateFlow()

    /** Note open in the editor. Lives here so rotation never loses typing. */
    private val _draft = MutableStateFlow<Note?>(null)
    val draft: StateFlow<Note?> = _draft.asStateFlow()
    private val _draftIsNew = MutableStateFlow(false)
    val draftIsNew: StateFlow<Boolean> = _draftIsNew.asStateFlow()

    // Android may close a background app to free memory. The open note is remembered on disk and reopened.
    init {
        val resumeFile = File(userDir, "resume.txt")
        viewModelScope.launch {
            repo.load()
            val saved = withContext(Dispatchers.IO) { runCatching { resumeFile.readText().split('|') }.getOrNull() }
            if (saved != null && saved.size == 3 && System.currentTimeMillis() - (saved[2].toLongOrNull() ?: 0L) < RESUME_WINDOW_MS) {
                val note = repo.notes.value.firstOrNull { it.id == saved[1] && it.deletedAt == null }
                if (note != null && _draft.value == null && _viewingId.value == null) {
                    if (saved[0] == "edit") editNote(note) else openDetail(note)
                }
            }
            combine(_draft, _viewingId) { draft, viewing ->
                when {
                    draft != null -> "edit" to draft.id
                    viewing != null -> "view" to viewing
                    else -> null
                }
            }.distinctUntilChanged().collect { open ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (open == null) resumeFile.delete()
                        else { resumeFile.parentFile?.mkdirs(); resumeFile.writeText("${open.first}|${open.second}|${System.currentTimeMillis()}") }
                    }
                }
            }
        }
    }

    val visibleNotes: StateFlow<List<Note>> = combine(repo.notes, _query, _filter, _folderFilter) { list, q, f, folder ->
        val needle = q.trim()
        list.asSequence()
            .filter { it.deletedAt == null }
            .filter {
                when (f) {
                    HomeFilter.All -> !it.archived
                    HomeFilter.Pinned -> it.pinned && !it.archived
                    HomeFilter.Favorites -> it.favorite && !it.archived
                    HomeFilter.Archived -> it.archived
                }
            }
            .filter { folder == null || it.folder.equals(folder, ignoreCase = true) }
            .filter { needle.isEmpty() || it.title.contains(needle, true) || it.content.contains(needle, true) || it.tags.any { t -> t.contains(needle, true) } }
            .sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt })
            .toList()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val archivedNotes: StateFlow<List<Note>> = repo.notes.combine(_query) { list, _ ->
        list.filter { it.deletedAt == null && it.archived }.sortedByDescending { it.updatedAt }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoriteNotes: StateFlow<List<Note>> = repo.notes.combine(_query) { list, _ ->
        list.filter { it.deletedAt == null && it.favorite }.sortedByDescending { it.updatedAt }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val trashedNotes: StateFlow<List<Note>> = repo.notes.combine(_query) { list, _ ->
        list.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val folders: StateFlow<List<String>> = combine(repo.notes, settings.customFolders) { notes, custom ->
        (BUILT_IN_FOLDERS + custom + notes.map { it.folder })
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, BUILT_IN_FOLDERS)

    init {
        viewModelScope.launch { repo.load() }
    }

    // ---- list state ---------------------------------------------------------------------------------------------
    fun setQuery(q: String) { _query.value = q }
    fun setFilter(f: HomeFilter) { _filter.value = f }
    fun setFolderFilter(folder: String?) { _folderFilter.value = folder }
    fun addFolder(name: String) = settings.addFolder(name)

    /** Renames a custom folder and moves every note in it. Built-in folders are left alone. */
    fun renameFolder(old: String, new: String) {
        val n = new.trim()
        if (n.isEmpty() || isBuiltInFolder(old)) return
        settings.renameFolder(old, n)
        viewModelScope.launch { repo.mutate { list -> list.map { if (it.folder.equals(old, true)) it.copy(folder = n) else it } } }
        if (_folderFilter.value.equals(old, ignoreCase = true)) _folderFilter.value = n
    }

    /** Deletes a custom folder; its notes are moved to Personal, never deleted. */
    fun deleteFolder(name: String) {
        if (isBuiltInFolder(name)) return
        settings.removeFolder(name)
        viewModelScope.launch { repo.mutate { list -> list.map { if (it.folder.equals(name, true)) it.copy(folder = DEFAULT_FOLDER) else it } } }
        if (_folderFilter.value.equals(name, ignoreCase = true)) _folderFilter.value = null
    }

    // ---- detail -------------------------------------------------------------------------------------------------
    fun openDetail(note: Note) { _viewingId.value = note.id }
    fun closeDetail() { _viewingId.value = null }

    fun togglePin(note: Note) = update(note) { it.copy(pinned = !it.pinned) }
    fun toggleFavorite(note: Note) = update(note) { it.copy(favorite = !it.favorite) }
    fun toggleArchive(note: Note) = update(note) { it.copy(archived = !it.archived, pinned = if (!it.archived) false else it.pinned) }
    fun moveToTrash(note: Note) = update(note) { it.copy(deletedAt = System.currentTimeMillis(), pinned = false) }
    fun restore(note: Note) = update(note) { it.copy(deletedAt = null) }

    fun deleteForever(note: Note) {
        viewModelScope.launch {
            repo.delete(note.id)
            withContext(Dispatchers.IO) { note.attachments.forEach(attachmentStore::delete) }
        }
    }

    /** Tap on a checklist line in the detail screen flips its box and saves. */
    fun toggleChecklistLine(note: Note, lineIndex: Int) {
        val lines = note.content.split("\n").toMutableList()
        val line = lines.getOrNull(lineIndex) ?: return
        lines[lineIndex] = when {
            line.startsWith(CHECK_OFF) -> CHECK_ON + line.removePrefix(CHECK_OFF)
            line.startsWith(CHECK_ON) -> CHECK_OFF + line.removePrefix(CHECK_ON)
            else -> return
        }
        update(note) { it.copy(content = lines.joinToString("\n")) }
    }

    private fun update(note: Note, change: (Note) -> Note) {
        viewModelScope.launch {
            val latest = repo.notes.value.firstOrNull { it.id == note.id } ?: note
            repo.upsert(change(latest).copy(updatedAt = System.currentTimeMillis()))
        }
    }

    // ---- editor -------------------------------------------------------------------------------------------------
    fun newNote() { _draft.value = Note(); _draftIsNew.value = true }
    fun editNote(note: Note) { _draft.value = note; _draftIsNew.value = false }

    fun changeDraft(change: (Note) -> Note) { _draft.update { it?.let(change) } }

    /** Back or Save: store the note (an empty new note is simply discarded) and close the editor. */
    fun closeEditor() {
        val d = _draft.value ?: return
        _draft.value = null
        commit(d)
    }

    /** App going to background: persist what was typed but keep the editor open. */
    fun persistDraft() { _draft.value?.let { commit(it) } }

    fun addAttachment(uri: Uri) {
        viewModelScope.launch {
            val a = withContext(Dispatchers.IO) {
                runCatching { attachmentStore.import(getApplication<Application>().contentResolver, uri) }.getOrNull()
            } ?: return@launch
            _draft.update { it?.copy(attachments = it.attachments + a) }
        }
    }

    fun removeAttachment(a: Attachment) {
        _draft.update { it?.copy(attachments = it.attachments.filterNot { x -> x.id == a.id }) }
        // The file is deleted once the note is saved without it (see commit) so Back never loses an attachment.
    }

    fun attachmentFile(a: Attachment): File = attachmentStore.file(a)

    // ---- profile photo --------------------------------------------------------------------------------------------
    fun profileFile(name: String): File = File(userDir, "profile/$name")

    private val _photoBusy = MutableStateFlow(false)
    /** True while a picked photo is being processed, so the UI can show progress and ignore repeated taps. */
    val photoBusy: StateFlow<Boolean> = _photoBusy.asStateFlow()

    /**
     * Imports a picked picture as the profile photo. Runs one import at a time; [onResult] is told whether it worked,
     * so the screen can show a confirmation or an error instead of silently doing nothing.
     */
    fun setProfilePhoto(uri: Uri, onResult: (Boolean) -> Unit = {}) {
        if (_photoBusy.value) return
        _photoBusy.value = true
        viewModelScope.launch {
            val name = try {
                withContext(Dispatchers.IO) { importProfilePhoto(uri) }
            } catch (e: CancellationException) {
                _photoBusy.value = false
                throw e
            } catch (e: Throwable) {
                null
            }
            if (name != null) {
                val old = settings.profile.value.photoName
                settings.setPhotoName(name)
                if (old != null && old != name) withContext(Dispatchers.IO) { profileFile(old).delete() }
            }
            _photoBusy.value = false
            onResult(name != null)
        }
    }

    fun removeProfilePhoto() {
        val old = settings.profile.value.photoName ?: return
        settings.setPhotoName(null)
        viewModelScope.launch { withContext(Dispatchers.IO) { profileFile(old).delete() } }
    }

    /**
     * Turns the picked picture into a square JPEG (max 1024 px) in the account's profile folder.
     * Uses ImageDecoder on Android 9+ (handles HEIC/WebP/AVIF and EXIF rotation), with a BitmapFactory fallback that
     * reads the picture ONCE into memory: cloud-backed pickers (e.g. Google Photos) often can't be opened repeatedly.
     */
    private fun importProfilePhoto(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        var decoded: Bitmap? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decoded = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > PROFILE_MAX_SIDE) {
                        val scale = PROFILE_MAX_SIDE.toFloat() / longest
                        decoder.setTargetSize(
                            (info.size.width * scale).roundToInt().coerceAtLeast(1),
                            (info.size.height * scale).roundToInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull()
        }
        val source = decoded ?: decodeWithBitmapFactory(resolver, uri) ?: return null
        val side = minOf(source.width, source.height)
        if (side <= 0) return null
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)

        val dir = File(userDir, "profile").apply { mkdirs() }
        val name = "photo_${System.currentTimeMillis()}.jpg"
        val file = File(dir, name)
        val written = file.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (!written || file.length() == 0L) {
            file.delete()
            return null
        }
        return name
    }

    private fun decodeWithBitmapFactory(resolver: android.content.ContentResolver, uri: Uri): Bitmap? {
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (bytes.isEmpty() || bytes.size > PROFILE_MAX_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PROFILE_MAX_SIDE && bounds.outHeight / (sample * 2) >= PROFILE_MAX_SIDE) sample *= 2
        var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (orientation) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
        if (degrees != 0f) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
        }
        return bmp
    }

    private fun commit(d: Note) {
        viewModelScope.launch {
            val existing = repo.notes.value.firstOrNull { it.id == d.id }
            val empty = d.title.isBlank() && d.content.isBlank() && d.attachments.isEmpty()
            if (empty) {
                if (existing != null) repo.delete(d.id)
                return@launch
            }
            if (existing != null) {
                val removed = existing.attachments.filter { old -> d.attachments.none { it.id == old.id } }
                if (removed.isNotEmpty()) withContext(Dispatchers.IO) { removed.forEach(attachmentStore::delete) }
            }
            val unchanged = existing != null && existing.copy(updatedAt = 0) == d.copy(updatedAt = 0)
            if (!unchanged) repo.upsert(d.copy(updatedAt = System.currentTimeMillis()))
        }
    }
}

/** How long after leaving the app an open note is still reopened. */
private const val RESUME_WINDOW_MS = 12L * 60 * 60 * 1000
