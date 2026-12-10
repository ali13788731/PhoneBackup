package com.example.phonebackuppro

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.Settings
import android.provider.Telephony
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone
import java.util.UUID

// ---------------------------------------------------------------------------------------------
//  Calendar: restore (the export lives in Exports.calendar)
// ---------------------------------------------------------------------------------------------

object CalendarRestore {
    data class Result(val added: Int, val skipped: Int, val failed: Int, val calendars: Int)

    private class Cal(val id: Long, val account: String, val type: String, val name: String, val writable: Boolean, val primary: Boolean)

    private fun calendars(ctx: Context): List<Cal> {
        val out = ArrayList<Cal>()
        ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID, CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.IS_PRIMARY
            ), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(
                    Cal(
                        c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                        c.getInt(4) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR, c.getInt(5) == 1
                    )
                )
            }
        }
        return out
    }

    /** A calendar that lives only on this phone (no account, never synced) for events that have nowhere else to go. */
    private fun createLocal(ctx: Context): Long? {
        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, "Phone Backup")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val v = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, "Phone Backup")
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, "phonebackup")
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "بازیابی‌شده (Phone Backup)")
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF3D5AFE.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, "Phone Backup")
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }
        return try {
            ctx.contentResolver.insert(uri, v)?.lastPathSegment?.toLongOrNull()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Puts the events of a calendar.json back. Every event goes into the calendar it came from (same account + name) when
     * that exists on this phone, otherwise into the main writable calendar, otherwise into a new local calendar.
     * An event that is already there (same calendar, start time and title) is skipped, so running it twice adds nothing.
     */
    fun restore(ctx: Context, json: String, report: Report): Result {
        val root = JSONObject(json)
        val events = root.optJSONArray("events") ?: JSONArray()
        val oldCals = HashMap<Long, JSONObject>()
        root.optJSONArray("calendars")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { oldCals[it.optLong("id")] = it } }

        val have = calendars(ctx)
        val writable = have.filter { it.writable }
        var local: Long? = null
        fun fallback(): Long? {
            val w = writable.firstOrNull { it.primary } ?: writable.firstOrNull()
            if (w != null) return w.id
            if (local == null) local = createLocal(ctx)
            return local
        }
        val targetOf = HashMap<Long, Long?>()
        fun target(oldId: Long): Long? = targetOf.getOrPut(oldId) {
            val o = oldCals[oldId]
            val match = if (o == null) null else writable.firstOrNull {
                it.account == o.optString("account") && it.type == o.optString("type") && it.name == o.optString("name")
            }
            match?.id ?: fallback()
        }

        val keys = HashSet<String>()
        val targets = writable.map { it.id }
        if (targets.isNotEmpty()) {
            ctx.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.DTSTART, CalendarContract.Events.TITLE),
                "${CalendarContract.Events.DELETED}=0", null, null
            )?.use { c -> while (c.moveToNext()) keys.add("${c.getLong(0)}|${c.getLong(1)}|${c.getString(2) ?: ""}") }
        }

        var added = 0; var skipped = 0; var failed = 0
        val used = HashSet<Long>()
        val total = events.length().coerceAtLeast(1)
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            try {
                val cal = target(e.optLong("calendarId"))
                if (cal == null) { failed++; continue }
                val title = if (e.isNull("title")) "" else e.optString("title")
                val start = e.optLong("start")
                val key = "$cal|$start|$title"
                if (key in keys) { skipped++; continue }
                val allDay = e.optInt("allDay") == 1
                val rrule = if (e.isNull("rrule")) "" else e.optString("rrule")
                val end = e.optLong("end")
                val tz = (if (e.isNull("timezone")) "" else e.optString("timezone")).ifBlank { if (allDay) "UTC" else TimeZone.getDefault().id }
                val v = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, cal)
                    put(CalendarContract.Events.TITLE, title)
                    if (!e.isNull("description")) put(CalendarContract.Events.DESCRIPTION, e.optString("description"))
                    if (!e.isNull("location")) put(CalendarContract.Events.EVENT_LOCATION, e.optString("location"))
                    put(CalendarContract.Events.DTSTART, start)
                    put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
                    put(CalendarContract.Events.EVENT_TIMEZONE, tz)
                    if (rrule.isNotEmpty()) {
                        // a repeating event needs a DURATION instead of an end time
                        val secs = if (end > start) (end - start) / 1000L else if (allDay) 86_400L else 3_600L
                        put(CalendarContract.Events.RRULE, rrule)
                        put(CalendarContract.Events.DURATION, if (allDay) "P${(secs / 86_400L).coerceAtLeast(1)}D" else "PT${secs}S")
                    } else {
                        put(CalendarContract.Events.DTEND, if (end > start) end else start + (if (allDay) 86_400_000L else 3_600_000L))
                    }
                }
                if (ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) != null) {
                    added++; keys.add(key); used.add(cal)
                } else failed++
            } catch (ex: Exception) {
                failed++
            }
            if (i % 20 == 0) report(i.toFloat() / total, "در حال بازیابی رویدادها: ${(i + 1).fa()} از ${events.length().fa()}")
        }
        report(1f, "تمام شد")
        return Result(added, skipped, failed, used.size)
    }
}

// ---------------------------------------------------------------------------------------------
//  MMS: read-only export (Android does not let an ordinary app write MMS back)
// ---------------------------------------------------------------------------------------------

object MmsExport {
    data class Result(val messages: Int, val files: Int, val failed: Int)

    /** Writes mms.json (+ the attached pictures / audio / video into the "mms-media" folder) into [tree]. */
    fun export(ctx: Context, tree: Uri, report: Report, cancelled: () -> Boolean): Result {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return Result(0, 0, 0)
        val media = root.findFile("mms-media") ?: root.createDirectory("mms-media")
        val existing = media?.listFiles()?.mapNotNull { it.name }?.toHashSet() ?: HashSet()
        val cr = ctx.contentResolver
        val out = JSONArray()
        var files = 0; var failed = 0

        val ids = ArrayList<Long>()
        val meta = HashMap<Long, JSONObject>()
        cr.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.SUBJECT, Telephony.Mms.READ),
            null, null, "${Telephony.Mms.DATE} ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                ids.add(id)
                meta[id] = JSONObject().put("id", id).put("date", c.getLong(1) * 1000L).put("box", c.getInt(2))
                    .put("subject", c.getString(3) ?: "").put("read", c.getInt(4))
            }
        }
        val total = ids.size.coerceAtLeast(1)
        ids.forEachIndexed { i, id ->
            if (cancelled()) return@forEachIndexed
            val o = meta[id]!!
            val addrs = JSONArray()
            try {
                cr.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)?.use { c ->
                    while (c.moveToNext()) addrs.put(JSONObject().put("address", c.getString(0) ?: "").put("type", c.getInt(1)))
                }
            } catch (_: Exception) { }
            o.put("addresses", addrs)
            val parts = JSONArray()
            try {
                cr.query(Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text", "name", "cl"), "mid=?", arrayOf(id.toString()), null)?.use { c ->
                    while (c.moveToNext()) {
                        val pid = c.getLong(0)
                        val ct = c.getString(1) ?: ""
                        if (ct == "application/smil") continue
                        val p = JSONObject().put("type", ct)
                        if (ct == "text/plain") {
                            p.put("text", c.getString(2) ?: "")
                        } else if (media != null) {
                            val base = (c.getString(3) ?: c.getString(4) ?: "part").replace(Regex("[^A-Za-z0-9._-]"), "_")
                            val name = "${id}_${pid}_$base"
                            try {
                                if (name !in existing) {
                                    val doc = media.createFile(ct.ifEmpty { "application/octet-stream" }, name)
                                    val input = cr.openInputStream(Uri.parse("content://mms/part/$pid"))
                                    if (doc == null || input == null) throw IllegalStateException()
                                    input.use { s -> cr.openOutputStream(doc.uri)!!.use { d -> s.copyTo(d, 128 * 1024) } }
                                    files++
                                }
                                p.put("file", name)
                            } catch (_: Exception) { failed++ }
                        }
                        parts.put(p)
                    }
                }
            } catch (_: Exception) { failed++ }
            o.put("parts", parts)
            out.put(o)
            if (i % 10 == 0) report(i.toFloat() / total, "پیامک چندرسانه‌ای: ${(i + 1).fa()} از ${ids.size.fa()}")
        }
        val text = JSONObject().put("format", "PhoneBackupMms").put("version", 1)
            .put("note", "Export only: Android does not allow an app to restore MMS.").put("messages", out).toString(2)
        FileBackup.writeSecret(ctx, tree, "mms.json", text)
        report(1f, "تمام شد")
        return Result(out.length(), files, failed)
    }
}

// ---------------------------------------------------------------------------------------------
//  Recycle bin for removed duplicates
// ---------------------------------------------------------------------------------------------

/**
 * Duplicates are never deleted outright: they are moved into this bin (a private folder of the app on the same
 * storage) and kept for [KEEP_DAYS] days. "Restore all" puts every file back to its original place.
 */
object Recycle {
    const val KEEP_DAYS = 30
    class Item(val id: String, val orig: String, val size: Long, val at: Long)
    class Summary(val count: Int, val bytes: Long)
    class Moved(val moved: Int, val failed: Int, val bytes: Long)

    private fun dir(ctx: Context): File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "recycle").also { it.mkdirs() }
    private fun index(ctx: Context) = File(dir(ctx), "index.json")

    @Synchronized
    private fun load(ctx: Context): MutableList<Item> {
        val out = ArrayList<Item>()
        try {
            val f = index(ctx)
            if (!f.exists()) return out
            val a = JSONArray(f.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Item(o.getString("id"), o.getString("orig"), o.getLong("size"), o.getLong("at")))
            }
        } catch (_: Exception) { }
        return out
    }

    @Synchronized
    private fun save(ctx: Context, items: List<Item>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("orig", it.orig).put("size", it.size).put("at", it.at)) }
        index(ctx).writeText(a.toString())
    }

    private fun moveFile(from: File, to: File): Boolean {
        if (from.renameTo(to)) return true
        return try {
            from.copyTo(to, overwrite = false)
            if (to.length() == from.length() && from.delete()) true else { to.delete(); false }
        } catch (e: Exception) {
            to.delete(); false
        }
    }

    private fun rescan(ctx: Context, paths: List<String>) {
        if (paths.isNotEmpty()) runCatching { MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null) }
    }

    /** Only real files that are still exactly as the scan saw them are moved. */
    @Synchronized
    fun move(ctx: Context, files: List<FoundFile>, report: Report, cancelled: () -> Boolean): Moved {
        val items = load(ctx)
        val bin = dir(ctx)
        val touched = ArrayList<String>()
        var ok = 0; var bad = 0; var bytes = 0L
        files.forEachIndexed { i, f ->
            if (cancelled()) return@forEachIndexed
            val src = f.file
            if (src == null || !src.isFile || src.length() != f.size || src.absolutePath.startsWith(bin.absolutePath)) { bad++; return@forEachIndexed }
            val id = UUID.randomUUID().toString()
            if (moveFile(src, File(bin, id))) {
                items.add(Item(id, src.absolutePath, f.size, System.currentTimeMillis()))
                touched.add(src.absolutePath)
                ok++; bytes += f.size
            } else bad++
            if (i % 5 == 0) report(i.toFloat() / files.size.coerceAtLeast(1), "در حال انتقال به سطل بازیافت: ${(i + 1).fa()} از ${files.size.fa()}")
        }
        save(ctx, items)
        rescan(ctx, touched)
        report(1f, "تمام شد")
        return Moved(ok, bad, bytes)
    }

    @Synchronized
    fun summary(ctx: Context): Summary {
        val items = load(ctx)
        return Summary(items.size, items.sumOf { it.size })
    }

    /** Puts every file back where it was; a file whose place is taken again stays in the bin. Returns (restored, left). */
    @Synchronized
    fun restoreAll(ctx: Context, report: Report): Pair<Int, Int> {
        val items = load(ctx)
        val bin = dir(ctx)
        val left = ArrayList<Item>()
        val touched = ArrayList<String>()
        var ok = 0
        items.forEachIndexed { i, it ->
            val src = File(bin, it.id)
            val dest = File(it.orig)
            if (!src.exists()) return@forEachIndexed
            if (dest.exists()) { left.add(it); return@forEachIndexed }
            dest.parentFile?.mkdirs()
            if (moveFile(src, dest)) { ok++; touched.add(dest.absolutePath) } else left.add(it)
            if (i % 5 == 0) report(i.toFloat() / items.size.coerceAtLeast(1), "در حال بازگردانی…")
        }
        save(ctx, left)
        rescan(ctx, touched)
        report(1f, "تمام شد")
        return ok to left.size
    }

    /** Deletes everything in the bin for good. */
    @Synchronized
    fun empty(ctx: Context): Int {
        val items = load(ctx)
        val bin = dir(ctx)
        items.forEach { File(bin, it.id).delete() }
        save(ctx, emptyList())
        return items.size
    }

    /** Deletes what has been in the bin longer than [KEEP_DAYS] days. */
    @Synchronized
    fun purgeOld(ctx: Context) {
        val limit = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
        val items = load(ctx)
        val keep = items.filter { it.at >= limit }
        if (keep.size == items.size) return
        val bin = dir(ctx)
        items.filter { it.at < limit }.forEach { File(bin, it.id).delete() }
        save(ctx, keep)
    }
}

// ---------------------------------------------------------------------------------------------
//  Re-installing backed-up apps with the system installer (also Split APKs)
// ---------------------------------------------------------------------------------------------

class BackedApp(val pkg: String, val label: String, val versionCode: Long, val files: List<DocumentFile>, val installedCode: Long) {
    val installed get() = installedCode >= 0
    val upToDate get() = installedCode >= versionCode
}

object ApkInstaller {
    private val NAME = Regex("^APK_(.+)_(\\d+)_(base|split\\d+)\\.apk$")
    const val ACTION = "ir.mrpc.phonebackuppro.INSTALL_RESULT"

    /** The newest stored version of every app found in the backup folder. */
    fun list(ctx: Context, tree: Uri): List<BackedApp> {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return emptyList()
        val labels = HashMap<String, String>()
        try {
            root.findFile("apps.json")?.let { d ->
                val arr = JSONObject(ctx.contentResolver.openInputStream(d.uri)!!.bufferedReader().use { it.readText() }).getJSONArray("apps")
                for (i in 0 until arr.length()) arr.getJSONObject(i).let { labels[it.getString("package")] = it.optString("label") }
            }
        } catch (_: Exception) { }
        val byApp = HashMap<Pair<String, Long>, MutableList<Pair<Boolean, DocumentFile>>>()
        for (f in root.listFiles()) {
            val m = NAME.find(f.name ?: continue) ?: continue
            byApp.getOrPut(m.groupValues[1] to m.groupValues[2].toLong()) { ArrayList() }.add((m.groupValues[3] == "base") to f)
        }
        val pm = ctx.packageManager
        return byApp.entries.groupBy { it.key.first }.map { (pkg, list) ->
            val best = list.maxByOrNull { it.key.second }!!
            val installed = try { pm.getPackageInfo(pkg, 0).longVersionCode } catch (_: Exception) { -1L }
            BackedApp(pkg, labels[pkg].orEmpty().ifEmpty { pkg }, best.key.second, best.value.sortedByDescending { it.first }.map { it.second }, installed)
        }.sortedBy { it.label.lowercase() }
    }

    /** Starts the installation; the system shows its own confirmation. Returns an error text, or null when it was started. */
    fun install(ctx: Context, app: BackedApp): String? {
        val pm = ctx.packageManager
        if (!pm.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }
            return "برای نصب برنامه‌ها ابتدا «اجازه‌ی نصب برنامه‌ها» را برای Phone Backup روشن کنید و دوباره امتحان کنید."
        }
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.pkg)
        var id = -1
        try {
            id = installer.createSession(params)
            installer.openSession(id).use { session ->
                app.files.forEachIndexed { i, f ->
                    ctx.contentResolver.openInputStream(f.uri)!!.use { input ->
                        session.openWrite("part$i.apk", 0, f.length()).use { out ->
                            input.copyTo(out, 256 * 1024)
                            session.fsync(out)
                        }
                    }
                }
                val pi = android.app.PendingIntent.getBroadcast(
                    ctx, id, Intent(ctx, InstallResultReceiver::class.java).setAction(ACTION).putExtra("label", app.label),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                )
                session.commit(pi.intentSender)
            }
            return null
        } catch (e: Exception) {
            if (id >= 0) runCatching { installer.abandonSession(id) }
            return "نصب شروع نشد: ${e.message ?: "خطای نامشخص"}"
        }
    }
}

/** Receives the result of a session install: asks the system to show its confirmation, and reports success / failure. */
class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)

    override fun onReceive(ctx: Context, intent: Intent) {
        val label = intent.getStringExtra("label") ?: ""
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmIntent(intent)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) runCatching { ctx.startActivity(confirm) }
            }
            PackageInstaller.STATUS_SUCCESS -> JobRunner.result = "«$label» نصب شد."
            else -> JobRunner.result = "نصب «$label» انجام نشد (کد $status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}"
        }
    }
}
