package app.notes.secret.cwp

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.settings.ThemeMode
import app.notes.secret.cwp.ui.NotesApp

// FragmentActivity (a ComponentActivity subclass) is required by BiometricPrompt for the fingerprint page.
class MainActivity : FragmentActivity() {
    private val notesViewModel: NotesViewModel by viewModels()
    private val driveAuth: DriveAuthManager by lazy { DriveAuthManager(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // Keep status/navigation bar icons readable for the in-app theme (Light or Dark), not the system theme.
            val mode by notesViewModel.settings.themeMode.collectAsState()
            val dark = mode == ThemeMode.Dark
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            NotesApp(notesViewModel, driveAuth)
        }
    }

    override fun onStop() {
        super.onStop()
        // Never lose what the user typed if the app is backgrounded or killed.
        notesViewModel.persistDraft()
    }
}
