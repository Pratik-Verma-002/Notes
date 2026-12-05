package app.notes.secret.cwp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.ui.NotesApp

class MainActivity : ComponentActivity() {
    private val notesViewModel: NotesViewModel by viewModels()
    private val driveAuth: DriveAuthManager by lazy { DriveAuthManager(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NotesApp(notesViewModel, driveAuth)
        }
    }

    override fun onStop() {
        super.onStop()
        // Never lose what the user typed if the app is backgrounded or killed.
        notesViewModel.persistDraft()
    }
}
