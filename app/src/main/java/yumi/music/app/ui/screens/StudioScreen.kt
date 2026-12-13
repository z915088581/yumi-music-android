package yumi.music.app.ui.screens

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import yumi.music.BuildConfig
import yumi.music.EffectPresets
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


/** 每档的听感提示，直接说明「切了会变成什么样」。 */
private val effectHints = listOf(
    "不处理，原始文件",
    "轻压缩，动态更整",
    "苹果耳机曲线",
    "人声靠前，低频收敛",
    "厚暖，低频饱满",
    "干净中性，细节多",
    "胆机暖厚，柔化高频",
    "暗、糊、带颗粒",
    "中频凹，声场外扩",
    "低频 +11dB",
    "人声凸出，低频让位",
    "高频亮，齿音收敛",
    "解析与声场兼顾",
    "影院级低频与包围",
    "宽度 2.0，左右撑开",
    "压掉 9kHz 毛刺",
)

/** 设置页：原「调音台」的全部内容 + 方控 + 在线更新，集中在一页。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    sources: List<SourceOption>,
    sourceIndex: Int,
    qualityLabels: List<String>,
    qualityIndex: Int,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSource: (Int) -> Unit,
    onQuality: (Int) -> Unit,
    onEffect: (Int) -> Unit,
    downloadMode: Int = 0,
    downloadDir: String = "",
    downloadMigrating: Boolean = false,
    onDownloadDir: (Int) -> Unit = {},
    onDownloadClear: () -> Unit = {},
    downloadCount: Int = 0,
) {
    val c = yumiColors
    val context = LocalContext.current
    val effectStore = remember { yumi.music.store.SkinStore(context) }
    var effectIndex by remember { mutableStateOf(effectStore.effect) }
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
            Column {
                Label("Settings · 设置")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "让 YUMI\n更顺手。",
                    style = if (wide) MaterialTheme.typography.displayMedium
                    else MaterialTheme.typography.displaySmall,
                    color = c.text,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "音源、音质、方控、更新和关于都在这一页；播放内核仍沿用 1.x 后端。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
            }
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
            SettingCard(
                number = "03",
                title = "音效",
                desc = "bwaudiofx 软件 DSP：16 组调音曲线，选中立即生效，切换不爆音。",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "当前音效",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = EffectPresets.NAMES.getOrElse(effectIndex) { "原声直出" },
                        style = MaterialTheme.typography.titleSmall,
                        color = c.accent,
                    )
                }
                Spacer(Modifier.height(10.dp))
                EffectPresets.NAMES.toList().chunked(2).forEachIndexed { rowIndex, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEachIndexed { col, label ->
                            val index = rowIndex * 2 + col
                            EffectCell(
                                index = index,
                                label = label,
                                hint = effectHints.getOrElse(index) { "" },
                                selected = index == effectIndex,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    effectIndex = index
                                    effectStore.effect = index
                                    onEffect(index)
                                },
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                    if (rowIndex < EffectPresets.NAMES.toList().chunked(2).lastIndex) {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        item {
            SettingCard(
                number = "04",
                title = "下载目录",
                desc = "切换后已有下载会在后台逐首迁移；系统音乐库在文件管理器和电脑上都能直接看到。",
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YumiPill(
                        text = "应用音乐目录",
                        selected = downloadMode == 0,
                        onClick = { onDownloadDir(0) },
                    )
                    YumiPill(
                        text = "系统音乐库",
                        selected = downloadMode == 1,
                        onClick = { onDownloadDir(1) },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = c.sage,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = downloadDir,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (downloadMigrating) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "正在迁移已有下载…",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.accent,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "已下载 $downloadCount 首",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "清空下载",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textDim,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .liquidClickable(
                                onClick = onDownloadClear,
                                pressedScale = 0.96f,
                                glow = 0.04f,
                                radius = 10.dp,
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        item { SteeringPanel() }

        item { UpdateCard(number = "07") }

        item {
            SettingCard(number = "08", title = "关于 YUMI", desc = "") {
                InfoRow("版本", "${BuildConfig.VERSION_NAME} · 通透玻璃")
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
private fun EffectCell(
    index: Int,
    label: String,
    hint: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Column(
        modifier
            .yumiPanel(
                radius = 16.dp,
                tint = if (selected) c.accent.copy(alpha = 0.9f) else Color.Transparent,
                solid = if (selected) c.accent.copy(alpha = 0.16f) else c.raised.copy(alpha = 0.55f),
            )
            .liquidClickable(onClick = onClick, pressedScale = 0.97f, glow = 0.06f, radius = 16.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = (index + 1).toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) c.accent else c.textFaint,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) c.text else c.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = c.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
