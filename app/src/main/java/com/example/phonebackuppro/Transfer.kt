package com.example.phonebackuppro

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * Direct transfer of a data backup (contacts / calls / SMS) from one phone to another over the local network:
 * the same Wi-Fi, or the hotspot of one of the two phones. There is no server and nothing goes through the internet.
 *
 * The sender listens on a random port and shows a QR code + a one-time code. Everything it sends is encrypted
 * with AES-256-GCM using that code as the password, so somebody else on the same network sees only noise and can not
 * change the data unnoticed. The receiver only connects to addresses of the local network.
 */
object Transfer {
    class Session(val ips: List<String>, val port: Int, val code: String) {
        /** The text inside the QR code: a phone camera / scanner can open it, or the user can type the three values. */
        val link: String get() = "phonebackup://transfer?h=${ips.first()}&p=$port&c=$code"
    }

    private val MAGIC = "PBPT1".toByteArray(Charsets.US_ASCII)
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"       // no 0/O/1/I: easy to read aloud
    private const val MAX_BYTES = 400_000_000L
    private const val WAIT_MS = 5 * 60_000L

    var status by mutableStateOf("")
        private set
    var session by mutableStateOf<Session?>(null)
        private set
    var working by mutableStateOf(false)
        private set

    /** Filled when the app was opened from the QR link (host, port, code). */
    var incoming by mutableStateOf<Triple<String, Int, String>?>(null)

    @Volatile private var stop = false
    private var server: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** phonebackup://transfer?h=..&p=..&c=.. */
    fun handleLink(uri: Uri?) {
        if (uri == null || uri.scheme != "phonebackup" || uri.host != "transfer") return
        val h = uri.getQueryParameter("h") ?: return
        val p = uri.getQueryParameter("p")?.toIntOrNull() ?: return
        val c = uri.getQueryParameter("c") ?: return
        incoming = Triple(h, p, c)
    }

    fun newCode(): String {
        val r = SecureRandom()
        return (1..8).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
    }

    private fun cleanCode(s: String) = s.uppercase().filter { it in ALPHABET }

    /** Private IPv4 addresses of this phone (Wi-Fi, hotspot, USB tethering), the most likely ones first. */
    fun localIps(): List<String> {
        val found = ArrayList<Pair<Int, String>>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && a.isSiteLocalAddress) {
                        val n = ni.name.lowercase()
                        val rank = if (n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan")) 0 else 1
                        found.add(rank to (a.hostAddress ?: continue))
                    }
                }
            }
        } catch (_: Exception) { }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    // ---------------------------------------------------------------------------------------- sender

    fun startSend(data: BackupData, sections: Set<Section>) {
        if (working) return
        val ips = localIps()
        if (ips.isEmpty()) { status = "به Wi-Fi وصل نیستید. هر دو گوشی را به یک Wi-Fi وصل کنید، یا هات‌اسپات یکی را روشن کنید و آن یکی را به آن وصل کنید."; return }
        val srv = try { ServerSocket(0) } catch (e: Exception) { status = "باز کردن درگاه شبکه ممکن نشد: ${e.message}"; return }
        val code = newCode()
        session = Session(ips, srv.localPort, code)
        server = srv; stop = false; working = true
        status = "منتظر گوشی دیگر…"
        scope.launch {
            val ok = try { serve(srv, data, sections, code) } catch (e: Exception) { false }
            runCatching { srv.close() }
            val wasStopped = stop
            session = null; server = null; working = false
            status = if (ok) "ارسال کامل شد ✓" else if (wasStopped) "لغو شد." else "زمان انتظار تمام شد یا ارسال ناموفق بود."
        }
    }

    private fun serve(srv: ServerSocket, data: BackupData, sections: Set<Section>, code: String): Boolean {
        status = "در حال آماده‌سازی و رمزنگاری…"
        val bos = ByteArrayOutputStream()
        Codec.writeJson(bos, data, sections) { }
        val blob = BackupCrypto.encrypt(bos.toByteArray(), code)
        status = "منتظر گوشی دیگر…"
        srv.soTimeout = 1000
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!stop && System.currentTimeMillis() < deadline) {
            val s = try { srv.accept() } catch (e: SocketTimeoutException) { continue } catch (e: IOException) { return false }
            try {
                status = "در حال ارسال…"
                s.soTimeout = 120_000
                val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 64 * 1024))
                out.write(MAGIC); out.writeLong(blob.size.toLong()); out.write(blob); out.flush()
                if (s.getInputStream().read() == 'K'.code) return true     // the receiver decrypted it successfully
                status = "گوشی دیگر کد را درست وارد نکرد. منتظر تلاش دوباره…"
            } catch (e: IOException) {
                status = "منتظر گوشی دیگر…"
            } finally {
                runCatching { s.close() }
            }
        }
        return false
    }

    fun cancel() {
        stop = true
        runCatching { server?.close() }
    }

    // -------------------------------------------------------------------------------------- receiver

    /** Only addresses of this local network are accepted: this feature never talks to the internet. */
    private fun localAddress(host: String): InetAddress? {
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)) return null
        val a = try { InetAddress.getByName(host) } catch (e: Exception) { return null }
        return if (a is Inet4Address && (a.isSiteLocalAddress || a.isLinkLocalAddress)) a else null
    }

    fun startReceive(host: String, port: Int, rawCode: String, onResult: (ParsedBackup?) -> Unit) {
        if (working) return
        val addr = localAddress(host.trim())
        val code = cleanCode(rawCode)
        if (addr == null) { status = "آدرس باید از شبکه‌ی محلی باشد (مثل 192.168.1.20)."; return }
        if (port !in 1..65535 || code.length != 8) { status = "درگاه یا کد درست نیست (کد ۸ نویسه است)."; return }
        working = true; stop = false
        status = "در حال اتصال…"
        scope.launch {
            var parsed: ParsedBackup? = null
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(addr, port), 8000)
                    s.soTimeout = 60_000
                    val inp = DataInputStream(BufferedInputStream(s.getInputStream(), 64 * 1024))
                    val magic = ByteArray(MAGIC.size)
                    inp.readFully(magic)
                    if (!magic.contentEquals(MAGIC)) throw IOException("not a Phone Backup sender")
                    val len = inp.readLong()
                    if (len < 64 || len > MAX_BYTES) throw IOException("bad size")
                    status = "در حال دریافت…"
                    val blob = ByteArray(len.toInt())
                    inp.readFully(blob)
                    status = "در حال رمزگشایی…"
                    val plain = BackupCrypto.decrypt(blob, code)             // WrongPasswordException = wrong code
                    parsed = Codec.read(String(plain, Charsets.UTF_8))
                    s.getOutputStream().apply { write('K'.code); flush() }
                }
                status = "دریافت شد ✓"
            } catch (e: WrongPasswordException) {
                status = "کد اشتباه است یا داده در مسیر تغییر کرده است."
            } catch (e: Exception) {
                status = "اتصال یا دریافت ناموفق بود. آدرس، درگاه و Wi-Fi مشترک را بررسی کنید."
            }
            working = false
            val result = parsed
            withContext(Dispatchers.Main) { onResult(result) }
        }
    }

    fun clearStatus() { if (!working) status = "" }

    // -------------------------------------------------------------------------------------------- QR

    fun qr(text: String, size: Int = 480): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}

@Composable
fun TransferScreen(vm: MainViewModel, onBack: () -> Unit) {
    val p = pal
    val inc = Transfer.incoming
    var mode by remember { mutableStateOf(if (inc != null) 1 else 0) }
    var host by remember { mutableStateOf(inc?.first ?: "") }
    var port by remember { mutableStateOf(inc?.second?.toString() ?: "") }
    var code by remember { mutableStateOf(inc?.third ?: "") }
    LaunchedEffect(Unit) { Transfer.incoming = null; Transfer.clearStatus() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("انتقال مستقیم بین دو گوشی", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("بدون سرور و بدون اینترنت", style = Ty.bodyM, color = p.text)
                    Text(
                        "هر دو گوشی باید به یک Wi-Fi وصل باشند، یا هات‌اسپات یکی روشن و آن یکی به آن وصل باشد. اطلاعات با AES-256 و کدی که فقط روی صفحه‌ی گوشی فرستنده دیده می‌شود رمزنگاری می‌شود. فقط مخاطبین، تماس‌ها و پیامک‌ها منتقل می‌شوند (فایل‌ها را با «پشتیبان فایل‌ها» به USB یا کارت حافظه ببرید).",
                        style = Ty.small, color = p.textDim
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("ارسال از این گوشی", mode == 0) { if (!Transfer.working) mode = 0 }
                SelectChip("دریافت در این گوشی", mode == 1) { if (!Transfer.working) mode = 1 }
            }

            if (mode == 0) {
                val s = Transfer.session
                if (s == null) {
                    GradientButton("شروع ارسال", {
                        val d = vm.data
                        if (d == null) vm.message = "اطلاعات گوشی هنوز خوانده نشده است. چند لحظه بعد دوباره امتحان کنید."
                        else Transfer.startSend(d, if (vm.plan.isPaid) Section.values().toSet() else setOf(Section.CONTACTS))
                    }, Modifier.fillMaxWidth(), enabled = !Transfer.working)
                    if (!vm.plan.isPaid) Text("در پلن رایگان فقط مخاطبین منتقل می‌شوند.", style = Ty.small, color = p.textDim)
                } else {
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            val bmp = remember(s.link) { Transfer.qr(s.link) }
                            Image(
                                bmp.asImageBitmap(), null,
                                Modifier.size(230.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(6.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("در گوشی دیگر: «دریافت» را باز کنید و این سه مقدار را وارد کنید (یا QR را با دوربین باز کنید).", style = Ty.small, color = p.textDim)
                            Spacer(Modifier.height(6.dp))
                            Text("آدرس: ${s.ips.first()}", style = Ty.bodyM, color = p.text)
                            if (s.ips.size > 1) Text("آدرس‌های دیگر: ${s.ips.drop(1).joinToString("، ")}", style = Ty.small, color = p.textDim)
                            Text("درگاه: ${s.port}", style = Ty.bodyM, color = p.text)
                            Text("کد: ${s.code}", style = Ty.bodyM, color = p.g1)
                        }
                    }
                    SoftButton("لغو", { Transfer.cancel() }, Modifier.fillMaxWidth())
                }
            } else {
                OutlinedTextField(
                    value = host, onValueChange = { host = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("آدرس گوشی فرستنده") }
                )
                OutlinedTextField(
                    value = port, onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("درگاه") }
                )
                OutlinedTextField(
                    value = code, onValueChange = { code = it.take(12) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), label = { Text("کد ۸ نویسه‌ای") }
                )
                GradientButton("دریافت", {
                    Transfer.startReceive(host, port.toIntOrNull() ?: 0, code) { parsed ->
                        if (parsed != null) { vm.acceptReceived(parsed); onBack() }
                    }
                }, Modifier.fillMaxWidth(), enabled = !Transfer.working)
            }
            if (Transfer.status.isNotEmpty()) Text(Transfer.status, style = Ty.body, color = p.text)
            Spacer(Modifier.height(24.dp))
        }
    }
}
