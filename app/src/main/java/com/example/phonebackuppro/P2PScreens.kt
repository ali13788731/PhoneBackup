package com.example.phonebackuppro

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Expanding rings: "searching for receivers", like the radar of SHAREit. */
@Composable
private fun Radar(modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    val p = pal
    val t by rememberInfiniteTransition(label = "radar").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "radarT")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2
            for (i in 0..2) {
                val f = (t + i / 3f) % 1f
                drawCircle(p.g1.copy(alpha = (1f - f) * 0.45f), radius = maxR * (0.35f + 0.65f * f), center = Offset(center.x, center.y), style = Stroke(3f))
            }
        }
        content()
    }
}

@Composable
private fun KeepScreenOn() {
    val v = LocalView.current
    DisposableEffect(Unit) { v.keepScreenOn = true; onDispose { v.keepScreenOn = false } }
}

/** Ring + speed + counters while files are moving (shared by sender and receiver). */
@Composable
private fun TransferProgress() {
    val p = pal
    RingProgress(P2P.progress, Modifier.size(200.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${(P2P.progress * 100).toInt().fa()}٪", style = Ty.big, color = p.text)
            Text(if (P2P.speed > 0) formatSize(P2P.speed) + "/s" else "…", style = Ty.small, color = p.textDim)
        }
    }
    Spacer(Modifier.height(16.dp))
    Text("${P2P.doneFiles.fa()} از ${P2P.totalFiles.fa()} مورد • ${formatSize(P2P.doneBytes)} از ${formatSize(P2P.totalBytes)}", style = Ty.bodyM, color = p.text)
    Spacer(Modifier.height(4.dp))
    Text(P2P.current, style = Ty.small, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(12.dp))
    ShimmerBar(P2P.progress, Modifier.fillMaxWidth())
}

@Composable
private fun ResultBlock(onDone: () -> Unit, ok: Boolean, extra: @Composable () -> Unit = {}) {
    val p = pal
    ResultMark(ok, Modifier.size(96.dp))
    Spacer(Modifier.height(14.dp))
    Text(P2P.message, style = Ty.h2, color = p.text, textAlign = TextAlign.Center)
    if (P2P.failedFiles > 0) Text("${P2P.failedFiles.fa()} فایل خوانده نشد و رد شد.", style = Ty.small, color = p.warn)
    extra()
    Spacer(Modifier.height(18.dp))
    GradientButton(if (ok) "پایان" else "بازگشت", onDone, Modifier.fillMaxWidth())
}

// ===================================================================================== sender screen

@Composable
fun SendScreen(onBack: () -> Unit) {
    val p = pal
    KeepScreenOn()
    val back = { P2P.cancel(); P2P.dismiss(); onBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("ارسال", back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (P2P.phase) {
                P2P.Phase.PREPARING, P2P.Phase.IDLE -> {
                    Spacer(Modifier.height(40.dp))
                    Radar(Modifier.size(240.dp)) { LogoTile(84.dp) }
                    Spacer(Modifier.height(20.dp))
                    Text(P2P.message.ifEmpty { "در حال آماده‌سازی…" }, style = Ty.bodyM, color = p.text, textAlign = TextAlign.Center)
                }
                P2P.Phase.WAITING, P2P.Phase.CONNECTING -> {
                    Text("QR من را اسکن کنید", style = Ty.h2, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(P2P.message, style = Ty.small, color = p.textDim, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    val link = P2P.link
                    Radar(Modifier.size(300.dp)) {
                        if (link != null) {
                            val bmp = remember(link) { Transfer.qr(link, 600) }
                            Image(bmp.asImageBitmap(), null, Modifier.size(210.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(8.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (P2P.ssidShown.isNotEmpty()) Text("شبکه: ${P2P.ssidShown}", style = Ty.bodyM, color = p.text)
                            Text("کد: ${P2P.codeShown}", style = Ty.bodyM, color = p.g1)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (P2P.peerConnected) "گوشی دیگر وصل شد…" else "در حال جستجوی گیرنده…",
                                style = Ty.small, color = p.textDim
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SoftButton("لغو", back, Modifier.fillMaxWidth())
                }
                P2P.Phase.TRANSFERRING -> {
                    Spacer(Modifier.height(24.dp))
                    TransferProgress()
                    Spacer(Modifier.height(18.dp))
                    SoftButton("لغو", back, Modifier.fillMaxWidth())
                }
                P2P.Phase.DONE -> { Spacer(Modifier.height(40.dp)); ResultBlock(back, true) }
                P2P.Phase.FAILED -> { Spacer(Modifier.height(40.dp)); ResultBlock(back, false) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// =================================================================================== receiver screen

@Composable
fun ReceiveScreen(vm: MainViewModel, cameraGranted: Boolean, onNeedCamera: () -> Unit, onBack: () -> Unit) {
    val p = pal
    val ctx = LocalContext.current
    KeepScreenOn()
    var manual by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    val back = { P2P.cancel(); P2P.dismiss(); onBack() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("دریافت", back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (P2P.phase) {
                P2P.Phase.IDLE -> {
                    Text("QR گوشی فرستنده را اسکن کنید", style = Ty.h2, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text("در گوشی دیگر «ارسال» را بزنید، فایل‌ها را انتخاب کنید و QR نمایش‌داده‌شده را اینجا اسکن کنید.", style = Ty.small, color = p.textDim, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    if (!manual) {
                        if (cameraGranted) {
                            Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(24.dp)).border(2.dp, p.g1, RoundedCornerShape(24.dp))) {
                                QrScanner { text ->
                                    val w = P2P.Wire.parse(text)
                                    if (w != null) { P2P.startReceive(ctx, w); true } else { bad = true; false }
                                }
                            }
                            if (bad) Text("این QR مربوط به Phone Backup نیست.", style = Ty.small, color = p.warn)
                        } else {
                            AppCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "برای اسکن QR به دوربین نیاز داریم. تصویر دوربین فقط روی صفحه تحلیل می‌شود تا QR خوانده شود؛ هیچ عکسی ذخیره یا ارسال نمی‌شود.",
                                        style = Ty.body, color = p.text, textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    GradientButton("اجازه‌ی دوربین", onNeedCamera, Modifier.fillMaxWidth())
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        SoftButton("ورود دستی (هر دو گوشی به یک Wi-Fi)", { manual = true }, Modifier.fillMaxWidth())
                    } else {
                        OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("آدرس گوشی فرستنده") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(port, { port = it.filter { c -> c.isDigit() }.take(5) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("درگاه") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(code, { code = it.take(12) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("کد ۸ نویسه‌ای") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
                        Spacer(Modifier.height(12.dp))
                        GradientButton("اتصال", {
                            val w = P2P.Wire.parse("pbp://t?s=&k=&h=${host.trim()}&p=${port.trim()}&c=${code.trim().uppercase()}")
                            if (w != null) P2P.startReceive(ctx, w) else bad = true
                        }, Modifier.fillMaxWidth())
                        if (bad) Text("آدرس، درگاه یا کد درست نیست.", style = Ty.small, color = p.warn)
                        Spacer(Modifier.height(8.dp))
                        SoftButton("بازگشت به اسکن QR", { manual = false; bad = false }, Modifier.fillMaxWidth())
                    }
                }
                P2P.Phase.PREPARING, P2P.Phase.WAITING, P2P.Phase.CONNECTING -> {
                    Spacer(Modifier.height(40.dp))
                    Radar(Modifier.size(240.dp)) { LogoTile(84.dp) }
                    Spacer(Modifier.height(20.dp))
                    Text(P2P.message, style = Ty.bodyM, color = p.text, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    SoftButton("لغو", back, Modifier.fillMaxWidth())
                }
                P2P.Phase.TRANSFERRING -> {
                    Spacer(Modifier.height(24.dp))
                    TransferProgress()
                    Spacer(Modifier.height(18.dp))
                    SoftButton("لغو", back, Modifier.fillMaxWidth())
                }
                P2P.Phase.DONE -> {
                    Spacer(Modifier.height(30.dp))
                    val data = P2P.receivedData
                    ResultBlock({ P2P.dismiss(); onBack() }, true) {
                        Spacer(Modifier.height(6.dp))
                        Text(P2P.savedNote, style = Ty.small, color = p.textDim, textAlign = TextAlign.Center)
                        if (data != null) {
                            Spacer(Modifier.height(12.dp))
                            GradientButton("بازیابی مخاطبین / تماس‌ها / پیامک‌های دریافت‌شده", {
                                vm.acceptReceived(data); P2P.receivedData = null; P2P.dismiss(); onBack()
                            }, Modifier.fillMaxWidth())
                        }
                    }
                }
                P2P.Phase.FAILED -> { Spacer(Modifier.height(40.dp)); ResultBlock({ P2P.dismiss() }, false) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ============================================================================================ scanner

/** Camera preview that decodes QR codes with ZXing (no Google services needed). Reports the first code only once. */
@Composable
fun QrScanner(onResult: (String) -> Boolean) {
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val fired = remember { AtomicBoolean(false) }
    val reader = remember {
        MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
        }
    }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { provider?.unbindAll() }
            executor.shutdown()
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            val pv = PreviewView(c)
            val fut = ProcessCameraProvider.getInstance(c)
            fut.addListener({
                try {
                    val cp = fut.get()
                    provider = cp
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                    val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analysis.setAnalyzer(executor) { img: ImageProxy ->
                        try {
                            if (!fired.get()) {
                                val plane = img.planes[0]
                                val buf = plane.buffer
                                val data = ByteArray(buf.remaining())
                                buf.get(data)
                                val src = PlanarYUVLuminanceSource(data, plane.rowStride, img.height, 0, 0, img.width, img.height, false)
                                val res = try { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src))) } catch (_: NotFoundException) { null }
                                if (res != null && fired.compareAndSet(false, true)) {
                                    pv.post { if (!onResult(res.text)) fired.set(false) }
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            reader.reset()
                            img.close()
                        }
                    }
                    cp.unbindAll()
                    cp.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (_: Exception) { }
            }, ContextCompat.getMainExecutor(c))
            pv
        }
    )
}
