package app.notes.secret.cwp

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.ui.NotesRoot

// FragmentActivity (a ComponentActivity subclass) is required by BiometricPrompt for the fingerprint page.
class MainActivity : FragmentActivity() {
    private val graph: AppGraph get() = (application as NotesApplication).graph
    private val driveAuth: DriveAuthManager by lazy { DriveAuthManager(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The manifest theme (Theme.EmptyActivity.Launch) only exists for the launch window; switch back before content.
        setTheme(R.style.Theme_EmptyActivity)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // "Remember session" off: a fresh launch (not a rotation) ends the previous session.
        if (savedInstanceState == null && !graph.auth.rememberSession && graph.auth.currentAccount != null) {
            graph.auth.signOut()
        }
        setContent { NotesRoot(graph, driveAuth) }
    }

    override fun onStart() {
        super.onStart()
        // Back from a picker or viewer: normal auto-lock applies again.
        graph.privateSession.endExternalPick()
    }

    override fun onStop() {
        super.onStop()
        // Never lose what the user typed if the app is backgrounded or killed.
        graph.persistDraft?.invoke()
        // Backgrounding locks the Private Space. A rotation also stops the Activity, so it is excluded.
        if (!isChangingConfigurations && !graph.privateSession.externalPickActive()) graph.privateSession.lock()
    }
}
