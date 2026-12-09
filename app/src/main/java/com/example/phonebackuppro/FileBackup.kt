package com.example.phonebackuppro

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.JsonWriter
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.security.MessageDigest

data class FileJobResult(val done: Int, val skipped: Int, val failed: Int, val bytes: Long, val note: String = "")

/**
 * Incremental file backup into a folder the user picked (Storage Access Framework: internal storage, SD card, USB drive,
 * or a cloud provider that exposes a folder). Files are stored flat under a short unique name; `manifest.json` in that
 * folder remembers where each one came from, which is what makes the next run incremental, resumable after a stop, and
 * restorable to the original place.
 */
object FileBackup {
    private const val MANIFEST = "manifest.json"
    private class Entry(val rel: String, val size: Long, val mtime: Long, val stored: String)

    private fun storedName(rel: String, mtime: Long): String {
        val h = MessageDigest.getInstance("SHA-1").digest("$rel|$mtime".toByteArray()).joinToString("") { "%02x".format(it) }.take(10)
        return h + "_" + rel.substringAfterLast('/')
    }

    private fun mime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    private fun loadManifest(ctx: Context, root: DocumentFile): MutableMap<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        val doc = root.findFile(MANIFEST) ?: return out
        try {
            val text = ctx.contentResolver.openInputStream(doc.uri)!!.bufferedReader().use { it.readText() }
            val arr = JSONObject(text).getJSONArray("entries")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out[o.getString("r")] = Entry(o.getString("r"), o.getLong("s"), o.getLong("m"), o.getString("n"))
            }
        } catch (_: Exception) { /* a damaged manifest only means "start again": nothing is lost */ }
        return out
    }

    private fun saveManifest(ctx: Context, root: DocumentFile, m: Map<String, Entry>) {
        val doc = root.findFile(MANIFEST) ?: root.createFile("application/json", MANIFEST) ?: return
        ctx.contentResolver.openOutputStream(doc.uri, "wt")?.use { os ->
            val w = JsonWriter(OutputStreamWriter(os, Charsets.UTF_8))
            w.beginObject()
            w.name("format").value("PhoneBackupFiles"); w.name("version").value(1L)
            w.name("device").value(Build.MODEL ?: ""); w.name("createdAt").value(System.currentTimeMillis())
            w.name("entries").beginArray()
            for (e in m.values) {
                w.beginObject()
                w.name("r").value(e.rel); w.name("s").value(e.size); w.name("m").value(e.mtime); w.name("n").value(e.stored)
                w.endObject()
            }
            w.endArray(); w.endObject(); w.flush()
        }
    }

    /** Copies new / changed files; files already stored with the same size and date are skipped (incremental). */
    fun backup(
        ctx: Context, tree: Uri, files: List<FoundFile>, skipRel: Set<String>,
        report: Report, cancelled: () -> Boolean
    ): FileJobResult {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return FileJobResult(0, 0, 0, 0, "پوشه‌ی پشتیبان در دسترس نیست.")
        val manifest = loadManifest(ctx, root)
        var done = 0; var skipped = 0; var failed = 0; var bytes = 0L; var sinceSave = 0
        val total = files.size.coerceAtLeast(1)
        files.forEachIndexed { i, f ->
            if (cancelled()) return@forEachIndexed
            val old = manifest[f.rel]
            if (f.rel in skipRel || (old != null && old.size == f.size && old.mtime == f.mtime)) { skipped++; return@forEachIndexed }
            try {
                val name = storedName(f.rel, f.mtime)
                val doc = root.createFile(mime(f.name), name) ?: throw IllegalStateException("create")
                val input = f.open(ctx) ?: throw IllegalStateException("open")
                val written = input.use { src ->
                    ctx.contentResolver.openOutputStream(doc.uri)!!.use { dst -> src.copyTo(dst, 256 * 1024) }
                }
                if (written != f.size) { doc.delete(); throw IllegalStateException("size") }   // integrity check
                manifest[f.rel] = Entry(f.rel, f.size, f.mtime, doc.name ?: name)
                done++; bytes += written; sinceSave++
                if (sinceSave >= 100) { saveManifest(ctx, root, manifest); sinceSave = 0 }
            } catch (_: Exception) { failed++ }
            if (i % 5 == 0) report(i.toFloat() / total, "در حال کپی: ${(i + 1).fa()} از ${files.size.fa()}")
        }
        saveManifest(ctx, root, manifest)
        report(1f, if (cancelled()) "متوقف شد" else "تمام شد")
        return FileJobResult(done, skipped, failed, bytes)
    }

    /** Puts stored files back at their original path (only where nothing exists yet, so new files are never overwritten). */
    fun restore(ctx: Context, tree: Uri, report: Report, cancelled: () -> Boolean): FileJobResult {
        if (!FileScanner.hasAllFiles()) return FileJobResult(0, 0, 0, 0, "برای بازیابی در مسیر اصلی، «دسترسی به همه‌ی فایل‌ها» لازم است.")
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return FileJobResult(0, 0, 0, 0, "پوشه‌ی پشتیبان در دسترس نیست.")
        val manifest = loadManifest(ctx, root).values.toList()
        if (manifest.isEmpty()) return FileJobResult(0, 0, 0, 0, "در این پوشه پشتیبان فایلی پیدا نشد.")
        val stored = root.listFiles().associateBy { it.name }
        val roots = FileScanner.roots(ctx).toMap()
        var done = 0; var skipped = 0; var failed = 0; var bytes = 0L
        manifest.forEachIndexed { i, e ->
            if (cancelled()) return@forEachIndexed
            try {
                val dir = roots[e.rel.substringBefore('/')]
                val src = stored[e.stored]
                if (dir == null || src == null) { failed++; return@forEachIndexed }
                val dest = File(dir, e.rel.substringAfter('/'))
                if (dest.exists()) { skipped++; return@forEachIndexed }
                dest.parentFile?.mkdirs()
                ctx.contentResolver.openInputStream(src.uri)!!.use { s -> dest.outputStream().use { o -> bytes += s.copyTo(o, 256 * 1024) } }
                dest.setLastModified(e.mtime)
                done++
            } catch (_: Exception) { failed++ }
            if (i % 5 == 0) report(i.toFloat() / manifest.size, "در حال بازیابی: ${(i + 1).fa()} از ${manifest.size.fa()}")
        }
        report(1f, if (cancelled()) "متوقف شد" else "تمام شد")
        return FileJobResult(done, skipped, failed, bytes)
    }

    /** Writes (or replaces) a small text/JSON file in the backup folder. */
    fun writeText(ctx: Context, tree: Uri, name: String, mime: String, text: String): Boolean = try {
        val root = DocumentFile.fromTreeUri(ctx, tree)!!
        val doc = root.findFile(name) ?: root.createFile(mime, name)!!
        ctx.contentResolver.openOutputStream(doc.uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        true
    } catch (_: Exception) { false }
}
