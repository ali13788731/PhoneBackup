package com.example.phonebackuppro

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import java.io.File

/** One line of the live result list: the address of the folder, and under it the file. Fades in when found. */
@Composable
private fun FoundRow(l: FoundLine) {
    val p = pal
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(320)) }
    Column(
        Modifier.fillMaxWidth().alpha(a.value).clip(RoundedCornerShape(12.dp)).background(p.card)
            .border(1.dp, p.stroke, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(l.dir, style = Ty.small, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(l.name, style = Ty.bodyM, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Full-screen animated deep search: a ring that fills up, the number of files found, and every file that is found
 * appears with its folder address above and its name below. A file reached by two routes is listed once (by its path).
 */
@Composable
fun DeepSearchOverlay(
    st: DeepState,
    title: String,
    hint: String,
    onCancel: () -> Unit,
    onClose: () -> Unit,
    onAllFiles: (() -> Unit)? = null
) {
    val p = pal
    Box(
        Modifier.fillMaxSize().background(p.bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = Ty.title, color = p.text)
            Spacer(Modifier.height(4.dp))
            Text(hint, style = Ty.small, color = p.textDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            RingProgress(if (st.done) 1f else st.progress, Modifier.size(190.dp)) {
                if (st.done && !st.limited) ResultMark(true, Modifier.size(70.dp))
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${(st.progress * 100).toInt().fa()}٪", style = Ty.big, color = p.text)
                    Text("${st.count.fa()} فایل", style = Ty.small, color = p.textDim)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                when {
                    st.running -> "در حال جستجو…"
                    st.limited -> "جستجوی کامل انجام نشد"
                    st.cancel -> "متوقف شد؛ ${st.count.fa()} فایل پیدا شد"
                    else -> "تمام شد؛ ${st.count.fa()} فایل پیدا شد"
                },
                style = Ty.h2, color = p.text
            )
            if (st.limited) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "برای دیدن همه‌ی پوشه‌ها (مخفی‌ها، تلگرام، ایتا و…) اندروید باید «دسترسی به همه‌ی فایل‌ها» را به برنامه بدهد. این دسترسی فقط برای پیدا کردن فایل‌ها روی همین گوشی است و چیزی جایی ارسال نمی‌شود.",
                    style = Ty.small, color = p.warn, textAlign = TextAlign.Center
                )
                if (onAllFiles != null) {
                    Spacer(Modifier.height(10.dp))
                    GradientButton("اجازه‌ی دسترسی به همه‌ی فایل‌ها", onAllFiles, Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                st.lines.forEach { l -> androidx.compose.runtime.key(l.dir + "/" + l.name) { FoundRow(l) } }
            }
            Spacer(Modifier.height(10.dp))
            if (st.running) SoftButton("توقف", onCancel, Modifier.fillMaxWidth())
            else GradientButton(if (st.limited) "ادامه" else "نمایش نتایج", onClose, Modifier.fillMaxWidth())
        }
    }
}

// =================================================================================== backup file finder

/** A backup file found on the phone. [kind]: "data" (contacts / calls / SMS file), "files" (a file-backup folder). */
class BackupHit(val path: String, val name: String, val size: Long, val date: Long, val kind: String, val encrypted: Boolean)

/** Result list + the search itself for "I factory-reset this phone, find my backup". */
class RestoreSearch {
    val state = DeepState()
    var hits by mutableStateOf<List<BackupHit>>(emptyList())
    var started by mutableStateOf(false)
    var showing by mutableStateOf(false)

    suspend fun run(ctx: android.content.Context) {
        started = true; showing = true
        val items = withContext(Dispatchers.IO) {
            Library.walk(ctx, state) { f, _ ->
                val ext = f.name.substringAfterLast('.', "").lowercase()
                if (ext != "json" && ext != "vcf" && ext != "pbpenc") return@walk null
                if (f.length() > 400L * 1024 * 1024) return@walk null
                val h = try { f.inputStream().use { s -> val b = ByteArray(4096); val k = s.read(b); if (k <= 0) ByteArray(0) else b.copyOf(k) } } catch (_: Exception) { ByteArray(0) }
                if (h.isEmpty()) return@walk null
                val text = String(h, Charsets.UTF_8)
                val kind: String? = when {
                    BackupCrypto.isEncrypted(h) -> "data*"
                    ext == "vcf" && text.trimStart('﻿', ' ', '\n', '\r', '\t').startsWith("BEGIN:VCARD", true) -> "data"
                    ext == "json" && text.contains("PhoneBackupFiles") -> "files"
                    ext == "json" && text.contains(Codec.FORMAT) -> "data"
                    else -> null
                }
                if (kind == null) null else PickItem(f.absolutePath, f.name, f.length(), f.lastModified(), PCat.FILES, kind, f.absolutePath, f, null)
            }
        }
        // one entry per path (the walk already guarantees it) — newest first
        hits = items.distinctBy { it.id }.sortedByDescending { it.date }.map {
            BackupHit(it.path, it.name, it.size, it.date, it.folder.removeSuffix("*"), it.folder.endsWith("*"))
        }
    }
}

@Composable
fun RestoreSearchScreen(
    rs: RestoreSearch,
    onBack: () -> Unit,
    onOpenData: (BackupHit) -> Unit,
    onRestoreFiles: (BackupHit) -> Unit,
    onPickManual: () -> Unit,
    onAllFiles: () -> Unit
) {
    val p = pal
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar("ورود فایل پشتیبان", onBack)
            Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("فایل پشتیبان را خودکار پیدا کنید", style = Ty.h2, color = p.text)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "جستجوی عمیق همه‌ی پوشه‌های گوشی را می‌گردد و فایل‌های Phone Backup را (حتی اگر نامشان عوض شده باشد) پیدا می‌کند. اگر فایل را از جای دیگری (ایمیل، پیام‌رسان…) گرفته‌اید، دستی هم می‌توانید انتخاب کنید.",
                            style = Ty.small, color = p.textDim
                        )
                        Spacer(Modifier.height(12.dp))
                        GradientButton(if (rs.started) "جستجوی دوباره" else "شروع جستجوی عمیق", { scope.launch { rs.run(ctx) } }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Search)
                        Spacer(Modifier.height(8.dp))
                        SoftButton("انتخاب دستی فایل", onPickManual, Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (rs.started && !rs.state.running) {
                    if (rs.hits.isEmpty()) Text("فایل پشتیبانی پیدا نشد. فایل را به گوشی منتقل کنید یا «انتخاب دستی فایل» را بزنید.", style = Ty.body, color = p.textDim)
                    else {
                        Text("${rs.hits.size.fa()} پشتیبان پیدا شد", style = Ty.bodyM, color = p.text)
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(rs.hits) { h ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card)
                                        .border(1.dp, p.stroke, RoundedCornerShape(16.dp))
                                        .clickable { if (h.kind == "files") onRestoreFiles(h) else onOpenData(h) }.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconBadge(if (h.kind == "files") Icons.Rounded.Folder else Icons.Rounded.Description, p.g1, 42.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(h.name, style = Ty.bodyM, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(h.path, style = Ty.small, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            (if (h.kind == "files") "پشتیبان فایل‌ها" else "مخاطبین / تماس / پیامک") +
                                                (if (h.encrypted) " • رمزدار" else "") + " • " + formatSize(h.size) + " • " + formatDate(h.date),
                                            style = Ty.small, color = p.textDim
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (rs.showing) DeepSearchOverlay(
            rs.state, "جستجوی عمیق فایل پشتیبان", "همه‌ی پوشه‌ها بررسی می‌شود و فقط فایل‌های Phone Backup نگه داشته می‌شود",
            onCancel = { rs.state.cancel = true }, onClose = { rs.showing = false }, onAllFiles = onAllFiles
        )
    }
}
