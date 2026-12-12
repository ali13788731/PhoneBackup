package com.example.phonebackuppro

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * Phone-to-phone transfer of files, apps and data (contacts / calls / SMS) without internet — the same idea as SHAREit:
 *
 *  1. The SENDER opens a private Wi-Fi Direct group (or, if the phone can't, a local-only hotspot; if that fails too the
 *     two phones may simply share a Wi-Fi) and shows a QR code with the network name, password, address, port and a
 *     one-time code.
 *  2. The RECEIVER scans the QR code, joins that network with the Android Wi-Fi suggestion dialog and connects a TCP socket.
 *  3. Everything is sent in AES-256-GCM frames keyed from the one-time code (PBKDF2), so neither a wrong code nor somebody
 *     else on the network can read or change the data. Nothing goes through the internet.
 *
 * SHAREit's own protocol is proprietary and not documented; this is the public Android equivalent (Wi-Fi Direct / hotspot +
 * QR + TCP), described in the in-app privacy page.
 */
object P2P {
    enum class Phase { IDLE, PREPARING, WAITING, CONNECTING, TRANSFERRING, DONE, FAILED }

    /** What the QR code carries. */
    class Wire(val ssid: String?, val pass: String?, val hosts: List<String>, val port: Int, val code: String) {
        fun link(): String =
            "pbp://t?s=${Uri.encode(ssid.orEmpty())}&k=${Uri.encode(pass.orEmpty())}&h=${hosts.joinToString(",")}&p=$port&c=$code"

        companion object {
            fun parse(text: String?): Wire? {
                if (text.isNullOrBlank()) return null
                val u = try { Uri.parse(text.trim()) } catch (_: Exception) { return null }
                if (u.scheme != "pbp" || u.host != "t") return null
                val port = u.getQueryParameter("p")?.toIntOrNull() ?: return null
                val code = clean(u.getQueryParameter("c") ?: return null)
                val hosts = (u.getQueryParameter("h") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (code.length != 8 || port !in 1..65535 || hosts.isEmpty()) return null
                return Wire(u.getQueryParameter("s")?.ifEmpty { null }, u.getQueryParameter("k")?.ifEmpty { null }, hosts, port, code)
            }
        }
    }

    private val MAGIC = "PBP2".toByteArray(Charsets.US_ASCII)
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val CHUNK = 60 * 1024
    private const val WAIT_MS = 10 * 60_000L

    var phase by mutableStateOf(Phase.IDLE); private set
    var message by mutableStateOf(""); private set
    var link by mutableStateOf<String?>(null); private set
    var ssidShown by mutableStateOf(""); private set
    var codeShown by mutableStateOf(""); private set
    var peerConnected by mutableStateOf(false); private set
    var totalBytes by mutableLongStateOf(0L); private set
    var doneBytes by mutableLongStateOf(0L); private set
    var totalFiles by mutableIntStateOf(0); private set
    var doneFiles by mutableIntStateOf(0); private set
    var current by mutableStateOf(""); private set
    var speed by mutableLongStateOf(0L); private set
    var receivedData by mutableStateOf<ParsedBackup?>(null)
    var savedNote by mutableStateOf(""); private set
    var failedFiles by mutableIntStateOf(0); private set

    val busy: Boolean get() = phase == Phase.PREPARING || phase == Phase.WAITING || phase == Phase.CONNECTING || phase == Phase.TRANSFERRING
    val progress: Float get() = if (totalBytes <= 0L) 0f else (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)

    @Volatile private var stop = false
    private var server: ServerSocket? = null
    private var socket: Socket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private fun clean(s: String) = s.uppercase().filter { it in ALPHABET }
    private fun newCode(): String {
        val r = SecureRandom()
        return (1..8).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
    }

    private fun reset() {
        phase = Phase.IDLE; message = ""; link = null; ssidShown = ""; codeShown = ""; peerConnected = false
        totalBytes = 0L; doneBytes = 0L; totalFiles = 0; doneFiles = 0; current = ""; speed = 0L; receivedData = null
        savedNote = ""; failedFiles = 0; stop = false
    }

    fun dismiss() { if (!busy) reset() }

    /** Runtime permissions the sender needs for Wi-Fi Direct (Android 13+: nearby devices; older: location). */
    fun senderPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    // ------------------------------------------------------------------------------------------ crypto

    private class Chan(val key: SecretKeySpec, val sendDir: Int) {
        var sc = 0L
        var rc = 0L
        private fun nonce(dir: Int, c: Long): ByteArray {
            val n = ByteArray(12)
            n[0] = dir.toByte()
            for (i in 0..7) n[4 + i] = (c shr (56 - 8 * i)).toByte()
            return n
        }

        fun seal(type: Int, p: ByteArray, off: Int, len: Int): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(sendDir, sc++)))
            val pt = ByteArray(len + 1)
            pt[0] = type.toByte()
            System.arraycopy(p, off, pt, 1, len)
            return c.doFinal(pt)
        }

        fun open(ct: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(1 - sendDir, rc++)))
            return c.doFinal(ct)
        }
    }

    private fun derive(code: String, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(code.toCharArray(), salt, 100_000, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    private fun writeFrame(out: DataOutputStream, ct: ByteArray) { out.writeInt(ct.size); out.write(ct); }

    private fun readFrame(inp: DataInputStream): ByteArray {
        val n = inp.readInt()
        if (n < 17 || n > (1 shl 20)) throw IOException("bad frame")
        val b = ByteArray(n)
        inp.readFully(b)
        return b
    }

    // ----------------------------------------------------------------------------------- network (sender)

    private var p2pMgr: WifiP2pManager? = null
    private var p2pCh: WifiP2pManager.Channel? = null
    private var hotspot: WifiManager.LocalOnlyHotspotReservation? = null

    /** Private IPv4 addresses of this phone; the Wi-Fi Direct / hotspot interface first. */
    fun lanIps(): List<String> {
        val found = ArrayList<Pair<Int, String>>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                val n = ni.name.lowercase()
                val rank = if (n.startsWith("p2p") || n.startsWith("ap") || n.startsWith("swlan")) 0 else if (n.startsWith("wlan")) 1 else 2
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && a.isSiteLocalAddress) found.add(rank to (a.hostAddress ?: continue))
                }
            }
        } catch (_: Exception) { }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    @SuppressLint("MissingPermission")
    private fun tryP2p(ctx: Context, ok: (String, String) -> Unit, fail: () -> Unit) {
        try {
            val wm = ctx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return fail()
            val ch = wm.initialize(ctx, Looper.getMainLooper(), null) ?: return fail()
            p2pMgr = wm; p2pCh = ch
            fun readInfo(tries: Int) {
                try {
                    wm.requestGroupInfo(ch) { g ->
                        val ssid = g?.networkName
                        val pass = g?.passphrase
                        if (!ssid.isNullOrEmpty() && !pass.isNullOrEmpty()) ok(ssid, pass)
                        else if (tries > 0) main.postDelayed({ readInfo(tries - 1) }, 500)
                        else fail()
                    }
                } catch (_: Exception) { fail() }
            }
            fun create() {
                try {
                    wm.createGroup(ch, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() { readInfo(12) }
                        override fun onFailure(reason: Int) { fail() }
                    })
                } catch (_: Exception) { fail() }
            }
            wm.removeGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { create() }
                override fun onFailure(reason: Int) { create() }
            })
        } catch (_: Exception) { fail() }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun tryLocalHotspot(ctx: Context, ok: (String, String) -> Unit, fail: () -> Unit) {
        try {
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return fail()
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                    hotspot = reservation
                    var ssid: String? = null
                    var pass: String? = null
                    if (Build.VERSION.SDK_INT >= 30) {
                        val c = reservation.softApConfiguration
                        ssid = c.ssid; pass = c.passphrase
                    } else {
                        val c = reservation.wifiConfiguration
                        ssid = c?.SSID?.trim('"'); pass = c?.preSharedKey?.trim('"')
                    }
                    if (!ssid.isNullOrEmpty() && !pass.isNullOrEmpty()) ok(ssid, pass) else fail()
                }
                override fun onFailed(reason: Int) { fail() }
            }, main)
        } catch (_: Exception) { fail() }
    }

    private fun closeNetwork() {
        runCatching { p2pMgr?.removeGroup(p2pCh, null) }
        runCatching { hotspot?.close() }
        p2pMgr = null; p2pCh = null; hotspot = null
    }

    // ----------------------------------------------------------------------------------------- sender

    /** [data] = the encrypted-in-transit JSON of contacts / calls / SMS, or null. */
    fun startSend(ctx: Context, items: List<PickItem>, data: ByteArray?) {
        if (busy) return
        reset()
        val app = ctx.applicationContext
        phase = Phase.PREPARING
        message = "در حال ساخت نقطه‌ی اتصال امن…"
        val code = newCode()
        var started = false

        fun go(ssid: String?, pass: String?) {
            if (started) return
            started = true
            val ips = lanIps()
            if (ssid == null && ips.isEmpty()) {
                fail("ساخت نقطه‌ی اتصال ممکن نشد و گوشی به Wi-Fi هم وصل نیست. Wi-Fi و موقعیت‌مکانی گوشی را روشن کنید یا هر دو گوشی را به یک Wi-Fi وصل کنید.")
                return
            }
            val srv = try { ServerSocket(0) } catch (e: Exception) { fail("باز کردن درگاه شبکه ممکن نشد."); return }
            server = srv
            val wire = Wire(ssid, pass, ips.ifEmpty { listOf("192.168.49.1") }, srv.localPort, code)
            link = wire.link(); ssidShown = ssid ?: ""; codeShown = code
            totalFiles = items.size + if (data != null) 1 else 0
            totalBytes = items.sumOf { it.size } + (data?.size ?: 0)
            message = if (ssid != null) "گوشی دیگر را در حالت «دریافت» باز کنید و QR را اسکن کنید."
            else "هر دو گوشی به یک Wi-Fi وصل‌اند؛ گوشی دیگر QR را اسکن کند."
            phase = Phase.WAITING
            scope.launch {
                val ok = try { serve(app, srv, items, data, code) } catch (e: Exception) { false }
                runCatching { srv.close() }
                server = null
                main.post { closeNetwork() }
                if (ok) { phase = Phase.DONE; message = "ارسال کامل شد ✓" }
                else if (stop) { phase = Phase.IDLE; message = "لغو شد." }
                else if (phase != Phase.FAILED) { phase = Phase.FAILED; message = "ارسال ناموفق بود یا زمان انتظار تمام شد." }
            }
        }

        tryP2p(app, { s, k -> go(s, k) }, {
            tryLocalHotspot(app, { s, k -> go(s, k) }, { go(null, null) })
        })
    }

    private fun fail(text: String) { phase = Phase.FAILED; message = text; main.post { closeNetwork() } }

    private fun serve(ctx: Context, srv: ServerSocket, items: List<PickItem>, data: ByteArray?, code: String): Boolean {
        srv.soTimeout = 1000
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!stop && System.currentTimeMillis() < deadline) {
            val s = try { srv.accept() } catch (e: SocketTimeoutException) { continue } catch (e: IOException) { return false }
            socket = s
            try {
                s.soTimeout = 60_000
                s.tcpNoDelay = true
                peerConnected = true
                phase = Phase.CONNECTING
                message = "گوشی دیگر وصل شد؛ در حال برقراری ارتباط امن…"
                val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 64 * 1024))
                val inp = DataInputStream(BufferedInputStream(s.getInputStream(), 64 * 1024))
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                out.write(MAGIC); out.write(salt); out.flush()
                val ch = Chan(derive(code, salt), 0)
                val hello = try { ch.open(readFrame(inp)) } catch (e: Exception) { null }
                if (hello == null || hello.isEmpty() || hello[0].toInt() != 1) {
                    peerConnected = false; phase = Phase.WAITING
                    message = "کد درست نبود. دوباره QR را اسکن کنند."
                    continue
                }
                // manifest
                val arr = JSONArray()
                items.forEachIndexed { i, it ->
                    arr.put(JSONObject().put("i", i).put("n", it.name).put("s", it.size).put("c", it.cat.name).put("f", it.folder).put("d", it.date))
                }
                if (data != null) arr.put(JSONObject().put("i", items.size).put("n", "phonebackup-data.json").put("s", data.size).put("c", "FILES").put("f", "").put("d", 0).put("x", 1))
                val man = JSONObject().put("items", arr).toString().toByteArray(Charsets.UTF_8)
                writeFrame(out, ch.seal(1, man, 0, man.size)); out.flush()
                val acc = ch.open(readFrame(inp))
                if (acc.isEmpty() || acc[0].toInt() != 2) throw IOException("not accepted")

                phase = Phase.TRANSFERRING
                message = "در حال ارسال…"
                var t0 = System.currentTimeMillis()
                var b0 = 0L
                fun tick() {
                    val now = System.currentTimeMillis()
                    if (now - t0 >= 700) { speed = (doneBytes - b0) * 1000 / (now - t0); t0 = now; b0 = doneBytes }
                }
                val buf = ByteArray(4 + CHUNK)
                items.forEachIndexed { i, it ->
                    if (stop) throw IOException("stopped")
                    current = it.name
                    buf[0] = (i ushr 24).toByte(); buf[1] = (i ushr 16).toByte(); buf[2] = (i ushr 8).toByte(); buf[3] = i.toByte()
                    val src = it.open(ctx)
                    if (src == null) {
                        failedFiles++
                        val idx = buf.copyOfRange(0, 4)
                        writeFrame(out, ch.seal(6, idx, 0, 4))
                    } else {
                        src.use { st ->
                            while (true) {
                                val n = st.read(buf, 4, CHUNK)
                                if (n < 0) break
                                if (n == 0) continue
                                writeFrame(out, ch.seal(3, buf, 0, 4 + n))
                                doneBytes += n
                                tick()
                                if (stop) throw IOException("stopped")
                            }
                        }
                        writeFrame(out, ch.seal(4, buf, 0, 4))
                    }
                    doneFiles++
                }
                if (data != null) {
                    val i = items.size
                    current = "مخاطبین / تماس‌ها / پیامک‌ها"
                    var off = 0
                    while (off < data.size) {
                        val n = minOf(CHUNK, data.size - off)
                        buf[0] = (i ushr 24).toByte(); buf[1] = (i ushr 16).toByte(); buf[2] = (i ushr 8).toByte(); buf[3] = i.toByte()
                        System.arraycopy(data, off, buf, 4, n)
                        writeFrame(out, ch.seal(3, buf, 0, 4 + n))
                        off += n; doneBytes += n
                    }
                    writeFrame(out, ch.seal(4, buf, 0, 4))
                    doneFiles++
                }
                writeFrame(out, ch.seal(9, buf, 0, 0)); out.flush()
                val fin = ch.open(readFrame(inp))
                return fin.isNotEmpty() && fin[0].toInt() == 10
            } catch (e: IOException) {
                if (stop) return false
                peerConnected = false
                phase = Phase.WAITING
                message = "ارتباط قطع شد؛ منتظر اتصال دوباره…"
                doneBytes = 0L; doneFiles = 0
            } finally {
                runCatching { s.close() }
                socket = null
            }
        }
        return false
    }

    // --------------------------------------------------------------------------------------- receiver

    private fun localAddress(host: String): InetAddress? {
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)) return null
        val a = try { InetAddress.getByName(host) } catch (e: Exception) { return null }
        return if (a is Inet4Address && (a.isSiteLocalAddress || a.isLinkLocalAddress)) a else null
    }

    private fun tryHosts(w: Wire, net: Network?, timeout: Int): Socket? {
        for (h in w.hosts) {
            val addr = localAddress(h) ?: continue
            val s = try { if (net != null) net.socketFactory.createSocket() else Socket() } catch (_: Exception) { continue }
            try {
                s.connect(InetSocketAddress(addr, w.port), timeout)
                return s
            } catch (_: IOException) {
                runCatching { s.close() }
            }
        }
        return null
    }

    private var netCb: ConnectivityManager.NetworkCallback? = null

    private suspend fun requestWifi(ctx: Context, ssid: String, pass: String?): Network? =
        suspendCancellableCoroutine { cont ->
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val b = WifiNetworkSpecifier.Builder().setSsid(ssid)
            if (!pass.isNullOrEmpty()) b.setWpa2Passphrase(pass)
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(b.build())
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { if (cont.isActive) cont.resume(network) }
                override fun onUnavailable() { if (cont.isActive) cont.resume(null) }
            }
            netCb = cb
            try { cm.requestNetwork(req, cb, 40_000) } catch (e: Exception) { if (cont.isActive) cont.resume(null) }
            cont.invokeOnCancellation { runCatching { cm.unregisterNetworkCallback(cb) } }
        }

    private fun releaseWifi(ctx: Context) {
        val cb = netCb ?: return
        runCatching { ctx.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) }
        netCb = null
    }

    private class Sink(val out: OutputStream, val uri: Uri?, val ctx: Context, val mem: ByteArrayOutputStream? = null) {
        fun finish() {
            runCatching { out.close() }
            val u = uri
            if (u != null) runCatching {
                ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        }
        fun abort() {
            runCatching { out.close() }
            val u = uri
            if (u != null) runCatching { ctx.contentResolver.delete(u, null, null) }
        }
    }

    private fun safe(s: String) = s.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().trim('.').take(120)

    private fun openSink(ctx: Context, name: String, cat: PCat, folder: String): Sink {
        val r = ctx.contentResolver
        val clean = safe(name).ifEmpty { "file" }
        val dir = safe(folder).ifEmpty { "Other" }
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(clean.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        fun attempt(base: Uri, rel: String, m: String): Sink? = try {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, clean)
                put(MediaStore.MediaColumns.MIME_TYPE, m)
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = r.insert(base, v)
            val os = if (uri != null) r.openOutputStream(uri) else null
            if (uri != null && os != null) Sink(BufferedOutputStream(os, 128 * 1024), uri, ctx) else null
        } catch (_: Exception) { null }

        val special = when (cat) {
            PCat.PHOTOS -> attempt(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/PhoneBackupPro/$dir", if (mime.startsWith("image/")) mime else "image/jpeg")
            PCat.VIDEOS -> attempt(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies/PhoneBackupPro/$dir", if (mime.startsWith("video/")) mime else "video/mp4")
            PCat.MUSIC -> attempt(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "Music/PhoneBackupPro/$dir", if (mime.startsWith("audio/")) mime else "audio/mpeg")
            else -> null
        }
        return special
            ?: attempt(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "Download/PhoneBackupPro/Received/$dir", mime)
            ?: throw IOException("cannot create $clean")
    }

    /** [wire] comes from the scanned QR code (or typed values). */
    fun startReceive(ctx: Context, wire: Wire) {
        if (busy) return
        reset()
        val app = ctx.applicationContext
        phase = Phase.CONNECTING
        message = "در حال اتصال به گوشی فرستنده…"
        codeShown = wire.code
        scope.launch {
            var sock: Socket? = null
            val sinks = HashMap<Int, Sink>()
            try {
                sock = if (wire.ssid == null) tryHosts(wire, null, 6000)
                else tryHosts(wire, null, 1200) ?: run {
                    message = "در حال پیوستن به Wi-Fi گوشی فرستنده… (اگر پنجره‌ای آمد، «اتصال» را بزنید)"
                    val net = requestWifi(app, wire.ssid, wire.pass)
                    if (net == null) null else tryHosts(wire, net, 8000)
                }
                if (sock == null) { phase = Phase.FAILED; message = "اتصال برقرار نشد. نزدیک‌تر شوید و دوباره QR را اسکن کنید."; return@launch }
                socket = sock
                sock.soTimeout = 60_000
                sock.tcpNoDelay = true
                val inp = DataInputStream(BufferedInputStream(sock.getInputStream(), 64 * 1024))
                val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 64 * 1024))
                val magic = ByteArray(4); inp.readFully(magic)
                if (!magic.contentEquals(MAGIC)) throw IOException("not a Phone Backup sender")
                val salt = ByteArray(16); inp.readFully(salt)
                val ch = Chan(derive(wire.code, salt), 1)
                peerConnected = true
                message = "در حال برقراری ارتباط امن…"
                val hi = ByteArray(2)
                writeFrame(out, ch.seal(1, hi, 0, 2)); out.flush()
                val man = ch.open(readFrame(inp))
                if (man.isEmpty() || man[0].toInt() != 1) throw IOException("manifest")
                val root = JSONObject(String(man, 1, man.size - 1, Charsets.UTF_8))
                val arr = root.getJSONArray("items")
                class Meta(val name: String, val size: Long, val cat: PCat, val folder: String, val isData: Boolean)
                val metas = ArrayList<Meta>()
                var total = 0L
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val c = runCatching { PCat.valueOf(o.getString("c")) }.getOrDefault(PCat.FILES)
                    metas.add(Meta(o.getString("n"), o.getLong("s"), c, o.optString("f", ""), o.optInt("x", 0) == 1))
                    total += o.getLong("s")
                }
                totalFiles = metas.size; totalBytes = total
                writeFrame(out, ch.seal(2, hi, 0, 0)); out.flush()
                phase = Phase.TRANSFERRING
                message = "در حال دریافت…"
                var t0 = System.currentTimeMillis()
                var b0 = 0L
                var dataBytes: ByteArray? = null
                while (!stop) {
                    val f = ch.open(readFrame(inp))
                    when (f[0].toInt()) {
                        3 -> {
                            val idx = ((f[1].toInt() and 255) shl 24) or ((f[2].toInt() and 255) shl 16) or ((f[3].toInt() and 255) shl 8) or (f[4].toInt() and 255)
                            val m = metas.getOrNull(idx) ?: throw IOException("index")
                            var sk = sinks[idx]
                            if (sk == null) {
                                current = m.name
                                sk = if (m.isData) { val bo = ByteArrayOutputStream(); Sink(bo, null, app, bo) } else openSink(app, m.name, m.cat, m.folder)
                                sinks[idx] = sk
                            }
                            sk.out.write(f, 5, f.size - 5)
                            doneBytes += (f.size - 5)
                            val now = System.currentTimeMillis()
                            if (now - t0 >= 700) { speed = (doneBytes - b0) * 1000 / (now - t0); t0 = now; b0 = doneBytes }
                        }
                        4 -> {
                            val idx = ((f[1].toInt() and 255) shl 24) or ((f[2].toInt() and 255) shl 16) or ((f[3].toInt() and 255) shl 8) or (f[4].toInt() and 255)
                            val sk = sinks.remove(idx)
                            if (sk != null) {
                                if (sk.mem != null) { dataBytes = sk.mem.toByteArray(); sk.finish() } else sk.finish()
                            }
                            doneFiles++
                        }
                        6 -> { failedFiles++; doneFiles++ }
                        9 -> break
                        else -> throw IOException("unknown frame")
                    }
                }
                if (stop) throw IOException("stopped")
                writeFrame(out, ch.seal(10, hi, 0, 0)); out.flush()
                val d = dataBytes
                if (d != null) receivedData = runCatching { Codec.read(String(d, Charsets.UTF_8)) }.getOrNull()
                savedNote = "فایل‌ها در پوشه‌های PhoneBackupPro (تصاویر، فیلم‌ها، موسیقی و Download/PhoneBackupPro/Received) ذخیره شدند."
                phase = Phase.DONE
                message = "دریافت کامل شد ✓"
            } catch (e: Exception) {
                sinks.values.forEach { it.abort() }
                if (stop) { phase = Phase.IDLE; message = "لغو شد." }
                else { phase = Phase.FAILED; message = "دریافت ناموفق بود. اگر کد را دستی وارد کرده‌اید، درست بودن آن را بررسی کنید." }
            } finally {
                runCatching { sock?.close() }
                socket = null
                releaseWifi(app)
            }
        }
    }

    fun cancel() {
        stop = true
        runCatching { server?.close() }
        runCatching { socket?.close() }
        if (phase == Phase.PREPARING || phase == Phase.WAITING) { phase = Phase.IDLE; message = "لغو شد." }
        main.post { closeNetwork() }
    }
}
