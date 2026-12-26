package app.notes.secret.cwp

import android.app.Application
import app.notes.secret.cwp.auth.AuthRepository
import app.notes.secret.cwp.privatespace.PrivateSpaceSession
import app.notes.secret.cwp.uiconfig.OperationalRepository
import app.notes.secret.cwp.uiconfig.UiConfigRepository

/** Process-wide singletons (account session and the Private Space lock state). */
class AppGraph(app: Application) {
    val auth = AuthRepository(app)
    val privateSession = PrivateSpaceSession()

    /** Remote design (colours, layout, banners...) with an offline copy, and the remote on/off switches. */
    val ui = UiConfigRepository(app)
    val ops = OperationalRepository(app)

    /** The branded splash is shown once per launch, not on every screen rotation. */
    @Volatile var splashShown = false
    /** The "Back up your data" prompt is offered once each time the app is started. */
    @Volatile var backupPromptShown = false

    /** Set by the signed-in UI so the Activity can save a half-typed note when the app goes to the background. */
    @Volatile var persistDraft: (() -> Unit)? = null
}

class NotesApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        app.notes.secret.cwp.nativeengine.NativeEngine.init(this)
        graph = AppGraph(this)
    }
}
