package yumi.music.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import yumi.music.MiyoSocialStore
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.model.MiyoUser

/** 搜索结果里的站内用户：个人主页弹窗。 */
@Composable
fun MiyoUserProfileDialog(
    user: MiyoUser,
    myUid: String,
    myNick: String,
    onDismiss: () -> Unit,
    onChat: () -> Unit,
    onMessage: (String) -> Unit,
    onFriendChanged: () -> Unit = {},
) {
    val c = yumiColors
    val context = LocalContext.current
    val uidKey = myUid.ifBlank { "guest" }.trim()
    var added by remember(user.id, uidKey) {
        mutableStateOf(MiyoSocialStore.isFriend(context, uidKey, user.id))
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .yumiPanel(26.dp, solid = c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                    .padding(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(c.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = user.nick.take(1),
                            style = MaterialTheme.typography.headlineMedium,
                            color = c.accent,
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = user.nick,
                            style = MaterialTheme.typography.titleLarge,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "ID ${user.id.ifBlank { "未登录" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                        )
                        if (user.self) {
                            Spacer(Modifier.height(3.dp))
                            Text("这是你自己", style = MaterialTheme.typography.labelSmall, color = c.accent)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = c.textDim)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "个人简介",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textFaint,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = user.bio.ifBlank { if (user.bot) "AI 音乐好友，喜欢在夜里慢慢听歌。" else "这位音乐同好还没有写简介。" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.text,
                )
                if (user.prefs.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "音乐偏好",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = user.prefs,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.accent,
                    )
                }
                if (!user.self) {
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, c.accent.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .liquidClickable(onClick = onChat, pressedScale = 0.94f, glow = 0.06f, radius = 50.dp)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text("私信", style = MaterialTheme.typography.labelLarge, color = c.accent)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (added) c.surface else c.accent)
                                .border(1.dp, c.hairline, RoundedCornerShape(50))
                                .liquidClickable(
                                    onClick = {
                                        if (added) {
                                            onMessage("你们已经是好友了")
                                        } else {
                                            MiyoSocialStore.setFriend(context, uidKey, user.id)
                                            added = true
                                            onFriendChanged()
                                            onMessage(if (user.bot) "已添加 ${user.nick} 为好友" else "好友申请已发送给 ${user.nick}")
                                        }
                                    },
                                    pressedScale = 0.94f,
                                    glow = 0.07f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = if (added) "已是好友" else "加好友",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (added) c.textDim else c.accentInk,
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .liquidClickable(onClick = onDismiss, pressedScale = 0.97f, glow = 0.04f, radius = 14.dp)
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("关闭", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                    }
                }
            }
        }
    }
}

/** 搜索结果里的站内用户：私信弹窗，消息落在本机并可继续对话。 */
@Composable
fun MiyoUserChatDialog(
    user: MiyoUser,
    myUid: String,
    myNick: String,
    onDismiss: () -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val uidKey = myUid.ifBlank { "guest" }.trim()
    val myFrom = myUid.ifBlank { "me" }.trim()
    var messages by remember(user.id, uidKey) {
        mutableStateOf(MiyoSocialStore.messages(context, uidKey, user.id))
    }
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(user.id, uidKey) {
        if (messages.isEmpty() && user.bot) {
            val welcome = MiyoSocialStore.Msg(
                user.id,
                "嗨，我是${user.nick}，最近在听什么歌？",
                System.currentTimeMillis(),
            )
            MiyoSocialStore.appendMessage(context, uidKey, user.id, welcome)
            messages = MiyoSocialStore.messages(context, uidKey, user.id)
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun send() {
        val text = input.trim()
        if (text.isEmpty()) return
        val now = System.currentTimeMillis()
        val mine = MiyoSocialStore.Msg(myFrom, text, now)
        MiyoSocialStore.appendMessage(context, uidKey, user.id, mine)
        messages = MiyoSocialStore.messages(context, uidKey, user.id)
        input = ""
        focus.clearFocus()
        if (user.bot) {
            scope.launch {
                delay(750)
                val reply = when {
                    text.contains("你好") || text.contains("嗨") || text.contains("哈喽") ->
                        "你好呀，我是${user.nick}，很高兴认识你～"
                    text.contains("歌") || text.contains("听") ->
                        "最近在循环一首很耐听的歌，${if (user.prefs.isNotBlank()) "偏${user.prefs}。" else "你也喜欢这类吗？"}"
                    text.contains("？”") || text.contains("?") || text.contains("？") ->
                        "这个问题有意思，我想想……你最近在听哪首歌？"
                    else -> "收到啦，晚点继续聊，我先把现在这首听完。"
                }
                val answer = MiyoSocialStore.Msg(user.id, reply, System.currentTimeMillis())
                MiyoSocialStore.appendMessage(context, uidKey, user.id, answer)
                messages = MiyoSocialStore.messages(context, uidKey, user.id)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.72f)
                    .yumiPanel(24.dp, solid = c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(24.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(c.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(user.nick.take(1), style = MaterialTheme.typography.titleMedium, color = c.accent)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = user.nick,
                            style = MaterialTheme.typography.titleSmall,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "私信 · 仅保存在本机对话里",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭私信", tint = c.textDim)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (messages.isEmpty()) {
                        Text(
                            text = if (user.self) "给自己发私信？还是先去找个同好吧。"
                            else "和 ${user.nick} 打个招呼吧，第一句话总是最难的。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(messages) { msg ->
                                val mine = msg.from == myFrom
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                                ) {
                                    Box(
                                        Modifier
                                            .clip(
                                                RoundedCornerShape(
                                                    topStart = 16.dp,
                                                    topEnd = 16.dp,
                                                    bottomStart = if (mine) 16.dp else 5.dp,
                                                    bottomEnd = if (mine) 5.dp else 16.dp,
                                                ),
                                            )
                                            .background(if (mine) c.accent else c.background.copy(alpha = 0.55f))
                                            .border(
                                                1.dp,
                                                if (mine) c.accent.copy(alpha = 0.3f) else c.hairline,
                                                RoundedCornerShape(16.dp),
                                            )
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = msg.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (mine) c.accentInk else c.text,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .yumiPanel(18.dp, solid = c.background.copy(alpha = 0.6f))
                        .border(1.dp, c.hairline, RoundedCornerShape(18.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (input.isEmpty()) {
                                    Text(
                                        text = "给 ${user.nick} 发私信…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.textFaint,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (input.isNotBlank()) c.accent else c.accent.copy(alpha = 0.28f))
                            .liquidClickable(onClick = { send() }, pressedScale = 0.92f, glow = 0.06f, radius = 50.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("发送", style = MaterialTheme.typography.labelMedium, color = c.accentInk)
                    }
                }
            }
        }
    }
}
