package yumi.music.app

import android.Manifest
import android.media.AudioManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.GlassStyle
import yumi.music.app.design.YumiTheme
import yumi.music.app.design.yumiColors
import yumi.music.app.input.SwcAction
import yumi.music.app.input.SwcRuntime

/**
 * YUMI 2.0 唯一前端入口。
 *
 * 只负责：窗口/边到边、通知权限、主题壳、启动过场。
 * 业务与播放全部交给 YumiViewModel → 原有 SourceHub / MusicService。
 */
class YumiActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PLAY_QUERY = "yumi.play_query"
    }

    private val vm: YumiViewModel by viewModels()

    private val notifyPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 通知被拒绝也不影响播放，只是媒体通知不可见 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        SwcRuntime.init(this)
        SwcRuntime.dispatch = ::performSwcAction
        handlePlayIntent(intent)

        setContent {
            val dark by vm.darkTheme.collectAsStateWithLifecycle()
            val glass by vm.glassTheme.collectAsStateWithLifecycle()
            val glassStyle by vm.glassStyle.collectAsStateWithLifecycle()
            val accent by vm.themeAccent.collectAsStateWithLifecycle()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val baseDensity = LocalDensity.current
                val direction = LocalLayoutDirection.current
                val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
                val layout = windowLayout(
                    widthDp = maxWidth.value,
                    heightDp = maxHeight.value,
                    horizontalInsets = (bars.calculateLeftPadding(direction) + bars.calculateRightPadding(direction)).value,
                    verticalInsets = (bars.calculateTopPadding() + bars.calculateBottomPadding()).value,
                )
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = baseDensity.density * layout.uiScale,
                        fontScale = baseDensity.fontScale,
                    ),
                ) {
                    YumiTheme(darkTheme = false, glass = true, glassStyle = GlassStyle.Clear, accent = accent) {
                        ApplySystemBars(dark = dark)
                        var showSplash by remember { mutableStateOf(true) }
                        LaunchedEffect(Unit) {
                            delay(820)
                            showSplash = false
                        }
                        YumiApp(vm, layout)
                        AnimatedVisibility(
                            visible = showSplash,
                            exit = fadeOut(tween(520)),
                        ) {
                            SplashVeil()
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.player.start()
        vm.player.refresh()
        vm.setAppForeground(true)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshCloudOnResume()
    }

    override fun onStop() {
        vm.setAppForeground(false)
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (SwcRuntime.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun performSwcAction(action: SwcAction) {
        val state = vm.player.state.value
        val progress = vm.player.progress.value
        when (action) {
            SwcAction.PLAY_PAUSE -> vm.togglePlay()
            SwcAction.PLAY -> vm.player.resumePlayback()
            SwcAction.PAUSE -> vm.player.pausePlayback()
            SwcAction.STOP -> vm.player.stopPlayback()
            SwcAction.NEXT -> vm.next()
            SwcAction.PREVIOUS -> vm.previous()
            SwcAction.VOLUME_UP -> adjustVolume(AudioManager.ADJUST_RAISE)
            SwcAction.VOLUME_DOWN -> adjustVolume(AudioManager.ADJUST_LOWER)
            SwcAction.FAVORITE -> state.song?.let { vm.toggleFavorite(it) }
            SwcAction.OPEN_PLAYER -> vm.openPlayer()
            SwcAction.CYCLE_MODE -> vm.cycleMode()
            SwcAction.SEEK_FORWARD -> {
                val duration = state.durationMs.coerceAtLeast(0)
                val target = (progress.positionMs + 15_000).let {
                    if (duration > 0) it.coerceAtMost(duration) else it
                }
                vm.seekTo(target)
            }
            SwcAction.SEEK_BACKWARD -> {
                vm.seekTo((progress.positionMs - 15_000).coerceAtLeast(0))
            }
        }
    }

    private fun adjustVolume(direction: Int) {
        val manager = getSystemService(AudioManager::class.java) ?: return
        runCatching {
            manager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePlayIntent(intent)
    }

    private fun handlePlayIntent(intent: Intent?) {
        val query = intent?.getStringExtra(EXTRA_PLAY_QUERY).orEmpty()
        if (query.isNotBlank()) {
            vm.playByText(query)
            intent?.removeExtra(EXTRA_PLAY_QUERY)
        }
    }

    override fun onDestroy() {
        SwcRuntime.capture = null
        SwcRuntime.dispatch = null
        super.onDestroy()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun SplashVeil() {
    val c = yumiColors
    val reduce = yumi.music.app.design.rememberReduceMotion()
    val intro = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (intro.value < 1f) {
            intro.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
        }
    }
    AmbientBackdrop(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val p = intro.value
                alpha = p
                scaleX = 0.92f + 0.08f * p
                scaleY = 0.92f + 0.08f * p
                translationY = (1f - p) * 18.dp.toPx()
            },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "YUMI",
                style = MaterialTheme.typography.displayLarge,
                color = c.text,
                letterSpacing = 8.sp,
            )
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .height(2.dp)
                    .width(46.dp)
                    .background(c.accent),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "AFTERGLOW · 2.0",
                style = MaterialTheme.typography.labelSmall,
                color = c.textDim,
            )
        }
    }
}

@Composable
private fun ApplySystemBars(dark: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val window = activity.window
            // 全软件沉浸：内容铺到屏幕边缘，状态栏/导航栏都透明，让背景自然透上去。
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
