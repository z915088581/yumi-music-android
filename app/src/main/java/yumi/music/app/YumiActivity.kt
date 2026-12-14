package yumi.music.app

import android.Manifest
import android.media.AudioManager
import android.app.Activity
import android.content.Context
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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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

        setContent {
            val dark by vm.darkTheme.collectAsStateWithLifecycle()
            val glass by vm.glassTheme.collectAsStateWithLifecycle()
            val glassStyle by vm.glassStyle.collectAsStateWithLifecycle()
            // 分辨率自适应：以 411dp 手机为基准，超大屏/车机放大，超小屏收缩；
            // 只改 Compose 的 dp 密度，不动系统字体缩放，避免破坏无障碍字号。
            val config = LocalConfiguration.current
            val baseDensity = LocalDensity.current
            val uiScale = adaptiveScale(config.screenWidthDp, config.screenHeightDp)
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density * uiScale,
                    fontScale = baseDensity.fontScale,
                ),
            ) {
                YumiTheme(darkTheme = false, glass = true, glassStyle = GlassStyle.Clear) {
                    ApplySystemBars(dark = dark)
                    var showSplash by remember { mutableStateOf(true) }
                    LaunchedEffect(Unit) {
                        delay(820)
                        showSplash = false
                    }
                    Box(Modifier.fillMaxSize()) {
                        YumiApp(vm)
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
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (SwcRuntime.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun performSwcAction(action: SwcAction) {
        val state = vm.player.state.value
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
                val target = (state.positionMs + 15_000).let {
                    if (duration > 0) it.coerceAtMost(duration) else it
                }
                vm.seekTo(target)
            }
            SwcAction.SEEK_BACKWARD -> {
                vm.seekTo((state.positionMs - 15_000).coerceAtLeast(0))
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

/** 分辨率自适应缩放：手机保持 1.0，平板/车机按可用 dp 放大，极小屏略收缩。 */
private fun adaptiveScale(widthDp: Int, heightDp: Int): Float {
    if (widthDp <= 0 || heightDp <= 0) return 1f
    if (heightDp < 480) {
        // 低高度横屏（车机 1280×480 等）不放大，优先保证一屏能放下。
        return if (widthDp < 340) 0.92f else 1f
    }
    return when {
        widthDp >= 1280 -> 1.15f
        widthDp >= 960 -> 1.08f
        widthDp >= 720 -> 1.03f
        widthDp < 340 -> 0.92f
        else -> 1f
    }
}

@Composable
private fun SplashVeil() {
    val c = yumiColors
    AmbientBackdrop(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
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
            val controller = WindowCompat.getInsetsController(activity.window, view)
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
