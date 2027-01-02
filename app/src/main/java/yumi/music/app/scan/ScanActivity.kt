package yumi.music.app.scan

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import yumi.music.app.design.GlassStyle
import yumi.music.app.design.YumiTheme
import yumi.music.app.design.themeAccentById

/** 扫码入口：相机扫码 / 相册扫码，识别后直接进入 TV 遥控、车机遥控或账号登录桥。 */
class ScanActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        LanNetworkBinder.attach(applicationContext)
        enableEdgeToEdge()
        setContent {
            val ctx = LocalContext.current
            val accentId = remember {
                ctx.getSharedPreferences("yumi_modern", Context.MODE_PRIVATE)
                    .getString("theme_accent", "moss")
            }
            YumiTheme(
                darkTheme = false,
                glass = true,
                glassStyle = GlassStyle.Clear,
                accent = themeAccentById(accentId),
            ) {
                ScanRoot(onClose = { finish() })
            }
        }
    }
}

@Composable
private fun ScanRoot(onClose: () -> Unit) {
    val context = LocalContext.current
    var target by remember { mutableStateOf<ScanTarget?>(null) }
    var cameraActive by remember { mutableStateOf(false) }

    val view = LocalView.current
    DisposableEffect(Unit) {
        val activity = view.context.findActivity()
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    ScanSystemBars(darkStatusIcons = target != null || !cameraActive)

    BackHandler {
        if (target != null) {
            target = null
        } else {
            onClose()
        }
    }

    when (val t = target) {
        null -> ScannerScreen(
            onTarget = {
                cameraActive = false
                target = it
            },
            onClose = onClose,
            onCameraActive = { cameraActive = it },
        )
        is ScanTarget.TvRemote -> TvRemoteScreen(
            baseUrl = t.baseUrl,
            onBack = { target = null },
            onClose = onClose,
        )
        is ScanTarget.CarRemote -> CarRemoteScreen(
            baseUrl = t.baseUrl,
            onBack = { target = null },
            onClose = onClose,
        )
        is ScanTarget.AccountBridge -> AccountBridgeScreen(
            target = t,
            onBack = { target = null },
            onClose = onClose,
        )
    }
}

@Composable
private fun ScanSystemBars(darkStatusIcons: Boolean) {
    val view = LocalView.current
    SideEffect {
        val activity = view.context.findActivity() ?: return@SideEffect
        val window = activity.window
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
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = darkStatusIcons
        controller.isAppearanceLightNavigationBars = true
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}