package app.notes.secret.cwp

import android.app.Application
import app.notes.secret.cwp.auth.AuthRepository
import app.notes.secret.cwp.privatespace.PrivateSpaceSession

/** Process-wide singletons (account session and the Private Space lock state). */
class AppGraph(app: Application) {
    val auth = AuthRepository(app)
    val privateSession = PrivateSpaceSession()

    /** Set by the signed-in UI so the Activity can save a half-typed note when the app goes to the background. */
    @Volatile var persistDraft: (() -> Unit)? = null
}

class NotesApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}
