package com.example.phonebackuppro

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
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

    // The long jobs run in JobRunner (a foreground service keeps them alive when the app is closed); these just mirror it.
    val busy: String? get() = JobRunner.busy
    val progress: Float get() = JobRunner.progress
    val stage: String get() = JobRunner.stage
    var result: String?
        get() = JobRunner.result
        set(v) { JobRunner.result = v }

    /** Restore preview waiting for the user's confirmation. */
    var restorePlan by mutableStateOf<FileBackup.Preview?>(null); private set
    var recycle by mutableStateOf(Recycle.Summary(0, 0L)); private set
    var backedApps by mutableStateOf<List<BackedApp>?>(null); private set
    var autoCharging by mutableStateOf(prefs.getBoolean("autoCharging", false)); private set
    var autoStorage by mutableStateOf(prefs.getBoolean("autoStorage", true)); private set

    val selected: List<FoundFile>
        get() = found.filter { it.kind in kinds && (hint.isEmpty() || it.rel.contains(hint, ignoreCase = true)) }

    fun chooseFolder(uri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs.edit().putString("folder", uri.toString()).apply()
        folder = uri
    }

    fun folderName(): String? = folder?.let { DocumentFile.fromTreeUri(getApplication(), it)?.name }

    fun stop() { JobRunner.cancel = true }

    /** Opens a feature: preselects the file kinds / messenger folder it stands for. */
    fun preset(f: Feature) {
        if (f.kinds.isNotEmpty()) kinds = f.kinds
        hint = f.hint
    }

    private fun launchJob(title: String, block: suspend (Report) -> String) {
        JobRunner.start(getApplication(), title, block)
    }

    fun scan() = launchJob("جستجوی عمیق در گوشی") { report ->
        val list = FileScanner.scan(getApplication(), report) { JobRunner.cancel }
        withContext(Dispatchers.Main) { found = list; scanned = true; dups = null }
        val bytes = list.sumOf { it.size }
        "${list.size.fa()} فایل پیدا شد (${formatSize(bytes)})" +
            if (!FileScanner.hasAllFiles()) "\nبدون «دسترسی به همه‌ی فایل‌ها» فقط فایل‌های گالری پیدا می‌شوند؛ پوشه‌های مخفی و اسناد دیده نمی‌شوند." else ""
    }

    fun findDuplicates() = launchJob("تشخیص فایل‌های تکراری") { report ->
        val src = selected.ifEmpty { found }
        val g = FileScanner.findDuplicates(getApplication(), src, report) { JobRunner.cancel }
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
            val r = FileBackup.backup(getApplication(), tree, files, skip, report) { JobRunner.cancel }
            "کپی‌شده: ${r.done.fa()} • ردشده (از قبل موجود/تکراری): ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}\nحجم: ${formatSize(r.bytes)}" +
                if (JobRunner.cancel) "\nمتوقف شد؛ دفعه‌ی بعد از همین‌جا ادامه می‌دهد." else ""
        }
    }

    fun restoreFiles() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("بازیابی فایل‌ها") { report ->
            val r = FileBackup.restore(getApplication(), tree, report) { JobRunner.cancel }
            if (r.note.isNotEmpty()) r.note
            else "بازیابی‌شده: ${r.done.fa()} • از قبل موجود: ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}"
        }
    }

    fun backupApps() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("پشتیبان برنامه‌ها") { report ->
            val apps = AppsBackup.list(getApplication())
            val r = AppsBackup.backupApks(getApplication(), tree, apps, report) { JobRunner.cancel }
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
            val ok = if (act == Act.DEVICE) FileBackup.writeText(ctx, tree, file, "application/json", text)
            else FileBackup.writeSecret(ctx, tree, file, text)          // personal data: encrypted when a backup password is set
            if (ok) "ذخیره شد: $file" + (if (act != Act.DEVICE && BackupSecrets.has(ctx)) " (رمزنگاری‌شده)" else "") else "ذخیره‌ی فایل ناموفق بود."
        }
    }

    // ---- restore preview -----------------------------------------------------------------------

    /** Reads the backup folder and shows what a restore would do; nothing is written until the user confirms. */
    fun previewRestore() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("بررسی پوشه‌ی پشتیبان") { _ ->
            val p = FileBackup.preview(getApplication(), tree)
            when {
                p == null -> "پوشه‌ی پشتیبان در دسترس نیست."
                p.files == 0 && p.willSkip == 0 && p.unavailable == 0 -> "در این پوشه پشتیبان فایلی پیدا نشد."
                else -> { withContext(Dispatchers.Main) { restorePlan = p }; "" }
            }
        }
    }

    fun confirmRestore() { restorePlan = null; restoreFiles() }
    fun dismissRestorePlan() { restorePlan = null }

    // ---- integrity check -----------------------------------------------------------------------

    fun verifyFiles() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("بررسی سلامت پشتیبان") { report ->
            val r = FileBackup.verify(getApplication(), tree, report) { JobRunner.cancel }
            buildString {
                append("سالم: ${r.ok.fa()} • خراب: ${r.damaged.size.fa()} • گم‌شده: ${r.missing.size.fa()}")
                if (r.hashAdded > 0) append("\nبرای ${r.hashAdded.fa()} فایل قدیمی، اثر انگشت SHA-256 ثبت شد تا از این پس بررسی دقیق شوند.")
                if (r.damaged.isNotEmpty()) append("\nخراب:\n" + r.damaged.take(5).joinToString("\n") + if (r.damaged.size > 5) "\n…" else "")
                if (r.missing.isNotEmpty()) append("\nگم‌شده:\n" + r.missing.take(5).joinToString("\n") + if (r.missing.size > 5) "\n…" else "")
                if (r.damaged.isEmpty() && r.missing.isEmpty()) append("\nهمه‌ی فایل‌های پشتیبان سالم‌اند.")
            }
        }
    }

    // ---- duplicates -> recycle bin ---------------------------------------------------------------

    /** The copies that would be moved: in every group the oldest copy stays. Only real files (all-files access) can be moved. */
    fun dupExtras(): List<FoundFile> = dups.orEmpty().flatMap { g -> g.files.drop(1) }.filter { it.file != null }

    fun trashDuplicates() {
        val list = dupExtras()
        if (list.isEmpty()) { result = "برای انتقال، «دسترسی به همه‌ی فایل‌ها» لازم است."; return }
        launchJob("انتقال تکراری‌ها به سطل بازیافت") { report ->
            val ctx = getApplication<Application>()
            val r = Recycle.move(ctx, list, report) { JobRunner.cancel }
            withContext(Dispatchers.Main) {
                found = found.filter { f -> val ff = f.file; ff == null || ff.exists() }
                dups = null
            }
            refreshRecycle()
            "به سطل بازیافت رفت: ${r.moved.fa()} فایل (${formatSize(r.bytes)}) • ناموفق: ${r.failed.fa()}\n" +
                "فایل‌ها ${Recycle.KEEP_DAYS.fa()} روز در سطل می‌مانند و هر زمان قابل بازگردانی‌اند."
        }
    }

    fun refreshRecycle() {
        viewModelScope.launch {
            val s = withContext(Dispatchers.IO) {
                val ctx = getApplication<Application>()
                Recycle.purgeOld(ctx); Recycle.summary(ctx)
            }
            recycle = s
        }
    }

    fun restoreRecycle() = launchJob("بازگردانی از سطل بازیافت") { report ->
        val (ok, left) = Recycle.restoreAll(getApplication(), report)
        refreshRecycle()
        "بازگردانی‌شده: ${ok.fa()}" + if (left > 0) " • ${left.fa()} فایل چون جایشان پر شده بود در سطل ماند" else ""
    }

    fun emptyRecycle() {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { Recycle.empty(getApplication()) }
            recycle = Recycle.Summary(0, 0L)
            result = "${n.fa()} فایل برای همیشه پاک شد."
        }
    }

    // ---- calendar restore, MMS export -------------------------------------------------------------

    fun restoreCalendar() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("بازیابی تقویم") { report ->
            val ctx = getApplication<Application>()
            val doc = DocumentFile.fromTreeUri(ctx, tree)?.findFile("calendar.json")
                ?: return@launchJob "فایل calendar.json در پوشه‌ی پشتیبان نیست. ابتدا از «تقویم و رویدادها» خروجی بگیرید."
            val text = try { FileBackup.readSecret(ctx, doc.uri) }
            catch (e: WrongPasswordException) { return@launchJob "فایل تقویم رمزنگاری شده و رمز ذخیره‌شده‌ی این گوشی با آن نمی‌خواند." }
            try {
                val r = CalendarRestore.restore(ctx, text, report)
                "اضافه‌شده: ${r.added.fa()} • از قبل موجود: ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}"
            } catch (e: SecurityException) { "دسترسی نوشتن در تقویم داده نشده است." }
        }
    }

    fun exportMms() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        launchJob("خروجی MMS") { report ->
            val r = try { MmsExport.export(getApplication(), tree, report) { JobRunner.cancel } }
            catch (e: SecurityException) { return@launchJob "دسترسی خواندن پیامک داده نشده است." }
            "${r.messages.fa()} پیام چندرسانه‌ای در mms.json ذخیره شد • پیوست کپی‌شده: ${r.files.fa()} • ناموفق: ${r.failed.fa()}\n" +
                "فقط خروجی است: اندروید به برنامه‌ها اجازه‌ی نوشتن MMS را نمی‌دهد."
        }
    }

    // ---- re-install backed-up apps ------------------------------------------------------------------

    fun loadBackedApps() {
        val tree = folder ?: run { result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید."; return }
        viewModelScope.launch {
            backedApps = withContext(Dispatchers.IO) { ApkInstaller.list(getApplication(), tree) }
            if (backedApps.isNullOrEmpty()) result = "APK ذخیره‌شده‌ای در این پوشه نیست. ابتدا «برنامه‌ها و فایل APK آن‌ها» را اجرا کنید."
        }
    }

    fun installApp(app: BackedApp) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) { ApkInstaller.install(getApplication(), app) }
            if (err != null) result = err
        }
    }

    fun setAutoOptions(charging: Boolean, storage: Boolean) {
        autoCharging = charging; autoStorage = storage
        prefs.edit().putBoolean("autoCharging", charging).putBoolean("autoStorage", storage).apply()
        if (autoHours > 0) AutoBackup.schedule(getApplication(), autoHours)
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
        val prefs = ctx.getSharedPreferences("advanced", Context.MODE_PRIVATE)
        if (hours <= 0) { wm.cancelUniqueWork("pbp_auto"); return }
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(prefs.getBoolean("autoStorage", true))
                    .setRequiresCharging(prefs.getBoolean("autoCharging", false))
                    .build()
            )
            .build()
        wm.enqueueUniquePeriodicWork("pbp_auto", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}

class AutoBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!PlanManager(ctx).isPro) return Result.success()      // automatic file backup belongs to the Pro package
        val prefs = ctx.getSharedPreferences("advanced", Context.MODE_PRIVATE)
        val tree = prefs.getString("folder", null)?.let { Uri.parse(it) } ?: return Result.success()
        // a long copy must not be killed after ten minutes: run as a foreground job with a progress notification
        try {
            JobService.channels(ctx)
            setForeground(
                ForegroundInfo(203, JobService.build(ctx, "پشتیبان خودکار", "در حال پشتیبان‌گیری…", -1f), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            )
        } catch (e: Exception) { /* not allowed right now: the work still runs, just with the normal time limit */ }
        return try {
            val none: Report = { _, _ -> }
            // 1) contacts + calls + messages as one restorable file (encrypted when a password is set); keep the newest N
            val hasPw = BackupSecrets.has(ctx)
            val pw = if (hasPw) BackupSecrets.get(ctx) else null
            if (!hasPw || pw != null) {      // never write plain text when the user asked for encryption but the key is gone
                val d = BackupEngine.readAll(ctx)
                val bos = ByteArrayOutputStream()
                Codec.writeJson(bos, d, Section.values().toSet()) { }
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                if (pw != null) FileBackup.writeRaw(ctx, tree, "auto-data-$stamp.pbpenc", "application/octet-stream", BackupCrypto.encrypt(bos.toByteArray(), pw))
                else FileBackup.writeRaw(ctx, tree, "auto-data-$stamp.json", "application/json", bos.toByteArray())
                val keep = AppSettings(ctx).keepBackups.takeIf { it > 0 } ?: 7
                DocumentFile.fromTreeUri(ctx, tree)?.listFiles()
                    ?.filter { it.name?.startsWith("auto-data-") == true }?.sortedByDescending { it.name }?.drop(keep)?.forEach { it.delete() }
            }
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
            AppSettings(ctx).markBackupNow()
            Result.success()
        } catch (e: Exception) { Result.retry() }
    }
}
