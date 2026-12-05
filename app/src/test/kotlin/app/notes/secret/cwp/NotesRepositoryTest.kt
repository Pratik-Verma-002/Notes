package app.notes.secret.cwp

import app.notes.secret.cwp.notes.Note
import app.notes.secret.cwp.notes.NotesRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NotesRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun savedNotesSurviveReload() = runBlocking {
        val file = File(tmp.root, "notes.json")
        NotesRepository(file).upsert(Note(id = "a", title = "Hello", content = "World"))
        val reloaded = NotesRepository(file).also { it.load() }
        assertEquals(listOf("Hello"), reloaded.notes.value.map { it.title })
    }

    @Test fun upsertUpdatesExistingAndDeleteRemoves() = runBlocking {
        val repo = NotesRepository(File(tmp.root, "notes.json"))
        repo.upsert(Note(id = "a", title = "One"))
        repo.upsert(Note(id = "a", title = "Two"))
        assertEquals(1, repo.notes.value.size)
        assertEquals("Two", repo.notes.value[0].title)
        repo.delete("a")
        assertTrue(repo.notes.value.isEmpty())
    }

    @Test fun writeBeforeLoadDoesNotWipeExistingNotes() = runBlocking {
        val file = File(tmp.root, "notes.json")
        NotesRepository(file).upsert(Note(id = "a", title = "Keep me"))
        val fresh = NotesRepository(file)          // load() not called yet
        fresh.upsert(Note(id = "b", title = "New"))
        assertEquals(setOf("a", "b"), fresh.notes.value.map { it.id }.toSet())
    }

    @Test fun corruptFileIsPreservedNotOverwritten() = runBlocking {
        val file = File(tmp.root, "notes.json").apply { writeText("{ not json") }
        val repo = NotesRepository(file).also { it.load() }
        assertTrue(repo.notes.value.isEmpty())
        assertTrue(File(tmp.root, "notes.corrupt.json").exists())
    }
}
