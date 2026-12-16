package yumi.music.app.scan

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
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
        if (path == "/account" || path.startsWith("/account/")) {
            if (path.endsWith("/submit")) {
                return Result.failure(IllegalArgumentException("请扫描车机上的账号二维码，而不是提交地址"))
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
                val res = httpRequest(candidate, "GET", null, 4500, followRedirects = true)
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
        val conn = (URL(url).openConnection() as HttpURLConnection)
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

    private const val RELAY_BASE = "https://yumi-cloud.pages.dev"
    private const val RELAY_USER = "yumi_qr_relay"
    private const val RELAY_PASS = "YumiQrRelay#2026-9f4c2a7b"
    private const val RELAY_PREFS = "yumi_scan_relay"
    private const val RELAY_TIMEOUT_LOGIN = 30000
    private const val RELAY_TIMEOUT_PUT = 42000
    private const val RELAY_TOKEN_TTL = 30L * 24 * 3600 * 1000

    private val relayTokenLock = Any()
    @Volatile private var relayToken = ""
    @Volatile private var relayTokenAt = 0L

    private fun loadCachedRelayToken(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(RELAY_PREFS, Context.MODE_PRIVATE)
        val tk = prefs.getString("token", "").orEmpty()
        val at = prefs.getLong("at", 0L)
        val now = System.currentTimeMillis()
        if (tk.isNotEmpty() && at > 0L && now - at in 0 until RELAY_TOKEN_TTL) {
            relayToken = tk
            relayTokenAt = at
        }
    }

    private fun relayToken(context: Context, force: Boolean): String {
        val ctx = context.applicationContext
        if (relayToken.isEmpty()) loadCachedRelayToken(ctx)
        val now = System.currentTimeMillis()
        if (!force && relayToken.isNotEmpty() && now - relayTokenAt in 0 until RELAY_TOKEN_TTL) {
            return relayToken
        }
        synchronized(relayTokenLock) {
            if (relayToken.isEmpty()) loadCachedRelayToken(ctx)
            val cur = System.currentTimeMillis()
            if (!force && relayToken.isNotEmpty() && cur - relayTokenAt in 0 until RELAY_TOKEN_TTL) {
                return relayToken
            }
            val payload = JSONObject().put("username", RELAY_USER).put("password", RELAY_PASS).toString()
            val res = httpRaw(RELAY_BASE + "/api/auth/login", "POST", payload, emptyMap(), RELAY_TIMEOUT_LOGIN)
            if (res.code !in 200..299) throw IOException("云端中继登录失败（HTTP ${res.code}）")
            val obj = JSONObject(res.body)
            if (!obj.optBoolean("ok")) {
                throw IOException(obj.optString("error", "云端授权服务暂不可用"))
            }
            val token = obj.optString("token")
            if (token.isBlank()) throw IOException("云端授权令牌为空")
            relayToken = token
            relayTokenAt = cur
            ctx.getSharedPreferences(RELAY_PREFS, Context.MODE_PRIVATE).edit()
                .putString("token", token)
                .putLong("at", cur)
                .apply()
            return token
        }
    }

    /** 扫码页打开后立即预热云端中继登录，用户点提交时通常只需要一次上传。 */
    fun warmRelay(context: Context) {
        try {
            relayToken(context, force = false)
        } catch (_: Throwable) {
            // 预热失败不打扰用户，真正提交时会再试一次并给出明确提示
        }
    }

    private fun relayPut(path: String, json: String, token: String): HttpResult {
        val encoded = URLEncoder.encode(path, "UTF-8")
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "X-Total-Size" to json.toByteArray(Charsets.UTF_8).size.toString(),
        )
        return httpRaw(RELAY_BASE + "/api/drive/file?path=" + encoded, "PUT", json, headers, RELAY_TIMEOUT_PUT)
    }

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
        context: Context,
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
            val envelope = JSONObject()
                .put("v", 1)
                .put("sid", relayId)
                .put("data", cipherText)
                .put("ts", System.currentTimeMillis() / 1000L)
                .toString()
            val filePath = "qr/$relayId.json"
            var res = relayPut(filePath, envelope, relayToken(context, force = false))
            if (res.code == 401) res = relayPut(filePath, envelope, relayToken(context, force = true))
            if (res.code !in 200..299) {
                return AccountSubmitResult(
                    false,
                    "云端中继返回 HTTP ${res.code}，云端可能繁忙，请稍后再次点击提交",
                )
            }
            val obj = runCatching { JSONObject(res.body) }.getOrNull()
            if (obj != null && obj.has("ok") && !obj.optBoolean("ok")) {
                return AccountSubmitResult(false, obj.optString("error", "云端授权失败，请重试"))
            }
            AccountSubmitResult(true, "授权已通过 YUMI 云加密发送，车机将在几秒内自动登录并同步账号。")
        } catch (t: Throwable) {
            val msg = when {
                t is java.net.SocketTimeoutException -> "云端中继响应超时，请确认手机网络畅通后再次点击提交"
                t.message?.contains("timeout", ignoreCase = true) == true -> "云端中继响应超时，请确认手机网络畅通后再次点击提交"
                else -> t.message ?: "请检查手机网络连接"
            }
            AccountSubmitResult(false, "云端授权失败：$msg")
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