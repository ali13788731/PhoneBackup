package com.example.phonebackuppro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** "ساده | پیشرفته" switch at the top of the home tab. */
@Composable
fun ModeSwitch(advanced: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        SelectChip("ساده", !advanced) { onChange(false) }
        SelectChip("پیشرفته", advanced) { onChange(true) }
        Spacer(Modifier.weight(1f))
        if (advanced) Text("همه‌ی امکانات", style = Ty.small, color = pal.textDim)
    }
}

/**
 * Advanced home: every feature of the catalog, grouped. Paid features are shown dimmed while the plan is free,
 * and tapping one opens the purchase dialog instead of the feature.
 */
@Composable
fun AdvancedHome(isPaid: Boolean, isPro: Boolean, onPaywall: (Boolean) -> Unit, onFeature: (Feature) -> Unit) {
    val p = pal
    var info by remember { mutableStateOf<Feature?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                "هر چیزی که اندروید اجازه‌ی پشتیبان‌گیری از آن را می‌دهد اینجاست. موارد کم‌رنگ با بسته‌ی پایه یا حرفه‌ای باز می‌شوند (قفل را بزنید تا ببینید کدام)؛ " +
                    "برچسب «ناممکن» یعنی اندروید به برنامه‌ها اجازه نمی‌دهد، نه اینکه برنامه ناقص باشد.",
                style = Ty.small, color = p.textDim, modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        for ((cat, items) in Catalog.byCat()) {
            item(key = "h_${cat.name}") {
                Row(Modifier.padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(cat.icon, null, tint = p.g1, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(cat.title, style = Ty.bodyM, color = p.text)
                }
            }
            item(key = "c_${cat.name}") {
                AppCard(Modifier.fillMaxWidth(), corner = 22.dp) {
                    Column {
                        items.forEachIndexed { i, f ->
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.stroke))
                            val locked = (f.tier == Tier.PAID && !isPaid) || (f.tier == Tier.PRO && !isPro)
                            FeatureRow(f, locked = locked) {
                                if (locked) onPaywall(f.tier == Tier.PRO) else info = f
                            }
                        }
                    }
                }
            }
        }
    }
    info?.let { f -> FeatureDialog(f, onClose = { info = null }, onOpen = { info = null; onFeature(f) }) }
}

@Composable
private fun FeatureRow(f: Feature, locked: Boolean, onClick: () -> Unit) {
    val p = pal
    Row(
        Modifier.fillMaxWidth().alpha(if (locked) 0.45f else 1f).bounceClick(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(f.title, style = Ty.bodyM, color = p.text)
            if (f.sub.isNotEmpty()) Text(f.sub, style = Ty.small, color = p.textDim, maxLines = 2)
        }
        Spacer(Modifier.width(8.dp))
        StatusChip(f.status)
        if (locked) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Lock, null, tint = p.warn, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun StatusChip(s: Status) {
    val p = pal
    val c = when (s) { Status.READY -> p.success; Status.LIMITED -> p.warn; Status.SOON -> p.info; Status.IMPOSSIBLE -> p.danger }
    Text(
        s.label, style = Ty.smallM, color = c,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 2.dp)
    )
}

@Composable
private fun FeatureDialog(f: Feature, onClose: () -> Unit, onOpen: () -> Unit) {
    val p = pal
    val noRoot = when {
        f.status == Status.IMPOSSIBLE || f.rootOnly -> "خیر"
        f.status == Status.SOON -> "بله (پس از افزودن)"
        else -> "بله"
    }
    val rows = listOf(
        "بدون روت قابل‌انجام است؟" to noRoot,
        "مجوز خاص" to f.perm.ifEmpty { "ندارد" },
        "نیاز به ADB" to if (f.adb) "بله (در حالت بدون روت فقط از راه ADB)" else "خیر",
        "فقط با روت" to if (f.rootOnly) "بله" else "خیر",
        "API اختصاصی سازنده" to if (f.oem) "ممکن است روی بعضی برندها فرق کند" else "لازم نیست",
        "محدودیت گوگل‌پلی" to f.play.ifEmpty { "ندارد" },
        "بازیابی روی گوشی دیگر" to f.restore
    )
    AppDialog(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.title, style = Ty.h2, color = p.text, modifier = Modifier.weight(1f))
                StatusChip(f.status)
            }
            if (f.sub.isNotEmpty()) { Spacer(Modifier.height(4.dp)); Text(f.sub, style = Ty.small, color = p.textDim) }
            Spacer(Modifier.height(4.dp))
            Text(
                when (f.tier) { Tier.FREE -> "رایگان"; Tier.PAID -> "بسته‌ی پایه و حرفه‌ای"; Tier.PRO -> "فقط بسته‌ی حرفه‌ای" },
                style = Ty.smallM, color = if (f.tier == Tier.FREE) p.success else p.warn
            )
            Spacer(Modifier.height(12.dp))
            rows.forEach { (k, v) ->
                Column(Modifier.padding(vertical = 5.dp)) {
                    Text(k, style = Ty.smallM, color = p.textDim)
                    Text(v, style = Ty.body, color = p.text)
                }
            }
            Spacer(Modifier.height(14.dp))
            val usable = f.act != Act.NONE && (f.status == Status.READY || f.status == Status.LIMITED)
            if (usable) GradientButton("باز کردن", onOpen, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check)
            else SoftButton("بستن", onClose, Modifier.fillMaxWidth())
        }
    }
}

// ---------------------------------------------------------------------------------------------
//  Advanced backup centre: folder, deep search, duplicates, incremental backup / restore, extras, schedule
// ---------------------------------------------------------------------------------------------

@Composable
fun AdvancedCenter(
    adv: AdvancedViewModel, onBack: () -> Unit,
    onPickFolder: () -> Unit, onMediaPermission: () -> Unit, onAllFiles: () -> Unit, onCalendarPermission: () -> Unit,
    onCalendarRestore: () -> Unit
) {
    val p = pal
    val allFiles = FileScanner.hasAllFiles()
    var confirmTrash by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { adv.refreshRecycle() }
    adv.restorePlan?.let { RestorePlanDialog(it, allFiles, { adv.confirmRestore() }, { adv.dismissRestorePlan() }) }
    if (confirmTrash) TrashConfirmDialog(adv.dupExtras(), { confirmTrash = false; adv.trashDuplicates() }, { confirmTrash = false })
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("مرکز پشتیبان پیشرفته", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. destination
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۱. محل ذخیره‌ی پشتیبان", style = Ty.bodyM, color = p.text)
                    Text(
                        adv.folderName()?.let { "پوشه‌ی انتخاب‌شده: $it" } ?: "حافظه‌ی داخلی، کارت حافظه، فلش USB یا پوشه‌ی یک برنامه‌ی ابری را انتخاب کنید.",
                        style = Ty.small, color = p.textDim
                    )
                    Spacer(Modifier.height(8.dp))
                    SoftButton(if (adv.folder == null) "انتخاب پوشه" else "تغییر پوشه", onPickFolder, Modifier.fillMaxWidth(), icon = Icons.Rounded.Folder)
                }
            }
            // 2. permissions
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۲. دسترسی برای جستجوی عمیق", style = Ty.bodyM, color = p.text)
                    Text(
                        if (allFiles) "دسترسی به همه‌ی فایل‌ها فعال است: پوشه‌های مخفی و فایل‌های بدون پسوند هم دیده می‌شوند."
                        else "بدون «دسترسی به همه‌ی فایل‌ها» فقط گالری (عکس، فیلم، صوت) دیده می‌شود.",
                        style = Ty.small, color = if (allFiles) p.success else p.textDim
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton("دسترسی رسانه", onMediaPermission, Modifier.weight(1f), compact = true)
                        if (!allFiles) SoftButton("همه‌ی فایل‌ها", onAllFiles, Modifier.weight(1f), compact = true, icon = Icons.Rounded.Security)
                    }
                }
            }
            // 3. deep search
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۳. جستجوی عمیق", style = Ty.bodyM, color = p.text)
                    Text("همه‌ی پوشه‌ها را فایل‌به‌فایل می‌گردد و نوع هر فایل را از محتوایش هم تشخیص می‌دهد.", style = Ty.small, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    GradientButton(if (adv.scanned) "جستجوی دوباره" else "شروع جستجو", { adv.scan() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Search, enabled = adv.busy == null)
                    if (adv.scanned) {
                        Spacer(Modifier.height(10.dp))
                        val byKind = adv.found.groupBy { it.kind }
                        FlowChips(FileKind.values().filter { byKind.containsKey(it) }.map { k ->
                            val l = byKind[k]!!
                            Triple("${k.title}: ${l.size.fa()} (${formatSize(l.sumOf { it.size })})", k in adv.kinds, k)
                        }) { k -> adv.kinds = if (k in adv.kinds) adv.kinds - k else adv.kinds + k }
                        if (adv.hint.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("فیلتر پوشه: ${adv.hint}", style = Ty.small, color = p.g1, modifier = Modifier.bounceClick { adv.hint = "" })
                        }
                        Spacer(Modifier.height(6.dp))
                        val sel = adv.selected
                        Text("انتخاب‌شده برای پشتیبان: ${sel.size.fa()} فایل • ${formatSize(sel.sumOf { it.size })}", style = Ty.small, color = p.textDim)
                        val hidden = sel.count { it.hidden }
                        if (hidden > 0) Text("${hidden.fa()} فایل در پوشه‌های مخفی پیدا شد.", style = Ty.small, color = p.textDim)
                    }
                }
            }
            // 4. duplicates
            if (adv.scanned) AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۴. فایل‌های تکراری", style = Ty.bodyM, color = p.text)
                    Text("مقایسه‌ی محتوای واقعی فایل‌ها (نه نام آن‌ها). هیچ فایلی بی‌اجازه و برای همیشه پاک نمی‌شود.", style = Ty.small, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    SoftButton("تشخیص تکراری‌ها", { if (adv.busy == null) adv.findDuplicates() }, Modifier.fillMaxWidth())
                    adv.dups?.let { d ->
                        Spacer(Modifier.height(8.dp))
                        if (d.isEmpty()) Text("تکراری پیدا نشد.", style = Ty.small, color = p.success)
                        else {
                            Text("${d.size.fa()} گروه • ${formatSize(d.sumOf { it.wasted })} قابل‌آزادسازی", style = Ty.bodyM, color = p.warn)
                            d.take(8).forEach { g ->
                                Text("${g.files.size.fa()} نسخه • ${formatSize(g.size)} • ${g.files.first().name}", style = Ty.small, color = p.textDim, maxLines = 1)
                            }
                            if (d.size > 8) Text("و ${(d.size - 8).fa()} گروه دیگر…", style = Ty.small, color = p.textDim)
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FancyCheck(adv.skipDuplicates, { adv.skipDuplicates = !adv.skipDuplicates })
                                Spacer(Modifier.width(10.dp))
                                Text("نسخه‌های تکراری در پشتیبان کپی نشوند", style = Ty.small, color = p.text)
                            }
                            Spacer(Modifier.height(8.dp))
                            if (allFiles) {
                                val extra = adv.dupExtras()
                                SoftButton(
                                    "انتقال ${extra.size.fa()} نسخه‌ی اضافه به سطل بازیافت (${formatSize(extra.sumOf { it.size })})",
                                    { if (adv.busy == null) confirmTrash = true }, Modifier.fillMaxWidth()
                                )
                            } else Text("برای انتقال تکراری‌ها به سطل بازیافت، «دسترسی به همه‌ی فایل‌ها» لازم است.", style = Ty.small, color = p.textDim)
                        }
                    }
                }
            }
            if (adv.recycle.count > 0) AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("سطل بازیافت", style = Ty.bodyM, color = p.text)
                    Text(
                        "${adv.recycle.count.fa()} فایل • ${formatSize(adv.recycle.bytes)} — بعد از ${Recycle.KEEP_DAYS.fa()} روز خودکار پاک می‌شوند.",
                        style = Ty.small, color = p.textDim
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton("بازگردانی همه", { if (adv.busy == null) adv.restoreRecycle() }, Modifier.weight(1f), compact = true)
                        SoftButton("خالی‌کردن", { if (adv.busy == null) adv.emptyRecycle() }, Modifier.weight(1f), compact = true)
                    }
                }
            }
            // 5. backup / restore
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۵. پشتیبان‌گیری و بازیابی فایل‌ها", style = Ty.bodyM, color = p.text)
                    Text("افزایشی است: فقط فایل‌های جدید یا تغییرکرده کپی می‌شوند. با «توقف» کار نیمه‌کاره نمی‌ماند و دفعه‌ی بعد ادامه پیدا می‌کند. بازیابی هیچ فایل موجودی را بازنویسی نمی‌کند.", style = Ty.small, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    GradientButton("پشتیبان‌گیری از فایل‌های انتخاب‌شده", { adv.backupFiles() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Backup, enabled = adv.busy == null)
                    Spacer(Modifier.height(8.dp))
                    SoftButton("بازیابی فایل‌ها (با پیش‌نمایش و تأیید)", { if (adv.busy == null) adv.previewRestore() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Restore)
                    Spacer(Modifier.height(6.dp))
                    SoftButton("بررسی سلامت پشتیبان (SHA-256)", { if (adv.busy == null) adv.verifyFiles() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check)
                }
            }
            // 6. extras
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۶. برنامه‌ها، دستگاه و حساب‌ها", style = Ty.bodyM, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    SoftButton("برنامه‌ها و فایل APK آن‌ها", { adv.backupApps() }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    SoftButton("مشخصات دستگاه", { adv.export(Act.DEVICE) }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    SoftButton("تنظیمات سیستم (قابل‌خواندن)", { adv.export(Act.SETTINGS) }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    SoftButton("حساب‌های متصل و داده‌ی همگام‌شده", { adv.export(Act.ACCOUNTS) }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    SoftButton("تقویم و رویدادها (خروجی)", { onCalendarPermission() }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    SoftButton("بازیابی تقویم از calendar.json", { onCalendarRestore() }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    SoftButton("پیامک چندرسانه‌ای MMS (فقط خروجی)", { if (adv.busy == null) adv.exportMms() }, Modifier.fillMaxWidth())
                    Text("اندروید به برنامه‌ها اجازه‌ی نوشتن MMS را نمی‌دهد؛ پس MMS فقط ذخیره می‌شود و بازیابی نمی‌شود.", style = Ty.small, color = p.textDim)
                }
            }
            // 6b. re-install apps from the saved APKs
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("نصب مجدد برنامه‌ها از پشتیبان", style = Ty.bodyM, color = p.text)
                    Text("APKهای ذخیره‌شده با نصب‌کننده‌ی خود اندروید نصب می‌شوند (شامل برنامه‌های چندفایلی Split). اندروید هر نصب را از شما تأیید می‌گیرد.", style = Ty.small, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    SoftButton("خواندن فهرست از پوشه‌ی پشتیبان", { adv.loadBackedApps() }, Modifier.fillMaxWidth())
                    adv.backedApps?.let { list ->
                        Spacer(Modifier.height(8.dp))
                        list.take(40).forEach { a ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(a.label, style = Ty.small, color = p.text, maxLines = 1)
                                    Text(
                                        if (a.upToDate) "نصب است (نسخه‌ی برابر یا جدیدتر)" else if (a.installed) "نسخه‌ی قدیمی‌تر نصب است" else "نصب نیست",
                                        style = Ty.small, color = if (a.upToDate) p.success else p.textDim
                                    )
                                }
                                if (!a.upToDate) SoftButton("نصب", { adv.installApp(a) }, compact = true)
                            }
                        }
                        if (list.size > 40) Text("و ${(list.size - 40).fa()} برنامه‌ی دیگر…", style = Ty.small, color = p.textDim)
                    }
                }
            }
            // 7. schedule
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("۷. پشتیبان خودکار", style = Ty.bodyM, color = p.text)
                    Text("در پوشه‌ی انتخابی: فایل مخاطبین/تماس/پیامک (۷ نسخه‌ی آخر)، فایل‌های انتخاب‌شده و گزارش‌ها. اندروید زمان دقیق اجرا را خودش بر اساس باتری تنظیم می‌کند.", style = Ty.small, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    FlowChips(listOf(0 to "خاموش", 24 to "روزانه", 168 to "هفتگی").map { (h, t) -> Triple(t, adv.autoHours == h, h) }) { h ->
                        if (adv.folder == null && h != 0) adv.result = "ابتدا پوشه‌ی پشتیبان را انتخاب کنید." else adv.setAuto(h)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FancyCheck(adv.autoCharging, { adv.setAutoOptions(!adv.autoCharging, adv.autoStorage) })
                        Spacer(Modifier.width(10.dp))
                        Text("فقط وقتی گوشی شارژ می‌شود", style = Ty.small, color = p.text)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FancyCheck(adv.autoStorage, { adv.setAutoOptions(adv.autoCharging, !adv.autoStorage) })
                        Spacer(Modifier.width(10.dp))
                        Text("وقتی فضای گوشی کم است اجرا نشود", style = Ty.small, color = p.text)
                    }
                    if (BackupSecrets.has(androidx.compose.ui.platform.LocalContext.current))
                        Text("رمز پشتیبان تنظیم است: فایل داده‌ی خودکار هم رمزنگاری می‌شود.", style = Ty.small, color = p.success)
                }
            }
            // progress + result
            adv.busy?.let { title ->
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(title, style = Ty.bodyM, color = p.text)
                        Text(adv.stage, style = Ty.small, color = p.textDim, maxLines = 1)
                        Spacer(Modifier.height(8.dp))
                        if (adv.progress >= 0f) androidx.compose.material3.LinearProgressIndicator(progress = { adv.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = p.g1)
                        else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.g1)
                        Spacer(Modifier.height(8.dp))
                        SoftButton("توقف", { adv.stop() }, Modifier.fillMaxWidth())
                    }
                }
            }
            adv.result?.let { r ->
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(r, style = Ty.body, color = p.text)
                        Spacer(Modifier.height(6.dp))
                        Text("بستن", style = Ty.smallM, color = p.g1, modifier = Modifier.bounceClick { adv.result = null })
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun <T> FlowChips(items: List<Triple<String, Boolean, T>>, onClick: (T) -> Unit) {
    // simple wrapping row: chips are put in rows of two so long Persian labels never overflow
    items.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (t, on, v) -> SelectChip(t, on) { onClick(v) } }
        }
    }
}
