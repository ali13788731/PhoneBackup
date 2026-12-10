package com.example.phonebackuppro

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.TimeZone

/** Small read-only exports of things Android lets a normal app read. Each returns JSON text. */
object Exports {

    private fun JSONObject.put2(k: String, v: Any?) = apply { put(k, v ?: JSONObject.NULL) }

    fun device(ctx: Context): String {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val st = StatFs(Environment.getDataDirectory().path)
        val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val dm = ctx.resources.displayMetrics
        val sensors = JSONArray()
        ctx.getSystemService(SensorManager::class.java).getSensorList(Sensor.TYPE_ALL).forEach { sensors.put(it.name) }
        val sd = JSONArray()
        FileScanner.roots(ctx).forEach { (label, f) -> sd.put(JSONObject().put("label", label).put("totalBytes", f.totalSpace).put("freeBytes", f.freeSpace)) }
        return JSONObject()
            .put("model", Build.MODEL).put("brand", Build.BRAND).put("manufacturer", Build.MANUFACTURER)
            .put("device", Build.DEVICE).put("hardware", Build.HARDWARE).put("board", Build.BOARD)
            .put("androidVersion", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
            .put("securityPatch", Build.VERSION.SECURITY_PATCH).put("buildDisplay", Build.DISPLAY)
            .put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("cpuCores", Runtime.getRuntime().availableProcessors())
            .put("ramTotalBytes", mi.totalMem)
            .put("internalTotalBytes", st.totalBytes).put("internalFreeBytes", st.availableBytes)
            .put("volumes", sd)
            .put("batteryPercent", bat?.let { it.getIntExtra("level", -1) * 100 / it.getIntExtra("scale", 100).coerceAtLeast(1) } ?: -1)
            .put("screen", "${dm.widthPixels}x${dm.heightPixels} @${dm.densityDpi}dpi")
            .put("locale", Locale.getDefault().toLanguageTag()).put("timezone", TimeZone.getDefault().id)
            .put("sensors", sensors)
            .toString(2)
    }

    /** System / Secure / Global settings that are readable, minus anything that looks like a secret or an identifier. */
    fun settings(ctx: Context): String {
        val bad = Regex("pass|token|secret|key|android_id|address|serial|imei|account", RegexOption.IGNORE_CASE)
        fun table(uri: Uri): JSONObject {
            val o = JSONObject()
            try {
                ctx.contentResolver.query(uri, arrayOf("name", "value"), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val k = c.getString(0) ?: continue
                        if (!bad.containsMatchIn(k)) o.put(k, c.getString(1))
                    }
                }
            } catch (_: Exception) { }
            return o
        }
        val tones = JSONObject()
        listOf("ringtone" to RingtoneManager.TYPE_RINGTONE, "notification" to RingtoneManager.TYPE_NOTIFICATION, "alarm" to RingtoneManager.TYPE_ALARM)
            .forEach { (n, t) -> tones.put2(n, RingtoneManager.getActualDefaultRingtoneUri(ctx, t)?.toString()) }
        return JSONObject()
            .put("system", table(Settings.System.CONTENT_URI))
            .put("secure", table(Settings.Secure.CONTENT_URI))
            .put("global", table(Settings.Global.CONTENT_URI))
            .put("tones", tones)
            .put("fontScale", ctx.resources.configuration.fontScale.toDouble())
            .put("locales", JSONArray(ctx.resources.configuration.locales.let { l -> List(l.size()) { l[it].toLanguageTag() } }))
            .put("timezone", TimeZone.getDefault().id)
            .toString(2)
    }

    /** Calendars + events (needs READ_CALENDAR). */
    fun calendar(ctx: Context): String {
        val cals = JSONArray(); val events = JSONArray()
        ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE),
            null, null, null
        )?.use { c -> while (c.moveToNext()) cals.put(JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)).put("account", c.getString(2)).put("type", c.getString(3))) }
        ctx.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.TITLE, CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND,
                CalendarContract.Events.ALL_DAY, CalendarContract.Events.RRULE, CalendarContract.Events.EVENT_TIMEZONE
            ), "${CalendarContract.Events.DELETED}=0", null, null
        )?.use { c ->
            while (c.moveToNext()) events.put(
                JSONObject().put("calendarId", c.getLong(0)).put2("title", c.getString(1)).put2("description", c.getString(2))
                    .put2("location", c.getString(3)).put("start", c.getLong(4)).put("end", c.getLong(5))
                    .put("allDay", c.getInt(6)).put2("rrule", c.getString(7)).put2("timezone", c.getString(8))
            )
        }
        return JSONObject().put("calendars", cals).put("events", events).toString(2)
    }

    /**
     * Accounts the phone syncs (Google, Telegram, WhatsApp...), taken from the contacts and calendar providers, which an
     * ordinary app may read. Passwords / tokens of accounts are never readable by apps and are not touched.
     */
    fun accounts(ctx: Context): String {
        val map = LinkedHashMap<String, JSONObject>()
        fun add(name: String?, type: String?, key: String) {
            if (name.isNullOrBlank() && type.isNullOrBlank()) return
            val o = map.getOrPut("$type|$name") { JSONObject().put("name", name ?: "").put("type", type ?: "").put("contacts", 0).put("events", 0) }
            o.put(key, o.getInt(key) + 1)
        }
        try {
            ctx.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME, ContactsContract.RawContacts.ACCOUNT_TYPE), "${ContactsContract.RawContacts.DELETED}=0", null, null)
                ?.use { c -> while (c.moveToNext()) add(c.getString(0), c.getString(1), "contacts") }
            ctx.contentResolver.query(CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events.ACCOUNT_NAME, CalendarContract.Events.ACCOUNT_TYPE), "${CalendarContract.Events.DELETED}=0", null, null)
                ?.use { c -> while (c.moveToNext()) add(c.getString(0), c.getString(1), "events") }
        } catch (_: SecurityException) { }
        return JSONObject().put("accounts", JSONArray(map.values.toList())).toString(2)
    }
}

/** Installed apps: list + APK files (base and split APKs of user-installed apps are readable by any app). */
object AppsBackup {
    data class AppInfo(val label: String, val pkg: String, val version: String, val code: Long, val system: Boolean, val enabled: Boolean, val apks: List<File>)

    fun list(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        return pm.getInstalledApplications(0).mapNotNull { ai ->
            try {
                val pi = pm.getPackageInfo(ai.packageName, 0)
                val apks = buildList {
                    add(File(ai.sourceDir))
                    ai.splitSourceDirs?.forEach { add(File(it)) }
                }
                AppInfo(
                    pm.getApplicationLabel(ai).toString(), ai.packageName, pi.versionName ?: "", pi.longVersionCode,
                    (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0, ai.enabled, apks
                )
            } catch (_: Exception) { null }
        }.sortedBy { it.label.lowercase() }
    }

    fun listJson(apps: List<AppInfo>): String {
        val a = JSONArray()
        apps.forEach { a.put(JSONObject().put("label", it.label).put("package", it.pkg).put("version", it.version).put("versionCode", it.code).put("system", it.system).put("enabled", it.enabled).put("splits", it.apks.size - 1)) }
        return JSONObject().put("apps", a).toString(2)
    }

    /** Copies the APK files of the user-installed apps into the backup folder (skips ones already stored with the same size). */
    fun backupApks(ctx: Context, tree: Uri, apps: List<AppInfo>, report: Report, cancelled: () -> Boolean): FileJobResult {
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(ctx, tree) ?: return FileJobResult(0, 0, 0, 0, "پوشه‌ی پشتیبان در دسترس نیست.")
        val existing = root.listFiles().associateBy { it.name }
        var done = 0; var skipped = 0; var failed = 0; var bytes = 0L
        val user = apps.filter { !it.system }
        user.forEachIndexed { i, app ->
            if (cancelled()) return@forEachIndexed
            app.apks.forEachIndexed { k, apk ->
                try {
                    val name = "APK_${app.pkg}_${app.code}" + (if (k == 0) "_base" else "_split$k") + ".apk"
                    if (existing[name]?.length() == apk.length()) { skipped++; return@forEachIndexed }
                    val doc = root.createFile("application/vnd.android.package-archive", name) ?: throw IllegalStateException()
                    apk.inputStream().use { s -> ctx.contentResolver.openOutputStream(doc.uri)!!.use { o -> bytes += s.copyTo(o, 256 * 1024) } }
                    done++
                } catch (_: Exception) { failed++ }
            }
            report(i.toFloat() / user.size.coerceAtLeast(1), "${app.label}")
        }
        FileBackup.writeText(ctx, tree, "apps.json", "application/json", listJson(apps))
        report(1f, "تمام شد")
        return FileJobResult(done, skipped, failed, bytes)
    }
}
