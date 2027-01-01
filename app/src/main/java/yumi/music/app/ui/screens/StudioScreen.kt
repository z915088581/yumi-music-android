package yumi.music.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Wifi
import yumi.music.app.ui.components.RoundIconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import yumi.music.BuildConfig
import yumi.music.EffectPresets
import yumi.music.app.data.SourceOption
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.glassSheetSurface
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.themeAccents
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.scan.ScanActivity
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
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    qualityLabels: List<String>,
    qualityIndex: Int,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onQuality: (Int) -> Unit,
    onEffect: (Int) -> Unit,
    onBack: () -> Unit = {},
    themeAccentId: String = "moss",
    onThemeAccent: (String) -> Unit = {},
) {
    val c = yumiColors
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val context = LocalContext.current
    val effectStore = remember { yumi.music.store.SkinStore(context) }
    var effectIndex by remember { mutableStateOf(effectStore.effect) }
    var effectSheet by remember { mutableStateOf(false) }
    val effectSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = if (wide) 40.dp else 20.dp,
            end = if (wide) 40.dp else 20.dp,
            top = statusTop + if (wide) 30.dp else 14.dp,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(Modifier.revealOnEnter(index = 0, initialScale = 0.98f), verticalAlignment = Alignment.Top) {
                RoundIconButton(
                    icon = Icons.Rounded.ArrowBack,
                    contentDescription = "返回我的",
                    tint = c.textDim,
                    onClick = onBack,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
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
                        text = "音质、音效、方控、更新和关于都收在这一页。",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
            }
        }

        item {
            Box(Modifier.revealOnEnter(index = 1, initialScale = 0.98f)) {
            SettingCard(
                number = "01",
                title = "播放",
                desc = "默认音质与音效合并；16 组曲线收进「选择音效」，页面不再铺一屏按钮。",
            ) {
                Text(
                    text = "默认音质",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textDim,
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    qualityLabels.forEachIndexed { index, label ->
                        YumiPill(
                            text = label,
                            selected = index == qualityIndex,
                            onClick = { onQuality(index) },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(c.hairline.copy(alpha = 0.6f)),
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "音效",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.textDim,
                        )
                        Spacer(Modifier.height(2.dp))
                        AnimatedContent(
                            targetState = EffectPresets.NAMES.getOrElse(effectIndex) { "原声直出" },
                            transitionSpec = {
                                ContentTransform(
                                    targetContentEnter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 4 },
                                    initialContentExit = fadeOut(tween(100)) + slideOutVertically(tween(140)) { -it / 5 },
                                    sizeTransform = null,
                                )
                            },
                            label = "effectName",
                        ) { name ->
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleSmall,
                                color = c.accent,
                            )
                        }
                    }
                    YumiPill(
                        text = "选择音效",
                        selected = false,
                        onClick = { effectSheet = true },
                    )
                }
            }
            }
        }

        item {
            Box(Modifier.revealOnEnter(index = 2, initialScale = 0.98f)) {
            SettingCard(
                number = "02",
                title = "主题色",
                desc = "选择界面强调色，按钮、进度环与高亮会同步换色。",
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    themeAccents.forEach { opt ->
                        val selected = opt.id == themeAccentId
                        val borderColor by animateColorAsState(
                            if (selected) opt.color else c.hairline,
                            tween(220),
                            label = "swatchBorder",
                        )
                        val swatchScale by animateFloatAsState(
                            if (selected) 1.07f else 1f,
                            spring(dampingRatio = 0.56f, stiffness = 520f),
                            label = "swatchScale",
                        )
                        Column(
                            Modifier
                                .graphicsLayer {
                                    scaleX = swatchScale
                                    scaleY = swatchScale
                                }
                                .clip(RoundedCornerShape(16.dp))
                                .border(
                                    1.5.dp,
                                    borderColor,
                                    RoundedCornerShape(16.dp),
                                )
                                .liquidClickable(
                                    onClick = { onThemeAccent(opt.id) },
                                    pressedScale = 0.94f,
                                    glow = 0.06f,
                                    radius = 16.dp,
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(opt.color),
                                contentAlignment = Alignment.Center,
                            ) {
                                SwatchCheckMark(visible = selected, tint = opt.ink)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                opt.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) c.text else c.textDim,
                            )
                        }
                    }
                }
            }
            }
        }

        item { Box(Modifier.revealOnEnter(index = 3, initialScale = 0.98f)) { ScanCard() } }

        item { Box(Modifier.revealOnEnter(index = 4, initialScale = 0.98f)) { SteeringPanel() } }

        item { Box(Modifier.revealOnEnter(index = 5, initialScale = 0.98f)) { UpdateCard(number = "05") } }

    }

    if (effectSheet) {
        val glassSheet = LocalGlassEnabled.current
        ModalBottomSheet(
            onDismissRequest = { effectSheet = false },
            sheetState = effectSheetState,
            containerColor = if (glassSheet) Color.Transparent else c.surface,
            contentColor = c.text,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .glassSheetSurface(30.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp, bottom = 28.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text("音效", style = MaterialTheme.typography.headlineSmall, color = c.text)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "16 组调音曲线，选中立即生效并记住",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                        )
                    }
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EffectPresets.NAMES.forEachIndexed { index, name ->
                        YumiPill(
                            text = name,
                            selected = index == effectIndex,
                            modifier = Modifier.revealOnEnter(index = index.coerceAtMost(8), offsetY = 8.dp, delayStepMs = 24L, initialScale = 0.94f),
                            onClick = {
                                effectIndex = index
                                effectStore.setEffect(index)
                                onEffect(index)
                                effectSheet = false
                            },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = effectHints.getOrElse(effectIndex) { "选中后立即切换" },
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
            val result = runCatching { manager.check() }.getOrElse { t ->
                UpdateCheck.Failed(t.message?.takeIf { it.isNotBlank() } ?: "检查更新失败，请检查网络")
            }
            when (result) {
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
                    main.post { if (state is UpdateUi.Downloading) state = UpdateUi.Downloading(progress) }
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
        desc = "优先从 YUMI 更新源检测，高速 CDN 下载 APK 后交给系统安装器。",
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
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(160, delayMillis = 16)) + slideInVertically(tween(200)) { it / 12 },
                    initialContentExit = fadeOut(tween(110)) + slideOutVertically(tween(150)) { -it / 14 },
                    sizeTransform = null,
                )
            },
            label = "update-state",
        ) { target ->
        when (val s = target) {
            UpdateUi.Idle -> Text(
                text = "还没有检查过；点右上角检测更新。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textFaint,
            )

            UpdateUi.Checking -> Text(
                text = "正在检测最新版本…",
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    YumiPill(
                        text = "重试",
                        selected = false,
                        onClick = { check() },
                    )
                    Spacer(Modifier.width(8.dp))
                    YumiPill(
                        text = "浏览器下载",
                        selected = false,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW).apply {
                                        setData(
                                            Uri.parse(
                                                "https://github.com/z915088581/yumi-music-android/releases/latest",
                                            ),
                                        )
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        },
                    )
                }
            }
        }
        }

        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(c.hairline.copy(alpha = 0.6f)),
        )
        Spacer(Modifier.height(14.dp))
        InfoRow("版本", "${BuildConfig.VERSION_NAME} · 通透玻璃")
        InfoRow("最低系统", "Android 7.0（API 24）")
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
private fun ScanCard() {
    val c = yumiColors
    val context = LocalContext.current
    SettingCard(
        number = "03",
        title = "扫码连接",
        desc = "扫描其他版本 YUMI 遥控器二维码，或账号中心的登录、注册、找回二维码。",
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.raised.copy(alpha = 0.55f))
                .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                .liquidClickable(
                    onClick = {
                        context.startActivity(Intent(context, ScanActivity::class.java))
                    },
                    pressedScale = 0.97f,
                    glow = 0.1f,
                    radius = 18.dp,
                )
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.QrCodeScanner,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "打开扫一扫",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "TV 遥控器 · 车机遥控器 · 车机账号登录码",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            YumiPill(text = "扫码", selected = true, onClick = {
                context.startActivity(Intent(context, ScanActivity::class.java))
            })
        }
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


@Composable
private fun SwatchCheckMark(visible: Boolean, tint: androidx.compose.ui.graphics.Color) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.5f, stiffness = 560f), initialScale = 0.4f),
        exit = fadeOut(tween(100)) + scaleOut(tween(130), targetScale = 0.5f),
    ) {
        Icon(
            Icons.Rounded.Check,
            contentDescription = "已选",
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}
