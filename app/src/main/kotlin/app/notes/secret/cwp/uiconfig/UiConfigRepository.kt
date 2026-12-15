package app.notes.secret.cwp.uiconfig

import android.content.Context
import android.util.Log
import androidx.compose.ui.graphics.Color
import app.notes.secret.cwp.ui.Accent
import app.notes.secret.cwp.ui.parseColor
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File

private const val TAG = "UiConfig"

/**
 * Keeps the app's remote design up to date:
 *  1. starts from the last good configuration saved on the phone (or the built-in look), so there is never a blank or
 *     flickering first frame and the app works offline;
 *  2. listens to Firestore `uiConfig/production` (or `uiConfig/test` for devices an administrator registered);
 *  3. applies a new configuration only if it passes [UiConfigCodec] validation, then saves it. Anything invalid is
 *     ignored, so the app keeps the last known working design.
 */
class UiConfigRepository(context: Context) {
    private val app = context.applicationContext
    private val configured = FirebaseApp.getApps(app).isNotEmpty()
    private val cacheFile = File(app.filesDir, "ui_config_cache.json")
    private val prefs = app.getSharedPreferences("ui_config", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var lastJson: String? = null
    private var registration: ListenerRegistration? = null
    private var channel: String? = null

    private val _config = MutableStateFlow(loadCached())
    val config: StateFlow<UiConfig> = _config.asStateFlow()

    private val _version = MutableStateFlow(prefs.getLong("version", 0L))
    /** Version number of the configuration in use (0 = built-in defaults). */
    val version: StateFlow<Long> = _version.asStateFlow()

    private val _dismissed = MutableStateFlow(prefs.getStringSet("dismissed_banners", emptySet()).orEmpty())
    val dismissedBanners: StateFlow<Set<String>> = _dismissed.asStateFlow()

    init { applyAccent(_config.value) }

    /** Call at launch and whenever the signed-in user changes. */
    fun start(uid: String?) {
        if (!configured) return
        scope.launch {
            val wanted = if (uid != null && isTestDevice(uid)) "test" else "production"
            if (wanted == channel && registration != null) return@launch
            registration?.remove()
            channel = wanted
            lastJson = null
            registration = FirebaseFirestore.getInstance().collection("uiConfig").document(wanted)
                .addSnapshotListener { snap, err ->
                    if (err != null) { Log.w(TAG, "listener error: ${err.code}"); return@addSnapshotListener }
                    if (snap != null && snap.exists()) accept(snap.getString("json"), snap.getLong("version") ?: 0L)
                }
        }
    }

    private suspend fun isTestDevice(uid: String): Boolean = try {
        FirebaseFirestore.getInstance().collection("uiTestDevices").document(uid).get().await().exists()
    } catch (e: Exception) { false }

    private fun accept(text: String?, version: Long) {
        if (text == null || text == lastJson) return
        when (val r = UiConfigCodec.decode(text)) {
            is UiConfigCodec.Result.Ok -> {
                lastJson = text
                runCatching {
                    val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(cacheFile)) { cacheFile.delete(); tmp.renameTo(cacheFile) }
                }
                prefs.edit().putLong("version", version).apply()
                applyAccent(r.config)
                _version.value = version
                _config.value = r.config
            }
            is UiConfigCodec.Result.Rejected -> Log.w(TAG, "Ignored invalid remote UI config: ${r.reasons.take(3)}")
        }
    }

    fun dismissBanner(id: String) {
        val next = _dismissed.value + id
        _dismissed.value = next
        prefs.edit().putStringSet("dismissed_banners", next).apply()
    }

    private fun loadCached(): UiConfig {
        val text = runCatching { cacheFile.readText() }.getOrNull() ?: return UiConfig()
        return when (val r = UiConfigCodec.decode(text)) {
            is UiConfigCodec.Result.Ok -> { lastJson = text; r.config }
            is UiConfigCodec.Result.Rejected -> UiConfig()
        }
    }

    private fun applyAccent(c: UiConfig) = Accent.set(parseColor(c.theme.light.primary, Color(0xFF1B5FEA)))
}

/** Switches that must work instantly and independently of the design: maintenance mode and the minimum app version. */
data class Operational(val maintenance: Boolean = false, val message: String = "", val minVersionCode: Long = 0L)

class OperationalRepository(context: Context) {
    private val configured = FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    private val _state = MutableStateFlow(Operational())
    val state: StateFlow<Operational> = _state.asStateFlow()
    private var started = false

    fun start() {
        if (!configured || started) return
        started = true
        val rc = FirebaseRemoteConfig.getInstance()
        rc.setConfigSettingsAsync(FirebaseRemoteConfigSettings.Builder().setMinimumFetchIntervalInSeconds(900).build())
        rc.setDefaultsAsync(mapOf("maintenance_enabled" to false, "maintenance_message" to "", "min_version_code" to 0L))
        publish(rc)
        rc.fetchAndActivate().addOnCompleteListener { publish(rc) }
        // Real-time updates: the console/admin publishes, installed apps activate within seconds.
        rc.addOnConfigUpdateListener(object : ConfigUpdateListener {
            override fun onUpdate(configUpdate: ConfigUpdate) {
                rc.activate().addOnCompleteListener { publish(rc) }
            }
            override fun onError(error: FirebaseRemoteConfigException) { Log.w(TAG, "remote config listener: ${error.code}") }
        })
    }

    /** "Check again" on the maintenance / update screens. */
    fun refresh() {
        if (!configured) return
        val rc = FirebaseRemoteConfig.getInstance()
        rc.fetchAndActivate().addOnCompleteListener { publish(rc) }
    }

    private fun publish(rc: FirebaseRemoteConfig) {
        _state.value = Operational(
            maintenance = rc.getBoolean("maintenance_enabled"),
            message = rc.getString("maintenance_message"),
            minVersionCode = rc.getLong("min_version_code"),
        )
    }
}
