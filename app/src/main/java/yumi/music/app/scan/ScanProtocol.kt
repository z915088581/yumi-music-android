package yumi.music.app.scan

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 扫码后识别出的 YUMI 设备目标。 */
sealed class ScanTarget {
    abstract val baseUrl: String

    /** YUMI MUSIC TV（1.4.x 起的手机遥控 HTTP 服务），base 形如 http://ip:8121/token/ */
    data class TvRemote(override val baseUrl: String) : ScanTarget()

    /** YUMI MUSIC CAR / 车机版遥控，base 形如 http://ip:8765/ */
    data class CarRemote(override val baseUrl: String) : ScanTarget()

    /** 车机 / 其他版本账号中心的扫码登录、注册或找回页。 */
    data class AccountBridge(
        override val baseUrl: String,
        val action: String,
        val deviceCode: String,
        /** 云端中继会话：新版车机二维码会带 sid/s，跨网络时用加密中继授权。 */
        val relayId: String = "",
        val relaySecret: String = "",
    ) : ScanTarget() {
        val hasRelay: Boolean get() = relayId.isNotBlank() && relaySecret.isNotBlank()
    }
}

data class HttpResult(val code: Int, val body: String)

data class TvMirror(val title: String, val hits: List<TvHit>)

data class TvHit(
    val kind: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val title: String,
)

data class CarStatus(
    val name: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val position: Long = 0L,
    val duration: Long = 0L,
)

data class CarSong(
    val id: String,
    val name: String,
    val artist: String,
    val album: String,
    val pic: String,
)

data class AccountSubmitResult(val ok: Boolean, val message: String)

/**
 * YUMI 扫码协议：兼容 TV 1.4.x 的 token 遥控二维码、车机版无 token 遥控二维码，
 * 以及车机账号中心的 /account?act=... 二维码。
 *
 * 只访问二维码里的局域网 HTTP 地址，不经过任何第三方服务。
 */
object ScanProtocol {
    private const val UA = "Mozilla/5.0 (Linux; Android 13; YUMI MUSIC) AppleWebKit/537.36 Chrome/130 Mobile"
    private const val TV_PORT_START = 8121
    private const val TV_PORT_END = 8145
    private const val CAR_PORT_START = 8765
    private const val CAR_PORT_END = 8777

    private val URL_RE = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val RESULT_RE = Regex("""class="(ok|err)">(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL))

    /** 从扫码文本里找出目标并探测服务类型。网络访问请在 IO 线程调用。 */
    fun classify(raw: String): Result<ScanTarget> {
        val text = raw.trim()
        val urlText = URL_RE.find(text)?.value?.trimEnd('，', '。', ')', '）', ']', '】')
            ?: return Result.failure(IllegalArgumentException("这不是 YUMI 遥控器或账号登录二维码"))
        val uri = runCatching { Uri.parse(urlText) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("二维码内容无法识别"))
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("暂不支持这种二维码"))
        }
        val host = uri.host.orEmpty()
        if (host.isBlank()) return Result.failure(IllegalArgumentException("二维码地址不完整"))
        val origin = originOf(uri)

        // 1) 账号中心扫码桥：/account?act=login|register|recover[&d=...]
        val path = uri.path.orEmpty()
        val isAccountPath = path == "/account" || path.startsWith("/account/") ||
            path.endsWith("/account.html") || path.endsWith("/account/index.html")
        if (isAccountPath) {
            if (path.endsWith("/submit")) {
                return Result.failure(IllegalArgumentException("请扫描车机上的账号二维码，而不是提交地址"))
            }
            if (!LanNetworkBinder.isLanHost(host)) {
                return Result.failure(IllegalArgumentException(
                    "只支持同一 Wi-Fi / 热点下的车机账号二维码（当前地址：$host）",
                ))
            }
            val action = when (uri.getQueryParameter("act")) {
                "register" -> "register"
                "recover" -> "recover"
                else -> "login"
            }
            val deviceCode = uri.getQueryParameter("d").orEmpty()
            val relayId = uri.getQueryParameter("sid").orEmpty().trim()
            val relaySecret = uri.getQueryParameter("s").orEmpty().trim()
            return Result.success(
                ScanTarget.AccountBridge(origin, action, deviceCode, relayId, relaySecret),
            )
        }

        // 2) 遥控码：逐个候选地址探测首页 HTML，兼容旧版根路径 / 新版 token 路径。
        val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        val candidates = buildRemoteCandidates(uri, origin)
        var lastError: Throwable? = null
        var lastCode = 0
        for (candidate in candidates) {
            try {
                val res = httpRequest(candidate, "GET", null, 3200, followRedirects = true)
                lastCode = res.code
                if (res.code !in 200..299) continue
                val body = res.body
                val tvBase = baseFromCandidate(candidate)
                if (body.contains("YUMI MUSIC CAR") || body.contains("cmd?c=") || body.contains("playi")) {
                    return Result.success(ScanTarget.CarRemote(origin + "/"))
                }
                if (body.contains("扫码导入歌单")) {
                    return Result.failure(IllegalArgumentException("这是 YUMI TV 的「扫码导入歌单」二维码，不是遥控器码"))
                }
                if (body.contains("YUMI MUSIC TV") &&
                    (body.contains("手机遥控") || body.contains("api/move") || body.contains("api/state") ||
                        body.contains("遥控器风格") || body.contains("鼠标模式"))) {
                    return Result.success(ScanTarget.TvRemote(tvBase))
                }
                if (body.contains("遥控") && (body.contains("方向") || body.contains("鼠标") || body.contains("音量"))) {
                    // 旧版页面文案略有差异时按端口 / 路径兜底。
                    if (port in CAR_PORT_START..CAR_PORT_END) {
                        return Result.success(ScanTarget.CarRemote(origin + "/"))
                    }
                    if (port in TV_PORT_START..TV_PORT_END || path.trim('/').isNotBlank()) {
                        return Result.success(ScanTarget.TvRemote(tvBase))
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                // 所有候选地址共用同一 host:port；连接失败后换路径也不会成功，直接结束等待。
                break
            }
        }

        // 3) 服务一时连不上时，仍按端口/路径给出更准确的失败提示。
        val hint = when {
            port in CAR_PORT_START..CAR_PORT_END -> "已识别车机遥控码，但连不上 $host:$port"
            port in TV_PORT_START..TV_PORT_END || path.trim('/').isNotBlank() ->
                "已识别 TV 遥控码，但连不上 $host:$port"
            lastCode != 0 -> "设备返回 HTTP $lastCode，不是可用的遥控页面"
            else -> "不是可识别的 YUMI 遥控器或登录二维码"
        }
        val reason = lastError?.message?.takeIf { it.isNotBlank() }
        return Result.failure(IllegalStateException(
            if (hint.startsWith("已识别")) "$hint，请确认手机和设备连接同一个 Wi-Fi 后重试" else hint,
        ))
    }

    private fun buildRemoteCandidates(uri: Uri, origin: String): List<String> {
        val out = LinkedHashSet<String>()
        val rawPath = uri.path.orEmpty()
        val segments = rawPath.split('/').filter { it.isNotBlank() }
        val modeSuffixes = setOf("index.html", "rc", "mouse", "kb", "mirror")
        // 原始扫码地址
        val withSlash = if (uri.toString().endsWith("/")) uri.toString() else uri.toString() + "/"
        out.add(withSlash)
        // 去掉 /rc、/mouse 等模式子路径，回到 token 根路径
        if (segments.isNotEmpty()) {
            val baseSegs = if (segments.last() in modeSuffixes) segments.dropLast(1) else segments
            if (baseSegs.isNotEmpty()) {
                out.add(origin + "/" + baseSegs.joinToString("/") + "/")
            }
        }
        // 根路径（车机遥控）
        out.add(origin + "/")
        return out.toList()
    }

    private fun baseFromCandidate(candidate: String): String {
        val uri = Uri.parse(candidate)
        val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }.toMutableList()
        val modeSuffixes = setOf("index.html", "rc", "mouse", "kb", "mirror")
        while (segments.isNotEmpty() && segments.last() in modeSuffixes) {
            segments.removeAt(segments.lastIndex)
        }
        val origin = originOf(uri)
        return if (segments.isEmpty()) "$origin/" else "$origin/${segments.joinToString("/")}/"
    }

    private fun originOf(uri: Uri): String {
        val scheme = uri.scheme?.lowercase().orEmpty().ifBlank { "http" }
        val host = uri.host.orEmpty()
        val wrapHost = if (host.contains(":") && !host.startsWith("[")) "[$host]" else host
        return if (uri.port > 0) "$scheme://$wrapHost:${uri.port}" else "$scheme://$wrapHost"
    }

    fun httpRequest(
        url: String,
        method: String = "GET",
        form: String? = null,
        timeoutMs: Int = 4500,
        followRedirects: Boolean = false,
    ): HttpResult {
        val parsed = URL(url)
        if (parsed.protocol.equals("http", ignoreCase = true) && LanNetworkBinder.isLanHost(parsed.host)) {
            val viaLan = httpViaLanSocket(parsed, method, form, timeoutMs, followRedirects)
            if (viaLan != null) return viaLan
        }
        val conn = (parsed.openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = followRedirects
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "text/html,application/json,text/plain,*/*")
            conn.setRequestProperty("Connection", "close")
            if (method == "POST") {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                val bytes = (form ?: "").toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { readLimited(it, 160 * 1024) }.orEmpty()
            return HttpResult(code, body)
        } finally {
            conn.disconnect()
        }
    }

    /** 局域网 HTTP：通过绑定到 Wi-Fi/有线的 Socket 发请求，不污染同进程的云端中继网络。 */
    private fun httpViaLanSocket(
        startUrl: URL,
        method: String,
        form: String?,
        timeoutMs: Int,
        followRedirects: Boolean,
    ): HttpResult? {
        var current = startUrl
        var curMethod = method
        var curForm = form
        var hops = 0
        while (hops <= 4) {
            val socket: Socket = LanNetworkBinder.openSocket(current, timeoutMs) ?: return null
            try {
                val hostHeader = if (current.port > 0 && current.port != 80) {
                    "${current.host}:${current.port}"
                } else {
                    current.host
                }
                val requestPath = current.file.ifBlank { "/" }
                val bodyBytes = if (curMethod == "POST") (curForm ?: "").toByteArray(Charsets.UTF_8) else null
                val head = StringBuilder()
                head.append(curMethod).append(' ').append(requestPath).append(" HTTP/1.1\r\n")
                head.append("Host: ").append(hostHeader).append("\r\n")
                head.append("User-Agent: ").append(UA).append("\r\n")
                head.append("Accept: text/html,application/json,text/plain,*/*\r\n")
                head.append("Connection: close\r\n")
                if (bodyBytes != null) {
                    head.append("Content-Type: application/x-www-form-urlencoded; charset=UTF-8\r\n")
                    head.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                }
                head.append("\r\n")
                val out = socket.getOutputStream()
                out.write(head.toString().toByteArray(Charsets.UTF_8))
                if (bodyBytes != null) out.write(bodyBytes)
                out.flush()

                val input = BufferedInputStream(socket.getInputStream())
                val statusLine = readHttpLine(input)
                val parts = statusLine.split(" ", limit = 3)
                val code = parts.getOrNull(1)?.toIntOrNull()
                    ?: throw IOException("局域网设备返回异常响应")
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readHttpLine(input)
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] =
                            line.substring(idx + 1).trim()
                    }
                }
                if (followRedirects && code in 300..399 && hops < 4) {
                    val loc = headers["location"].orEmpty()
                    if (loc.isNotEmpty()) {
                        current = URL(current, loc)
                        curMethod = "GET"
                        curForm = null
                        hops++
                        continue
                    }
                }
                val body = readSocketBody(input, headers, 160 * 1024)
                return HttpResult(code, body)
            } finally {
                runCatching { socket.close() }
            }
        }
        return null
    }

    private fun readHttpLine(input: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun readSocketBody(
        input: InputStream,
        headers: Map<String, String>,
        limit: Int,
    ): String {
        val out = ByteArrayOutputStream()
        val chunked = headers["transfer-encoding"].orEmpty().lowercase().contains("chunked")
        if (chunked) {
            val buf = ByteArray(8192)
            while (out.size() < limit) {
                val line = readHttpLine(input)
                val size = line.substringBefore(';').trim().toIntOrNull(16) ?: break
                if (size <= 0) break
                var remain = size
                while (remain > 0 && out.size() < limit) {
                    val n = input.read(buf, 0, minOf(buf.size, remain, limit - out.size()))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remain -= n
                }
                if (remain > 0 || out.size() >= limit) break
                readHttpLine(input)
            }
        } else {
            val length = headers["content-length"]?.toLongOrNull()
            val buf = ByteArray(8192)
            val cap = if (length != null && length > 0) minOf(limit.toLong(), length).toInt() else limit
            while (out.size() < cap) {
                val n = input.read(buf, 0, minOf(buf.size, cap - out.size()))
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        return out.toString("UTF-8")
    }

    private fun readLimited(input: InputStream, limit: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < limit) {
            val n = input.read(buf, 0, minOf(buf.size, limit - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString("UTF-8")
    }

    private fun httpText(url: String, method: String = "GET", form: String? = null, timeoutMs: Int = 4500): String {
        val res = httpRequest(url, method, form, timeoutMs)
        if (res.code !in 200..299) throw IOException("HTTP ${res.code}")
        return res.body
    }

    // ---------------- TV 遥控 ----------------

    object Tv {
        private fun api(base: String, name: String, body: String = "", timeoutMs: Int = 3500): String {
            return httpText(base + "api/" + name, "POST", body, timeoutMs)
        }

        fun setMode(base: String, mode: String) {
            api(base, "mode", "m=" + enc(mode))
        }

        fun action(base: String, action: String) {
            api(base, "action", "a=" + enc(action))
        }

        fun move(base: String, dx: Float, dy: Float) {
            api(base, "move", "dx=" + String.format(java.util.Locale.US, "%.1f", dx) +
                "&dy=" + String.format(java.util.Locale.US, "%.1f", dy))
        }

        fun click(base: String) {
            api(base, "click", "")
        }

        fun tap(base: String, x: Float, y: Float) {
            api(base, "tap", "x=" + String.format(java.util.Locale.US, "%.1f", x) +
                "&y=" + String.format(java.util.Locale.US, "%.1f", y))
        }

        fun text(base: String, text: String) {
            api(base, "text", "t=" + enc(text.take(60)))
        }

        fun commit(base: String, text: String) {
            api(base, "commit", "t=" + enc(text.take(60)))
        }

        fun bye(base: String) {
            api(base, "bye", "")
        }

        fun state(base: String): TvMirror {
            val body = httpText(base + "api/state", "GET", null, 2500)
            val json = JSONObject(body)
            val arr = json.optJSONArray("hits") ?: JSONArray()
            val hits = ArrayList<TvHit>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                hits.add(
                    TvHit(
                        kind = o.optString("k", ""),
                        x = o.optDouble("x", 0.0).toFloat(),
                        y = o.optDouble("y", 0.0).toFloat(),
                        w = o.optDouble("w", 0.0).toFloat(),
                        h = o.optDouble("h", 0.0).toFloat(),
                        title = o.optString("t", ""),
                    ),
                )
            }
            return TvMirror(json.optString("t", "YUMI MUSIC TV"), hits)
        }
    }

    // ---------------- 车机遥控 ----------------

    object Car {
        fun status(base: String): CarStatus {
            val o = JSONObject(httpText(base + "status", "GET", null, 3000))
            return CarStatus(
                name = o.optString("name", ""),
                artist = o.optString("artist", ""),
                playing = o.optBoolean("playing", false),
                position = o.optLong("position", 0L),
                duration = o.optLong("duration", 0L),
            )
        }

        fun command(base: String, cmd: String) {
            httpText(base + "cmd?c=" + enc(cmd), "GET", null, 4000)
        }

        fun playIndex(base: String, index: Int) {
            httpText(base + "cmd?c=playi&i=" + index, "GET", null, 5000)
        }

        fun search(base: String, query: String): List<CarSong> {
            val o = JSONObject(httpText(base + "search?q=" + enc(query), "GET", null, 15000))
            val arr = o.optJSONArray("songs") ?: JSONArray()
            val out = ArrayList<CarSong>(arr.length())
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                out.add(
                    CarSong(
                        id = s.optString("id", ""),
                        name = s.optString("name", "未知歌曲"),
                        artist = s.optString("artist", ""),
                        album = s.optString("album", ""),
                        pic = s.optString("pic", ""),
                    ),
                )
            }
            return out
        }
    }

    // ---------------- 账号扫码桥 ----------------

    fun submitAccount(base: String, params: Map<String, String>, timeoutMs: Int = 22000): AccountSubmitResult {
        val body = params.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
        return try {
            val res = httpRequest(base.trimEnd('/') + "/account/submit", "POST", body, timeoutMs)
            if (res.code !in 200..299) {
                return AccountSubmitResult(false, "车机账号服务返回 HTTP ${res.code}，请重试")
            }
            val html = res.body
            val match = RESULT_RE.find(html)
            if (match != null) {
                val ok = match.groupValues[1] == "ok"
                val msg = htmlText(match.groupValues[2])
                AccountSubmitResult(ok, msg.ifBlank { if (ok) "车机已登录" else "操作未完成" })
            } else if (html.contains("操作成功")) {
                AccountSubmitResult(true, "车机已登录")
            } else {
                AccountSubmitResult(false, "车机返回了无法识别的内容，请重试")
            }
        } catch (t: Throwable) {
            AccountSubmitResult(false, "连接车机失败：${t.message ?: "请检查是否在同一 Wi-Fi"}")
        }
    }

    // ---------------- 跨网络云端中继 ----------------

    /**
     * 新版中继走 YUMI 反馈回复通道（replyTo = qr_<sid>）：无需登录令牌，车机按同一 replyTo
     * 读取加密回复并解密。旧 yumi-cloud 文件中继已下线，旧令牌/凭据代码全部移除。
     */
    private const val QR_RELAY_ENDPOINT = "https://splayer-music.pages.dev/api/yumi/feedback"

    private fun httpRaw(
        url: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
        timeoutMs: Int,
    ): HttpResult {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Connection", "close")
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                val bytes = body.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readLimited(it, 160 * 1024) }.orEmpty()
            return HttpResult(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun encryptRelay(secret: String, plain: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))
        val encKey = SecretKeySpec(digest.copyOfRange(0, 16), "AES")
        val macKey = SecretKeySpec(digest.copyOfRange(16, 32), "HmacSHA256")
        val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, encKey, IvParameterSpec(iv))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(macKey)
        mac.update(iv)
        mac.update(ct)
        val tag = mac.doFinal()
        return Base64.encodeToString(iv + tag + ct, Base64.NO_WRAP)
    }

    fun submitAccountRelay(
        relayId: String,
        relaySecret: String,
        params: Map<String, String>,
    ): AccountSubmitResult {
        if (!Regex("[A-Za-z0-9_-]{4,40}").matches(relayId) || relaySecret.length < 8) {
            return AccountSubmitResult(false, "二维码中继参数无效，请在车机上刷新二维码后重新扫描")
        }
        return try {
            val payload = JSONObject().put("v", 1)
            for ((k, v) in params) {
                if (k == "act" || v.isNotBlank()) payload.put(k, v)
            }
            val cipherText = encryptRelay(relaySecret, payload.toString())
            val replyTo = "qr_$relayId"
            val body = JSONObject()
                .put("replyTo", replyTo)
                .put("text", cipherText)
                .put("nick", "YUMI QR")
                .put("ver", yumi.music.BuildConfig.VERSION_NAME)
                .toString()
            var res = httpRaw(QR_RELAY_ENDPOINT, "POST", body, emptyMap(), 25000)
            // 仅在服务端明确 5xx/429 时重试一次；超时不盲目重发，避免车机重复收到同一授权。
            if (res.code >= 500 || res.code == 429) {
                Thread.sleep(400L)
                res = httpRaw(QR_RELAY_ENDPOINT, "POST", body, emptyMap(), 25000)
            }
            if (res.code !in 200..299) {
                return AccountSubmitResult(false, "加密中继返回 HTTP ${res.code}，请稍后再次点击提交")
            }
            // 站点接口未部署时可能回落到首页 HTML 并同样返回 200，必须确认业务 ok:true。
            val obj = runCatching { JSONObject(res.body) }.getOrNull()
            if (obj == null || !obj.optBoolean("ok", false)) {
                return AccountSubmitResult(false, "中继服务未确认接收，授权可能没有发出，请稍后重试")
            }
            val echoed = obj.optString("replyTo", "")
            if (echoed.isNotEmpty() && echoed != replyTo) {
                return AccountSubmitResult(false, "中继回执不匹配，请返回车机刷新二维码后重新扫描")
            }
            AccountSubmitResult(true, "授权已加密发送，车机将在几秒内自动登录并同步账号。")
        } catch (t: Throwable) {
            val msg = when {
                t is java.net.SocketTimeoutException -> "中继响应超时，请确认手机网络畅通后再次点击提交"
                t.message?.contains("timeout", ignoreCase = true) == true -> "中继响应超时，请确认手机网络畅通后再次点击提交"
                else -> t.message ?: "请检查手机网络连接"
            }
            AccountSubmitResult(false, "授权发送失败：$msg")
        }
    }

    private fun htmlText(s: String): String {
        return s.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .trim()
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}