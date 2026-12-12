package com.example.phonebackuppro

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------------------------
//  Feature lists (shown on the welcome screen and the plans screen)
// ---------------------------------------------------------------------------------------------

val FREE_FEATURES = listOf(
    "پشتیبان‌گیری و بازیابی همه‌ی مخاطبین",
    "انتقال مخاطبین به گوشی دیگر (همه با هم)"
)
val BASIC_FEATURES = listOf(
    "پشتیبان‌گیری و بازیابی مخاطبین، تماس‌ها و پیامک‌ها",
    "انتخاب تکی مخاطبین و گفتگوها",
    "انتقال مستقیم مخاطبین، تماس‌ها و پیامک‌ها به گوشی دیگر (مثل SHAREit)",
    "ذخیره‌ی فایل پشتیبان در هر مسیر و اشتراک‌گذاری",
    "رمزنگاری فایل پشتیبان با AES-256"
)
val ADVANCED_FEATURES = listOf(
    "انتقال و پشتیبان تصاویر، ویدیوها، موسیقی، اسناد و برنامه‌ها",
    "مرور فایل‌ها به‌صورت تاریخ، پوشه، هنرمند و آلبوم",
    "جستجوی عمیق (تلگرام، ایتا، پوشه‌های مخفی و فایل‌های بدون پسوند)",
    "نمایش فقط یک نسخه از فایل‌های تکراری",
    "ریست فکتوری: پشتیبان کامل فایل‌ها و بازیابی با جستجوی عمیق خودکار",
    "ابزارهای بیشتر: پشتیبان خودکار، APK برنامه‌ها، تقویم و…"
)

// ---------------------------------------------------------------------------------------------
//  Building blocks
// ---------------------------------------------------------------------------------------------

/** Big tappable card of the start screens: a floating icon, a title, a line of text and optional chips. */
@Composable
fun BigChoiceCard(
    index: Int,
    title: String,
    sub: String,
    icon: ImageVector,
    primary: Boolean,
    chips: List<String> = emptyList(),
    locked: Boolean = false,
    onClick: () -> Unit
) {
    val p = pal
    val anim = LocalSettings.current?.animations != false
    val float by rememberInfiniteTransition(label = "float$index").animateFloat(
        -5f, 5f, infiniteRepeatable(tween(1800 + index * 260, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "floatY"
    )
    val shape = RoundedCornerShape(30.dp)
    val fg = if (primary) Color.White else p.text
    val dim = if (primary) Color.White.copy(alpha = 0.82f) else p.textDim
    Reveal(index) {
        Box(
            Modifier.fillMaxWidth().clip(shape)
                .background(if (primary) p.brush else androidx.compose.ui.graphics.SolidColor(p.card))
                .border(1.dp, if (primary) Color.Transparent else p.stroke, shape)
                .bounceClick(onClick = onClick)
        ) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(74.dp).offset(y = (if (anim) float else 0f).dp).clip(RoundedCornerShape(24.dp))
                        .background(if (primary) Color.White.copy(alpha = 0.22f) else p.g1.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, null, tint = if (primary) Color.White else p.g1, modifier = Modifier.size(40.dp)) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = Ty.h2.copy(fontSize = 19.sp), color = fg)
                        if (locked) { Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.Lock, null, tint = dim, modifier = Modifier.size(16.dp)) }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(sub, style = Ty.small, color = dim)
                    if (chips.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            chips.forEach {
                                Text(
                                    it, style = Ty.small.copy(fontSize = 10.sp, lineHeight = 14.sp), color = fg,
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(if (primary) Color.White.copy(alpha = 0.2f) else p.cardHigh)
                                        .padding(horizontal = 9.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Falling coloured dots for the congratulation screen. */
@Composable
fun Confetti(modifier: Modifier = Modifier) {
    val p = pal
    val t by rememberInfiniteTransition(label = "confetti").animateFloat(0f, 1f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "confettiT")
    val colors = listOf(p.g1, p.g2, p.success, p.warn, p.info, Color(0xFFEC4899))
    Canvas(modifier) {
        for (i in 0 until 38) {
            val x = ((i * 0.6180339f) % 1f) * size.width
            val speed = 0.6f + (i % 5) * 0.15f
            val y = (((t * speed) + (i * 0.173f)) % 1f) * (size.height + 40f) - 20f
            val sway = kotlin.math.sin((t * 6.28f * 2f) + i).toFloat() * 14f
            drawCircle(colors[i % colors.size].copy(alpha = 0.85f), radius = 4f + (i % 4) * 2f, center = Offset(x + sway, y))
        }
    }
}

@Composable
private fun CheckLine(text: String, on: Boolean = true) {
    val p = pal
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.padding(top = 2.dp).size(20.dp).clip(CircleShape).background(if (on) p.success.copy(alpha = 0.18f) else p.cardHigh),
            contentAlignment = Alignment.Center
        ) { Icon(if (on) Icons.Rounded.Check else Icons.Rounded.Lock, null, tint = if (on) p.success else p.textDim, modifier = Modifier.size(13.dp)) }
        Spacer(Modifier.width(10.dp))
        Text(text, style = Ty.body, color = if (on) p.text else p.textDim)
    }
}

// ---------------------------------------------------------------------------------------------
//  First run: internet + Cafe Bazaar
// ---------------------------------------------------------------------------------------------

@Composable
fun NoInternetScreen(onSettings: () -> Unit) {
    val p = pal
    val pulse by rememberInfiniteTransition(label = "nonet").animateFloat(0.85f, 1.12f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "nonetS")
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size((110 * pulse).dp).clip(CircleShape).background(p.warn.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.WifiOff, null, tint = p.warn, modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text("اینترنت روشن نیست", style = Ty.title, color = p.text)
        Spacer(Modifier.height(10.dp))
        Text(
            "برای اتصال به برنامه باید اینترنت روشن باشد تا برنامه به کافه‌بازار وصل شود و مشخص شود اشتراک پریمیوم را خریده‌اید یا نه. این بررسی فقط بار اول لازم است.",
            style = Ty.body, color = p.textDim, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        GradientButton("باز کردن تنظیمات اینترنت", onSettings, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text("به‌محض وصل شدن اینترنت، خودکار ادامه می‌دهد.", style = Ty.small, color = p.textDim)
    }
}

@Composable
fun ConnectingScreen(failed: Boolean, onRetry: () -> Unit, onSkip: () -> Unit) {
    val p = pal
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        RingProgress(-1f, Modifier.size(170.dp)) { LogoTile(70.dp) }
        Spacer(Modifier.height(26.dp))
        Text(if (failed) "اتصال به کافه‌بازار برقرار نشد" else "در حال اتصال به کافه‌بازار…", style = Ty.title, color = p.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            if (failed) "مطمئن شوید کافه‌بازار نصب و وارد حساب خود شده است، سپس دوباره تلاش کنید."
            else "در حال بررسی اشتراک شما…",
            style = Ty.body, color = p.textDim, textAlign = TextAlign.Center
        )
        if (failed) {
            Spacer(Modifier.height(22.dp))
            GradientButton("تلاش دوباره", onRetry, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            SoftButton("ادامه با نسخه‌ی رایگان", onSkip, Modifier.fillMaxWidth())
        }
    }
}

/** Congratulation (or welcome) after Bazaar answered: what the user owns now, and what the other plan adds. */
@Composable
fun WelcomeScreen(tier: Int, onContinue: () -> Unit, onPlans: () -> Unit) {
    val p = pal
    Box(Modifier.fillMaxSize()) {
        if (tier > 0) Confetti(Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))
            Reveal(0) {
                Box(Modifier.size(96.dp).clip(CircleShape).background(p.brush), contentAlignment = Alignment.Center) {
                    Icon(if (tier > 0) Icons.Rounded.Star else Icons.Rounded.Backup, null, tint = Color.White, modifier = Modifier.size(52.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Reveal(1) {
                Text(
                    when (tier) { 2 -> "تبریک! 🎉"; 1 -> "تبریک! 🎉"; else -> "خوش آمدید 👋" },
                    style = Ty.big, color = p.text, textAlign = TextAlign.Center
                )
            }
            Reveal(2) {
                Text(
                    when (tier) {
                        2 -> "شما «پلن پیشرفته» را خریداری کرده‌اید"
                        1 -> "شما «پلن ساده» را خریداری کرده‌اید"
                        else -> "شما از نسخه‌ی رایگان استفاده می‌کنید"
                    },
                    style = Ty.h2, color = p.text, textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(18.dp))
            Reveal(3) {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("همین حالا به این‌ها دسترسی دارید", style = Ty.bodyM, color = p.g1)
                        Spacer(Modifier.height(6.dp))
                        when (tier) {
                            2 -> { BASIC_FEATURES.forEach { CheckLine(it) }; ADVANCED_FEATURES.forEach { CheckLine(it) } }
                            1 -> BASIC_FEATURES.forEach { CheckLine(it) }
                            else -> FREE_FEATURES.forEach { CheckLine(it) }
                        }
                    }
                }
            }
            if (tier < 2) {
                Spacer(Modifier.height(12.dp))
                Reveal(4) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                if (tier == 1) "با «پلن پیشرفته» این‌ها هم باز می‌شود" else "با خرید پلن‌ها این‌ها هم باز می‌شود",
                                style = Ty.bodyM, color = p.warn
                            )
                            Spacer(Modifier.height(6.dp))
                            if (tier == 0) BASIC_FEATURES.forEach { CheckLine(it, on = false) }
                            ADVANCED_FEATURES.forEach { CheckLine(it, on = false) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Reveal(5) {
                Column {
                    GradientButton("ادامه", onContinue, Modifier.fillMaxWidth())
                    if (tier < 2) {
                        Spacer(Modifier.height(8.dp))
                        SoftButton(if (tier == 1) "ارتقا به پلن پیشرفته" else "مشاهده‌ی پلن‌ها", onPlans, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
//  Start screens
// ---------------------------------------------------------------------------------------------

@Composable
fun LandingScreen(
    tier: Int,
    onSimple: () -> Unit,
    onAdvanced: () -> Unit,
    onPlans: () -> Unit,
    onSettings: () -> Unit,
    onPrivacy: () -> Unit,
    onAbout: () -> Unit
) {
    val p = pal
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile(46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Phone Backup", style = Ty.h2, color = p.text)
                Text("طراحی شده توسط ${Config.DEVELOPER}", style = Ty.small, color = p.textDim)
            }
            Text(
                when (tier) { 2 -> "پیشرفته"; 1 -> "ساده"; else -> "رایگان" },
                style = Ty.smallM.copy(fontSize = 11.sp), color = if (tier > 0) Color.White else p.textDim,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (tier > 0) p.brush else androidx.compose.ui.graphics.SolidColor(p.cardHigh))
                    .bounceClick(onClick = onPlans).padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
        Spacer(Modifier.height(26.dp))
        Reveal(0) { Text("چه نوع پشتیبانی می‌خواهید؟", style = Ty.title, color = p.text) }
        Reveal(1) { Text("یکی را انتخاب کنید؛ هر وقت خواستید می‌توانید برگردید.", style = Ty.small, color = p.textDim) }
        Spacer(Modifier.height(18.dp))
        BigChoiceCard(
            2, "پشتیبان ساده", "مخاطبین، تماس‌ها و پیامک‌ها", Icons.Rounded.Backup, primary = false,
            chips = listOf("مخاطبین رایگان", "تماس و پیامک: پلن ساده"), onClick = onSimple
        )
        Spacer(Modifier.height(14.dp))
        BigChoiceCard(
            3, "پشتیبان پیشرفته", "همه‌چیز: عکس، ویدیو، موسیقی، اسناد، برنامه‌ها + مخاطبین، تماس و پیامک",
            Icons.Rounded.Tune, primary = true, chips = listOf("جستجوی عمیق", "ریست فکتوری"), locked = tier < 2, onClick = onAdvanced
        )
        Spacer(Modifier.height(22.dp))
        Reveal(5) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SmallAction(Icons.Rounded.Star, "پلن‌ها", onPlans)
                SmallAction(Icons.Rounded.Security, "حریم خصوصی و دسترسی‌ها", onPrivacy)
                SmallAction(Icons.Rounded.Settings, "تنظیمات", onSettings)
                SmallAction(Icons.Rounded.Info, "درباره", onAbout)
            }
        }
    }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val p = pal
    Column(Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).bounceClick(onClick = onClick).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(p.cardHigh), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.g1, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = Ty.small.copy(fontSize = 10.sp, lineHeight = 14.sp), color = p.textDim, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
fun GoalScreen(advanced: Boolean, onBack: () -> Unit, onTransfer: () -> Unit, onReset: () -> Unit, onTools: (() -> Unit)?) {
    val p = pal
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        TopBar(if (advanced) "پشتیبان پیشرفته" else "پشتیبان ساده", onBack)
        Column(Modifier.padding(horizontal = 20.dp)) {
            Reveal(0) { Text("می‌خواهید چه کار کنید؟", style = Ty.h2, color = p.text) }
            Spacer(Modifier.height(14.dp))
            BigChoiceCard(
                1, "انتقال به گوشی دیگر", "ارسال و دریافت مستقیم بین دو گوشی، بدون اینترنت (مثل SHAREit)",
                Icons.Rounded.SwapHoriz, primary = true, chips = listOf("QR", "Wi-Fi Direct", "رمزنگاری"), onClick = onTransfer
            )
            Spacer(Modifier.height(14.dp))
            BigChoiceCard(
                2, "ریست فکتوری این گوشی", "یک فایل پشتیبان بسازید؛ بعد از ریست با جستجوی عمیق خودکار پیدایش می‌کنیم",
                Icons.Rounded.RestartAlt, primary = false, chips = listOf("ساخت فایل", "جستجوی عمیق"), onClick = onReset
            )
            if (onTools != null) {
                Spacer(Modifier.height(14.dp))
                BigChoiceCard(
                    3, "ابزارهای بیشتر", "پشتیبان خودکار، APK برنامه‌ها، تقویم، تکراری‌ها و سطل بازیافت",
                    Icons.Rounded.Tune, primary = false, onClick = onTools
                )
            }
        }
    }
}

@Composable
fun TransferHomeScreen(onBack: () -> Unit, onSend: () -> Unit, onReceive: () -> Unit) {
    val p = pal
    val pulse by rememberInfiniteTransition(label = "th").animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "thT")
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar("انتقال به گوشی دیگر", onBack)
        Column(Modifier.weight(1f).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                BigRound("ارسال", Icons.Rounded.Send, p.g1, pulse, onSend)
                BigRound("دریافت", Icons.Rounded.FileDownload, p.success, (pulse + 0.5f) % 1f, onReceive)
            }
            Spacer(Modifier.height(36.dp))
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("چطور کار می‌کند؟", style = Ty.bodyM, color = p.text)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "۱) در گوشی قدیمی «ارسال» و در گوشی جدید «دریافت» را بزنید.\n۲) فرستنده یک شبکه‌ی Wi-Fi مستقیم و امن می‌سازد و QR نشان می‌دهد.\n۳) گیرنده QR را اسکن می‌کند و فایل‌ها بدون اینترنت و رمزنگاری‌شده منتقل می‌شوند.",
                        style = Ty.small, color = p.textDim
                    )
                }
            }
        }
    }
}

@Composable
private fun BigRound(label: String, icon: ImageVector, color: Color, t: Float, onClick: () -> Unit) {
    val p = pal
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(color.copy(alpha = (1f - t) * 0.35f), radius = size.minDimension / 2 * (0.62f + 0.38f * t))
            }
            Box(
                Modifier.size(100.dp).clip(CircleShape).background(color).bounceClick(onClick = onClick),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(44.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = Ty.h2, color = p.text)
    }
}

@Composable
fun ResetHomeScreen(advanced: Boolean, onBack: () -> Unit, onCreate: () -> Unit, onRestore: () -> Unit) {
    val p = pal
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        TopBar("ریست فکتوری", onBack)
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                if (advanced) "قبل از ریست: فایل‌ها و اطلاعات را انتخاب کنید و پشتیبان را در حافظه‌ی خارجی یا هر پوشه‌ای که می‌خواهید بگذارید. بعد از ریست: جستجوی عمیق پشتیبان را خودکار پیدا می‌کند."
                else "قبل از ریست: یک فایل پشتیبان از مخاطبین، تماس‌ها و پیامک‌ها بسازید و هر جا خواستید بفرستید. بعد از ریست: جستجوی عمیق فایل را خودکار پیدا می‌کند.",
                style = Ty.small, color = p.textDim
            )
            Spacer(Modifier.height(16.dp))
            BigChoiceCard(1, "ساخت فایل پشتیبان", "قبل از ریست فکتوری", Icons.Rounded.Backup, primary = true, onClick = onCreate)
            Spacer(Modifier.height(14.dp))
            BigChoiceCard(2, "ورود فایل پشتیبان", "بعد از ریست؛ با جستجوی عمیق خودکار", Icons.Rounded.Search, primary = false, chips = listOf("جستجوی عمیق"), onClick = onRestore)
        }
    }
}

// ---------------------------------------------------------------------------------------------
//  Plans (no prices here: Cafe Bazaar shows the price and does the payment)
// ---------------------------------------------------------------------------------------------

@Composable
fun PlansScreen(plan: PlanManager, billing: BillingManager, highlightPro: Boolean, onBack: () -> Unit) {
    val p = pal
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        TopBar("پلن‌ها", onBack)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("قیمت و پرداخت داخل کافه‌بازار نمایش داده می‌شود. خرید یک‌بار انجام می‌شود و با حساب بازارتان روی هر گوشی قابل بازیابی است.", style = Ty.small, color = p.textDim)
            PlanCard(
                "پلن ساده", FREE_FEATURES.take(0) + BASIC_FEATURES, owned = plan.isPaid, primary = !highlightPro,
                button = if (plan.isPaid) "فعال است ✓" else "خرید پلن ساده", enabled = !plan.isPaid && !billing.working
            ) { billing.buy(Config.PREMIUM_SKU) }
            PlanCard(
                "پلن پیشرفته", listOf("همه‌ی امکانات پلن ساده") + ADVANCED_FEATURES, owned = plan.isPro, primary = highlightPro,
                button = if (plan.isPro) "فعال است ✓" else if (plan.isPaid && Config.PRO_UPGRADE_SKU.isNotBlank()) "ارتقا به پلن پیشرفته" else "خرید پلن پیشرفته",
                enabled = !plan.isPro && !billing.working
            ) { billing.buy(if (plan.isPaid && Config.PRO_UPGRADE_SKU.isNotBlank()) Config.PRO_UPGRADE_SKU else Config.PRO_SKU) }
            SoftButton("بررسی دوباره‌ی خرید (بازیابی)", { billing.restore() }, Modifier.fillMaxWidth())
            if (billing.working) Text("در حال ارتباط با کافه‌بازار…", style = Ty.small, color = p.textDim)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PlanCard(title: String, features: List<String>, owned: Boolean, primary: Boolean, button: String, enabled: Boolean, onBuy: () -> Unit) {
    val p = pal
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(p.card).border(if (primary) 2.dp else 1.dp, if (primary) p.g1 else p.stroke, shape).padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Ty.h2, color = p.text, modifier = Modifier.weight(1f))
            if (owned) Text("فعال", style = Ty.smallM, color = Color.White, modifier = Modifier.clip(RoundedCornerShape(50)).background(p.success).padding(horizontal = 10.dp, vertical = 2.dp))
        }
        Spacer(Modifier.height(8.dp))
        features.forEach { CheckLine(it) }
        Spacer(Modifier.height(12.dp))
        if (enabled) GradientButton(button, onBuy, Modifier.fillMaxWidth()) else SoftButton(button, {}, Modifier.fillMaxWidth())
    }
}

// ---------------------------------------------------------------------------------------------
//  Privacy and permissions: why every permission is asked
// ---------------------------------------------------------------------------------------------

private class PermInfo(val title: String, val tech: String, val why: String, val whenAsked: String)

private val PERMS_INFO = listOf(
    PermInfo("مخاطبین", "READ_CONTACTS / WRITE_CONTACTS", "خواندن مخاطبین برای ساختن پشتیبان یا ارسال به گوشی دیگر، و نوشتن آن‌ها هنگام بازیابی.", "وقتی بخش «مخاطبین» را باز می‌کنید."),
    PermInfo("تاریخچه‌ی تماس‌ها", "READ_CALL_LOG / WRITE_CALL_LOG", "خواندن تماس‌ها برای پشتیبان/انتقال و برگرداندن آن‌ها هنگام بازیابی.", "وقتی بخش «تماس‌ها» را باز می‌کنید."),
    PermInfo("پیامک‌ها", "READ_SMS + نقش «برنامه‌ی پیش‌فرض پیامک»", "خواندن پیامک برای پشتیبان/انتقال. اندروید برای نوشتن پیامک‌ها هنگام بازیابی فقط به برنامه‌ی پیش‌فرض پیامک اجازه می‌دهد؛ بعد از بازیابی برنامه‌ی قبلی را برمی‌گردانید.", "وقتی بخش «پیامک‌ها» را باز می‌کنید و موقع بازیابی."),
    PermInfo("تصاویر، ویدیوها و صدا", "READ_MEDIA_IMAGES / VIDEO / AUDIO", "نمایش فهرست و پیش‌نمایش رسانه‌ها برای انتخاب و انتقال.", "وقتی تب تصاویر، ویدیوها یا موسیقی را باز می‌کنید."),
    PermInfo("دسترسی به همه‌ی فایل‌ها", "MANAGE_EXTERNAL_STORAGE", "فقط برای «جستجوی عمیق»: دیدن پوشه‌های مخفی و پوشه‌های پیام‌رسان‌ها (تلگرام، ایتا…)، اسناد و فایل‌های بدون پسوند. فایل‌ها فقط روی همین گوشی فهرست می‌شوند.", "فقط وقتی «جستجوی عمیق» را می‌زنید؛ از صفحه‌ی تنظیمات سیستم داده می‌شود."),
    PermInfo("فهرست برنامه‌های نصب‌شده", "QUERY_ALL_PACKAGES", "نمایش برنامه‌ها در تب «برنامه‌ها» تا فایل APK آن‌ها را انتقال یا پشتیبان بگیرید.", "فقط در حالت پیشرفته."),
    PermInfo("نصب برنامه", "REQUEST_INSTALL_PACKAGES", "نصب دوباره‌ی APKهای پشتیبان‌گرفته‌شده. هر بار خود سیستم از شما تأیید می‌گیرد.", "فقط وقتی نصب دوباره‌ی برنامه را بزنید."),
    PermInfo("دوربین", "CAMERA", "فقط برای اسکن QR گوشی فرستنده. تصویر ذخیره یا ارسال نمی‌شود.", "وقتی در بخش «دریافت» اسکن را شروع می‌کنید."),
    PermInfo("دستگاه‌های نزدیک / موقعیت", "NEARBY_WIFI_DEVICES (اندروید ۱۳+) یا ACCESS_FINE_LOCATION (قدیمی‌تر)، ACCESS_WIFI_STATE، CHANGE_WIFI_STATE", "اندروید برای ساخت شبکه‌ی Wi-Fi Direct بین دو گوشی این اجازه را می‌خواهد. موقعیت مکانی شما خوانده یا ذخیره نمی‌شود.", "وقتی «ارسال» را به گوشی دیگر می‌زنید."),
    PermInfo("وضعیت شبکه و اینترنت", "ACCESS_NETWORK_STATE، INTERNET", "بار اول برای بررسی روشن بودن اینترنت و اتصال به کافه‌بازار (تشخیص خرید). انتقال بین دو گوشی از اینترنت استفاده نمی‌کند و فقط با شبکه‌ی محلی انجام می‌شود.", "هنگام اجرا."),
    PermInfo("تقویم", "READ_CALENDAR / WRITE_CALENDAR", "خروجی گرفتن و بازیابی رویدادهای تقویم (ابزارهای پیشرفته).", "فقط با انتخاب خودتان."),
    PermInfo("اعلان و سرویس پیش‌زمینه", "POST_NOTIFICATIONS، FOREGROUND_SERVICE (dataSync)", "نمایش پیشرفت پشتیبان‌های طولانی تا با بستن برنامه متوقف نشوند.", "هنگام شروع کار طولانی."),
    PermInfo("پرداخت کافه‌بازار", "PAY_THROUGH_BAZAAR", "خرید و تشخیص پلن‌ها. پرداخت فقط داخل کافه‌بازار انجام می‌شود و برنامه به اطلاعات بانکی شما دسترسی ندارد.", "هنگام خرید و بررسی اشتراک.")
)

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val p = pal
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        TopBar("حریم خصوصی و دسترسی‌ها", onBack)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("اطلاعات شما مال خودتان است", style = Ty.h2, color = p.text)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• هیچ سروری برای ذخیره‌ی مخاطبین، پیامک، تماس یا فایل‌های شما وجود ندارد.\n" +
                            "• انتقال بین دو گوشی مستقیم و بدون اینترنت است و با AES-256-GCM و یک کد یک‌بارمصرف رمزنگاری می‌شود.\n" +
                            "• فایل پشتیبان فقط در جایی ذخیره می‌شود که خودتان انتخاب کنید.\n" +
                            "• هیچ تبلیغ، ردیاب یا تحلیل‌گری در برنامه نیست.\n" +
                            "• هر دسترسی فقط وقتی خواسته می‌شود که همان قابلیت را باز کنید، همراه با توضیح. می‌توانید هر زمان از تنظیمات اندروید آن را بگیرید.",
                        style = Ty.body, color = p.textDim
                    )
                }
            }
            Text("چرا هر دسترسی لازم است؟", style = Ty.h2, color = p.text, modifier = Modifier.padding(top = 6.dp))
            PERMS_INFO.forEach { i ->
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(i.title, style = Ty.bodyM, color = p.text)
                        Text(i.tech, style = Ty.small, color = p.g1)
                        Spacer(Modifier.height(4.dp))
                        Text(i.why, style = Ty.small, color = p.textDim)
                        Spacer(Modifier.height(2.dp))
                        Text("زمان درخواست: ${i.whenAsked}", style = Ty.small, color = p.textDim)
                    }
                }
            }
            Text("متن کامل سیاست حریم خصوصی در صفحه‌ی برنامه در کافه‌بازار و مخزن پروژه (store/privacy-policy-fa.md) موجود است.", style = Ty.small, color = p.textDim)
            Spacer(Modifier.height(16.dp))
        }
    }
}
