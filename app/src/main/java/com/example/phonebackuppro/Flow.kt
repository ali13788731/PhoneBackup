package com.example.phonebackuppro

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// destinations
private const val D_LANDING = 0
private const val D_GOAL = 1
private const val D_TRANSFER = 2
private const val D_PICK = 3
private const val D_SEND = 4
private const val D_RECEIVE = 5
private const val D_RESET = 6
private const val D_RESTORE = 7
private const val D_PLANS = 8
private const val D_SETTINGS = 9
private const val D_ABOUT = 10
private const val D_PRIVACY = 11
private const val D_TOOLS = 12
private const val D_FILES = 13
private const val D_OEM = 14
private const val D_HISTORY = 15

private val DATA_PERMS = arrayOf(
    Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
    Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
    Manifest.permission.READ_SMS
)

private fun secPerms(s: Section): Array<String> = when (s) {
    Section.CONTACTS -> arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
    Section.CALLS -> arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
    Section.SMS -> arrayOf(Manifest.permission.READ_SMS)
}

private fun mediaPerms(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO
    ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

/** Live "is the internet on" flag. */
@Composable
private fun rememberOnline(): State<Boolean> {
    val ctx = LocalContext.current
    val cm = remember { ctx.getSystemService(ConnectivityManager::class.java) }
    fun now(): Boolean {
        val n = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
    val st = remember { mutableStateOf(now()) }
    DisposableEffect(Unit) {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { st.value = now() }
            override fun onLost(network: Network) { st.value = now() }
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) { st.value = now() }
        }
        try { cm.registerDefaultNetworkCallback(cb) } catch (_: Exception) { }
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }
    return st
}

private fun toFound(ctx: Context, it: PickItem): FoundFile {
    val abs = it.file?.absolutePath ?: it.path
    var label = "internal"
    var rel = abs.trimStart('/')
    val root = FileScanner.roots(ctx).firstOrNull { (_, f) -> abs.startsWith(f.absolutePath + "/") }
    if (root != null) { label = root.first; rel = abs.removePrefix(root.second.absolutePath + "/") }
    if (it.cat == PCat.APPS && it.id.startsWith("app:")) { label = "internal"; rel = "PhoneBackupPro/Apps/${it.pkg}.apk" }
    return FoundFile("$label/$rel", it.size, it.date, FileScanner.kindOf(it.name) ?: FileKind.OTHER, it.file, it.uri, it.hidden)
}

/**
 * The whole app after the splash: first-run internet + Bazaar check, congratulation, the two big choices, and every
 * flow behind them (SHAREit-like transfer, reset backup / restore, plans, privacy...).
 */
@Composable
fun FlowRoot(vm: MainViewModel, adv: AdvancedViewModel, lib: LibraryViewModel, rs: RestoreSearch, billing: BillingManager, onSplashDone: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val anim = vm.settings.animations
    val online by rememberOnline()
    val flowPrefs = remember { ctx.getSharedPreferences("flow", Context.MODE_PRIVATE) }

    var splashDone by rememberSaveable { mutableStateOf(false) }
    var skipGate by rememberSaveable { mutableStateOf(false) }
    var welcomeDone by rememberSaveable { mutableStateOf(false) }
    var stackS by rememberSaveable { mutableStateOf("") }
    var purpose by rememberSaveable { mutableIntStateOf(0) }       // 0 = send to another phone, 1 = factory-reset backup
    var highlightPro by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    val stack = if (stackS.isEmpty()) emptyList() else stackS.split(",").mapNotNull { it.toIntOrNull() }
    val top = stack.lastOrNull() ?: D_LANDING
    fun push(d: Int) { stackS = (stack + d).joinToString(",") }
    fun pop() {
        if (top == D_SEND || top == D_RECEIVE) { P2P.cancel(); P2P.dismiss() }
        stackS = stack.dropLast(1).joinToString(",")
    }
    fun openPlans(pro: Boolean) { highlightPro = pro; push(D_PLANS) }

    var rationale by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    fun withRationale(title: String, text: String, go: () -> Unit) { rationale = Triple(title, text, go) }
    var saveFor by remember { mutableStateOf<ExportRequest?>(null) }
    var pendingReq by remember { mutableStateOf<ExportRequest?>(null) }
    var pendingBackup by remember { mutableStateOf<DataChoice?>(null) }
    var pendingRestoreFiles by remember { mutableStateOf(false) }

    fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun secGranted(s: Section) = secPerms(s).all { has(it) }
    val mediaGranted = run { tick.hashCode(); mediaPerms().all { has(it) } }
    val cameraGranted = run { tick.hashCode(); has(Manifest.permission.CAMERA) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++; billing.refresh() }
    LaunchedEffect(Unit) { vm.checkUpdate() }
    LaunchedEffect(online) { if (online && !vm.plan.checkedBefore() && !billing.checkDone) billing.recheck() }
    LaunchedEffect(vm.plan.isPaid) { if (vm.plan.isPaid) androidx.core.app.NotificationManagerCompat.from(ctx).cancel(Notifier.ID_PROMO) }
    LaunchedEffect(top, tick) { if (top == D_PICK && Section.values().any { secGranted(it) }) vm.load() }

    // ---- permission plumbing ----
    var permCb by remember { mutableStateOf<((Map<String, Boolean>) -> Unit)?>(null) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        permCb?.invoke(r); permCb = null; tick++
    }
    fun requestPerms(perms: Array<String>, then: (Boolean) -> Unit) {
        permCb = { r -> then(perms.all { r[it] == true || has(it) }) }
        permLauncher.launch(perms)
    }
    fun openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", ctx.packageName, null))
            runCatching { ctx.startActivity(i) }.onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
        }
    }
    fun askAllFiles() = withRationale(
        "دسترسی به همه‌ی فایل‌ها",
        "برای جستجوی عمیق (پوشه‌های مخفی، تلگرام، ایتا، اسناد و فایل‌های بدون پسوند) اندروید باید این دسترسی را در صفحه‌ی تنظیمات به برنامه بدهد. فقط برای پیدا کردن فایل‌ها روی همین گوشی است؛ هیچ فایلی بدون انتخاب شما جایی ارسال نمی‌شود."
    ) { openAllFilesSettings() }
    fun askSection(s: Section) {
        val (t, x) = when (s) {
            Section.CONTACTS -> "دسترسی به مخاطبین" to "برای نمایش مخاطبین و ساختن پشتیبان یا ارسال آن‌ها به گوشی دیگر (و نوشتن‌شان هنگام بازیابی) به این دسترسی نیاز داریم. اطلاعات فقط روی همین گوشی خوانده می‌شود."
            Section.CALLS -> "دسترسی به تاریخچه‌ی تماس‌ها" to "برای پشتیبان‌گیری/انتقال تماس‌ها و برگرداندن‌شان هنگام بازیابی. اطلاعات فقط روی همین گوشی خوانده می‌شود."
            Section.SMS -> "دسترسی به پیامک‌ها" to "برای پشتیبان‌گیری/انتقال پیامک‌ها. (برای نوشتن پیامک هنگام بازیابی، اندروید جداگانه فقط اجازه‌ی «برنامه‌ی پیش‌فرض پیامک» را می‌خواهد.)"
        }
        withRationale(t, x) { requestPerms(secPerms(s)) { ok -> if (ok) vm.load() } }
    }
    fun askMedia() = withRationale(
        "دسترسی به تصاویر، ویدیوها و صدا",
        "برای نمایش فهرست و پیش‌نمایش رسانه‌ها تا انتخاب و منتقل کنید. برنامه فقط روی همین گوشی می‌خواند و چیزی را بدون انتخاب شما جایی نمی‌فرستد."
    ) { requestPerms(mediaPerms()) { } }
    fun askCamera() = withRationale(
        "دسترسی به دوربین",
        "فقط برای اسکن QR گوشی فرستنده. تصویر دوربین فقط روی صفحه تحلیل می‌شود؛ هیچ عکسی ذخیره یا ارسال نمی‌شود."
    ) { requestPerms(arrayOf(Manifest.permission.CAMERA)) { } }
    fun ensureWrite(then: () -> Unit) {
        val need = DATA_PERMS.filter { !has(it) }
        if (need.isEmpty()) then()
        else withRationale(
            "اجازه‌ی بازیابی اطلاعات",
            "برای نوشتن مخاطبین، تماس‌ها و پیامک‌های فایل پشتیبان در این گوشی به این دسترسی‌ها نیاز داریم. فقط همان چیزی که شما در پنجره‌ی بازیابی تأیید کنید نوشته می‌شود."
        ) { requestPerms(need.toTypedArray()) { ok -> if (ok) then() else vm.message = "بدون این دسترسی‌ها بازیابی ممکن نیست." } }
    }

    // ---- launchers ----
    val onSaved = { uri: Uri? ->
        val req = pendingReq; pendingReq = null
        if (uri != null && req != null) vm.export(req, Target.Custom(uri))
    }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), onSaved)
    val saveVcf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard"), onSaved)
    val saveEnc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), onSaved)
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) vm.openBackupFile(uri) }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.runImport() }
    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) adv.export(Act.CALENDAR) else adv.result = "بدون دسترسی به تقویم، خروجی گرفته نمی‌شود."
    }
    val calendarRestoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) adv.restoreCalendar() else adv.result = "بدون دسترسی به تقویم، بازیابی انجام نمی‌شود."
    }

    fun runAdvancedBackup(ch: DataChoice) {
        val tree = adv.folder ?: return
        val files = lib.selected.toList()
        JobRunner.start(ctx, "پشتیبان‌گیری پیشرفته") { report ->
            var dataNote = ""
            if (ch.sections.isNotEmpty()) {
                val d = vm.subset(ExportRequest(ch.sections, ch.keys))
                val bo = ByteArrayOutputStream()
                Codec.writeJson(bo, d, ch.sections) { }
                var bytes = bo.toByteArray()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                var name = "PhoneBackupPro_data_$stamp.json"
                var mime = "application/json"
                val pwd = if (vm.encOn) BackupSecrets.get(ctx) else null
                if (pwd != null) { bytes = BackupCrypto.encrypt(bytes, pwd); name = "PhoneBackupPro_data_$stamp.pbpenc"; mime = "application/octet-stream" }
                val ok = FileBackup.writeRaw(ctx, tree, name, mime, bytes)
                dataNote = if (ok) "اطلاعات (مخاطبین/تماس/پیامک) ذخیره شد: $name\n" else "ذخیره‌ی اطلاعات مخاطبین/تماس/پیامک ناموفق بود.\n"
            }
            if (files.isEmpty()) dataNote.ifEmpty { "چیزی برای پشتیبان انتخاب نشده بود." }
            else {
                val r = FileBackup.backup(ctx, tree, files.map { toFound(ctx, it) }, emptySet(), report) { JobRunner.cancel }
                dataNote + "کپی‌شده: ${r.done.fa()} • ردشده: ${r.skipped.fa()} • ناموفق: ${r.failed.fa()}\nحجم: ${formatSize(r.bytes)}" +
                    if (JobRunner.cancel) "\nمتوقف شد؛ دفعه‌ی بعد از همین‌جا ادامه می‌دهد." else ""
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val ch = pendingBackup
        val restoreFiles = pendingRestoreFiles
        pendingBackup = null; pendingRestoreFiles = false
        if (uri != null) {
            adv.chooseFolder(uri)
            if (restoreFiles) adv.restoreFiles()
            else if (ch != null) runAdvancedBackup(ch)
        }
    }

    fun startRestore() {
        if (vm.needsSmsRole()) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_SMS))
        } else vm.runImport()
    }

    fun clearPick() {
        lib.clearSelection()
        Section.values().forEach { vm.setSelection(it, emptySet()) }
    }

    fun sendNow(ch: DataChoice) {
        val go = {
            scope.launch {
                val blob = if (ch.sections.isEmpty()) null else withContext(Dispatchers.Default) {
                    val d = vm.subset(ExportRequest(ch.sections, ch.keys))
                    val bo = ByteArrayOutputStream()
                    Codec.writeJson(bo, d, ch.sections) { }
                    bo.toByteArray()
                }
                P2P.startSend(ctx, lib.selected.toList(), blob)
                push(D_SEND)
            }
            Unit
        }
        val need = P2P.senderPermissions().filter { !has(it) }
        if (need.isEmpty()) go()
        else withRationale(
            "اتصال مستقیم دو گوشی",
            if (Build.VERSION.SDK_INT >= 33) "برای ساختن شبکه‌ی Wi-Fi مستقیم بین دو گوشی اندروید اجازه‌ی «دستگاه‌های نزدیک» را می‌خواهد. موقعیت مکانی شما خوانده یا ذخیره نمی‌شود."
            else "برای ساختن شبکه‌ی Wi-Fi مستقیم بین دو گوشی، اندروید (نسخه‌های قدیمی‌تر) اجازه‌ی «موقعیت مکانی» را می‌خواهد و باید موقعیت‌یاب گوشی روشن باشد. موقعیت شما خوانده یا ذخیره نمی‌شود."
        ) { requestPerms(need.toTypedArray()) { go() } }
    }

    fun backupNow(ch: DataChoice) {
        if (!vm.settings.advancedMode) { saveFor = ExportRequest(ch.sections, ch.keys); return }
        if (adv.folder == null) { pendingBackup = ch; folderLauncher.launch(null) } else runAdvancedBackup(ch)
    }

    fun openFeature(f: Feature) {
        when (f.act) {
            Act.SECTION -> { clearPick(); purpose = 0; push(D_PICK) }
            Act.NONE -> Unit
            Act.TRANSFER -> push(D_TRANSFER)
            else -> { adv.preset(f); push(D_FILES) }
        }
    }

    BackHandler(enabled = splashDone && top != D_LANDING) { pop() }
    BackHandler(enabled = vm.picking) { vm.closePicker() }

    // ---- what the gate says ----
    val needGate = !vm.plan.checkedBefore() && !billing.checkDone && !skipGate
    val firstFree = !flowPrefs.getBoolean("welcomedFree", false)
    val showWelcome = !welcomeDone && (vm.plan.isPaid || firstFree)

    AppBackground {
        AnimatedContent(
            targetState = if (!splashDone) -1 else if (vm.updateRequired) -2 else if (needGate) -3 else if (showWelcome) -4 else top,
            transitionSpec = {
                if (anim) (fadeIn(tween(320)) + slideInHorizontally(tween(320)) { it / 14 }) togetherWith fadeOut(tween(160))
                else EnterTransition.None togetherWith ExitTransition.None
            },
            label = "flow"
        ) { key ->
            Box(Modifier.fillMaxSize()) {
                when (key) {
                    -1 -> SplashScreen(animated = anim) { splashDone = true; onSplashDone() }
                    -2 -> ForceUpdateScreen(onUpdate = { UpdateManager.openStore(ctx) })
                    -3 -> if (!online) NoInternetScreen(onSettings = { runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } })
                    else ConnectingScreen(billing.connectFailed, onRetry = { billing.recheck() }, onSkip = { skipGate = true })
                    -4 -> WelcomeScreen(
                        tier = vm.plan.tier,
                        onContinue = { welcomeDone = true; if (vm.plan.isPaid) vm.plan.markThanked() else flowPrefs.edit().putBoolean("welcomedFree", true).apply() },
                        onPlans = { welcomeDone = true; flowPrefs.edit().putBoolean("welcomedFree", true).apply(); openPlans(true) }
                    )
                    D_LANDING -> LandingScreen(
                        tier = vm.plan.tier,
                        onSimple = { vm.settings.updateAdvancedMode(false); push(D_GOAL) },
                        onAdvanced = { if (vm.plan.isPro) { vm.settings.updateAdvancedMode(true); push(D_GOAL) } else openPlans(true) },
                        onPlans = { openPlans(vm.plan.isPaid) },
                        onSettings = { push(D_SETTINGS) },
                        onPrivacy = { push(D_PRIVACY) },
                        onAbout = { push(D_ABOUT) }
                    )
                    D_GOAL -> GoalScreen(
                        advanced = vm.settings.advancedMode, onBack = { pop() },
                        onTransfer = { push(D_TRANSFER) }, onReset = { push(D_RESET) },
                        onTools = if (vm.settings.advancedMode) ({ push(D_TOOLS) }) else null
                    )
                    D_TRANSFER -> TransferHomeScreen(
                        onBack = { pop() },
                        onSend = { purpose = 0; clearPick(); push(D_PICK) },
                        onReceive = { P2P.dismiss(); push(D_RECEIVE) }
                    )
                    D_RESET -> ResetHomeScreen(
                        advanced = vm.settings.advancedMode, onBack = { pop() },
                        onCreate = { purpose = 1; clearPick(); push(D_PICK) },
                        onRestore = { ensureWrite { push(D_RESTORE) } }
                    )
                    D_PICK -> PickScreen(
                        lib = lib, vm = vm, advanced = vm.settings.advancedMode,
                        title = if (purpose == 0) "انتخاب برای ارسال" else "انتخاب برای پشتیبان",
                        nextLabel = if (purpose == 0) "ارسال" else "ساخت پشتیبان",
                        mediaGranted = mediaGranted,
                        dataGranted = { s -> run { tick.hashCode(); secGranted(s) } },
                        onBack = { pop() },
                        onNext = { val ch = dataChoice(vm); if (purpose == 0) sendNow(ch) else backupNow(ch) },
                        onPaywall = { pro -> openPlans(pro) },
                        onNeedMedia = { askMedia() },
                        onNeedData = { s -> askSection(s) },
                        onAllFiles = { askAllFiles() }
                    )
                    D_SEND -> SendScreen(onBack = { pop() })
                    D_RECEIVE -> ReceiveScreen(vm, cameraGranted, onNeedCamera = { askCamera() }, onBack = { pop() })
                    D_RESTORE -> RestoreSearchScreen(
                        rs = rs, onBack = { pop() },
                        onOpenData = { h -> vm.openBackupFile(Uri.fromFile(File(h.path))) },
                        onRestoreFiles = { _ ->
                            if (!vm.plan.isPro) openPlans(true) else { pendingRestoreFiles = true; folderLauncher.launch(null) }
                        },
                        onPickManual = { openLauncher.launch(arrayOf("application/json", "text/x-vcard", "text/vcard", "*/*")) },
                        onAllFiles = { askAllFiles() }
                    )
                    D_PLANS -> PlansScreen(vm.plan, billing, highlightPro) { pop() }
                    D_PRIVACY -> PrivacyScreen { pop() }
                    D_SETTINGS -> SettingsScreen(vm, onBack = { pop() }, onOemGuide = { push(D_OEM) }, onTransfer = { })
                    D_OEM -> OemGuideScreen(onBack = { pop() })
                    D_ABOUT -> AboutScreen(
                        onBack = { pop() },
                        onAppSettings = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }
                    )
                    D_HISTORY -> HistoryScreen(vm, onBack = { pop() }, onPlan = { push(D_PLANS) })
                    D_TOOLS -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        TopBar("ابزارهای بیشتر", { pop() })
                        Box(Modifier.weight(1f)) {
                            AdvancedHome(
                                isPaid = vm.plan.isPaid, isPro = vm.plan.isPro,
                                onPaywall = { pro -> openPlans(pro) }, onFeature = { openFeature(it) }
                            )
                        }
                    }
                    D_FILES -> AdvancedCenter(
                        adv, onBack = { pop() },
                        onPickFolder = { folderLauncher.launch(null) },
                        onMediaPermission = { mediaLauncher.launch(mediaPerms()) },
                        onAllFiles = { askAllFiles() },
                        onCalendarPermission = {
                            if (has(Manifest.permission.READ_CALENDAR)) adv.export(Act.CALENDAR) else calendarLauncher.launch(Manifest.permission.READ_CALENDAR)
                        },
                        onCalendarRestore = {
                            val need = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                            if (need.all { has(it) }) adv.restoreCalendar() else calendarRestoreLauncher.launch(need)
                        }
                    )
                    else -> Unit
                }
            }
        }
    }

    // ---- overlays ----
    rationale?.let { (title, text, go) ->
        AppDialog(onDismiss = { rationale = null }) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = Ty.h2, color = pal.text)
                Spacer(Modifier.height(10.dp))
                Text(text, style = Ty.body, color = pal.textDim)
                Spacer(Modifier.height(18.dp))
                GradientButton("ادامه", { rationale = null; go() }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                SoftButton("الان نه", { rationale = null }, Modifier.fillMaxWidth())
            }
        }
    }

    saveFor?.let { req ->
        SaveTargetDialog(
            isPaid = vm.plan.isPaid,
            onDownloads = { saveFor = null; vm.export(req, Target.Downloads) },
            onCustom = {
                saveFor = null
                pendingReq = req
                val name = vm.fileNameFor(req)
                if (vm.isVcf(req)) saveVcf.launch(name) else if (vm.encOn) saveEnc.launch(name) else saveJson.launch(name)
            },
            onLocked = { saveFor = null; openPlans(false) },
            onDismiss = { saveFor = null }
        )
    }

    if (vm.picking && vm.pendingImport != null) {
        RestorePicker(
            parsed = vm.pendingImport!!,
            onConfirm = { data, sections -> ensureWrite { vm.confirmCustom(data, sections); startRestore() } },
            onClose = { vm.closePicker() }
        )
    } else if (vm.importDialogVisible) {
        ImportDialog(
            parsed = vm.pendingImport!!,
            isPaid = vm.plan.isPaid,
            onConfirm = { sections -> ensureWrite { vm.stageImport(sections); startRestore() } },
            onCustom = { vm.openPicker() },
            onUpgrade = { openPlans(false) },
            onCancel = { vm.cancelImport() }
        )
    }

    JobOverlay(
        job = vm.job,
        canShare = vm.plan.isPaid,
        onDismiss = { vm.dismissJob() },
        onShare = { uri ->
            val send = Intent(Intent.ACTION_SEND).apply { type = "*/*"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            runCatching { ctx.startActivity(Intent.createChooser(send, "اشتراک‌گذاری پشتیبان").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        },
        onLockedShare = { openPlans(false) },
        onSmsSettings = { ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    )

    // long file jobs (advanced backup / restore): ring + stop button, then the result
    var showThanks by remember { mutableStateOf(false) }
    LaunchedEffect(splashDone, welcomeDone, billing.ownedConfirmed, vm.plan.isPaid) {
        if (splashDone && welcomeDone && billing.ownedConfirmed && vm.plan.needsThanks()) showThanks = true
    }
    if (showThanks) PremiumThanksDialog { showThanks = false; vm.plan.markThanked() }
    val busy = JobRunner.busy
    if (busy != null) {
        Box(
            Modifier.fillMaxSize().background(pal.bg).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
            contentAlignment = Alignment.Center
        ) {
            Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                RingProgress(JobRunner.progress, Modifier.size(190.dp)) {
                    Text(if (JobRunner.progress >= 0f) "${(JobRunner.progress * 100).toInt().fa()}٪" else "…", style = Ty.big, color = pal.text)
                }
                Spacer(Modifier.height(18.dp))
                Text(busy, style = Ty.h2, color = pal.text)
                Text(JobRunner.stage, style = Ty.small, color = pal.textDim)
                Spacer(Modifier.height(16.dp))
                SoftButton("توقف", { JobRunner.cancel = true }, Modifier.fillMaxWidth())
            }
        }
    }
    JobRunner.result?.let { MessageDialog(it) { JobRunner.result = null } }
    adv.result?.let { if (busy == null) MessageDialog(it) { adv.result = null } }

    vm.needPassword?.let { u -> PasswordPromptDialog(vm.passwordError, { vm.openBackupFile(u, it) }, { vm.cancelPassword() }) }
    vm.message?.let { MessageDialog(it) { vm.message = null } }
    billing.message?.let { MessageDialog(it) { billing.message = null } }
}
