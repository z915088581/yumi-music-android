package yumi.music.app.update

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min
import yumi.music.BuildConfig
import yumi.music.YLog

/**
 * GitHub 直连在部分网络下会被限速或阻断；这里列出可用的镜像前缀，
 * 用一小段 Range 请求实时测速，更新检查和下载都走当前最快的入口。
 *
 * 镜像只负责传输，APK 下载完成后仍会做包名/签名校验，避免第三方节点篡改。
 */
internal data class GitHubEndpoint(
    val id: String,
    val label: String,
    val prefix: String,
) {
    val direct: Boolean get() = prefix.isBlank()

    fun wrap(target: String): String = if (direct) target else prefix + target
}

internal val GITHUB_ENDPOINTS = listOf(
    GitHubEndpoint("direct", "GitHub 直连", ""),
    GitHubEndpoint("ghfast", "ghfast.top", "https://ghfast.top/"),
    GitHubEndpoint("ghproxy_net", "ghproxy.net", "https://ghproxy.net/"),
    GitHubEndpoint("ghproxy", "gh-proxy.com", "https://gh-proxy.com/"),
)

/** 所有 GitHub 请求统一走这里，手动跟随 302，确保 Range 头不会在跳转时丢失。 */
internal fun openGitHubConnection(
    url: String,
    range: String?,
    connectTimeoutMs: Int = 15_000,
    readTimeoutMs: Int = 45_000,
): HttpURLConnection {
    var current = URL(url)
    var redirects = 0
    while (true) {
        require(current.protocol == "https" && current.userInfo == null) { "升级仅允许 HTTPS" }
        val conn = (current.openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "YUMI-MUSIC/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept-Encoding", "identity")
            if (range != null) setRequestProperty("Range", range)
        }
        val code = conn.responseCode
        if (code in 301..308 && code != 304) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (!location.isNullOrBlank() && redirects++ < 5) {
                current = URL(current, location)
                continue
            }
            error("GitHub 跳转过多")
        }
        return conn
    }
}

private data class MirrorSample(
    val endpoint: GitHubEndpoint,
    val bytes: Long,
    val elapsedMs: Long,
)

internal class MirrorPicker(context: Context) {

    private val prefs = context.getSharedPreferences("yumi_update", Context.MODE_PRIVATE)

    suspend fun fastestForApi(apiUrl: String): GitHubEndpoint {
        val cached = cached("mirror_api", 30 * 60_000L)
        if (cached != null) return cached
        val best = measureAll(apiUrl, 24 * 1024, 6_000L)
            .maxByOrNull { it.bytes.toDouble() / max(it.elapsedMs, 1L) }
            ?.endpoint
            ?: GITHUB_ENDPOINTS.first()
        save("mirror_api", best)
        YLog.log("update mirror api: ${best.label}")
        return best
    }

    suspend fun fastestForDownload(assetUrl: String): GitHubEndpoint {
        val cached = cached("mirror_dl", 20 * 60_000L)
        if (cached != null) return cached
        val best = measureAll(assetUrl, 96 * 1024, 6_000L)
            .maxByOrNull { it.bytes.toDouble() / max(it.elapsedMs, 1L) }
            ?.endpoint
            ?: GITHUB_ENDPOINTS.first()
        save("mirror_dl", best)
        YLog.log("update mirror download: ${best.label}, ${best.prefix}")
        return best
    }

    private suspend fun measureAll(
        target: String,
        sampleBytes: Long,
        budgetMs: Long,
    ): List<MirrorSample> = coroutineScope {
        GITHUB_ENDPOINTS.map { endpoint ->
            async(Dispatchers.IO) {
                runCatching {
                    withTimeoutOrNull(budgetMs) {
                        sample(endpoint, target, sampleBytes)
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    private fun sample(
        endpoint: GitHubEndpoint,
        target: String,
        sampleBytes: Long,
    ): MirrorSample? {
        val started = SystemClock.elapsedRealtime()
        var conn: HttpURLConnection? = null
        return try {
            conn = openGitHubConnection(
                endpoint.wrap(target),
                "bytes=0-${sampleBytes - 1}",
                connectTimeoutMs = 4_000,
                readTimeoutMs = 5_000,
            )
            val code = conn.responseCode
            if (code !in 200..206) return null
            var read = 0L
            conn.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (read < sampleBytes) {
                    val count = input.read(buffer, 0, min(buffer.size.toLong(), sampleBytes - read).toInt())
                    if (count <= 0) break
                    read += count
                }
                // 不读完整个 APK；只要拿到样本就断开。
            }
            if (read <= 0) return null
            val elapsed = max(SystemClock.elapsedRealtime() - started, 1L)
            MirrorSample(endpoint, read, elapsed)
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }

    private fun cached(key: String, ttlMs: Long): GitHubEndpoint? {
        val id = prefs.getString(key, null) ?: return null
        val savedAt = prefs.getLong("${key}_at", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > ttlMs) return null
        return GITHUB_ENDPOINTS.firstOrNull { it.id == id }
    }

    private fun save(key: String, endpoint: GitHubEndpoint) {
        prefs.edit()
            .putString(key, endpoint.id)
            .putLong("${key}_at", System.currentTimeMillis())
            .apply()
    }
}
