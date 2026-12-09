package com.example.phonebackuppro

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** State and jobs of the advanced mode: deep scan, duplicates, incremental file backup/restore, exports, schedule. */
class AdvancedViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("advanced", Context.MODE_PRIVATE)

    var folder by mutableStateOf(prefs.getString("folder", null)?.let { Uri.parse(it) })
        private set
    var found by mutableStateOf<List<FoundFile>>(emptyList()); private set
    var scanned by mutableStateOf(false); private set
    var dups by mutableStateOf<List<DupGroup>?>(null); private set

    var kinds by mutableStateOf(setOf(FileKind.PHOTO, FileKind.VIDEO, FileKind.AUDIO, FileKind.DOC))
    var hint by mutableStateOf("")
    var skipDuplicates by mutableStateOf(true)
    var autoHours by mutableStateOf(prefs.getInt("autoHours", 0)); private set

    var busy by mutableStateOf<String?>(null); private set
    var progress by mutableStateOf(-1f); private set
    var stage by mutableStateOf(""); private set
    var result by mutableStateOf<String?>(null)

    private var cancel = false
    private var running: Job? = null

    val selected: List<FoundFile>
        get() = found.filter { it.kind in kinds && (hint.isEmpty() || it.rel.contains(hint, ignoreCase = true)) }

    fun setFolder(uri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs.edit().putString("folder", uri.toString()).apply()
        folder = uri
    }

    fun folderName(): String? = folder?.let { DocumentFile.fromTreeUri(getApplication(), it)?.name }

    fun stop() { cancel = true }

    /** Opens a feature: preselects the file kinds / messenger folder it stands for. */
    fun preset(f: Feature) {
        if (f.kinds.isNotEmpty()) kinds = f.kinds
        hint = f.hint
    }

    private fun launchJob(title: String, block: suspend (Report) -> String) {
        if (busy != null) return
        busy = title; progress = -1f; stage = "آماده‌سازی…"; result = null; cancel = false
        running = viewModelScope.launch {
            val msg = try {
                withContext(Dispatchers.IO) { block { f, s -> progress = f; stage = s } }
            } catch (e: Exception) { "ناموفق: ${e.message ?: "خطای نامشخص"}" }
            busy = null; result = msg
        }
    }

    fun scan() = launchJob("جستجوی عمیق در گوشی") { report ->
        val list = FileScanner.scan(getApplication(), report) { cancel }
        withContext(Dispatchers.Main) { found = list; scanned = true; dups = null }
        val bytes = list.sumOf { it.size }
        "${list.size.fa()} فایل پیدا شد (${formatSize(bytes)})" +
            if (!FileScanner.hasAllFiles()) "\nبدون «دسترسی به همه‌ی فایل‌ها» فقط فایل‌های گالری پیدا می‌شوند؛ پوشه‌های مخفی و اسناد دیده نمی‌شوند." else ""
    }

    fun findDuplicates() = launchJob("تشخیص فایل‌های تکراری") { report ->
        val src = selected.ifEmpty { found }
        val g = FileScanner.findDuplicates(getApplication(), src, report) { cancel }
        withContext(Dispatchers.Main) { dups = g }
        if (g.isEmpty()) "فایل تکراری پیدا نشد." else "${g.size.fa()} گروه تکراری؛ ${formatSize(g.sumOf { it.wasted })} فضای قابل‌آزادسازی"
    }

    private fun duplicateSkipSet(): Set<String> {
        if (!skipDuplicates) return emptySet()
        val d = dups ?: return emptySet()
        // keep the oldest copy of every group, skip the other copies
        return d.flatMap { g -> g.files.drop(1).map { it.rel } }.toSet()
    }

    fun backupFiles() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        val files = selected
        if (files.isEmpty()) { result = "فایلی برای پشتیبان‌گیری انتخاب نشده. ابتدا جستجوی عمیق را اجرا کنید."; return }
        val skip = duplicateSkipSet()
        launchJob("پشتیبان‌گیری فایل‌ها") { report ->
            val r = FileBackup.backup(getApplication(), tree, files, skip, report) { cancel }
            "کپی‌شده: ${r.done.fa()} • ردشده (از قبل موجود/تکراری): ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}\nحجم: ${formatSize(r.bytes)}" +
                if (cancel) "\nمتوقف شد؛ دفعه‌ی بعد از همین‌جا ادامه می‌دهد." else ""
        }
    }

    fun restoreFiles() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("بازیابی فایل‌ها") { report ->
            val r = FileBackup.restore(getApplication(), tree, report) { cancel }
            if (r.note.isNotEmpty()) r.note
            else "بازیابی‌شده: ${r.done.fa()} • از قبل موجود: ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}"
        }
    }

    fun backupApps() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("پشتیبان برنامه‌ها") { report ->
            val apps = AppsBackup.list(getApplication())
            val r = AppsBackup.backupApks(getApplication(), tree, apps, report) { cancel }
            if (r.note.isNotEmpty()) r.note
            else "${apps.size.fa()} برنامه فهرست شد • APK کپی‌شده: ${r.done.fa()} • از قبل موجود: ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}\n(برنامه‌های سیستمی فقط در فهرست آمده‌اند.)"
        }
    }

    fun export(act: Act) {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        val (title, file) = when (act) {
            Act.DEVICE -> "گزارش دستگاه" to "device-info.json"
            Act.SETTINGS -> "تنظیمات سیستم" to "system-settings.json"
            Act.CALENDAR -> "تقویم" to "calendar.json"
            else -> "حساب‌ها" to "accounts.json"
        }
        launchJob(title) {
            val ctx = getApplication<Application>()
            val text = try {
                when (act) {
                    Act.DEVICE -> Exports.device(ctx)
                    Act.SETTINGS -> Exports.settings(ctx)
                    Act.CALENDAR -> Exports.calendar(ctx)
                    else -> Exports.accounts(ctx)
                }
            } catch (e: SecurityException) { return@launchJob "دسترسی لازم داده نشده است." }
            if (FileBackup.writeText(ctx, tree, file, "application/json", text)) "ذخیره شد: $file" else "ذخیره‌ی فایل ناموفق بود."
        }
    }

    fun setAuto(hours: Int) {
        autoHours = hours
        prefs.edit().putInt("autoHours", hours).putString("autoKinds", kinds.joinToString(",") { it.name }).apply()
        AutoBackup.schedule(getApplication(), hours)
    }
}

/** Runs the scheduled backup: data JSON + incremental files + small exports, into the chosen folder. Paid feature. */
object AutoBackup {
    fun schedule(ctx: Context, hours: Int) {
        val wm = WorkManager.getInstance(ctx)
        if (hours <= 0) { wm.cancelUniqueWork("pbp_auto"); return }
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork("pbp_auto", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}

class AutoBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!PlanManager(ctx).isPaid) return Result.success()
        val prefs = ctx.getSharedPreferences("advanced", Context.MODE_PRIVATE)
        val tree = prefs.getString("folder", null)?.let { Uri.parse(it) } ?: return Result.success()
        return try {
            val none: Report = { _, _ -> }
            // 1) contacts + calls + messages as one restorable file; keep the newest 7
            val d = BackupEngine.readAll(ctx)
            val bos = ByteArrayOutputStream()
            Codec.writeJson(bos, d, Section.values().toSet()) { }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            FileBackup.writeText(ctx, tree, "auto-data-$stamp.json", "application/json", bos.toString("UTF-8"))
            DocumentFile.fromTreeUri(ctx, tree)?.listFiles()
                ?.filter { it.name?.startsWith("auto-data-") == true }?.sortedByDescending { it.name }?.drop(7)?.forEach { it.delete() }
            // 2) files (incremental, so a stopped run simply continues next time)
            run {
                val kinds = (prefs.getString("autoKinds", null) ?: "PHOTO,VIDEO,AUDIO,DOC").split(",").mapNotNull { runCatching { FileKind.valueOf(it) }.getOrNull() }.toSet()
                val files = FileScanner.scan(ctx, none) { isStopped }.filter { it.kind in kinds }
                FileBackup.backup(ctx, tree, files, emptySet(), none) { isStopped }
            }
            // 3) small exports
            FileBackup.writeText(ctx, tree, "device-info.json", "application/json", Exports.device(ctx))
            FileBackup.writeText(ctx, tree, "apps.json", "application/json", AppsBackup.listJson(AppsBackup.list(ctx)))
            prefs.edit().putLong("autoLast", System.currentTimeMillis()).apply()
            Result.success()
        } catch (e: Exception) { Result.retry() }
    }
}
