package com.example.phonebackuppro

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

/** The tabs of the file picker (like SHAREit: Videos / Apps / Photos / Music / Files). */
enum class PCat(val title: String) {
    PHOTOS("تصاویر"), VIDEOS("ویدیوها"), MUSIC("موسیقی و صدا"), DOCS("اسناد"), APPS("برنامه‌ها"), FILES("فایل‌ها")
}

/** One selectable thing: a file on the phone or an installed app. */
data class PickItem(
    val id: String,
    val name: String,
    val size: Long,
    val date: Long,
    val cat: PCat,
    val folder: String,
    val path: String,
    val file: File?,
    val uri: Uri?,
    val artist: String = "",
    val album: String = "",
    val pkg: String = "",
    val hidden: Boolean = false
) {
    fun open(ctx: Context): InputStream? =
        if (file != null) runCatching { FileInputStream(file) }.getOrNull()
        else uri?.let { runCatching { ctx.contentResolver.openInputStream(it) }.getOrNull() }

    val ext: String get() = name.substringAfterLast('.', "").lowercase()
}

/** What the deep search found on screen: the last few files, newest first. */
data class FoundLine(val dir: String, val name: String)

/** Live state of an animated deep search (ring progress + the files found so far). */
class DeepState {
    var running by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var count by mutableIntStateOf(0)
    var lines by mutableStateOf<List<FoundLine>>(emptyList())
    var done by mutableStateOf(false)
    var limited by mutableStateOf(false)      // true = no all-files access, only the gallery database was searched
    @Volatile var cancel = false

    fun reset() { running = true; progress = 0f; count = 0; lines = emptyList(); done = false; cancel = false }
}

object Library {
    private val DOC_EXT = "pdf doc docx xls xlsx ppt pptx txt rtf csv odt ods odp epub md".split(" ").toSet()
    private val ZIP_EXT = "zip rar 7z tar gz tgz bz2 xz".split(" ").toSet()

    fun catOf(kind: FileKind, name: String): PCat = when (kind) {
        FileKind.PHOTO -> PCat.PHOTOS
        FileKind.VIDEO -> PCat.VIDEOS
        FileKind.AUDIO -> PCat.MUSIC
        FileKind.DOC -> PCat.DOCS
        FileKind.APK -> PCat.FILES
        else -> PCat.FILES
    }

    fun isDoc(it: PickItem) = it.ext in DOC_EXT
    fun isZip(it: PickItem) = it.ext in ZIP_EXT
    fun isApk(it: PickItem) = it.ext in setOf("apk", "xapk", "apks", "apkm")

    fun folderOf(path: String): String {
        val p = path.trimEnd('/')
        val dir = p.substringBeforeLast('/', "")
        return dir.substringAfterLast('/', dir).ifEmpty { "/" }
    }

    fun fromFile(f: File, kind: FileKind, label: String, rel: String, hidden: Boolean): PickItem =
        PickItem(
            id = f.absolutePath, name = f.name, size = f.length(), date = f.lastModified(), cat = catOf(kind, f.name),
            folder = folderOf(f.absolutePath), path = f.absolutePath, file = f, uri = null, hidden = hidden
        )

    // ------------------------------------------------------------------------------ gallery database

    private fun query(
        ctx: Context, base: Uri, cat: PCat, audio: Boolean, out: MutableList<PickItem>, seen: MutableSet<String>
    ) {
        val proj = buildList {
            add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.SIZE); add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.DATA)
            if (audio) { add(MediaStore.Audio.Media.ARTIST); add(MediaStore.Audio.Media.ALBUM) }
        }.toTypedArray()
        try {
            ctx.contentResolver.query(base, proj, null, null, MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { c ->
                while (c.moveToNext()) {
                    val size = c.getLong(2)
                    if (size <= 0L) continue
                    val data = c.getString(4) ?: continue
                    if (!seen.add(data)) continue
                    val name = c.getString(1) ?: data.substringAfterLast('/')
                    val artist = if (audio) (c.getString(5) ?: "") else ""
                    val album = if (audio) (c.getString(6) ?: "") else ""
                    val f = File(data)
                    out.add(
                        PickItem(
                            id = data, name = name, size = size, date = c.getLong(3) * 1000L, cat = cat,
                            folder = folderOf(data), path = data, file = if (f.canRead()) f else null,
                            uri = ContentUris.withAppendedId(base, c.getLong(0)),
                            artist = if (artist == "<unknown>") "" else artist,
                            album = if (album == "<unknown>") "" else album,
                            hidden = data.split('/').any { it.startsWith(".") && it.length > 1 }
                        )
                    )
                }
            }
        } catch (_: SecurityException) { /* media permission not granted yet */ }
    }

    fun mediaOf(ctx: Context, cat: PCat): List<PickItem> {
        val out = ArrayList<PickItem>()
        val seen = HashSet<String>()
        when (cat) {
            PCat.PHOTOS -> query(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cat, false, out, seen)
            PCat.VIDEOS -> query(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cat, false, out, seen)
            PCat.MUSIC -> query(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cat, true, out, seen)
            else -> Unit
        }
        return out
    }

    // ------------------------------------------------------------------------------------------- apps

    fun installedApps(ctx: Context): List<PickItem> {
        val pm = ctx.packageManager
        val out = ArrayList<PickItem>()
        val apps = try { pm.getInstalledApplications(0) } catch (_: Exception) { emptyList() }
        for (a in apps) {
            if (a.packageName == ctx.packageName) continue
            val user = (a.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || (a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (!user) continue
            val f = File(a.sourceDir ?: continue)
            if (!f.exists()) continue
            val label = runCatching { pm.getApplicationLabel(a).toString() }.getOrDefault(a.packageName)
            val inst = runCatching { pm.getPackageInfo(a.packageName, 0).lastUpdateTime }.getOrDefault(0L)
            out.add(
                PickItem(
                    id = "app:" + a.packageName, name = "$label.apk", size = f.length(), date = inst, cat = PCat.APPS,
                    folder = "برنامه‌های نصب‌شده", path = f.absolutePath, file = f, uri = null, pkg = a.packageName
                )
            )
        }
        return out.sortedBy { it.name.lowercase() }
    }

    // ---------------------------------------------------------------------------------- deep search

    private val SKIP = setOf("Android/data", "Android/obb")

    /**
     * Walks every folder of the internal storage and of every SD card / USB volume (hidden folders and messenger folders
     * such as Telegram / Eitaa included) and reports each file ONCE (the path is the identity, so a file reached twice is
     * written once). Needs "all files access"; without it only the gallery database is read.
     * [accept] decides if a file is wanted and returns the item to keep (or null).
     */
    fun walk(ctx: Context, st: DeepState, accept: (File, FileKind?) -> PickItem?): List<PickItem> {
        st.reset()
        val out = ArrayList<PickItem>()
        val seen = HashSet<String>()
        var lastUi = 0L
        val recent = ArrayList<FoundLine>()

        fun push(item: PickItem) {
            out.add(item)
            st.count = out.size
            recent.add(0, FoundLine(item.path.substringBeforeLast('/'), item.name))
            while (recent.size > 5) recent.removeAt(recent.size - 1)
            val now = System.currentTimeMillis()
            if (now - lastUi > 90) { st.lines = recent.toList(); lastUi = now }
        }

        if (FileScanner.hasAllFiles()) {
            var visited = 0
            var pendingMax = 1
            var shown = 0f
            for ((_, root) in FileScanner.roots(ctx)) {
                val stack = ArrayDeque<File>()
                stack.add(root)
                while (stack.isNotEmpty() && !st.cancel) {
                    val dir = stack.removeLast()
                    val rel = dir.relativeTo(root).path
                    if (rel in SKIP) continue
                    val list = dir.listFiles() ?: continue
                    visited++
                    for (f in list) {
                        if (f.isDirectory) { stack.add(f); continue }
                        val size = f.length()
                        if (size <= 0L) continue
                        val path = f.absolutePath
                        if (path in seen) continue
                        val kind = FileScanner.kindOf(f.name) ?: (if (f.name.contains('.')) null else FileScanner.sniff(f))
                        val item = accept(f, kind) ?: continue
                        seen.add(path)
                        push(item)
                    }
                    pendingMax = maxOf(pendingMax, stack.size)
                    val p = visited.toFloat() / (visited + stack.size + 1)
                    if (p > shown) shown = p
                    st.progress = shown * 0.96f
                }
            }
        } else st.limited = true
        st.lines = recent.toList()
        if (!st.cancel) st.progress = 1f
        st.running = false
        st.done = true
        return out
    }

    // ------------------------------------------------------------------------------------- duplicates

    private fun sha(ctx: Context, it: PickItem): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val stream = it.open(ctx) ?: return null
            stream.use { s ->
                val buf = ByteArray(128 * 1024)
                while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            md.digest().joinToString("") { b -> "%02x".format(b) }
        } catch (_: Exception) { null }
    }

    /**
     * Ids of the extra copies of identical files (same size AND same SHA-256): the oldest copy of each group is kept
     * visible, the others are hidden by "show one copy of duplicate files".
     */
    fun duplicateExtras(ctx: Context, items: List<PickItem>, report: (Float) -> Unit, cancelled: () -> Boolean): Set<String> {
        val groups = items.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }
        val hide = HashSet<String>()
        groups.forEachIndexed { i, g ->
            if (cancelled()) return hide
            g.groupBy { sha(ctx, it) }.filter { it.key != null && it.value.size > 1 }.values.forEach { same ->
                same.sortedBy { it.date }.drop(1).forEach { hide.add(it.id) }
            }
            if (i % 10 == 0) report(i.toFloat() / groups.size)
        }
        report(1f)
        return hide
    }
}

/** State of the picker: loaded lists, what is selected, deep search, hidden duplicates. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val lists = HashMap<PCat, List<PickItem>>()
    var version by mutableIntStateOf(0); private set          // bumps when any list changed
    var deepAll by mutableStateOf<List<PickItem>>(emptyList()); private set
    var deepDone by mutableStateOf(false); private set
    val deep = DeepState()
    var showDeep by mutableStateOf(false)

    var selected by mutableStateOf<List<PickItem>>(emptyList()); private set
    var selectedIds by mutableStateOf<Set<String>>(emptySet()); private set

    /** "Show one copy of duplicate files" */
    var uniqueOnly by mutableStateOf(false); private set
    private var hidden = HashSet<String>()
    var dupBusy by mutableStateOf(false); private set
    var dupProgress by mutableFloatStateOf(0f); private set
    private var dupFor = -1

    fun itemsOf(cat: PCat): List<PickItem> {
        version.hashCode()
        val base = lists[cat].orEmpty()
        return if (uniqueOnly && hidden.isNotEmpty()) base.filter { it.id !in hidden } else base
    }

    fun load(cat: PCat) {
        if (lists.containsKey(cat)) return
        lists[cat] = emptyList()
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val l = withContext(Dispatchers.IO) {
                when (cat) {
                    PCat.APPS -> Library.installedApps(ctx)
                    PCat.PHOTOS, PCat.VIDEOS, PCat.MUSIC -> Library.mediaOf(ctx, cat)
                    else -> emptyList()
                }
            }
            lists[cat] = mergeDeep(cat, l)
            version++
        }
    }

    fun reload(cat: PCat) { lists.remove(cat); load(cat) }
    fun reloadMedia() { PCat.values().forEach { lists.remove(it) }; version++ }

    private fun mergeDeep(cat: PCat, base: List<PickItem>): List<PickItem> {
        if (!deepDone) return base
        val have = base.map { it.id }.toHashSet()
        val extra = deepAll.filter { it.cat == cat && it.id !in have }
        return (base + extra).sortedByDescending { it.date }
    }

    /** Runs the animated deep search over the whole phone; the result feeds every tab. */
    fun runDeepSearch() {
        if (deep.running) return
        showDeep = true
        deep.reset()
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val found = withContext(Dispatchers.IO) {
                Library.walk(ctx, deep) { f, kind ->
                    val k = kind ?: FileKind.OTHER
                    val item = Library.fromFile(f, k, "", "", f.absolutePath.split('/').any { it.startsWith(".") && it.length > 1 })
                    // the installer files of the "apps" tab live in FILES; keep the rest by their kind
                    if (Library.isApk(item)) item.copy(cat = PCat.APPS) else item
                }
            }
            deepAll = found
            deepDone = true
            // refresh every tab with what the walk found in addition to the gallery database
            PCat.values().forEach { c ->
                val keep = lists[c].orEmpty()
                val have = keep.map { it.id }.toHashSet()
                val extra = found.filter { it.cat == c && it.id !in have }
                lists[c] = (keep + extra).sortedByDescending { it.date }
            }
            hidden = HashSet(); dupFor = -1
            if (uniqueOnly) computeHidden()
            version++
        }
    }

    // ---- duplicates ----------------------------------------------------------------------------

    fun changeUniqueOnly(on: Boolean) {
        uniqueOnly = on
        if (on) computeHidden()
    }

    private fun computeHidden() {
        if (dupBusy) return
        val all = PCat.values().flatMap { lists[it].orEmpty() }.distinctBy { it.id }
        if (dupFor == all.size) return
        dupBusy = true; dupProgress = 0f
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val h = withContext(Dispatchers.IO) { Library.duplicateExtras(ctx, all, { dupProgress = it }) { !uniqueOnly } }
            hidden = HashSet(h); dupFor = all.size
            dupBusy = false
            version++
        }
    }

    // ---- selection -----------------------------------------------------------------------------

    fun isSelected(id: String) = id in selectedIds

    fun toggle(it: PickItem) {
        if (it.id in selectedIds) removeIds(setOf(it.id)) else addAll(listOf(it))
    }

    fun addAll(items: List<PickItem>) {
        val add = items.filter { it.id !in selectedIds }
        if (add.isEmpty()) return
        selected = selected + add
        selectedIds = selectedIds + add.map { it.id }
    }

    fun removeIds(ids: Set<String>) {
        selected = selected.filter { it.id !in ids }
        selectedIds = selectedIds - ids
    }

    fun setGroup(items: List<PickItem>, on: Boolean) { if (on) addAll(items) else removeIds(items.map { it.id }.toSet()) }
    fun clearSelection() { selected = emptyList(); selectedIds = emptySet() }
    val selectedBytes: Long get() = selected.sumOf { it.size }
}
