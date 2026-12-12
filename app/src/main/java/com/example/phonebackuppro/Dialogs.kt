package com.example.phonebackuppro

import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val BasicFeatures = listOf(
    "پشتیبان و بازیابی تماس‌ها و پیامک‌ها",
    "پشتیبان کامل: مخاطبین، تماس‌ها و پیامک‌ها با هم",
    "انتخاب دلخواه مخاطبین، تماس‌ها و پیامک‌ها",
    "بازیابی دلخواه: انتخاب افراد و موارد از داخل فایل",
    "جستجو و فیلتر بسیار پیشرفته",
    "جزئیات تماس‌ها و متن پیامک‌ها",
    "ذخیره‌ی فایل در هر مسیر دلخواه و اشتراک‌گذاری آن",
    "انتقال مستقیم رمزنگاری‌شده‌ی همه‌ی اطلاعات به گوشی دیگر",
    "حمایت از ادامه‌ی توسعه‌ی برنامه 💜"
)

private val ProFeatures = listOf(
    "حالت پیشرفته: جستجوی عمیق عکس‌ها، فیلم‌ها و فایل‌ها (حتی پوشه‌های مخفی)",
    "پشتیبان افزایشی از عکس، فیلم، اسناد و رسانه‌ی پیام‌رسان‌ها",
    "بازیابی فایل‌ها با پیش‌نمایش و بررسی سلامت SHA-256",
    "تشخیص فایل‌های تکراری و سطل بازیافت امن",
    "پشتیبان خودکار روزانه یا هفتگی (با شرط شارژ و فضای خالی)",
    "پشتیبان و نصب مجدد برنامه‌ها (APK، شامل Split)",
    "تقویم (خروجی و بازیابی)، MMS، حساب‌ها و مشخصات دستگاه"
)

@Composable
fun PaywallDialog(billing: BillingManager, plan: PlanManager, needPro: Boolean = false, onDismiss: () -> Unit) {
    val p = pal
    var pro by remember { mutableStateOf(needPro) }
    // closes itself as soon as the package being shown is active
    LaunchedEffect(plan.tier, pro) { if (if (pro) plan.isPro else plan.isPaid) onDismiss() }
    val pulse by rememberInfiniteTransition(label = "crown").animateFloat(
        0.94f, 1.08f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "crownS"
    )
    val upgrade = pro && plan.isPaid && Config.PRO_UPGRADE_SKU.isNotBlank()
    AppDialog(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(78.dp).scale(pulse).clip(CircleShape).background(p.brush),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Star, null, tint = Color.White, modifier = Modifier.size(42.dp)) }
            Spacer(Modifier.height(14.dp))
            Text(if (pro) "بسته‌ی حرفه‌ای" else "بسته‌ی پایه", style = Ty.title, color = p.text)
            Spacer(Modifier.height(4.dp))
            Text(
                if (pro) "همه‌ی امکانات بسته‌ی پایه، به‌اضافه‌ی حالت پیشرفته. لازم نیست هر دو را بخرید."
                else "پشتیبان‌گیری و بازیابی مخاطبین همیشه رایگان است. بسته‌ی پایه این امکانات را باز می‌کند:",
                style = Ty.small, color = p.textDim, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            val lines = if (pro) listOf("همه‌ی امکانات بسته‌ی پایه") + ProFeatures else BasicFeatures
            lines.forEach {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(p.success.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Check, null, tint = p.success, modifier = Modifier.size(14.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Text(it, style = Ty.body, color = p.text)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (upgrade) plan.upgradePrice else if (pro) plan.proPrice else plan.price,
                style = Ty.big, color = p.text
            )
            Text(
                (if (upgrade) "ارتقا از بسته‌ی پایه • " else "") +
                    (if (Config.USE_SUBSCRIPTION) "اشتراک • پرداخت امن از طریق کافه‌بازار" else "یک‌بار پرداخت • از طریق کافه‌بازار"),
                style = Ty.small, color = p.textDim
            )
            Spacer(Modifier.height(16.dp))
            val sku = if (upgrade) Config.PRO_UPGRADE_SKU else if (pro) Config.PRO_SKU else Config.PREMIUM_SKU
            GradientButton(
                if (billing.working) "در حال اتصال به کافه‌بازار…" else if (pro) "خرید بسته‌ی حرفه‌ای" else "خرید بسته‌ی پایه",
                { billing.buy(sku) }, Modifier.fillMaxWidth(), enabled = !billing.working, icon = Icons.Rounded.Star
            )
            Spacer(Modifier.height(10.dp))
            if (!pro) {
                SoftButton("بسته‌ی حرفه‌ای را ببینید · ${plan.proPrice}", { pro = true }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
            } else if (!needPro) {
                SoftButton("بازگشت به بسته‌ی پایه", { pro = false }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
            }
            SoftButton("قبلاً خریده‌ام (بازیابی خرید)", { billing.restore() }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text("فعلاً نه", style = Ty.body, color = p.textDim)
            }
        }
    }
}

/** One-time thank-you shown after a fresh install when Bazaar says this account already owns premium. */
@Composable
fun PremiumThanksDialog(onDismiss: () -> Unit) {
    val p = pal
    val tr = rememberInfiniteTransition(label = "thanks")
    val beat by tr.animateFloat(0.92f, 1.1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "beat")
    val glow by tr.animateFloat(0.10f, 0.28f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "glow")
    AppDialog(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(Modifier.size(118.dp).scale(beat).clip(CircleShape).background(p.g1.copy(alpha = glow)))
                Box(Modifier.size(92.dp).clip(CircleShape).background(p.g2.copy(alpha = glow + 0.08f)))
                Box(
                    Modifier.size(76.dp).scale(beat).clip(CircleShape).background(p.brush),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
            }
            Spacer(Modifier.height(16.dp))
            Text("ممنون که کنار ما هستید 💜", style = Ty.title, color = p.text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "اشتراک پریمیوم شما شناسایی و دوباره فعال شد. همه‌ی امکانات برنامه بدون هیچ محدودیتی در اختیار شماست.",
                style = Ty.body, color = p.textDim, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.clip(CircleShape).background(p.success.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Star, null, tint = p.success, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("پریمیوم فعال است", style = Ty.smallM, color = p.success)
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "حمایت شما انگیزه‌ی ما برای بهتر کردن Phone Backup است.",
                style = Ty.small, color = p.textDim, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            GradientButton("شروع", onDismiss, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check)
        }
    }
}

/** Asks where to save: the free default folder, or (premium) any place the user wants. */
@Composable
fun SaveTargetDialog(
    isPaid: Boolean,
    onDownloads: () -> Unit,
    onCustom: () -> Unit,
    onLocked: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = pal
    AppDialog(onDismiss) {
        Column(Modifier.padding(22.dp)) {
            Text("ذخیره در کجا؟", style = Ty.h2, color = p.text)
            Spacer(Modifier.height(14.dp))
            TargetOption(
                Icons.Rounded.Folder, p.info,
                "پوشه‌ی دانلود", "Download/${Config.BACKUP_FOLDER} • رایگان", false, onDownloads
            )
            Spacer(Modifier.height(10.dp))
            TargetOption(
                Icons.Rounded.Storage, p.g1,
                "انتخاب مکان دلخواه", "هر پوشه یا حافظه‌ای که بخواهید",
                !isPaid, if (isPaid) onCustom else onLocked
            )
        }
    }
}

@Composable
private fun TargetOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color,
    title: String, sub: String, locked: Boolean, onClick: () -> Unit
) {
    val p = pal
    AppCard(Modifier.fillMaxWidth().alpha(if (locked) 0.5f else 1f), corner = 18.dp, onClick = onClick) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Ty.bodyM, color = p.text)
                Text(sub, style = Ty.small, color = p.textDim)
            }
            if (locked) Icon(Icons.Rounded.Lock, null, tint = p.warn, modifier = Modifier.size(20.dp))
        }
    }
}

/** Shown after a backup file was opened: what is inside, and what to restore. */
@Composable
fun ImportDialog(
    parsed: ParsedBackup,
    isPaid: Boolean,
    onConfirm: (Set<Section>) -> Unit,
    onCustom: () -> Unit,
    onUpgrade: () -> Unit,
    onCancel: () -> Unit
) {
    val p = pal
    var chosen by remember { mutableStateOf(if (isPaid) parsed.present else parsed.present.intersect(setOf(Section.CONTACTS))) }
    AppDialog(onCancel) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
            Text("بازیابی از فایل پشتیبان", style = Ty.h2, color = p.text)
            if (parsed.createdAt > 0) {
                Text("ساخته‌شده در ${formatDateTime(parsed.createdAt)}", style = Ty.small, color = p.textDim)
            }
            Spacer(Modifier.height(4.dp))
            Text("محتوای این فایل:", style = Ty.small, color = p.textDim)
            Spacer(Modifier.height(10.dp))
            Section.values().filter { it in parsed.present }.forEach { s ->
                val on = s in chosen
                val n = parsed.data.count(s)
                val people = parsed.data.people(s)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val lockedS = !isPaid && s != Section.CONTACTS
                    FancyCheck(on, { if (lockedS) onUpgrade() else chosen = if (on) chosen - s else chosen + s }, locked = lockedS)
                    Spacer(Modifier.width(12.dp))
                    IconBadge(s.icon(), s.tint(), 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = Ty.bodyM, color = p.text)
                        Text(
                            when (s) {
                                Section.CONTACTS -> "${n.fa()} مخاطب"
                                Section.CALLS -> "${n.fa()} تماس از ${people.fa()} نفر"
                                Section.SMS -> "${n.fa()} پیامک از ${people.fa()} نفر"
                            },
                            style = Ty.small, color = p.textDim
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "موارد تکراری (که از قبل در گوشی هست) وارد نمی‌شوند؛ فقط موارد جدید اضافه می‌شوند و در پایان گزارش کامل می‌بینید.",
                style = Ty.small, color = p.textDim
            )
            if (Section.SMS in parsed.present) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "برای بازیابی پیامک، اندروید از شما می‌خواهد این برنامه را موقتاً «برنامه‌ی پیش‌فرض پیامک» کنید. " +
                        "بعد از پایان کار دوباره برنامه‌ی قبلی را انتخاب کنید.",
                    style = Ty.small, color = p.warn
                )
            }
            Spacer(Modifier.height(16.dp))
            GradientButton(
                "بازیابی همه‌ی موارد انتخاب‌شده", { onConfirm(chosen) },
                Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty(), icon = Icons.Rounded.Restore
            )
            Spacer(Modifier.height(8.dp))
            SoftButton(
                "انتخاب دلخواه افراد و موارد",
                { if (isPaid) onCustom() else onUpgrade() },
                Modifier.fillMaxWidth(), icon = Icons.Rounded.Tune, locked = !isPaid
            )
            Spacer(Modifier.height(8.dp))
            SoftButton("انصراف", onCancel, Modifier.fillMaxWidth())
        }
    }
}
