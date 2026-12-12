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
    private class Entry(val rel: String, val size: Long, val mtime: Long, val stored: String, val hash: String? = null)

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
                out[o.getString("r")] = Entry(o.getString("r"), o.getLong("s"), o.getLong("m"), o.getString("n"), o.optString("h", "").ifEmpty { null })
            }
        } catch (_: Exception) { /* a damaged manifest only means "start again": nothing is lost */ }
        return out
    }

    private fun saveManifest(ctx: Context, root: DocumentFile, m: Map<String, Entry>) {
        val doc = root.findFile(MANIFEST) ?: root.createFile("application/json", MANIFEST) ?: return
        ctx.contentResolver.openOutputStream(doc.uri, "wt")?.use { os ->
            val w = JsonWriter(OutputStreamWriter(os, Charsets.UTF_8))
            w.beginObject()
            w.name("format").value("PhoneBackupFiles"); w.name("version").value(2L)
            w.name("device").value(Build.MODEL ?: ""); w.name("createdAt").value(System.currentTimeMillis())
            w.name("entries").beginArray()
            for (e in m.values) {
                w.beginObject()
                w.name("r").value(e.rel); w.name("s").value(e.size); w.name("m").value(e.mtime); w.name("n").value(e.stored)
                if (e.hash != null) w.name("h").value(e.hash)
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
                val md = MessageDigest.getInstance("SHA-256")
                var written = 0L
                input.use { src ->
                    ctx.contentResolver.openOutputStream(doc.uri)!!.use { dst ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = src.read(buf)
                            if (n < 0) break
                            dst.write(buf, 0, n); md.update(buf, 0, n); written += n
                        }
                    }
                }
                if (written != f.size) { doc.delete(); throw IllegalStateException("size") }   // integrity check
                val hash = md.digest().joinToString("") { "%02x".format(it) }                   // SHA-256 kept in the manifest
                manifest[f.rel] = Entry(f.rel, f.size, f.mtime, doc.name ?: name, hash)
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
                // a damaged / tampered manifest must never write outside the original folders (no "../")
                val dest = safeChild(dir, e.rel.substringAfter('/')) ?: run { failed++; return@forEachIndexed }
                if (dest.exists()) { skipped++; return@forEachIndexed }
                dest.parentFile?.mkdirs()
                val md = MessageDigest.getInstance("SHA-256")
                var n0 = 0L
                ctx.contentResolver.openInputStream(src.uri)!!.use { s ->
                    dest.outputStream().use { o ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n); md.update(buf, 0, n); n0 += n
                        }
                    }
                }
                val got = md.digest().joinToString("") { "%02x".format(it) }
                if (n0 != e.size || (e.hash != null && e.hash != got)) { dest.delete(); failed++; return@forEachIndexed }   // damaged copy
                bytes += n0
                dest.setLastModified(e.mtime)
                done++
            } catch (_: Exception) { failed++ }
            if (i % 5 == 0) report(i.toFloat() / manifest.size, "در حال بازیابی: ${(i + 1).fa()} از ${manifest.size.fa()}")
        }
        report(1f, if (cancelled()) "متوقف شد" else "تمام شد")
        return FileJobResult(done, skipped, failed, bytes)
    }

    /** [rel] below [dir], or null when it would escape [dir] (path traversal through "..", symlinks...). */
    private fun safeChild(dir: File, rel: String): File? {
        val f = File(dir, rel)
        val base = dir.canonicalFile.path
        val c = f.canonicalFile.path
        return if (c.startsWith(base + File.separator)) f else null
    }

    class VerifyResult(val ok: Int, val damaged: List<String>, val missing: List<String>, val hashAdded: Int)

    /**
     * Real health check: every stored file is read again and its SHA-256 compared with the one saved at copy time.
     * Files from older backups have no hash yet; for those the current stored copy is measured and kept as the
     * reference from now on (their size is still compared).
     */
    fun verify(ctx: Context, tree: Uri, report: Report, cancelled: () -> Boolean): VerifyResult {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return VerifyResult(0, emptyList(), emptyList(), 0)
        val manifest = loadManifest(ctx, root)
        val stored = root.listFiles().associateBy { it.name }
        val bad = ArrayList<String>(); val gone = ArrayList<String>()
        var ok = 0; var added = 0
        val list = manifest.values.toList()
        list.forEachIndexed { i, e ->
            if (cancelled()) return@forEachIndexed
            val doc = stored[e.stored]
            if (doc == null) { gone.add(e.rel); return@forEachIndexed }
            try {
                val md = MessageDigest.getInstance("SHA-256")
                var n0 = 0L
                ctx.contentResolver.openInputStream(doc.uri)!!.use { s ->
                    val buf = ByteArray(256 * 1024)
                    while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n); n0 += n }
                }
                val h = md.digest().joinToString("") { "%02x".format(it) }
                when {
                    n0 != e.size -> bad.add(e.rel)
                    e.hash == null -> { manifest[e.rel] = Entry(e.rel, e.size, e.mtime, e.stored, h); added++; ok++ }
                    e.hash == h -> ok++
                    else -> bad.add(e.rel)
                }
            } catch (_: Exception) { bad.add(e.rel) }
            if (i % 5 == 0) report(i.toFloat() / list.size.coerceAtLeast(1), "بررسی سلامت: ${(i + 1).fa()} از ${list.size.fa()}")
        }
        if (added > 0) saveManifest(ctx, root, manifest)
        report(1f, if (cancelled()) "متوقف شد" else "تمام شد")
        return VerifyResult(ok, bad, gone, added)
    }

    /** What a restore would do, computed without touching anything: shown to the user before they confirm. */
    class Preview(val files: Int, val bytes: Long, val willSkip: Int, val unavailable: Int, val folders: List<Triple<String, Int, Long>>)

    fun preview(ctx: Context, tree: Uri): Preview? {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return null
        val manifest = loadManifest(ctx, root).values.toList()
        val stored = root.listFiles().mapNotNull { it.name }.toHashSet()
        val roots = FileScanner.roots(ctx).toMap()
        var files = 0; var bytes = 0L; var skip = 0; var gone = 0
        val folders = LinkedHashMap<String, LongArray>()      // folder -> [count, bytes]
        for (e in manifest) {
            val dir = roots[e.rel.substringBefore('/')]
            val dest = if (dir == null || e.stored !in stored) null else safeChild(dir, e.rel.substringAfter('/'))
            if (dest == null) { gone++; continue }
            if (dest.exists()) { skip++; continue }
            files++; bytes += e.size
            val folder = e.rel.split('/').take(2).joinToString("/")
            val a = folders.getOrPut(folder) { LongArray(2) }
            a[0]++; a[1] += e.size
        }
        val top = folders.entries.sortedByDescending { it.value[1] }.take(8).map { Triple(it.key, it.value[0].toInt(), it.value[1]) }
        return Preview(files, bytes, skip, gone, top)
    }

    private fun writeBytes(ctx: Context, tree: Uri, name: String, mime: String, data: ByteArray): Boolean = try {
        val root = DocumentFile.fromTreeUri(ctx, tree)!!
        val doc = root.findFile(name) ?: root.createFile(mime, name)!!
        ctx.contentResolver.openOutputStream(doc.uri, "wt")!!.use { it.write(data) }
        true
    } catch (_: Exception) { false }

    /** Writes (or replaces) a small text/JSON file in the backup folder. */
    fun writeText(ctx: Context, tree: Uri, name: String, mime: String, text: String): Boolean =
        writeBytes(ctx, tree, name, mime, text.toByteArray(Charsets.UTF_8))

    /**
     * Like [writeText] for personal data (calendar, accounts, MMS...): encrypted with the backup password when one is set.
     * When a password is set but cannot be read any more, nothing is written (never silently in plain text).
     */
    fun writeSecret(ctx: Context, tree: Uri, name: String, text: String): Boolean {
        val raw = text.toByteArray(Charsets.UTF_8)
        if (!BackupSecrets.has(ctx)) return writeBytes(ctx, tree, name, "application/json", raw)
        val pw = BackupSecrets.get(ctx) ?: return false
        return writeBytes(ctx, tree, name, "application/octet-stream", BackupCrypto.encrypt(raw, pw))
    }

    /** Reads a text file written by [writeSecret] (plain or encrypted). */
    fun readSecret(ctx: Context, uri: Uri): String {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        if (!BackupCrypto.isEncrypted(bytes)) return String(bytes, Charsets.UTF_8)
        val pw = BackupSecrets.get(ctx) ?: throw WrongPasswordException()
        return String(BackupCrypto.decrypt(bytes, pw), Charsets.UTF_8)
    }

    /** Same as [writeText] but with a raw byte array and its own bytes: used for the encrypted automatic backup. */
    fun writeRaw(ctx: Context, tree: Uri, name: String, mime: String, data: ByteArray): Boolean = writeBytes(ctx, tree, name, mime, data)
}
