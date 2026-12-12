package com.example.phonebackuppro

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class PTab(val title: String, val cat: PCat?, val sec: Section?, val icon: ImageVector) {
    PHOTOS("تصاویر", PCat.PHOTOS, null, Icons.Rounded.Image),
    VIDEOS("ویدیوها", PCat.VIDEOS, null, Icons.Rounded.Videocam),
    MUSIC("موسیقی و صدا", PCat.MUSIC, null, Icons.Rounded.MusicNote),
    DOCS("اسناد", PCat.DOCS, null, Icons.Rounded.Description),
    APPS("برنامه‌ها", PCat.APPS, null, Icons.Rounded.Android),
    FILES("فایل‌ها", PCat.FILES, null, Icons.Rounded.InsertDriveFile),
    CONTACTS("مخاطبین", null, Section.CONTACTS, Icons.Rounded.Contacts),
    CALLS("تماس‌ها", null, Section.CALLS, Icons.Rounded.Call),
    SMS("پیامک‌ها", null, Section.SMS, Icons.Rounded.Sms)
}

private fun subTabs(t: PTab): List<String> = when (t) {
    PTab.PHOTOS, PTab.VIDEOS -> listOf("اخیر", "پوشه‌ها")
    PTab.MUSIC -> listOf("آهنگ‌ها", "هنرمندان", "آلبوم‌ها", "پوشه‌ها")
    PTab.DOCS -> listOf("اخیر", "پوشه‌ها")
    PTab.APPS -> listOf("نصب‌شده", "نصب‌نشده (APK)")
    PTab.FILES -> listOf("فشرده", "بزرگ‌تر از ۵۰ مگابایت", "همه‌ی پوشه‌ها")
    else -> emptyList()
}

// ------------------------------------------------------------------------------------------ thumbnails

private object ThumbCache {
    val cache = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 8).coerceAtMost(96L * 1024 * 1024)).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(ctx: Context, it: PickItem, px: Int): Bitmap? {
        val key = it.id + "@" + px
        cache.get(key)?.let { b -> return b }
        val sz = Size(px, px)
        val bmp: Bitmap? = try {
            when (it.cat) {
                PCat.PHOTOS ->
                    if (it.uri != null) ctx.contentResolver.loadThumbnail(it.uri, sz, null)
                    else if (it.file != null) ThumbnailUtils.createImageThumbnail(it.file, sz, null) else null
                PCat.VIDEOS ->
                    if (it.uri != null) ctx.contentResolver.loadThumbnail(it.uri, sz, null)
                    else if (it.file != null) ThumbnailUtils.createVideoThumbnail(it.file, sz, null) else null
                PCat.MUSIC -> if (it.uri != null) ctx.contentResolver.loadThumbnail(it.uri, sz, null) else null
                PCat.APPS -> if (it.pkg.isNotEmpty()) ctx.packageManager.getApplicationIcon(it.pkg).toBitmap(px, px) else null
                else -> null
            }
        } catch (_: Throwable) { null }
        if (bmp != null) cache.put(key, bmp)
        return bmp
    }
}

private fun iconFor(it: PickItem): ImageVector = when (it.cat) {
    PCat.PHOTOS -> Icons.Rounded.Image
    PCat.VIDEOS -> Icons.Rounded.Videocam
    PCat.MUSIC -> Icons.Rounded.MusicNote
    PCat.DOCS -> Icons.Rounded.Description
    PCat.APPS -> Icons.Rounded.Android
    PCat.FILES -> Icons.Rounded.InsertDriveFile
}

@Composable
fun Thumb(item: PickItem, modifier: Modifier = Modifier, px: Int = 256) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) { ThumbCache.load(ctx, item, px)?.asImageBitmap() }
    }
    val p = pal
    val b = bmp
    Box(modifier.background(p.cardHigh), contentAlignment = Alignment.Center) {
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(iconFor(item), null, tint = p.textDim, modifier = Modifier.size(26.dp))
    }
}

// -------------------------------------------------------------------------------------------- row model

private sealed interface RM
private class RGroup(val key: String, val title: String, val items: List<PickItem>, val collapsible: Boolean, val open: Boolean) : RM
private class RThumbs(val items: List<PickItem>) : RM
private class RLine(val item: PickItem) : RM
private class RApps(val items: List<PickItem>) : RM

private fun build(tab: PTab, sub: Int, all: List<PickItem>, expanded: Map<String, Boolean>): List<RM> {
    val media = tab == PTab.PHOTOS || tab == PTab.VIDEOS
    fun body(l: List<PickItem>): List<RM> = if (media) l.chunked(3).map { RThumbs(it) } else l.map { RLine(it) }
    val out = ArrayList<RM>()
    fun folders(list: List<PickItem>) {
        for ((f, l) in list.groupBy { it.folder }.entries.sortedByDescending { it.value.size }) {
            val key = "${tab.name}/f/$f"
            val open = expanded[key] == true
            out.add(RGroup(key, f, l, true, open))
            if (open) out.addAll(body(l.sortedByDescending { it.date }))
        }
    }
    fun byDay(list: List<PickItem>) {
        for ((d, l) in list.sortedByDescending { it.date }.groupBy { formatDate(it.date) }) {
            val key = "${tab.name}/d/$d"
            val open = expanded[key] != false
            out.add(RGroup(key, d, l, true, open))
            if (open) out.addAll(body(l))
        }
    }
    fun byKey(list: List<PickItem>, name: (PickItem) -> String) {
        for ((k, l) in list.groupBy { name(it).ifEmpty { "نامشخص" } }.entries.sortedBy { it.key.lowercase() }) {
            val key = "${tab.name}/k/$sub/$k"
            val open = expanded[key] == true
            out.add(RGroup(key, k, l, true, open))
            if (open) out.addAll(l.map { RLine(it) })
        }
    }
    when (tab) {
        PTab.PHOTOS, PTab.VIDEOS, PTab.DOCS -> if (sub == 0) byDay(all) else folders(all)
        PTab.MUSIC -> when (sub) {
            0 -> for ((c, l) in all.sortedBy { it.name.lowercase() }.groupBy { it.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#" }) {
                out.add(RGroup("m/$c", c, l, false, true)); out.addAll(l.map { RLine(it) })
            }
            1 -> byKey(all) { it.artist }
            2 -> byKey(all) { it.album }
            else -> folders(all)
        }
        PTab.APPS -> if (sub == 0) all.filter { it.id.startsWith("app:") }.chunked(4).forEach { out.add(RApps(it)) }
        else all.filter { !it.id.startsWith("app:") }.sortedByDescending { it.date }.forEach { out.add(RLine(it)) }
        PTab.FILES -> when (sub) {
            0 -> all.filter { Library.isZip(it) }.sortedByDescending { it.date }.forEach { out.add(RLine(it)) }
            1 -> all.filter { it.size > 50L * 1024 * 1024 }.sortedByDescending { it.size }.forEach { out.add(RLine(it)) }
            else -> folders(all)
        }
        else -> Unit
    }
    return out
}

// --------------------------------------------------------------------------------------------- screen

/** What the user chose in the data tabs (contacts / calls / SMS). */
class DataChoice(val sections: Set<Section>, val keys: Set<String>?)

fun dataChoice(vm: MainViewModel): DataChoice {
    val secs = Section.values().filter {
        !vm.selection[it].isNullOrEmpty() && vm.rowsOf(it).isNotEmpty() && (it == Section.CONTACTS || vm.plan.isPaid)
    }.toSet()
    // free users always move ALL contacts; paid users move exactly the rows they ticked
    val keys = if (vm.plan.canSelect) secs.flatMap { vm.selection[it].orEmpty() }.toSet() else null
    return DataChoice(secs, keys)
}

@Composable
fun PickScreen(
    lib: LibraryViewModel,
    vm: MainViewModel,
    advanced: Boolean,
    title: String,
    nextLabel: String,
    mediaGranted: Boolean,
    dataGranted: (Section) -> Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onPaywall: (Boolean) -> Unit,
    onNeedMedia: () -> Unit,
    onNeedData: (Section) -> Unit,
    onAllFiles: () -> Unit
) {
    val p = pal
    val tabs = remember(advanced) {
        if (advanced) PTab.values().toList() else listOf(PTab.CONTACTS, PTab.CALLS, PTab.SMS)
    }
    var tab by remember { mutableStateOf(tabs.first()) }
    val subs = remember { mutableStateMapOf<PTab, Int>() }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    var showSel by remember { mutableStateOf(false) }
    val sub = subs[tab] ?: 0
    val choice = dataChoice(vm)
    val dataCount = choice.sections.sumOf { vm.exportCount(it) }
    val count = lib.selected.size + dataCount
    val bytes = lib.selectedBytes

    // load the list of the tab that is open
    androidx.compose.runtime.LaunchedEffect(tab, mediaGranted, lib.version) { tab.cat?.let { lib.load(it) } }
    androidx.compose.runtime.LaunchedEffect(mediaGranted) { if (mediaGranted) lib.reloadMedia() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(title, onBack)
            // tab strip
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEach { t ->
                    SelectChip(t.title, t == tab) { tab = t }
                }
            }
            Spacer(Modifier.height(8.dp))
            val subList = subTabs(tab)
            if (subList.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    subList.forEachIndexed { i, s -> SelectChip(s, i == sub) { subs[tab] = i } }
                }
                Spacer(Modifier.height(8.dp))
                // deep search + duplicates (below every media tab, like the "search" of SHAREit)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SoftButton(if (lib.deepDone) "جستجوی عمیق دوباره" else "جستجوی عمیق", { lib.runDeepSearch() }, icon = Icons.Rounded.Search, compact = true)
                    Spacer(Modifier.weight(1f))
                    Text("فقط یک نسخه از فایل‌های تکراری", style = Ty.small, color = p.textDim)
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = lib.uniqueOnly, onCheckedChange = { lib.changeUniqueOnly(it) })
                }
                if (lib.dupBusy) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("بررسی فایل‌های تکراری…", style = Ty.small, color = p.textDim)
                        Spacer(Modifier.width(10.dp))
                        ShimmerBar(lib.dupProgress, Modifier.weight(1f))
                    }
                }
            }

            Box(Modifier.weight(1f)) {
                val sec = tab.sec
                if (sec != null) {
                    DataTab(vm, sec, dataGranted(sec), { onNeedData(sec) }, onPaywall)
                } else {
                    val needMedia = !mediaGranted && (tab == PTab.PHOTOS || tab == PTab.VIDEOS || tab == PTab.MUSIC)
                    val items = lib.itemsOf(tab.cat!!)
                    if (needMedia && items.isEmpty()) {
                        NoticeCard(
                            "برای نمایش ${tab.title} باید اجازه‌ی خواندن رسانه‌ها را بدهید. برنامه فقط فهرست و پیش‌نمایش را روی همین گوشی می‌خواند و چیزی را جایی نمی‌فرستد.",
                            "اعطای دسترسی", onNeedMedia
                        )
                    } else {
                        val rows = remember(tab, sub, lib.version, lib.uniqueOnly, expanded.toMap()) { build(tab, sub, items, expanded) }
                        if (rows.isEmpty()) {
                            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text("چیزی پیدا نشد.", style = Ty.bodyM, color = p.text)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "اگر انتظار داشتید فایل‌هایی (مثلاً از تلگرام یا ایتا) اینجا باشد، «جستجوی عمیق» را بزنید.",
                                    style = Ty.small, color = p.textDim, textAlign = TextAlign.Center
                                )
                            }
                        } else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(rows) { r ->
                                when (r) {
                                    is RGroup -> GroupHeader(r, lib) { expanded[r.key] = !r.open }
                                    is RThumbs -> ThumbRow(r.items, lib)
                                    is RLine -> LineRow(r.item, lib)
                                    is RApps -> AppsRow(r.items, lib)
                                }
                            }
                            item { Spacer(Modifier.height(12.dp)) }
                        }
                    }
                }
            }

            // bottom bar: selected count (opens the list) + next
            Row(
                Modifier.fillMaxWidth().background(p.card).border(1.dp, p.stroke).padding(horizontal = 16.dp, vertical = 10.dp).padding(bottom = navBottom()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = count > 0) { showSel = true }.padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${count.fa()} مورد انتخاب شد", style = Ty.bodyM, color = p.text)
                        if (bytes > 0) Text(formatSize(bytes), style = Ty.small, color = p.textDim)
                    }
                    if (count > 0) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.KeyboardArrowUp, null, tint = p.g1) }
                }
                GradientButton(nextLabel, onNext, enabled = count > 0, compact = true)
            }
        }

        // the sliding list of everything that is selected
        AnimatedVisibility(visible = showSel, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showSel = false }
            )
        }
        AnimatedVisibility(
            visible = showSel,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            SelectedSheet(lib, vm, choice, count, onClose = { showSel = false })
        }
    }

    if (lib.showDeep) {
        DeepSearchOverlay(
            lib.deep, "جستجوی عمیق در گوشی",
            "همه‌ی پوشه‌ها، پوشه‌های مخفی و پیام‌رسان‌ها (تلگرام، ایتا، واتساپ…) بررسی می‌شود",
            onCancel = { lib.deep.cancel = true },
            onClose = { lib.showDeep = false },
            onAllFiles = onAllFiles
        )
    }
}

@Composable
private fun NoticeCard(text: String, button: String, onClick: () -> Unit) {
    val p = pal
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text, style = Ty.body, color = p.text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                GradientButton(button, onClick, Modifier.fillMaxWidth())
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ data tabs

@Composable
private fun DataTab(vm: MainViewModel, sec: Section, granted: Boolean, onNeed: () -> Unit, onPaywall: (Boolean) -> Unit) {
    val p = pal
    val name = sec.title
    if (!granted) {
        NoticeCard(
            "برای نمایش و انتقال $name باید اجازه‌ی خواندن آن را بدهید. اطلاعات فقط روی همین گوشی خوانده می‌شود و فقط وقتی شما «ارسال» را بزنید، رمزنگاری‌شده به گوشی مقصد می‌رود.",
            "اعطای دسترسی", onNeed
        )
        return
    }
    if (sec != Section.CONTACTS && !vm.plan.isPaid) {
        NoticeCard("انتقال $name ویژه‌ی پلن ساده یا پیشرفته است. در نسخه‌ی رایگان فقط مخاطبین قابل انتقال است.", "مشاهده‌ی پلن‌ها") { onPaywall(false) }
        return
    }
    val rows = vm.rowsOf(sec)
    if (vm.loading && rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("در حال خواندن…", style = Ty.body, color = p.textDim) }
        return
    }
    val keys = vm.selection[sec].orEmpty()
    val allOn = rows.isNotEmpty() && rows.all { it.key in keys }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            AppCard(Modifier.fillMaxWidth(), onClick = { vm.setSelection(sec, if (allOn) emptySet() else rows.map { it.key }.toSet()) }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("همه‌ی $name (${rows.size.fa()})", style = Ty.bodyM, color = p.text)
                        if (!vm.plan.canSelect) Text("در پلن رایگان همه‌ی مخاطبین با هم منتقل می‌شوند؛ انتخاب تکی با پلن ساده/پیشرفته.", style = Ty.small, color = p.textDim)
                    }
                    FancyCheck(allOn, { vm.setSelection(sec, if (allOn) emptySet() else rows.map { it.key }.toSet()) })
                }
            }
        }
        if (vm.plan.canSelect) items(rows) { r ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { vm.toggle(sec, r.key) }.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(r.title, 40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.title, style = Ty.bodyM, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(r.subtitle, style = Ty.small, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FancyCheck(r.key in keys, { vm.toggle(sec, r.key) })
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

// -------------------------------------------------------------------------------------------- rows

@Composable
private fun GroupHeader(g: RGroup, lib: LibraryViewModel, onToggleOpen: () -> Unit) {
    val p = pal
    val all = g.items.isNotEmpty() && g.items.all { lib.isSelected(it.id) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card).border(1.dp, p.stroke, RoundedCornerShape(14.dp))
            .clickable(enabled = g.collapsible) { onToggleOpen() }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (g.collapsible) {
            Icon(Icons.Rounded.ExpandMore, null, tint = p.textDim, modifier = Modifier.size(22.dp).rotate(if (g.open) 0f else -90f))
            Spacer(Modifier.width(6.dp))
        }
        Text("${g.title} (${g.items.size.fa()})", style = Ty.bodyM, color = p.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        FancyCheck(all, { lib.setGroup(g.items, !all) })
    }
}

@Composable
private fun ThumbRow(items: List<PickItem>, lib: LibraryViewModel) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { it ->
            val on = lib.isSelected(it.id)
            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable { lib.toggle(it) }) {
                Thumb(it, Modifier.fillMaxSize())
                if (on) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
                Box(Modifier.align(Alignment.TopEnd).padding(3.dp)) { FancyCheck(on, { lib.toggle(it) }) }
            }
        }
        repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun AppsRow(items: List<PickItem>, lib: LibraryViewModel) {
    val p = pal
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { it ->
            val on = lib.isSelected(it.id)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { lib.toggle(it) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    Thumb(it, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)), px = 128)
                    Box(Modifier.align(Alignment.TopEnd)) { FancyCheck(on, { lib.toggle(it) }) }
                }
                Text(it.name.removeSuffix(".apk"), style = Ty.small, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatSize(it.size), style = Ty.small, color = p.textDim, maxLines = 1)
            }
        }
        repeat(4 - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun LineRow(it: PickItem, lib: LibraryViewModel) {
    val p = pal
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card).clickable { lib.toggle(it) }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumb(it, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)), px = 128)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(it.name, style = Ty.bodyM, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                if (it.artist.isNotEmpty()) append(it.artist).append(" • ")
                append(formatSize(it.size)).append(" • ").append(it.folder)
            }
            Text(sub, style = Ty.small, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FancyCheck(lib.isSelected(it.id), { lib.toggle(it) })
    }
}

// ------------------------------------------------------------------------------- selected-items sheet

@Composable
private fun SelectedSheet(lib: LibraryViewModel, vm: MainViewModel, choice: DataChoice, count: Int, onClose: () -> Unit) {
    val p = pal
    Column(
        Modifier.fillMaxWidth().height(440.dp)
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(p.card)
            .border(1.dp, p.stroke, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .padding(top = 14.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${count.fa()} مورد انتخاب‌شده", style = Ty.h2, color = p.text, modifier = Modifier.weight(1f))
            SoftButton("لغو انتخاب همه", {
                lib.clearSelection()
                Section.values().forEach { vm.setSelection(it, emptySet()) }
                onClose()
            }, compact = true)
            Spacer(Modifier.width(8.dp))
            RoundIconButton(Icons.Rounded.Close, onClose, 36.dp)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(choice.sections.toList()) { s ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.cardHigh).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${s.title} (${vm.exportCount(s).fa()})", style = Ty.bodyM, color = p.text, modifier = Modifier.weight(1f))
                    if (vm.plan.canSelect || s != Section.CONTACTS) {
                        RemoveButton { vm.setSelection(s, emptySet()) }
                    } else RemoveButton { vm.setSelection(s, emptySet()) }
                }
            }
            items(lib.selected) { it ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumb(it, Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)), px = 96)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(it.name, style = Ty.bodyM, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(it.path.substringBeforeLast('/', it.folder), style = Ty.small, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RemoveButton { lib.removeIds(setOf(it.id)) }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    Box(Modifier.size(36.dp).clip(CircleShape).clickable { onClick() }, contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.RemoveCircleOutline, null, tint = pal.danger, modifier = Modifier.size(24.dp))
    }
}
