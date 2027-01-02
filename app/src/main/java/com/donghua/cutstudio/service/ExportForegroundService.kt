package com.donghua.cutstudio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.donghua.cutstudio.MainActivity
import com.donghua.cutstudio.data.model.ExportSettings
import com.donghua.cutstudio.data.model.ExportState
import com.donghua.cutstudio.data.model.ProjectDocument
import com.donghua.cutstudio.engine.FFmpegEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * v10.0.0 Foreground Export Service (mediaProcessing).
 * Keeps long 15–20 minute segment-cached FFmpegKit exports alive in the background
 * with persistent notification progress and one-tap cancellation.
 */
class ExportForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var exportJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                FFmpegEngine.cancelActiveRender()
                exportJob?.cancel()
                _exportState.value = ExportState.Cancelled
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val project = pendingProject
                val settings = pendingSettings
                if (project == null || settings == null) {
                    _exportState.value = ExportState.Error("Export job payload missing.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat(buildNotification("Preparing export...", 0f, settings.outputName))
                launchExport(project, settings)
            }
        }
        return START_NOT_STICKY
    }

    private fun launchExport(project: ProjectDocument, settings: ExportSettings) {
        exportJob?.cancel()
        _exportState.value = ExportState.Running("Starting render...", 0.02f, settings.outputName)
        exportJob = serviceScope.launch {
            val result = FFmpegEngine.renderProject(
                context = applicationContext,
                project = project,
                settings = settings
            ) { phase, progress, detail ->
                _exportState.value = ExportState.Running(phase, progress, detail)
                updateNotification(phase, progress, detail)
            }
            _exportState.value = result
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            when (result) {
                is ExportState.Success -> {
                    nm.notify(
                        NOTIFICATION_DONE_ID,
                        NotificationCompat.Builder(this@ExportForegroundService, CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.stat_sys_download_done)
                            .setContentTitle("Export complete")
                            .setContentText("Saved ${result.outputPath} (${result.elapsedSec}s)")
                            .setAutoCancel(true)
                            .setContentIntent(openAppIntent())
                            .build()
                    )
                }
                is ExportState.Error -> {
                    nm.notify(
                        NOTIFICATION_DONE_ID,
                        NotificationCompat.Builder(this@ExportForegroundService, CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.stat_notify_error)
                            .setContentTitle("Export failed")
                            .setContentText(result.message)
                            .setAutoCancel(true)
                            .setContentIntent(openAppIntent())
                            .build()
                    )
                }
                else -> Unit
            }
            pendingProject = null
            pendingSettings = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(phase: String, progress: Float, detail: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(phase, progress, detail))
    }

    private fun buildNotification(title: String, progress: Float, detail: String): Notification {
        val cancelIntent = Intent(this, ExportForegroundService::class.java).apply { action = ACTION_CANCEL }
        val cancelPi = PendingIntent.getService(
            this,
            101,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(detail)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, (progress * 100).toInt().coerceIn(0, 100), progress <= 0.01f)
            .setContentIntent(openAppIntent())
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPi)
            .build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Video Export",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while rendering Donghua Cut Studio videos."
            }
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val CHANNEL_ID = "donghua_export_channel"
        private const val NOTIFICATION_ID = 4101
        private const val NOTIFICATION_DONE_ID = 4102
        const val ACTION_START = "com.donghua.cutstudio.action.EXPORT_START"
        const val ACTION_CANCEL = "com.donghua.cutstudio.action.EXPORT_CANCEL"

        @Volatile
        private var pendingProject: ProjectDocument? = null
        @Volatile
        private var pendingSettings: ExportSettings? = null

        private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
        val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

        fun resetState() {
            if (_exportState.value !is ExportState.Running) {
                _exportState.value = ExportState.Idle
            }
        }

        fun startExport(context: Context, project: ProjectDocument, settings: ExportSettings) {
            pendingProject = project
            pendingSettings = settings
            _exportState.value = ExportState.Running("Starting export service...", 0.01f, settings.outputName)
            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelExport(context: Context) {
            FFmpegEngine.cancelActiveRender()
            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { context.startService(intent) }
            _exportState.value = ExportState.Cancelled
        }
    }
}
