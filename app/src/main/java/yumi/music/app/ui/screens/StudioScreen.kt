package yumi.music.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import yumi.music.BuildConfig
import yumi.music.app.data.SourceOption
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.update.UpdateCheck
import yumi.music.app.update.UpdateInfo
import yumi.music.app.update.UpdateManager
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.YumiPill
import java.io.File

private val effectOptions = listOf(
    "关闭", "流行", "摇滚", "古典", "人声", "爵士", "电子", "低音",
)

private val speedOptions = listOf(
    0.75f to "0.75×",
    1f to "1.0×",
    1.25f to "1.25×",
    1.5f to "1.5×",
    2f to "2.0×",
)

private val sleepOptions = listOf(0, 15, 30, 45, 60, 90)

private val accentOptions = listOf(
    0xFF0A84FF.toInt(),
    0xFF34C759.toInt(),
    0xFFFF9F0A.toInt(),
    0xFFFF375F.toInt(),
    0xFFAF52DE.toInt(),
    0xFF2FC6C6.toInt(),
)

/** 设置页：原「调音台」的全部内容 + 方控 + 在线更新，集中在一页。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    sources: List<SourceOption>,
    sourceIndex: Int,
    qualityLabels: List<String>,
    qualityIndex: Int,
    effectMode: Int,
    speed: Float,
    sleepRemainingMs: Long,
    lyricWindowOn: Boolean,
    wallpaperPath: String,
    accentColor: Int,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSource: (Int) -> Unit,
    onQuality: (Int) -> Unit,
    onEffect: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onSleepTimer: (Int) -> Unit,
    onLyricWindow: (Boolean) -> Unit,
    onPickWallpaper: (Uri) -> Unit,
    onClearWallpaper: () -> Unit,
    onAccent: (Int) -> Unit,
) {
    val c = yumiColors
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = if (wide) 40.dp else 20.dp,
            end = if (wide) 40.dp else 20.dp,
            top = if (wide) 30.dp else 14.dp,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                text = "设置",
                style = if (wide) MaterialTheme.typography.displayMedium
                else MaterialTheme.typography.displaySmall,
                color = c.text,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "让音乐更合心意",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(6.dp))
        }

        item {
            SettingCard(
                number = "01",
                title = "音源优先级",
                desc = "自动会轮询五家官方接口；指定音源时只在单源内搜索。",
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sources.forEach { src ->
                        YumiPill(
                            text = src.label,
                            selected = src.index == sourceIndex,
                            onClick = { onSource(src.index) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = c.sage,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "当前：${sources.firstOrNull { it.index == sourceIndex }?.label ?: "自动"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
            }
        }

        item {
            SettingCard(
                number = "02",
                title = "默认音质",
                desc = "取流失败时会自动按音质档位降级，再跨源匹配免费版本。",
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    qualityLabels.forEachIndexed { index, label ->
                        YumiPill(
                            text = label,
                            selected = index == qualityIndex,
                            onClick = { onQuality(index) },
                        )
                    }
                }
            }
        }

        item {
            AudioEffectCard(
                effectMode = effectMode,
                speed = speed,
                onEffect = onEffect,
                onSpeed = onSpeed,
            )
        }

        item {
            SleepTimerCard(
                remainingMs = sleepRemainingMs,
                onSelect = onSleepTimer,
            )
        }

        item {
            LyricWindowCard(
                enabled = lyricWindowOn,
                onToggle = onLyricWindow,
            )
        }

        item {
            WallpaperCard(
                wallpaperPath = wallpaperPath,
                accentColor = accentColor,
                onPick = onPickWallpaper,
                onClear = onClearWallpaper,
                onAccent = onAccent,
            )
        }

        item { SteeringPanel() }

        item { UpdateCard(number = "07") }

        item {
            SettingCard(number = "08", title = "关于 YUMI 2.9", desc = "") {
                InfoRow("版本", "2.9.9 · 通透玻璃")
                InfoRow("最低系统", "Android 10（API 29）")
                InfoRow("界面", "Jetpack Compose · Material 3")
                InfoRow("后端", "SourceHub / MusicService 原样保留")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "音乐版权归各平台与版权方所有。本项目仅用于个人学习与技术研究，请支持正版音乐。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioEffectCard(
    effectMode: Int,
    speed: Float,
    onEffect: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
) {
    val c = yumiColors
    SettingCard(
        number = "03",
        title = "音频效果",
        desc = "均衡器预设与播放倍速，选中立即生效。",
    ) {
        Text("均衡预设", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            effectOptions.forEachIndexed { index, label ->
                YumiPill(
                    text = label,
                    selected = index == effectMode,
                    onClick = { onEffect(index) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("播放速度", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            speedOptions.forEach { (value, label) ->
                YumiPill(
                    text = label,
                    selected = kotlin.math.abs(speed - value) < 0.01f,
                    onClick = { onSpeed(value) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SleepTimerCard(
    remainingMs: Long,
    onSelect: (Int) -> Unit,
) {
    val c = yumiColors
    var chosen by remember { mutableStateOf(0) }
    val remainMinutes = ((remainingMs + 59_999L) / 60_000L).toInt()
    SettingCard(
        number = "04",
        title = "睡眠定时",
        desc = "到点自动暂停播放，睡前听歌不用起身关。",
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sleepOptions.forEach { minutes ->
                YumiPill(
                    text = if (minutes == 0) "关闭" else "$minutes 分钟",
                    selected = chosen == minutes,
                    onClick = {
                        chosen = minutes
                        onSelect(minutes)
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (remainingMs > 0) {
                "剩余约 $remainMinutes 分钟，到点会自动暂停"
            } else {
                "当前未开启睡眠定时"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (remainingMs > 0) c.sage else c.textFaint,
        )
    }
}

@Composable
private fun LyricWindowCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        onToggle(Settings.canDrawOverlays(context))
    }
    SettingCard(
        number = "05",
        title = "桌面歌词",
        desc = "回到桌面后把当前歌词与翻译悬浮在最上层，可拖动，点一下隐藏。",
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (enabled) "桌面歌词已开启" else "桌面歌词未开启",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                )
                Text(
                    text = if (enabled) {
                        "回到桌面即可看到歌词条"
                    } else {
                        "需要「显示在其他应用上层」权限"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
            }
            YumiPill(
                text = if (enabled) "关闭" else "开启",
                selected = enabled,
                onClick = {
                    if (enabled) {
                        onToggle(false)
                    } else if (Settings.canDrawOverlays(context)) {
                        onToggle(true)
                    } else {
                        permissionLauncher.launch(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WallpaperCard(
    wallpaperPath: String,
    accentColor: Int,
    onPick: (Uri) -> Unit,
    onClear: () -> Unit,
    onAccent: (Int) -> Unit,
) {
    val c = yumiColors
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) onPick(uri)
    }
    SettingCard(
        number = "06",
        title = "壁纸与主题",
        desc = "自定义强调色和氛围壁纸，选完立即应用到整个界面。",
    ) {
        Text("主题色", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            accentOptions.forEach { color ->
                val selected = color == accentColor
                Box(
                    Modifier
                        .size(if (selected) 40.dp else 36.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) c.text else c.hairline,
                            shape = CircleShape,
                        )
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .liquidClickable(
                            onClick = { onAccent(color) },
                            pressedScale = 0.9f,
                            glow = 0.12f,
                            radius = 20.dp,
                        ),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("氛围壁纸", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (wallpaperPath.isBlank()) {
                "当前使用默认的渐变氛围背景"
            } else {
                "已启用自定义图片壁纸"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (wallpaperPath.isBlank()) c.textFaint else c.sage,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YumiPill(
                text = "选择壁纸",
                selected = false,
                onClick = { picker.launch("image/*") },
            )
            if (wallpaperPath.isNotBlank()) {
                YumiPill(
                    text = "恢复默认",
                    selected = false,
                    onClick = onClear,
                )
            }
        }
    }
}

private sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data class Latest(val version: String) : UpdateUi
    data class Available(val info: UpdateInfo) : UpdateUi
    data class Downloading(val progress: Float) : UpdateUi
    data class Downloaded(val file: File, val version: String) : UpdateUi
    data class Failed(val message: String) : UpdateUi
}

@Composable
private fun UpdateCard(number: String) {
    val c = yumiColors
    val context = LocalContext.current
    val manager = remember { UpdateManager(context) }
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }
    var state by remember { mutableStateOf<UpdateUi>(UpdateUi.Idle) }
    var pendingFile by remember { mutableStateOf<File?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val file = pendingFile
        if (file != null && manager.canInstall()) {
            manager.install(file).onSuccess {
                state = UpdateUi.Downloaded(file, file.name.removePrefix("YUMI-MUSIC-").removeSuffix(".apk"))
            }.onFailure {
                state = UpdateUi.Failed("安装器打不开：${it.message}")
            }
        } else if (file != null) {
            state = UpdateUi.Downloaded(file, file.name.removePrefix("YUMI-MUSIC-").removeSuffix(".apk"))
            state = UpdateUi.Failed("没有授予「安装未知应用」权限")
        }
    }

    fun install(file: File, version: String) {
        if (!manager.canInstall()) {
            pendingFile = file
            permissionLauncher.launch(manager.installPermissionIntent())
            return
        }
        manager.install(file)
            .onSuccess { state = UpdateUi.Downloaded(file, version) }
            .onFailure { state = UpdateUi.Failed("安装器打不开：${it.message}") }
    }

    fun check() {
        if (state is UpdateUi.Checking || state is UpdateUi.Downloading) return
        scope.launch {
            state = UpdateUi.Checking
            when (val result = manager.check()) {
                is UpdateCheck.Latest -> state = UpdateUi.Latest(result.version)
                is UpdateCheck.Available -> state = UpdateUi.Available(result.info)
                is UpdateCheck.Failed -> state = UpdateUi.Failed(result.message)
            }
        }
    }

    fun download(info: UpdateInfo) {
        scope.launch {
            state = UpdateUi.Downloading(0f)
            runCatching {
                manager.download(info) { progress ->
                    main.post { state = UpdateUi.Downloading(progress) }
                }
            }.onSuccess { file ->
                state = UpdateUi.Downloaded(file, info.version)
                install(file, info.version)
            }.onFailure {
                state = UpdateUi.Failed("下载失败：${it.message}")
            }
        }
    }

    SettingCard(
        number = number,
        title = "在线更新",
        desc = "从 GitHub Releases 检查最新 APK，下载后交给系统安装器。",
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "当前版本 ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                )
                Text(
                    text = "检测最新版本并直接下载安装",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
            }
            YumiPill(
                text = if (state is UpdateUi.Checking) "检测中…" else "检测更新",
                selected = false,
                onClick = { check() },
            )
        }

        Spacer(Modifier.height(10.dp))
        when (val s = state) {
            UpdateUi.Idle -> Text(
                text = "还没有检查过；点右上角检测更新。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textFaint,
            )

            UpdateUi.Checking -> Text(
                text = "正在读取 GitHub 最新 Release…",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )

            is UpdateUi.Latest -> Text(
                text = "已是最新版本 ${s.version}。",
                style = MaterialTheme.typography.bodySmall,
                color = c.sage,
            )

            is UpdateUi.Available -> Column {
                Text(
                    text = "发现新版本 ${s.info.version}",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.accent,
                )
                if (s.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = s.info.notes.take(420),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
                Spacer(Modifier.height(10.dp))
                YumiPill(
                    text = "下载并安装",
                    selected = true,
                    onClick = { download(s.info) },
                )
            }

            is UpdateUi.Downloading -> Column {
                val p = s.progress
                Text(
                    text = if (p >= 0f) "正在下载 ${(p * 100).toInt()}%" else "正在下载…",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
                Spacer(Modifier.height(8.dp))
                if (p >= 0f) {
                    LinearProgressIndicator(
                        progress = { p.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = c.accent,
                        trackColor = c.hairline,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = c.accent,
                        trackColor = c.hairline,
                    )
                }
            }

            is UpdateUi.Downloaded -> Column {
                Text(
                    text = "已下载 ${s.version}，点安装继续。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.sage,
                )
                Spacer(Modifier.height(8.dp))
                YumiPill(
                    text = "安装更新",
                    selected = true,
                    onClick = { install(s.file, s.version) },
                )
            }

            is UpdateUi.Failed -> Column {
                Text(
                    text = s.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.ember,
                )
                Spacer(Modifier.height(8.dp))
                YumiPill(
                    text = "重试",
                    selected = false,
                    onClick = { check() },
                )
            }
        }
    }
}

@Composable
private fun SettingCard(
    number: String,
    title: String,
    desc: String,
    content: @Composable () -> Unit,
) {
    val c = yumiColors
    Column(
        Modifier
            .fillMaxWidth()
            .yumiPanel(24.dp, solid = c.surface.copy(alpha = 0.85f))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = c.accent,
                modifier = Modifier.padding(top = 3.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = c.text)
                if (desc.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(desc, style = MaterialTheme.typography.bodySmall, color = c.textDim)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun InfoRow(key: String, value: String) {
    val c = yumiColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(key, style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, color = c.textDim)
    }
}
