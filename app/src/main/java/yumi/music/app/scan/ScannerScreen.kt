package yumi.music.app.scan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.RoundIconButton
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
internal fun ScannerScreen(
    onTarget: (ScanTarget) -> Unit,
    onClose: () -> Unit,
    onCameraActive: (Boolean) -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var askedOnce by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    val cameraRef = remember { mutableStateOf<Camera?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        askedOnce = true
        hasPermission = granted
        if (!granted) error = "没有相机权限，可用「从相册选二维码」"
    }

    val busyNow = rememberUpdatedState(busy)

    fun classifyAndOpen(raw: String) {
        error = null
        scope.launch {
            val res = withContext(Dispatchers.IO) { ScanProtocol.classify(raw) }
            busy = false
            res.onSuccess { target ->
                torchOn = false
                onTarget(target)
            }.onFailure { t ->
                error = t.message?.takeIf { it.isNotBlank() } ?: "二维码无法识别"
            }
        }
    }

    val submitRef = remember { AtomicReference<(String) -> Unit>({}) }
    submitRef.set { raw ->
        if (!busyNow.value) {
            busy = true
            classifyAndOpen(raw)
        }
    }
    val analyzer = remember { QrAnalyzer { text -> submitRef.get()(text) } }
    LaunchedEffect(busy) { analyzer.enabled = !busy }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null && !busyNow.value) {
            busy = true
            error = null
            scope.launch {
                val text = withContext(Dispatchers.IO) { decodeQrFromUri(context, uri) }
                if (text.isNullOrBlank()) {
                    busy = false
                    error = "相册图片里没有识别到二维码"
                } else {
                    classifyAndOpen(text)
                }
            }
        }
    }

    LaunchedEffect(error) {
        val msg = error
        if (msg != null) {
            delay(5200)
            if (error == msg) error = null
        }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            askedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // 用户去系统设置手动开了相机权限后返回扫码页：立即刷新权限并启动相机。
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted && !hasPermission) {
                    hasPermission = true
                    error = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val cameraActiveCb = rememberUpdatedState(onCameraActive)
    LaunchedEffect(hasPermission) { cameraActiveCb.value(hasPermission) }
    DisposableEffect(Unit) {
        onDispose {
            cameraActiveCb.value(false)
            runCatching { cameraRef.value?.cameraControl?.enableTorch(false) }
            runCatching { executor.shutdown() }
        }
    }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        val provider = try {
            awaitCameraProvider(context)
        } catch (t: Throwable) {
            error = "相机初始化失败：${t.message ?: "未知错误"}"
            return@LaunchedEffect
        }
        try {
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .build()
                .also { it.setAnalyzer(executor, analyzer) }
            val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                CameraSelector.DEFAULT_BACK_CAMERA
            } else {
                CameraSelector.DEFAULT_FRONT_CAMERA
            }
            val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            cameraRef.value = cam
            hasFlash = cam.cameraInfo.hasFlashUnit()
        } catch (t: Throwable) {
            error = "相机启动失败：${t.message ?: "请检查相机权限"}"
        }
        try {
            awaitCancellation()
        } finally {
            runCatching { provider.unbindAll() }
        }
    }

    LaunchedEffect(torchOn, cameraRef.value) {
        val cam = cameraRef.value ?: return@LaunchedEffect
        runCatching { cam.cameraControl.enableTorch(torchOn) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (hasPermission) Color.Black else c.background),
    ) {
        if (hasPermission) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val frameSide = minOf(maxWidth * 0.72f, 300.dp)
                val transition = rememberInfiniteTransition(label = "scanLine")
                val scanT by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(2200, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "scanT",
                )
                val accent = c.accent
                Canvas(Modifier.fillMaxSize()) {
                    val side = frameSide.toPx()
                    val left = (size.width - side) / 2f
                    val top = size.height / 2f - side / 2f - 34.dp.toPx()
                    val outer = Path().apply {
                        addRect(Rect(0f, 0f, size.width, size.height))
                    }
                    val inner = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = left,
                                top = top,
                                right = left + side,
                                bottom = top + side,
                                cornerRadius = CornerRadius(30.dp.toPx()),
                            ),
                        )
                    }
                    val scrim = Path().apply {
                        op(outer, inner, PathOperation.Difference)
                    }
                    drawPath(scrim, Color.Black.copy(alpha = 0.48f))

                    // 四角括号
                    val arm = 42.dp.toPx()
                    val inset = 9.dp.toPx()
                    val stroke = 4.dp.toPx()
                    fun corner(x: Float, y: Float, sx: Float, sy: Float) {
                        drawLine(
                            color = accent,
                            start = Offset(x + sx * arm, y),
                            end = Offset(x, y),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = accent,
                            start = Offset(x, y),
                            end = Offset(x, y + sy * arm),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                    corner(left + inset, top + inset, 1f, 1f)
                    corner(left + side - inset, top + inset, -1f, 1f)
                    corner(left + inset, top + side - inset, 1f, -1f)
                    corner(left + side - inset, top + side - inset, -1f, -1f)

                    // 扫描光带
                    val lineY = top + 24.dp.toPx() + scanT * (side - 48.dp.toPx())
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                accent.copy(alpha = 0.92f),
                                Color.Transparent,
                            ),
                            startX = left + 26.dp.toPx(),
                            endX = left + side - 26.dp.toPx(),
                        ),
                        start = Offset(left + 26.dp.toPx(), lineY),
                        end = Offset(left + side - 26.dp.toPx(), lineY),
                        strokeWidth = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 顶部栏
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(
                        icon = Icons.Rounded.ArrowBack,
                        contentDescription = "关闭扫码",
                        background = Color.Black.copy(alpha = 0.38f),
                        tint = Color.White,
                        onClick = onClose,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "扫一扫",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "对准 YUMI 遥控器或账号二维码",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.74f),
                            maxLines = 1,
                        )
                    }
                    if (hasFlash) {
                        RoundIconButton(
                            icon = if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = "手电筒",
                            background = Color.Black.copy(alpha = 0.38f),
                            tint = if (torchOn) accent else Color.White,
                            onClick = { torchOn = !torchOn },
                        )
                    }
                }

                // 取景框下方提示
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .offset(y = frameSide / 2 + 56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "将二维码放入框内 · 自动识别",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.44f))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        } else {
            AmbientBackdrop(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(10.dp))
                    ScanTopBar(
                        title = "扫一扫",
                        subtitle = "需要相机权限才能扫描二维码",
                        onBack = onClose,
                    )
                    Spacer(Modifier.weight(1f))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .yumiPanel(26.dp, solid = c.surface.copy(alpha = 0.82f))
                            .border(1.dp, c.hairline.copy(alpha = 0.7f), RoundedCornerShape(26.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(54.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "开启相机扫一扫",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.text,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "用于识别 YUMI TV / 车机遥控器二维码，以及账号中心的登录、注册、找回二维码。画面只在本机解析，不会上传。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        GlassKey(
                            text = "允许使用相机",
                            accent = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        )
                        Spacer(Modifier.height(10.dp))
                        GlassKey(
                            text = "从相册选二维码",
                            icon = Icons.Rounded.PhotoLibrary,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { galleryLauncher.launch("image/*") },
                        )
                        if (askedOnce) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "没弹出授权框？点这里去系统设置打开相机权限",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .liquidClickable(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                        data = Uri.fromParts("package", context.packageName, null)
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    },
                                                )
                                            }
                                        },
                                        pressedScale = 0.96f,
                                        glow = 0.06f,
                                        radius = 12.dp,
                                    )
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        if (hasPermission) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .clip(RoundedCornerShape(24.dp))
                    // 相机预览不是可采样背景：这里保留一层半透明雾面保证文字在取景画面上可读。
                    .background(if (c.isDark) Color(0xFF141210).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.78f))
                    .yumiPanel(24.dp, strength = 0.95f, solid = c.surface.copy(alpha = 0.8f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(
                    text = "支持扫码",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "YUMI TV 手机遥控码 · 车机遥控码 · 账号登录 / 注册 / 找回码",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.ember,
                    )
                }
                Spacer(Modifier.height(12.dp))
                GlassKey(
                    text = "从相册选二维码",
                    icon = Icons.Rounded.PhotoLibrary,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { galleryLauncher.launch("image/*") },
                )
            }
        }

        if (busy) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (c.isDark) Color(0xFF141210).copy(alpha = 0.82f) else Color.White.copy(alpha = 0.84f))
                        .padding(horizontal = 26.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(
                        color = c.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "正在识别设备…",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                    )
                }
            }
        }
    }
}

private suspend fun awaitCameraProvider(context: android.content.Context): ProcessCameraProvider =
    suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    cont.resume(future.get())
                } catch (t: Throwable) {
                    cont.resumeWithException(t)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }