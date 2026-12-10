package com.example.phonebackuppro

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Asks for the password of an encrypted backup the user has just opened. */
@Composable
fun PasswordPromptDialog(error: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    val p = pal
    var pw by remember { mutableStateOf("") }
    AppDialog(onCancel, dismissible = false) {
        Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Lock, null, tint = p.g1, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            Text("این پشتیبان رمزنگاری شده است", style = Ty.bodyM, color = p.text, textAlign = TextAlign.Center)
            Text("رمزی را که هنگام ساخت پشتیبان گذاشتید وارد کنید.", style = Ty.small, color = p.textDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = pw, onValueChange = { pw = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = error, label = { Text("رمز") }
            )
            if (error) Text("رمز اشتباه است یا فایل آسیب دیده است.", style = Ty.small, color = p.danger)
            Spacer(Modifier.height(14.dp))
            GradientButton("باز کردن", { if (pw.isNotEmpty()) onSubmit(pw) }, Modifier.fillMaxWidth(), enabled = pw.isNotEmpty())
            Spacer(Modifier.height(8.dp))
            SoftButton("انصراف", onCancel, Modifier.fillMaxWidth())
        }
    }
}

/** Sets (or changes) the backup password. At least 8 characters; it must be typed twice. */
@Composable
fun SetPasswordDialog(onSave: (String) -> Unit, onCancel: () -> Unit) {
    val p = pal
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val problem = when {
        a.isNotEmpty() && a.length < 8 -> "رمز باید دست‌کم ۸ نویسه باشد."
        b.isNotEmpty() && a != b -> "دو رمز یکسان نیستند."
        else -> null
    }
    AppDialog(onCancel, dismissible = false) {
        Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Lock, null, tint = p.g1, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            Text("رمز پشتیبان", style = Ty.bodyM, color = p.text)
            Text(
                "پشتیبان‌های جدید با AES-256 رمزنگاری می‌شوند. اگر رمز را فراموش کنید، هیچ راهی برای بازیابی آن‌ها نیست؛ حتی ما هم نمی‌توانیم.",
                style = Ty.small, color = p.warn, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = a, onValueChange = { a = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), label = { Text("رمز") }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = b, onValueChange = { b = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), label = { Text("تکرار رمز") }
            )
            if (problem != null) Text(problem, style = Ty.small, color = p.danger)
            Spacer(Modifier.height(14.dp))
            GradientButton("ذخیره", { onSave(a) }, Modifier.fillMaxWidth(), enabled = a.length >= 8 && a == b)
            Spacer(Modifier.height(8.dp))
            SoftButton("انصراف", onCancel, Modifier.fillMaxWidth())
        }
    }
}

/** What a file restore would do - shown before anything is written. */
@Composable
fun RestorePlanDialog(plan: FileBackup.Preview, allFiles: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val p = pal
    AppDialog(onCancel) {
        Column(Modifier.padding(22.dp).verticalScroll(rememberScrollState())) {
            Text("پیش‌نمایش بازیابی فایل‌ها", style = Ty.bodyM, color = p.text)
            Spacer(Modifier.height(8.dp))
            Text("بازیابی می‌شود: ${plan.files.fa()} فایل • ${formatSize(plan.bytes)}", style = Ty.body, color = p.text)
            Text("از قبل در گوشی هست (دست نمی‌خورد): ${plan.willSkip.fa()}", style = Ty.small, color = p.textDim)
            if (plan.unavailable > 0) Text("در پوشه‌ی پشتیبان پیدا نشد یا مسیرش نامعتبر است: ${plan.unavailable.fa()}", style = Ty.small, color = p.warn)
            if (plan.folders.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("پوشه‌ها:", style = Ty.smallM, color = p.textDim)
                plan.folders.forEach { (f, n, b) ->
                    Text("$f — ${n.fa()} فایل • ${formatSize(b)}", style = Ty.small, color = p.text, maxLines = 1)
                }
            }
            if (!allFiles) {
                Spacer(Modifier.height(8.dp))
                Text("برای نوشتن در حافظه‌ی گوشی ابتدا «دسترسی به همه‌ی فایل‌ها» را فعال کنید.", style = Ty.small, color = p.danger)
            }
            Spacer(Modifier.height(14.dp))
            GradientButton("شروع بازیابی", onConfirm, Modifier.fillMaxWidth(), enabled = plan.files > 0 && allFiles)
            Spacer(Modifier.height(8.dp))
            SoftButton("انصراف", onCancel, Modifier.fillMaxWidth())
        }
    }
}

/** Confirmation before duplicates are moved to the recycle bin. */
@Composable
fun TrashConfirmDialog(files: List<FoundFile>, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val p = pal
    AppDialog(onCancel) {
        Column(Modifier.padding(22.dp).verticalScroll(rememberScrollState())) {
            Text("انتقال نسخه‌های تکراری به سطل بازیافت", style = Ty.bodyM, color = p.text)
            Spacer(Modifier.height(8.dp))
            Text("${files.size.fa()} فایل • ${formatSize(files.sumOf { it.size })}", style = Ty.body, color = p.text)
            Text(
                "از هر گروه قدیمی‌ترین نسخه سر جایش می‌ماند. فایل‌ها پاک نمی‌شوند؛ ${Recycle.KEEP_DAYS.fa()} روز در سطل بازیافت برنامه می‌مانند و می‌توانید برشان گردانید.",
                style = Ty.small, color = p.textDim
            )
            Spacer(Modifier.height(8.dp))
            files.take(6).forEach { Text(it.rel, style = Ty.small, color = p.text, maxLines = 1) }
            if (files.size > 6) Text("و ${(files.size - 6).fa()} فایل دیگر…", style = Ty.small, color = p.textDim)
            Spacer(Modifier.height(14.dp))
            GradientButton("انتقال به سطل بازیافت", onConfirm, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            SoftButton("انصراف", onCancel, Modifier.fillMaxWidth())
        }
    }
}

/** Full-screen cover shown while the app is locked; it swallows every touch. */
@Composable
fun LockGate(onUnlock: () -> Unit) {
    val p = pal
    Box(
        Modifier.fillMaxSize().background(p.bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Lock, null, tint = p.g1, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(14.dp))
            Text("Phone Backup قفل است", style = Ty.bodyM, color = p.text)
            Text("برای دیدن مخاطبین، پیامک و پشتیبان‌ها هویت خود را تأیید کنید.", style = Ty.small, color = p.textDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            GradientButton("باز کردن قفل", onUnlock, Modifier.fillMaxWidth())
        }
    }
}

// ---------------------------------------------------------------------------------------------
//  Per-brand guide: what to switch off so the automatic backup is not killed in the background
// ---------------------------------------------------------------------------------------------

private class OemInfo(val name: String, val steps: List<String>, val autostart: ComponentName?)

private fun oemInfo(): OemInfo {
    val m = Build.MANUFACTURER.lowercase()
    return when {
        "xiaomi" in m || "redmi" in m || "poco" in m -> OemInfo(
            "شیائومی / ردمی / پوکو (MIUI و HyperOS)",
            listOf(
                "«Autostart / شروع خودکار» را برای Phone Backup روشن کنید.",
                "در اطلاعات برنامه ← «Battery saver / صرفه‌جویی باتری» را روی «No restrictions / بدون محدودیت» بگذارید.",
                "در صفحه‌ی برنامه‌های اخیر، کارت Phone Backup را به پایین بکشید تا قفل شود (آیکن قفل).",
                "در Settings ← Battery ← گزینه‌های بهینه‌سازی را برای این برنامه خاموش کنید."
            ),
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        "samsung" in m -> OemInfo(
            "سامسونگ (One UI)",
            listOf(
                "Settings ← Battery ← Background usage limits: Phone Backup را از «Sleeping apps» و «Deep sleeping apps» بیرون بیاورید.",
                "همان‌جا «Never sleeping apps» را باز کنید و Phone Backup را اضافه کنید.",
                "در اطلاعات برنامه ← Battery را روی «Unrestricted» بگذارید."
            ),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
        )
        "huawei" in m || "honor" in m -> OemInfo(
            "هوآوی / آنر (EMUI و MagicOS)",
            listOf(
                "«App launch / اجرای برنامه» ← Phone Backup را روی «Manage manually» بگذارید و هر سه گزینه (Auto-launch, Secondary launch, Run in background) را روشن کنید.",
                "در Battery ← «Power-intensive prompt» و بهینه‌سازی باتری را برای این برنامه خاموش کنید."
            ),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
        )
        "oppo" in m || "realme" in m || "oneplus" in m -> OemInfo(
            "اوپو / ریلمی / وان‌پلاس (ColorOS و OxygenOS)",
            listOf(
                "«Auto-launch / شروع خودکار» را برای Phone Backup روشن کنید.",
                "در اطلاعات برنامه ← Battery usage ← «Allow background activity» را روشن کنید.",
                "قفل کردن برنامه در صفحه‌ی برنامه‌های اخیر هم کمک می‌کند."
            ),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
        )
        "vivo" in m || "iqoo" in m -> OemInfo(
            "ویوو / آیکو (Funtouch و OriginOS)",
            listOf(
                "«Autostart» را برای Phone Backup روشن کنید.",
                "در Battery ← «Background power consumption» ← Phone Backup را روی «Allow high consumption» بگذارید."
            ),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
        )
        else -> OemInfo(
            "اندروید",
            listOf(
                "در اطلاعات برنامه ← Battery ← گزینه‌ی «Unrestricted / بدون محدودیت» را انتخاب کنید.",
                "اگر در تنظیمات گوشی گزینه‌ای مثل «Autostart» یا «Background activity» دارید، برای این برنامه روشنش کنید."
            ),
            null
        )
    }
}

private fun openSafely(ctx: Context, vararg intents: Intent) {
    for (i in intents) {
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return
        } catch (_: Exception) { }
    }
}

@Composable
fun OemGuideScreen(onBack: () -> Unit) {
    val p = pal
    val ctx = LocalContext.current
    val info = remember { oemInfo() }
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("راهنمای پایداری پشتیبان خودکار", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("چرا لازم است؟", style = Ty.bodyM, color = p.text)
                    Text(
                        "بعضی گوشی‌ها برنامه‌های پس‌زمینه را برای صرفه‌جویی در باتری می‌بندند و پشتیبان خودکار هرگز اجرا نمی‌شود. این چند مرحله جلوی آن را می‌گیرد.",
                        style = Ty.small, color = p.textDim
                    )
                }
            }
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("گوشی شما: ${info.name}", style = Ty.bodyM, color = p.text)
                    Spacer(Modifier.height(6.dp))
                    info.steps.forEachIndexed { i, s -> Text("${(i + 1).fa()}. $s", style = Ty.small, color = p.text) }
                }
            }
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("میانبرها", style = Ty.bodyM, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    SoftButton("خاموش‌کردن بهینه‌سازی باتری", {
                        openSafely(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), details)
                    }, Modifier.fillMaxWidth())
                    if (info.autostart != null) {
                        Spacer(Modifier.height(6.dp))
                        SoftButton("شروع خودکار (Autostart)", {
                            openSafely(ctx, Intent().setComponent(info.autostart), details)
                        }, Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    SoftButton("اطلاعات برنامه", { openSafely(ctx, details) }, Modifier.fillMaxWidth())
                }
            }
            Text(
                "نام منوها در نسخه‌های مختلف سیستم کمی فرق می‌کند. اگر میانبری باز نشد، از «اطلاعات برنامه» شروع کنید.",
                style = Ty.small, color = p.textDim
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
