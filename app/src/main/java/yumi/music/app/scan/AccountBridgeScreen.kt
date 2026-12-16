package yumi.music.app.scan

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yumi.music.CloudSession
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.store.LibraryScope

@Composable
internal fun AccountBridgeScreen(
    target: ScanTarget.AccountBridge,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val activeId = remember { runCatching { LibraryScope.active(context) }.getOrDefault("") }
    val savedPwd = remember { runCatching { CloudSession.load(context) }.getOrDefault("") }
    val savedNick = remember {
        if (activeId.isBlank()) "" else runCatching {
            context.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
                .getString("nick_$activeId", "") ?: ""
        }.getOrDefault("")
    }

    val action = target.action
    val relayMode = target.hasRelay
    var u by remember(target) { mutableStateOf(if (action == "login") activeId else "") }
    var n by remember(target) { mutableStateOf("") }
    var p by remember(target) { mutableStateOf(if (action == "login") savedPwd else "") }
    var p2 by remember(target) { mutableStateOf("") }
    var d by remember(target) { mutableStateOf(target.deviceCode) }
    var showPwd by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AccountSubmitResult?>(null) }

    val title = when (action) {
        "register" -> "车机账号注册"
        "recover" -> "车机找回密码"
        else -> "车机扫码登录"
    }
    val subtitle = when (action) {
        "register" -> "在手机上创建账号，车机自动登录并同步"
        "recover" -> "为本机识别码重置密码，车机自动重新登录"
        else -> "把账号登录同步到扫描到的 YUMI 车机"
    }
    val buttonText = when (action) {
        "register" -> "创建并登录车机"
        "recover" -> "重置密码并找回"
        else -> "登录并同步到车机"
    }

    val uOk = action != "login" || (u.trim().length == 8 || u.trim().length == 11)
    val nOk = action != "register" || (n.trim().isNotEmpty() && n.trim().length <= 20)
    val dOk = action != "recover" || d.trim().isNotEmpty()
    val pOk = when (action) {
        "login" -> p.length >= 4
        else -> p.length >= 4 && p == p2
    }
    val canSubmit = !busy && uOk && nOk && dOk && pOk && result?.ok != true

    fun submit() {
        if (!canSubmit) return
        val params = LinkedHashMap<String, String>()
        params["act"] = action
        when (action) {
            "login" -> {
                params["u"] = u.trim()
                params["p"] = p
            }
            "register" -> {
                params["n"] = n.trim()
                params["p"] = p
                params["p2"] = p2
            }
            "recover" -> {
                params["d"] = d.trim()
                params["p"] = p
                params["p2"] = p2
            }
        }
        busy = true
        result = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                if (relayMode) {
                    val relayed = ScanProtocol.submitAccountRelay(target.relayId, target.relaySecret, params)
                    if (relayed.ok) relayed else {
                        val lanBase = target.baseUrl.trimEnd('/')
                        if (lanBase.startsWith("http://") && !lanBase.contains("pages.dev")) {
                            val lan = ScanProtocol.submitAccount(lanBase, params, 9000)
                            if (lan.ok) lan else AccountSubmitResult(
                                false,
                                relayed.message + "；同一 Wi-Fi 直连车机也未成功。",
                            )
                        } else relayed
                    }
                } else {
                    ScanProtocol.submitAccount(target.baseUrl, params)
                }
            }
            result = res
            busy = false
        }
    }

    AmbientBackdrop(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            ScanTopBar(
                title = title,
                subtitle = if (relayMode) "YUMI 云中继授权 · 跨网络可用" else "YUMI 账号中心 · ${hostLabel(target.baseUrl)}",
                onBack = onBack,
                onClose = onClose,
            )
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (result?.ok == true) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .yumiPanel(26.dp, strength = 1f, solid = c.surface.copy(alpha = 0.65f))
                            .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(26.dp))
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = c.sage,
                            modifier = Modifier.size(54.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (relayMode) "授权已发送" else if (action == "recover") "密码已重置，车机已登录" else "车机已成功登录",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.text,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = result?.message.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textDim,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (relayMode) "车机收到加密授权后会自动登录并同步账号，现在可以关闭手机页面。" else "现在可以关闭手机页面，直接到车机上操作。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textFaint,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        GlassKey(
                            text = "完成",
                            accent = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onClose,
                        )
                        Spacer(Modifier.height(10.dp))
                        GlassKey(
                            text = "继续扫码",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onBack,
                        )
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .yumiPanel(24.dp, strength = 0.95f, solid = c.surface.copy(alpha = 0.6f))
                            .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = when (action) {
                                    "register" -> Icons.Rounded.PersonAdd
                                    "recover" -> Icons.Rounded.Key
                                    else -> Icons.Rounded.Lock
                                },
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = c.text,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (action == "login" && activeId.isNotBlank() && savedPwd.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.accent.copy(alpha = 0.12f))
                                    .border(1.dp, c.accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(c.accent),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "已读取本机账号 ${savedNick.ifBlank { activeId }}（ID $activeId）的登录信息，确认后会同步登录车机。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textDim,
                                )
                            }
                        }
                        if (relayMode) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.accent.copy(alpha = 0.10f))
                                    .border(1.dp, c.accent.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(c.accent),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "已启用跨网络授权：账号内容会端到端加密后经 YUMI 云中继发给车机，不需要和车机在同一个 Wi-Fi。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textDim,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        if (action == "register") {
                            ScanLabel("昵称")
                            GlassTextField(
                                value = n,
                                onValueChange = { v ->
                                    n = v.take(20)
                                    result = null
                                },
                                placeholder = "输入昵称（最多 20 字）",
                                modifier = Modifier.fillMaxWidth(),
                                imeAction = ImeAction.Next,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        if (action == "recover") {
                            ScanLabel("车机识别码")
                            GlassTextField(
                                value = d,
                                onValueChange = {
                                    d = it.trim().take(24)
                                    result = null
                                },
                                placeholder = "输入车机识别码",
                                modifier = Modifier.fillMaxWidth(),
                                imeAction = ImeAction.Next,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        if (action == "login") {
                            ScanLabel("云账号 ID / 绑定手机号")
                            GlassTextField(
                                value = u,
                                onValueChange = { v ->
                                    u = v.filter { it.isDigit() }.take(11)
                                    result = null
                                },
                                placeholder = "8 位 ID 或 11 位手机号",
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.fillMaxWidth(),
                                imeAction = ImeAction.Next,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        ScanLabel(if (action == "recover") "新密码" else "密码")
                        GlassTextField(
                            value = p,
                            onValueChange = { v ->
                                p = v.take(64)
                                result = null
                            },
                            placeholder = if (action == "login") "输入登录密码（至少 4 位）" else "设置新密码（至少 4 位）",
                            password = !showPwd,
                            modifier = Modifier.fillMaxWidth(),
                            imeAction = if (action == "login") ImeAction.Done else ImeAction.Next,
                            onImeAction = { if (action == "login") submit() },
                        )
                        if (action != "login") {
                            Spacer(Modifier.height(10.dp))
                            ScanLabel("确认密码")
                            GlassTextField(
                                value = p2,
                                onValueChange = { v ->
                                    p2 = v.take(64)
                                    result = null
                                },
                                placeholder = "再输入一次密码",
                                password = !showPwd,
                                modifier = Modifier.fillMaxWidth(),
                                imeAction = ImeAction.Done,
                                onImeAction = { submit() },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Text(
                                text = if (showPwd) "隐藏密码" else "显示密码",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .liquidClickable(
                                        onClick = { showPwd = !showPwd },
                                        pressedScale = 0.95f,
                                        glow = 0.06f,
                                        radius = 10.dp,
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }

                        if (result != null && result?.ok != true) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = result?.message.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.ember,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.ember.copy(alpha = 0.1f))
                                    .border(1.dp, c.ember.copy(alpha = 0.26f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        GlassKey(
                            text = when {
                                busy && action == "login" -> "正在登录车机…"
                                busy && action == "register" -> "正在创建账号…"
                                busy && action == "recover" -> "正在重置密码…"
                                else -> buttonText
                            },
                            accent = true,
                            enabled = canSubmit,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { submit() },
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (relayMode)
                                "通过 YUMI 云端加密中继发送账号信息，跨网络也可完成授权；登录成功后车机会自动同步账号。"
                            else
                                "仅向同一 Wi-Fi / 热点下的 YUMI 设备发送账号信息；登录成功后车机会自动同步账号。",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textFaint,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun ScanLabel(text: String) {
    val c = yumiColors
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = c.textDim,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}