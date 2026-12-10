package com.example.phonebackuppro

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Runs the long file jobs (deep search, file backup / restore, APK copy, integrity check...) OUTSIDE the screen.
 * The job lives in this object's own scope (not in a ViewModel) and a foreground service with a progress
 * notification keeps the process alive, so closing the app or locking the phone no longer stops a heavy backup.
 */
object JobRunner {
    var busy by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf(-1f)
        private set
    var stage by mutableStateOf("")
        private set
    var result by mutableStateOf<String?>(null)

    @Volatile
    var cancel = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Returns false when another job is already running. */
    fun start(ctx: Context, title: String, block: suspend (Report) -> String): Boolean {
        if (busy != null) return false
        val app = ctx.applicationContext
        busy = title; progress = -1f; stage = "آماده‌سازی…"; result = null; cancel = false
        JobService.start(app, title)
        scope.launch {
            val msg = try {
                block { f, s ->
                    progress = f; stage = s
                    JobService.update(app, title, s, f)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "ناموفق: ${e.message ?: "خطای نامشخص"}"
            }
            busy = null
            result = msg.ifEmpty { null }
            JobService.finish(app, title, msg)
        }
        return true
    }
}

/** Foreground service that only exists to keep a [JobRunner] job alive and to show its progress. */
class JobService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            JobRunner.cancel = true
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Phone Backup"
        channels(this)
        val n = build(this, title, "آماده‌سازی…", -1f)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
        } catch (e: Exception) {
            // not allowed to run in the foreground right now: the job still runs while the app is open
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        const val ID = 201
        private const val ID_DONE = 202
        private const val CH_JOBS = "jobs"
        private const val CH_DONE = "jobs_done"
        private const val ACTION_STOP = "ir.mrpc.phonebackuppro.STOP_JOB"
        private const val EXTRA_TITLE = "title"
        private var lastUpdate = 0L

        fun channels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_JOBS, "پیشرفت پشتیبان‌گیری", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_DONE, "نتیجه‌ی پشتیبان‌گیری", NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        /** The ongoing notification (also used by the background worker of the automatic backup). */
        fun build(ctx: Context, title: String, stage: String, progress: Float): Notification {
            val stop = PendingIntent.getService(
                ctx, 1, Intent(ctx, JobService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val b = NotificationCompat.Builder(ctx, CH_JOBS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(stage)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp(ctx))
                .addAction(0, "توقف", stop)
            if (progress >= 0f) b.setProgress(100, (progress.coerceIn(0f, 1f) * 100).toInt(), false)
            else b.setProgress(0, 0, true)
            return b.build()
        }

        fun start(ctx: Context, title: String) {
            channels(ctx)
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, JobService::class.java).putExtra(EXTRA_TITLE, title))
            } catch (e: Exception) { /* the job simply runs without a service */ }
        }

        private fun canNotify(ctx: Context) =
            Build.VERSION.SDK_INT < 33 ||
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /** Throttled (twice a second at most): refreshes the progress notification. */
        fun update(ctx: Context, title: String, stage: String, progress: Float) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastUpdate < 500L && progress < 1f) return
            lastUpdate = now
            if (!canNotify(ctx)) return
            try { NotificationManagerCompat.from(ctx).notify(ID, build(ctx, title, stage, progress)) } catch (e: SecurityException) { }
        }

        fun finish(ctx: Context, title: String, message: String) {
            ctx.stopService(Intent(ctx, JobService::class.java))
            if (!canNotify(ctx) || message.isEmpty()) return
            val n = NotificationCompat.Builder(ctx, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("$title تمام شد")
                .setContentText(message.lineSequence().firstOrNull() ?: "")
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(ctx).notify(ID_DONE, n) } catch (e: SecurityException) { }
        }
    }
}
