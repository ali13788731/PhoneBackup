package com.example.phonebackuppro

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

/** What a file is, decided by extension — or by its first bytes when it has no usable extension. */
enum class FileKind(val title: String) {
    PHOTO("عکس‌ها"), VIDEO("فیلم‌ها"), AUDIO("صوت و موسیقی"), DOC("اسناد"),
    ARCHIVE("فایل‌های فشرده"), APK("برنامه‌ها (APK)"), DATA("دیتابیس / JSON / XML"), OTHER("سایر فایل‌ها")
}

/**
 * One file found on the phone. [file] is set when it was reached through the file system (needs "all files access"),
 * [uri] when it only came from MediaStore. [rel] is "label/relative/path" (label = internal or the SD card name).
 */
data class FoundFile(
    val rel: String, val size: Long, val mtime: Long, val kind: FileKind,
    val file: File?, val uri: Uri?, val hidden: Boolean
) {
    val name: String get() = rel.substringAfterLast('/')
    fun open(ctx: Context): InputStream? =
        if (file != null) runCatching { FileInputStream(file) }.getOrNull()
        else uri?.let { runCatching { ctx.contentResolver.openInputStream(it) }.getOrNull() }
}

data class DupGroup(val size: Long, val files: List<FoundFile>) {
    /** Space that would be freed if only one copy stayed. */
    val wasted: Long get() = size * (files.size - 1)
}

object FileScanner {
    private val EXT: Map<String, FileKind> = buildMap {
        "jpg jpeg png webp gif heic heif bmp tif tiff dng arw cr2 cr3 nef orf raf rw2 srw svg avif".split(" ").forEach { put(it, FileKind.PHOTO) }
        "mp4 mkv 3gp avi mov webm m4v ts mpg mpeg flv wmv".split(" ").forEach { put(it, FileKind.VIDEO) }
        "mp3 m4a aac wav ogg oga opus flac amr awb mid wma 3ga".split(" ").forEach { put(it, FileKind.AUDIO) }
        "pdf doc docx xls xlsx ppt pptx txt rtf csv odt ods odp epub md".split(" ").forEach { put(it, FileKind.DOC) }
        "zip rar 7z tar gz tgz bz2 xz".split(" ").forEach { put(it, FileKind.ARCHIVE) }
        "apk xapk apks apkm".split(" ").forEach { put(it, FileKind.APK) }
        "json xml db sqlite sqlite3 sql realm".split(" ").forEach { put(it, FileKind.DATA) }
    }

    fun kindOf(name: String): FileKind? {
        val i = name.lastIndexOf('.')
        if (i <= 0 || i == name.length - 1) return null
        return EXT[name.substring(i + 1).lowercase()]
    }

    /** True when the app may walk the whole shared storage (Android 11+ "all files access"). */
    fun hasAllFiles(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    /** Internal storage and every SD card / USB volume the system exposes: label -> root folder. */
    fun roots(ctx: Context): List<Pair<String, File>> {
        val out = LinkedHashMap<String, File>()
        out["internal"] = Environment.getExternalStorageDirectory()
        ctx.getExternalFilesDirs(null).filterNotNull().forEach { d ->
            val root = d.absolutePath.substringBefore("/Android/data")
            if (root != out["internal"]!!.absolutePath) out[File(root).name] = File(root)
        }
        return out.map { it.key to it.value }
    }

    /**
     * The deep search. With all-files access it walks every folder (hidden folders, .nomedia folders, files without an
     * extension — those are recognised by their first bytes). Without it, it still lists everything MediaStore knows.
     * Android/data and Android/obb belong to other apps and are not readable on Android 11+.
     */
    fun scan(ctx: Context, report: Report, cancelled: () -> Boolean): List<FoundFile> {
        val out = ArrayList<FoundFile>()
        val seen = HashSet<String>()
        var n = 0
        if (hasAllFiles()) {
            for ((label, root) in roots(ctx)) {
                val stack = ArrayDeque<File>()
                stack.add(root)
                while (stack.isNotEmpty() && !cancelled()) {
                    val dir = stack.removeLast()
                    val relDir = dir.relativeTo(root).path
                    if (relDir == "Android/data" || relDir == "Android/obb") continue
                    val list = dir.listFiles() ?: continue
                    for (f in list) {
                        if (f.isDirectory) { stack.add(f); continue }
                        val size = f.length()
                        if (size <= 0L) continue
                        val rel = "$label/" + f.relativeTo(root).path
                        val kind = kindOf(f.name) ?: (if (f.name.contains('.')) null else sniff(f)) ?: FileKind.OTHER
                        val hidden = rel.split('/').any { it.startsWith(".") && it.length > 1 }
                        out.add(FoundFile(rel, size, f.lastModified(), kind, f, null, hidden))
                        seen.add(f.absolutePath)
                        if (++n % 300 == 0) report(-1f, "پیدا شده: ${n.fa()} فایل…")
                    }
                }
            }
        }
        if (!cancelled()) mediaStore(ctx, out, seen, report)
        return out
    }

    private fun mediaStore(ctx: Context, out: MutableList<FoundFile>, seen: Set<String>, report: Report) {
        val base = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.MEDIA_TYPE
        )
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,2,3)"
        try {
            ctx.contentResolver.query(base, proj, sel, null, null)?.use { c ->
                var n = 0
                while (c.moveToNext()) {
                    val data = c.getString(4) ?: continue
                    if (data in seen) continue
                    val size = c.getLong(2)
                    if (size <= 0L) continue
                    val name = c.getString(1) ?: data.substringAfterLast('/')
                    val kind = when (c.getInt(5)) {
                        1 -> FileKind.PHOTO; 2 -> FileKind.AUDIO; 3 -> FileKind.VIDEO
                        else -> kindOf(name) ?: FileKind.OTHER
                    }
                    val rel = "internal/" + data.substringAfter("/storage/emulated/0/", data.trimStart('/'))
                    val uri = ContentUris.withAppendedId(base, c.getLong(0))
                    out.add(FoundFile(rel, size, c.getLong(3) * 1000L, kind, null, uri, rel.split('/').any { it.startsWith(".") && it.length > 1 }))
                    if (++n % 300 == 0) report(-1f, "پیدا شده در گالری: ${n.fa()} فایل…")
                }
            }
        } catch (_: SecurityException) { /* media permission not granted: nothing from MediaStore */ }
    }

    private fun sniff(f: File): FileKind? = try {
        FileInputStream(f).use { s ->
            val b = ByteArray(12)
            val n = s.read(b)
            fun c(i: Int) = b[i].toInt() and 0xFF
            when {
                n < 8 -> null
                c(0) == 0xFF && c(1) == 0xD8 && c(2) == 0xFF -> FileKind.PHOTO
                c(0) == 0x89 && c(1) == 'P'.code && c(2) == 'N'.code && c(3) == 'G'.code -> FileKind.PHOTO
                c(0) == 'G'.code && c(1) == 'I'.code && c(2) == 'F'.code -> FileKind.PHOTO
                n >= 12 && c(0) == 'R'.code && c(1) == 'I'.code && c(8) == 'W'.code && c(9) == 'E'.code && c(10) == 'B'.code -> FileKind.PHOTO
                c(4) == 'f'.code && c(5) == 't'.code && c(6) == 'y'.code && c(7) == 'p'.code -> FileKind.VIDEO
                else -> null
            }
        }
    } catch (_: Exception) { null }

    // ---- duplicates ---------------------------------------------------------------------------

    /**
     * Same size -> same fingerprint (first + last 64 KB) -> same full SHA-256. Only files whose full hash matches are
     * reported, so a group is a real duplicate, not a guess.
     */
    fun findDuplicates(ctx: Context, files: List<FoundFile>, report: Report, cancelled: () -> Boolean): List<DupGroup> {
        val sizeGroups = files.filter { it.size > 0 }.groupBy { it.size }.filter { it.value.size > 1 }.values.toList()
        val out = ArrayList<DupGroup>()
        sizeGroups.forEachIndexed { i, g ->
            if (cancelled()) return out
            val quick = g.groupBy { fingerprint(ctx, it) }.filter { it.key != null && it.value.size > 1 }
            for ((_, qg) in quick) {
                val full = qg.groupBy { fullHash(ctx, it) }.filter { it.key != null && it.value.size > 1 }
                full.values.forEach { out.add(DupGroup(it.first().size, it.sortedBy { f -> f.mtime })) }
            }
            if (i % 25 == 0) report(i.toFloat() / sizeGroups.size, "بررسی تکراری‌ها…")
        }
        report(1f, "تمام شد")
        return out.sortedByDescending { it.wasted }
    }

    private fun fingerprint(ctx: Context, f: FoundFile): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val stream = f.open(ctx) ?: return null
            stream.use { s ->
                val buf = ByteArray(64 * 1024)
                val n = readFully(s, buf)
                md.update(buf, 0, n)
                if (f.size > 128 * 1024) {
                    // tail: skip to the last 64 KB
                    var skip = f.size - n - buf.size
                    while (skip > 0) { val k = s.skip(skip); if (k <= 0) break; skip -= k }
                    val m = readFully(s, buf)
                    md.update(buf, 0, m)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun fullHash(ctx: Context, f: FoundFile): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val stream = f.open(ctx) ?: return null
            stream.use { s ->
                val buf = ByteArray(256 * 1024)
                while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun readFully(s: InputStream, buf: ByteArray): Int {
        var t = 0
        while (t < buf.size) { val n = s.read(buf, t, buf.size - t); if (n < 0) break; t += n }
        return t
    }
}
