package com.example.phonebackuppro

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.util.Date
import java.util.concurrent.TimeUnit

/** Application class: only installs the local crash log. */
class PbpApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}

/**
 * Keeps the stack trace of a crash in a private file on this phone (no network, nothing is sent anywhere).
 * Settings -> "ارسال گزارش خطا" lets the user hand it over by hand.
 */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "crash.log")

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val f = file(app)
                val old = if (f.exists() && f.length() < 60_000) f.readText() else ""
                f.writeText(old + "==== ${Date()}  v${BuildConfig.VERSION_NAME}  Android ${Build.VERSION.RELEASE}  ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                    Log.getStackTraceString(e) + "\n")
            } catch (_: Throwable) { }
            previous?.uncaughtException(t, e)
        }
    }

    /** Opens the share sheet with the log text. False when no crash was recorded. */
    fun share(ctx: Context): Boolean {
        val f = file(ctx)
        if (!f.exists() || f.length() == 0L) return false
        val text = f.readText().takeLast(50_000)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(Intent.createChooser(send, "ارسال گزارش خطا").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}

object Maintenance {
    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<StaleBackupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("pbp_stale", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

/** Once a day: if no backup was made for the number of days chosen in Settings, shows one reminder. */
class StaleBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val s = AppSettings(ctx)
        val days = s.staleDays
        if (days <= 0) return Result.success()
        val ref = if (s.lastBackup > 0L) s.lastBackup else s.firstSeen()
        val now = System.currentTimeMillis()
        val idle = (now - ref) / 86_400_000L
        if (idle < days) return Result.success()
        val prefs = ctx.getSharedPreferences("stale", Context.MODE_PRIVATE)
        if (now - prefs.getLong("last", 0L) < 3 * 86_400_000L) return Result.success()    // not more than every 3 days
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("stale", "یادآوری پشتیبان‌گیری", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = if (s.lastBackup > 0L) "آخرین پشتیبان ${idle.toInt().fa()} روز پیش بود. یک پشتیبان تازه بگیرید."
        else "هنوز پشتیبانی نگرفته‌اید. مخاطبین و پیامک‌هایتان را امن کنید."
        val n = NotificationCompat.Builder(ctx, "stale")
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("وقت پشتیبان‌گیری است").setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build()
        try {
            NotificationManagerCompat.from(ctx).notify(204, n)
            prefs.edit().putLong("last", now).apply()
        } catch (_: SecurityException) { }
        return Result.success()
    }
}
