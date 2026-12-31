package yumi.music.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import yumi.music.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

data class UpdateInfo(
    val version: String,
    val tag: String,
    val notes: String,
    val apkUrl: String,
    val size: Long,
)

sealed interface UpdateCheck {
    data class Latest(val version: String) : UpdateCheck
    data class Available(val info: UpdateInfo) : UpdateCheck
    data class Failed(val message: String) : UpdateCheck
}

class UpdateManager(private val context: Context) {

    private companion object {
        const val MIN_RANGE_BYTES = 4L * 1024 * 1024
    }

    private val apiUrl =
        "https://api.github.com/repos/z915088581/yumi-music-android/releases/latest"
    private val latestUrl =
        "https://github.com/z915088581/yumi-music-android/releases/latest"
    private val manifestUrls = listOf(
        "https://json.extendsclass.com/bin/aaabfcf",
        "https://extendsclass.com/api/json-storage/bin/aaabfcf",
    )

    private data class ManifestRelease(
        val version: String,
        val notes: String,
        val url: String,
        val size: Long,
    )

    suspend fun check(): UpdateCheck = withContext(Dispatchers.IO) {
      try {
        // 优先读取 YUMI 自己的更新清单：响应快，并且直接带高速 CDN 安装包地址。
        val viaManifest = runCatching { checkManifest() }.getOrNull()
        if (viaManifest is UpdateCheck.Available || viaManifest is UpdateCheck.Latest) {
            return@withContext viaManifest
        }
        val picker = MirrorPicker(context)
        // 先实测 GitHub API 的直连/镜像入口；gh-proxy 等节点通常能绕过 API 限额。
        val apiEndpoint = picker.fastestForApi(apiUrl)
        val viaApi = runCatching { checkApi(apiEndpoint) }.getOrNull()
        if (viaApi is UpdateCheck.Available || viaApi is UpdateCheck.Latest) {
            return@withContext viaApi
        }
        // API 被限额时，用当前镜像再读 releases/latest 页面；最后才退回直连。
        val pageEndpoint = if (apiEndpoint.direct) {
            GITHUB_ENDPOINTS.firstOrNull { !it.direct } ?: apiEndpoint
        } else {
            apiEndpoint
        }
        var last: UpdateCheck? = null
        val pageCandidates = listOf(pageEndpoint) + GITHUB_ENDPOINTS.filter { it.id != pageEndpoint.id }
        for (ep in pageCandidates) {
            val r = runCatching { checkByRedirect(ep) }.getOrNull()
            if (r is UpdateCheck.Available || r is UpdateCheck.Latest) return@withContext r
            if (r is UpdateCheck.Failed) last = r
        }
        last ?: UpdateCheck.Failed("检查更新失败")
      } catch (t: Throwable) {
        UpdateCheck.Failed(t.message?.takeIf { it.isNotBlank() } ?: "检查更新失败，请检查网络")
      }
    }

    private suspend fun checkManifest(): UpdateCheck? = coroutineScope {
        val custom = context.getSharedPreferences("yumi_update", Context.MODE_PRIVATE)
            .getString("manifest_url", "").orEmpty().trim()
        val urls = (listOfNotNull(custom.takeIf { it.isNotBlank() }) + manifestUrls).distinct()
        val items = urls.map { u ->
            async(Dispatchers.IO) { runCatching { fetchManifest(u) }.getOrNull() }
        }.awaitAll().filterNotNull()
        if (items.isEmpty()) return@coroutineScope null
        var best = items[0]
        for (item in items) {
            if (isNewer(item.version, best.version)) best = item
        }
        if (isNewer(best.version, BuildConfig.VERSION_NAME)) {
            UpdateCheck.Available(
                UpdateInfo(
                    version = best.version,
                    tag = "v${best.version}",
                    notes = best.notes,
                    apkUrl = best.url,
                    size = best.size,
                )
            )
        } else {
            UpdateCheck.Latest(best.version)
        }
    }

    private fun fetchManifest(url: String): ManifestRelease? {
        val conn = openGitHubConnection(cacheBust(url), null, 4_000, 5_500)
        return try {
            if (conn.responseCode != 200) error("更新清单 HTTP ${conn.responseCode}")
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val json = parseManifestJson(raw) ?: error("更新清单不是有效 JSON")
            val version = json.optString("versionName", json.optString("version_name", ""))
                .trim().removePrefix("v")
            val apkUrl = json.optString("url", json.optString("apkUrl", "")).trim()
            if (version.isBlank() || apkUrl.isBlank()) error("更新清单缺少版本或下载地址")
            ManifestRelease(
                version = version,
                notes = json.optString("changelog", json.optString("notes", "")).trim(),
                url = apkUrl,
                size = json.optLong("size", json.optLong("apkSize", 0L)),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun parseManifestJson(raw: String): JSONObject? {
        val candidates = ArrayList<String>()
        candidates.add(raw)
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) candidates.add(raw.substring(start, end + 1))
        for (text in candidates) {
            try {
                val o = JSONObject(text)
                if (o.optString("url", o.optString("apkUrl", "")).isNotBlank()) return o
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun cacheBust(u: String): String {
        val t = "t=${System.currentTimeMillis()}"
        return if (u.contains('?')) "$u&$t" else "$u?$t"
    }

    private fun checkApi(endpoint: GitHubEndpoint): UpdateCheck {
        val conn = openGitHubConnection(endpoint.wrap(apiUrl), null, 12_000, 20_000)
        return try {
            if (conn.responseCode !in 200..299) error("GitHub API ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v")
            val notes = json.optString("body").trim()
            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var size = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        size = a.optLong("size")
                        break
                    }
                }
            }
            if (tag.isBlank() || apkUrl.isBlank()) error("最新 Release 里没有 APK")
            if (isNewer(tag, BuildConfig.VERSION_NAME)) {
                UpdateCheck.Available(UpdateInfo(tag, "v$tag", notes, apkUrl, size))
            } else {
                UpdateCheck.Latest(tag)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun checkByRedirect(endpoint: GitHubEndpoint): UpdateCheck = runCatching {
        val conn = openGitHubConnection(endpoint.wrap(latestUrl), null, 12_000, 20_000)
        try {
            val code = conn.responseCode
            if (code !in 200..399) error("GitHub $code")
            val location = conn.getHeaderField("Location") ?: conn.url.toString()
            var tag = Regex("/tag/([^/]+)").find(location)
                ?.groupValues?.get(1)?.removePrefix("v")
            if (tag == null && code == 200) {
                // 有的镜像直接把 releases/latest 渲染成 HTML，不返回 Location。
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                tag = Regex("releases/tag/v?([0-9][0-9.]*)").find(body)
                    ?.groupValues?.get(1)?.removePrefix("v")
            }
            if (tag.isNullOrBlank()) error("无法解析最新版本")
            if (isNewer(tag, BuildConfig.VERSION_NAME)) {
                val apkUrl =
                    "https://github.com/z915088581/yumi-music-android/releases/download/v$tag/YUMI-MUSIC-$tag-android.apk"
                UpdateCheck.Available(UpdateInfo(tag, "v$tag", "", apkUrl, 0))
            } else {
                UpdateCheck.Latest(tag)
            }
        } finally {
            conn.disconnect()
        }
    }.getOrElse { UpdateCheck.Failed(it.message ?: "检查更新失败") }

    suspend fun download(
        info: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "YUMI-MUSIC-${info.version}.apk")
        val part = File(dir, "YUMI-MUSIC-${info.version}.part")
        part.delete()
        onProgress(-1f)

        val isGithub = info.apkUrl.contains("github.com/") || info.apkUrl.contains("githubusercontent.com/")
        var total = info.size
        var completed = false
        var lastError: Throwable? = null

        suspend fun attempt(url: String) {
            part.delete()
            if (total <= 0) total = probeDownload(info, url).total
            if (total >= MIN_RANGE_BYTES) {
                val ranged = runCatching {
                    downloadRanged(url, total, part, onProgress)
                }.exceptionOrNull()
                if (ranged != null) {
                    lastError = ranged
                    part.delete()
                }
            }
            if (!part.exists() || part.length() <= 0 || (total > 0 && part.length() != total)) {
                part.delete()
                try {
                    // 单连接断点续传 + 多次重试：镜像对并发分段限流时也能下完。
                    downloadResumable(url, total, part, onProgress, 3)
                } catch (t: Throwable) {
                    lastError = t
                    part.delete()
                }
            }
            if (part.exists() && part.length() > 0 && (total <= 0 || part.length() == total)) {
                completed = true
            }
        }

        // 高速 CDN 直链直接下载，不做 GitHub 镜像测速；失败后再回退 GitHub 多个镜像。
        if (!isGithub) {
            try {
                attempt(info.apkUrl)
            } catch (t: Throwable) {
                lastError = t
                part.delete()
            }
        }
        if (!completed) {
            val githubAsset = if (isGithub) info.apkUrl
                else "https://github.com/z915088581/yumi-music-android/releases/download/${info.tag}/YUMI-MUSIC-${info.version}-android.apk"
            val picker = MirrorPicker(context)
            val best = picker.fastestForDownload(githubAsset)
            // 直连被墙时不能只试 direct：把其余镜像全部作为后备，避免一次超时就宣告下载失败。
            val candidates = listOf(best) + GITHUB_ENDPOINTS.filter { it.id != best.id }
            for (endpoint in candidates) {
                if (completed) break
                try {
                    attempt(endpoint.wrap(githubAsset))
                } catch (t: Throwable) {
                    lastError = t
                    part.delete()
                }
            }
        }
        if (!completed) {
            val reason = lastError?.message?.takeIf { it.isNotBlank() } ?: "网络中断"
            throw IOException("下载失败：$reason")
        }

        if (total > 0 && part.length() != total) {
            error("更新包不完整（${part.length()} / $total 字节）")
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) error("无法保存更新包")
        try {
            verifyApkSignature(target)
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
        target
    }

    /**
     * 单连接下载，支持断点续传：连接中断后从已写入的字节继续，最多重试 maxAttempts 次。
     * 解决镜像对多段并发限流/掐断导致整包反复从头下载、最终失败的问题。
     */
    private fun downloadResumable(
        url: String,
        total: Long,
        target: File,
        onProgress: (Float) -> Unit,
        maxAttempts: Int = 3,
    ) {
        var lastError: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            try {
                var existing = if (target.exists()) target.length() else 0L
                if (total > 0 && existing == total) return
                if (total > 0 && existing > total) {
                    target.delete()
                    existing = 0L
                }
                val conn = openGitHubConnection(
                    url,
                    if (existing > 0) "bytes=$existing-" else null,
                    15_000,
                    60_000,
                )
                try {
                    val code = conn.responseCode
                    if (existing > 0 && code == 416) {
                        if (total > 0 && existing == total) return
                        target.delete()
                        throw IOException("续传位置无效 HTTP 416")
                    }
                    val append: Boolean
                    val base: Long
                    if (existing > 0 && code == 206) {
                        append = true
                        base = existing
                    } else if (code in 200..299) {
                        append = false
                        base = 0L
                        target.delete()
                    } else {
                        throw IOException("下载失败 HTTP $code")
                    }
                    val expected = totalFrom(conn, total)
                    val done = AtomicLong(base)
                    val lastReport = AtomicLong(0)
                    onProgress(if (expected > 0) (base.toFloat() / expected).coerceIn(0f, 1f) else -1f)
                    conn.inputStream.use { input ->
                        FileOutputStream(target, append).use { out ->
                            val buffer = ByteArray(512 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                report(done.addAndGet(read.toLong()), expected, lastReport, onProgress)
                            }
                            out.fd.sync()
                        }
                    }
                    val len = target.length()
                    if (expected > 0 && len < expected) {
                        throw IOException("连接中断（$len / $expected）")
                    }
                    return
                } finally {
                    conn.disconnect()
                }
            } catch (t: Throwable) {
                lastError = t
                // 有进展的失败留着重试续传；完全没进展也继续下一次尝试。
            }
        }
        throw lastError ?: IOException("下载失败")
    }

    private data class DownloadProbe(
        val url: String,
        val total: Long,
        val supportsRange: Boolean,
    )

    private fun probeDownload(info: UpdateInfo, url: String): DownloadProbe {
        val conn = openGitHubConnection(url, "bytes=0-0")
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("探测更新包 HTTP $code")
            val total = totalFrom(conn, info.size)
            DownloadProbe(
                url = conn.url.toString(),
                total = total,
                supportsRange = code == 206
                    && total > 0
                    && conn.getHeaderField("Accept-Ranges")?.contains("bytes", true) == true,
            )
        } finally {
            conn.disconnect()
        }
    }

    /** 4 路 Range 并发；GitHub 单连接经常被限速，分段后通常能快数倍。 */
    private suspend fun downloadRanged(
        url: String,
        total: Long,
        target: File,
        onProgress: (Float) -> Unit,
    ) = coroutineScope {
        val segmentCount = 4
        val segmentSize = (total + segmentCount - 1) / segmentCount
        val done = AtomicLong(0)
        val lastReport = AtomicLong(0)
        val segments = (0 until segmentCount).mapNotNull { i ->
            val start = i * segmentSize
            if (start >= total) return@mapNotNull null
            val end = minOf(total - 1, start + segmentSize - 1)
            Triple(start, end, File("${target.absolutePath}.$i"))
        }
        try {
            segments.map { (start, end, file) ->
                async(Dispatchers.IO) {
                    downloadSegment(url, start, end, file, total, done, lastReport, onProgress)
                }
            }.awaitAll()
            FileOutputStream(target).use { out ->
                segments.forEach { (_, _, file) ->
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(512 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
                out.fd.sync()
            }
        } finally {
            segments.forEach { (_, _, file) -> file.delete() }
        }
    }

    private fun downloadSegment(
        url: String,
        start: Long,
        end: Long,
        target: File,
        total: Long,
        done: AtomicLong,
        lastReport: AtomicLong,
        onProgress: (Float) -> Unit,
    ) {
        val conn = openGitHubConnection(url, "bytes=$start-$end", 15_000, 60_000)
        try {
            val code = conn.responseCode
            if (code != 206) error("分段 HTTP $code")
            val expected = end - start + 1
            FileOutputStream(target).use { out ->
                conn.inputStream.use { input ->
                    val buffer = ByteArray(512 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        report(done.addAndGet(read.toLong()), total, lastReport, onProgress)
                    }
                }
                out.fd.sync()
            }
            if (target.length() != expected) {
                error("分段不完整（${target.length()} / $expected）")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadSingle(
        url: String,
        knownTotal: Long,
        target: File,
        onProgress: (Float) -> Unit,
    ) {
        val conn = openGitHubConnection(url, null)
        try {
            if (conn.responseCode !in 200..299) error("下载失败 HTTP ${conn.responseCode}")
            val total = totalFrom(conn, knownTotal)
            val done = AtomicLong(0)
            val lastReport = AtomicLong(0)
            onProgress(if (total > 0) 0f else -1f)
            conn.inputStream.use { input ->
                FileOutputStream(target).use { out ->
                    val buffer = ByteArray(512 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        report(done.addAndGet(read.toLong()), total, lastReport, onProgress)
                    }
                    out.fd.sync()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 镜像节点是第三方传输层，下载完成后必须核对包名与签名，
     * 与当前已安装的 YUMI MUSIC 不一致就拒绝安装。
     */
    @Suppress("DEPRECATION")
    private fun verifyApkSignature(file: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: error("更新包无法解析")
        if (archive.packageName != context.packageName) error("更新包包名不一致")
        val minSdk = archive.applicationInfo?.minSdkVersion ?: 0
        if (minSdk > Build.VERSION.SDK_INT) error("更新包要求 Android API $minSdk 或更高版本")
        val incoming = currentSigners(archive)
        val installed = currentSigners(pm.getPackageInfo(context.packageName, flags))
        if (incoming.isNullOrEmpty() || installed.isNullOrEmpty()) error("更新包缺少签名")
        val incomingSet = signerHashes(incoming)
        val installedSet = signerHashes(installed)
        if (incomingSet.isEmpty() || incomingSet != installedSet) error("更新包签名不一致")
    }

    // Android 7/8 没有 SigningInfo。新旧接口都必须取得签名并完整匹配。
    @Suppress("DEPRECATION")
    private fun currentSigners(info: PackageInfo): Array<out android.content.pm.Signature>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }

    private fun signerHashes(signers: Array<out android.content.pm.Signature>): Set<String> {
        return signers.map { signature ->
            MessageDigest.getInstance("SHA-256")
                .digest(signature.toByteArray())
                .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        }.toSet()
    }

    private fun totalFrom(conn: HttpURLConnection, fallback: Long): Long {
        val contentRange = conn.getHeaderField("Content-Range").orEmpty()
        val rangeTotal = Regex("/(\\d+)\\s*$").find(contentRange)
            ?.groupValues?.get(1)?.toLongOrNull()
        return rangeTotal
            ?: conn.contentLengthLong.takeIf { it > 0 }
            ?: fallback
    }

    private fun report(
        done: Long,
        total: Long,
        lastReport: AtomicLong,
        onProgress: (Float) -> Unit,
    ) {
        val now = System.currentTimeMillis()
        if (now - lastReport.get() < 120 && (total <= 0 || done < total)) return
        lastReport.set(now)
        onProgress(
            if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f,
        )
    }

    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(Uri.parse("package:${context.packageName}"))
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun install(file: File): Result<Unit> = runCatching {
        require(file.exists() && file.length() > 0) { "更新包不存在" }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.update",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val a = latest.split('.').map { it.toIntOrNull() ?: 0 }
        val b = current.split('.').map { it.toIntOrNull() ?: 0 }
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
