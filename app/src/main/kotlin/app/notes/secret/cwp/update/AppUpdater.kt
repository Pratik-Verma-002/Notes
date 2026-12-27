package app.notes.secret.cwp.update

import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class UpdateInfo(
    val versionCode: Long, val versionName: String, val description: String, val notes: String,
    val apkUrl: String, val sha256: String, val size: Long, val required: Boolean,
)

sealed interface UpdateState {
    data object None : UpdateState
    data class Available(val info: UpdateInfo, val message: String? = null) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Verifying(val info: UpdateInfo) : UpdateState
    /** Downloaded and verified; [message] explains what is still needed. */
    data class Ready(val info: UpdateInfo, val message: String? = null, val needsPermission: Boolean = false) : UpdateState
    data class Installing(val info: UpdateInfo) : UpdateState
}

/**
 * In-app updates: reads the published release, downloads the APK with DownloadManager, verifies it and hands it to
 * Android's package installer, which always asks the person to confirm. App data is kept by a normal update.
 */
object AppUpdater {
    private const val VERSION_URL = "https://notes-functions.vercel.app/api/version"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null
    private var checked = false
    private var downloadId = -1L

    private fun apkFile(context: Context, info: UpdateInfo) =
        File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "updates/pi-notes-${info.versionCode}.apk")

    @Suppress("DEPRECATION")
    private fun PackageInfo.code(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

    /** Once per app start. A failed check is silent: the app simply runs the installed version. */
    fun check(context: Context) {
        if (checked) return
        checked = true
        val app = context.applicationContext
        scope.launch {
            try {
                val connection = URL(VERSION_URL).openConnection() as HttpURLConnection
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                val text = try {
                    if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                    connection.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    connection.disconnect()
                }
                val latest = JSONObject(text).optJSONObject("latest") ?: return@launch
                val installed = app.packageManager.getPackageInfo(app.packageName, 0).code()
                val code = latest.getLong("versionCode")
                if (code <= installed) return@launch
                _state.value = UpdateState.Available(
                    UpdateInfo(
                        versionCode = code, versionName = latest.getString("versionName"),
                        description = latest.optString("description"), notes = latest.optString("notes"),
                        apkUrl = latest.getString("apkUrl"), sha256 = latest.getString("sha256").lowercase(),
                        size = latest.optLong("size"),
                        required = latest.optBoolean("force") || installed < latest.optLong("minVersionCode"),
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                checked = false
            }
        }
    }

    fun dismiss() {
        _state.value = UpdateState.None
    }

    fun cancelDownload(context: Context) {
        val current = _state.value as? UpdateState.Downloading ?: return
        job?.cancel()
        if (downloadId >= 0) context.getSystemService(DownloadManager::class.java).remove(downloadId)
        _state.value = UpdateState.Available(current.info, "Download cancelled.")
    }

    fun download(context: Context, info: UpdateInfo) {
        val app = context.applicationContext
        if (job?.isActive == true) return
        _state.value = UpdateState.Downloading(info, 0f)
        job = scope.launch {
            try {
                val file = apkFile(app, info)
                file.parentFile?.mkdirs()
                file.delete()
                // Room for the download plus the installer's own copy.
                val needed = (if (info.size > 0) info.size else 100L * 1024 * 1024) * 2
                if (StatFs(file.parentFile!!.path).availableBytes < needed) throw IOException("Not enough free storage. Free some space and try again.")

                val downloads = app.getSystemService(DownloadManager::class.java)
                downloadId = downloads.enqueue(
                    DownloadManager.Request(Uri.parse(info.apkUrl))
                        .setTitle("Pi Notes ${info.versionName}")
                        .setMimeType("application/vnd.android.package-archive")
                        .setDestinationUri(Uri.fromFile(file)),
                )
                while (true) {
                    coroutineContext.ensureActive()
                    val (status, reason, done, total) = downloads.query(DownloadManager.Query().setFilterById(downloadId)).use { c ->
                        if (!c.moveToFirst()) throw IOException("The download was removed.")
                        fun long(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
                        listOf(
                            long(DownloadManager.COLUMN_STATUS), long(DownloadManager.COLUMN_REASON),
                            long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                        )
                    }
                    if (status == DownloadManager.STATUS_SUCCESSFUL.toLong()) break
                    if (status == DownloadManager.STATUS_FAILED.toLong()) {
                        throw IOException(
                            if (reason == DownloadManager.ERROR_INSUFFICIENT_SPACE.toLong()) "Not enough free storage."
                            else "Download failed. Check your connection and try again."
                        )
                    }
                    val whole = if (total > 0) total else info.size
                    _state.value = UpdateState.Downloading(info, if (whole > 0) (done.toFloat() / whole).coerceIn(0f, 1f) else 0f)
                    delay(400)
                }
                _state.value = UpdateState.Verifying(info)
                verify(app, info, file)
                _state.value = UpdateState.Ready(info)
                install(app, info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                apkFile(app, info).delete()
                _state.value = UpdateState.Available(info, e.message ?: "The update failed. Please try again.")
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun certificates(read: (flags: Int) -> PackageInfo?): Set<String> {
        if (Build.VERSION.SDK_INT >= 28) {
            val signers = read(PackageManager.GET_SIGNING_CERTIFICATES)?.signingInfo?.apkContentsSigners
            if (!signers.isNullOrEmpty()) return signers.map { it.toCharsString() }.toSet()
        }
        // Some Android versions don't fill signingInfo for a file that isn't installed.
        return read(PackageManager.GET_SIGNATURES)?.signatures?.map { it.toCharsString() }?.toSet().orEmpty()
    }

    /** The file must be exactly the published one, be this app, be newer and be signed with the same key. */
    private fun verify(context: Context, info: UpdateInfo, file: File) {
        if (sha256(file) != info.sha256) throw IOException("The downloaded file doesn't match the published update, so it was deleted.")
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, 0) ?: throw IOException("The downloaded file isn't a valid app.")
        if (archive.packageName != context.packageName) throw IOException("That file is a different app.")
        if (archive.code() != info.versionCode) throw IOException("The file's version doesn't match the published version.")
        val mine = certificates { pm.getPackageInfo(context.packageName, it) }
        val theirs = certificates { pm.getPackageArchiveInfo(file.path, it) }
        if (mine.isEmpty() || mine != theirs) throw IOException("This update is signed with a different key and can't replace your app.")
    }

    /** Streams the verified APK into a PackageInstaller session. Android then asks the person to confirm. */
    fun install(context: Context, info: UpdateInfo) {
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.Ready(info, "Allow Pi Notes to install updates, then tap Install.", needsPermission = true)
            return
        }
        _state.value = UpdateState.Installing(info)
        scope.launch {
            try {
                val file = apkFile(app, info)
                // Checked again: the file sat in external app storage since the download.
                verify(app, info, file)
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                params.setSize(file.length())
                val id = installer.createSession(params)
                try {
                    installer.openSession(id).use { session ->
                        session.openWrite("base.apk", 0, file.length()).use { out ->
                            file.inputStream().use { it.copyTo(out, 64 * 1024) }
                            session.fsync(out)
                        }
                        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        val result = PendingIntent.getBroadcast(
                            app, id, Intent(app, InstallResultReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                        )
                        session.commit(result.intentSender)
                    }
                } catch (e: Exception) {
                    runCatching { installer.abandonSession(id) }
                    throw e
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState.Available(info, e.message ?: "Installation failed.")
            }
        }
    }

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    internal fun installFailed(status: Int) {
        val info = (_state.value as? UpdateState.Installing)?.info ?: return
        val message = when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation was cancelled."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free storage to install."
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                "This update isn't compatible with the installed app."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Installation was blocked by this phone."
            else -> "Installation failed. Please try again."
        }
        _state.value = UpdateState.Ready(info, message)
    }
}

/** Result of the install session. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> AppUpdater.dismiss()
            else -> AppUpdater.installFailed(status)
        }
    }
}
