package app.notes.secret.cwp.drive.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BackupStatus(
    val running: Boolean = false,
    val stage: String = "",
    val done: Int = 0,
    val total: Int = 0,
    /** Result of the last backup, for the screen that shows it. */
    val message: String? = null,
    val failed: Boolean = false,
) {
    val text: String get() = if (total > 0) "$stage ($done of $total)" else stage
}

/** Runs a backup independently of any screen; a foreground service keeps the process alive meanwhile. */
object BackupRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val _status = MutableStateFlow(BackupStatus())
    val status: StateFlow<BackupStatus> = _status.asStateFlow()

    /** Takes ownership of [passphrase] and wipes it when finished. Returns false if a backup is already running. */
    @Synchronized
    fun start(context: Context, service: AppBackupService, manager: DriveBackupManager, options: BackupOptions, passphrase: CharArray): Boolean {
        if (_status.value.running) {
            passphrase.fill('0')
            return false
        }
        _status.value = BackupStatus(running = true, stage = "Starting backup")
        val app = context.applicationContext
        app.startForegroundService(Intent(app, BackupForegroundService::class.java))
        job = scope.launch {
            try {
                val warnings = service.backup(options, manager, passphrase) { stage, done, total ->
                    _status.value = BackupStatus(running = true, stage = stage, done = done, total = total)
                }
                _status.value = BackupStatus(message = ("Backup complete. " + warnings.joinToString(" ")).trim())
            } catch (e: CancellationException) {
                _status.value = BackupStatus(message = "Backup cancelled.", failed = true)
                throw e
            } catch (e: Throwable) {
                val reason = if (e is OutOfMemoryError) "Not enough memory." else e.message?.takeIf { it.length < 140 } ?: "Please try again."
                _status.value = BackupStatus(message = "Backup failed. $reason", failed = true)
            } finally {
                passphrase.fill('0')
            }
        }
        return true
    }

    fun cancel() {
        job?.cancel()
    }
}

/** Shows the ongoing notification while [BackupRunner] works, and stops itself when it is done. */
class BackupForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(text: String): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Backing up to Google Drive")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Backup", NotificationManager.IMPORTANCE_LOW))
        val first = notification(BackupRunner.status.value.text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID, first)
        }
        if (!watching) {
            watching = true
            scope.launch {
                BackupRunner.status.collect { s ->
                    if (s.running) {
                        manager.notify(ID, notification(s.text))
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "backup"
        const val ID = 41
    }
}
