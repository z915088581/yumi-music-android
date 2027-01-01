package yumi.music.app.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import yumi.music.MiyoSocialStore
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.seedTint
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.model.MiyoUser
import kotlin.math.abs
import yumi.music.app.design.YumiDialog

internal data class MiyoMoment(val time: String, val text: String, val song: String)

private val miyoSongs = listOf(
    "晴天" to "周杰伦",
    "夜空中最亮的星" to "逃跑计划",
    "海阔天空" to "Beyond",
    "稻香" to "周杰伦",
    "后来" to "刘若英",
    "起风了" to "买辣椒也用券",
    "Fade" to "Alan Walker",
    "打上花火" to "DAOKO / 米津玄师",
    "普通朋友" to "陶喆",
    "山丘" to "李宗盛",
)

internal fun miyoSampleSong(user: MiyoUser): String {
    val pair = miyoSongs[abs((user.id + user.nick).hashCode()) % miyoSongs.size]
    return "${pair.first} · ${pair.second}"
}

internal fun miyoOtherStatus(user: MiyoUser): String {
    // 本机同好由稳定散列生成在线/在听状态；云端用户默认在线。
    if (!user.bot) return "在线"
    return if (abs((user.id + "status").hashCode()) % 4 == 0) "在线"
    else "在听 · ${miyoSampleSong(user)}"
}

internal fun miyoMomentsFor(user: MiyoUser): List<MiyoMoment> {
    if (!user.bot) return emptyList()
    val base = abs((user.id + "moments").hashCode())
    val a = miyoSongs[base % miyoSongs.size]
    val b = miyoSongs[(base / 7 + 3) % miyoSongs.size]
    return listOf(
        MiyoMoment(
            time = "2 小时前",
            text = "今晚的循环留给《${a.first}》，前奏一响就安静下来了。",
            song = "${a.first} · ${a.second}",
        ),
        MiyoMoment(
            time = "昨天",
            text = "给歌单添了《${b.first}》，适合戴耳机慢慢走一段路。",
            song = "${b.first} · ${b.second}",
        ),
        MiyoMoment(
            time = "3 天前",
            text = if (user.prefs.isNotBlank()) "最近的耳朵偏爱${user.prefs.split("·").firstOrNull()?.trim() ?: user.prefs}。"
            else "路过一家店在放老歌，站着听完了整首。",
            song = "",
        ),
    )
}

internal fun miyoSelfStatus(mode: String, songTitle: String): String = when (mode) {
    "listening" -> "在听 · ${songTitle.ifBlank { "暂未播放" }}"
    "offline" -> "离线"
    "private" -> "隐私"
    else -> "在线"
}

/** MIYO 在线列表顶部：自己的隐私状态切换。 */
@Composable
fun MiyoMyStatusCard(
    privacyMode: String,
    songTitle: String,
    onPrivacyChange: (String) -> Unit,
    onOpenProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Column(
        modifier
            .fillMaxWidth()
            .yumiPanel(20.dp)
            .border(1.dp, c.hairline, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "MIYO · 在线状态",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.accent,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = miyoSelfStatus(privacyMode, songTitle),
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when (privacyMode) {
                        "listening" -> "隐私状态：在听，好友可以看到当前歌曲名"
                        "offline" -> "隐私状态：离线，不出现在在线好友列表"
                        "private" -> "隐私状态：隐私，隐藏在线与听歌动态"
                        else -> "隐私状态：在线，不公开正在听的歌"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
            }
            MiyoActionPill("主页", accent = false, onClick = onOpenProfile)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            PrivacyChip("在线", privacyMode == "online") { onPrivacyChange("online") }
            PrivacyChip("在听", privacyMode == "listening") { onPrivacyChange("listening") }
            PrivacyChip("隐私", privacyMode == "private") { onPrivacyChange("private") }
            PrivacyChip("离线", privacyMode == "offline") { onPrivacyChange("offline") }
        }
    }
}

@Composable
private fun PrivacyChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) c.accent else Color.Transparent)
            .border(1.dp, if (selected) c.accent else c.hairline, RoundedCornerShape(50))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) c.accentInk else c.textDim,
        )
    }
}

/** MIYO 在线好友/同好列表里的一行。 */
@Composable
fun MiyoOnlineUserRow(
    user: MiyoUser,
    statusText: String,
    isFriend: Boolean,
    onOpenProfile: () -> Unit,
    onChat: () -> Unit,
    onAddFriend: () -> Unit,
    onPlaySong: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    val online = statusText != "离线"
    val listeningSong = statusText.removePrefix("在听 · ").trim()
        .takeIf { statusText.startsWith("在听") && it.isNotBlank() }
    Column(
        modifier
            .fillMaxWidth()
            .yumiPanel(18.dp)
            .liquidClickable(onClick = onOpenProfile, pressedScale = 0.98f, glow = 0.05f, radius = 18.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp)) {
                MiyoAvatar(user, 46)
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(c.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(if (online) c.accent else c.textFaint),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = user.nick,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isFriend) {
                        Spacer(Modifier.width(6.dp))
                        Text("好友", style = MaterialTheme.typography.labelSmall, color = c.accent)
                    } else if (user.bot) {
                        Spacer(Modifier.width(6.dp))
                        Text("同好", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                    }
                }
                val playable = listeningSong != null && onPlaySong != null
                Text(
                    text = if (playable) "$statusText  ▷" else statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (online) c.accent else c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (playable) {
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .liquidClickable(
                                onClick = { onPlaySong?.invoke(listeningSong!!) },
                                pressedScale = 0.95f,
                                glow = 0.06f,
                                radius = 50.dp,
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    } else Modifier,
                )
                if (user.bio.isNotBlank()) {
                    Text(
                        text = user.bio,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiyoActionPill("主页", accent = false, onClick = onOpenProfile)
            Spacer(Modifier.width(6.dp))
            MiyoActionPill("私信", accent = true, onClick = onChat)
            Spacer(Modifier.width(6.dp))
            MiyoActionPill(
                text = if (isFriend) "已是好友" else "加好友",
                accent = !isFriend,
                onClick = onAddFriend,
            )
        }
    }
}

@Composable
internal fun MiyoAvatar(user: MiyoUser, size: Int) {
    val c = yumiColors
    val tint = seedTint(user.nick + user.id, c.isDark)
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.85f), c.accent.copy(alpha = 0.52f)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = user.nick.take(1).ifBlank { "♪" },
            style = if (size >= 60) MaterialTheme.typography.headlineMedium
            else MaterialTheme.typography.titleMedium,
            color = Color(0xFF15130F),
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun MiyoActionPill(text: String, accent: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (accent) c.accent.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (accent) c.accent.copy(alpha = 0.55f) else c.hairline, RoundedCornerShape(50))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) c.accent else c.textDim,
        )
    }
}

/** 搜索结果/MIYO 在线列表里的站内用户：展开个人主页（封面、头像、简介、动态）。 */
@Composable
fun MiyoUserProfileDialog(
    user: MiyoUser,
    myUid: String,
    myNick: String,
    statusText: String,
    statusOnline: Boolean = true,
    onDismiss: () -> Unit,
    onChat: () -> Unit,
    onMessage: (String) -> Unit,
    onFriendChanged: () -> Unit = {},
    onOpenSquare: (() -> Unit)? = null,
    onPlaySong: ((String) -> Unit)? = null,
) {
    val c = yumiColors
    val context = LocalContext.current
    val uidKey = myUid.ifBlank { "guest" }.trim()
    var added by remember(user.id, uidKey) {
        mutableStateOf(MiyoSocialStore.isFriend(context, uidKey, user.id))
    }
    val tint = seedTint(user.nick + user.id, c.isDark)
    val moments = remember(user.id, user.bot) { miyoMomentsFor(user) }

    YumiDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.84f)
                    .yumiPanel(26.dp, solid = c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(26.dp)),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 20.dp),
            ) {
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        tint.copy(alpha = 0.92f),
                                        c.accent.copy(alpha = 0.48f),
                                        c.background.copy(alpha = 0.85f),
                                    ),
                                ),
                            ),
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            val r = size.minDimension * 0.44f
                            drawCircle(
                                color = Color.White.copy(alpha = 0.16f),
                                radius = r,
                                center = Offset(size.width * 0.78f, size.height * 0.34f),
                                style = Stroke(width = 1.5.dp.toPx()),
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.10f),
                                radius = r * 0.66f,
                                center = Offset(size.width * 0.78f, size.height * 0.34f),
                                style = Stroke(width = 1.2.dp.toPx()),
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.22f),
                                radius = r * 0.16f,
                                center = Offset(size.width * 0.78f, size.height * 0.34f),
                            )
                        }
                        Text(
                            "MIYO · 个人主页",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, bottom = 10.dp)
                                .size(74.dp)
                                .clip(CircleShape)
                                .background(c.surface)
                                .padding(3.dp),
                        ) {
                            MiyoAvatar(user, 68)
                        }
                        val profileListeningSong = statusText.removePrefix("在听 · ").trim()
                            .takeIf { statusText.startsWith("在听") && it.isNotBlank() }
                        val profilePlayable = profileListeningSong != null && onPlaySong != null
                        Row(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 12.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.32f))
                                .then(
                                    if (profilePlayable) Modifier.liquidClickable(
                                        onClick = { onPlaySong?.invoke(profileListeningSong!!) },
                                        pressedScale = 0.95f,
                                        glow = 0.05f,
                                        radius = 50.dp,
                                    ) else Modifier,
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (statusOnline) c.accent else Color.White.copy(alpha = 0.5f)),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (profilePlayable) "$statusText  ▷" else statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = user.nick,
                                style = MaterialTheme.typography.headlineSmall,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (user.self) {
                                Spacer(Modifier.width(7.dp))
                                Text("我", style = MaterialTheme.typography.labelSmall, color = c.accent)
                            } else if (user.bot) {
                                Spacer(Modifier.width(7.dp))
                                Text("音乐同好", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "ID ${user.id.ifBlank { "未登录" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "个人简介",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textFaint,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = user.bio.ifBlank {
                                if (user.bot) "AI 音乐好友，喜欢在夜里慢慢听歌。" else "这位音乐同好还没有写简介。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.text,
                        )
                        if (user.prefs.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text("音乐偏好", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                            Spacer(Modifier.height(4.dp))
                            Text(user.prefs, style = MaterialTheme.typography.bodyMedium, color = c.accent)
                        }
                        if (!user.self) {
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(c.accent.copy(alpha = 0.14f))
                                        .border(1.dp, c.accent.copy(alpha = 0.55f), RoundedCornerShape(15.dp))
                                        .liquidClickable(onClick = onChat, pressedScale = 0.95f, glow = 0.06f, radius = 15.dp)
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("私信", style = MaterialTheme.typography.labelLarge, color = c.accent)
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(if (added) c.background.copy(alpha = 0.45f) else c.accent)
                                        .border(1.dp, if (added) c.hairline else c.accent, RoundedCornerShape(15.dp))
                                        .liquidClickable(
                                            onClick = {
                                                if (added) {
                                                    onMessage("你们已经是好友了")
                                                } else {
                                                    MiyoSocialStore.setFriend(context, uidKey, user)
                                                    added = true
                                                    onFriendChanged()
                                                    onMessage(
                                                        if (user.bot) "已添加 ${user.nick} 为好友"
                                                        else "好友申请已发送给 ${user.nick}",
                                                    )
                                                }
                                            },
                                            pressedScale = 0.95f, glow = 0.07f, radius = 15.dp,
                                        )
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (added) "已是好友" else "加好友",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (added) c.textDim else c.accentInk,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("动态", style = MaterialTheme.typography.labelLarge, color = c.text)
                        Spacer(Modifier.height(2.dp))
                    }
                }
                if (moments.isEmpty()) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = if (user.self) "还没有发布动态，去 MIYO 广场分享第一首正在听的歌吧。"
                                else "TA 还没有发布动态。",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textDim,
                            )
                            if (user.self && onOpenSquare != null) {
                                Spacer(Modifier.height(10.dp))
                                MiyoActionPill("去 MIYO 广场", accent = true, onClick = onOpenSquare)
                            }
                        }
                    }
                } else {
                    items(moments) { moment ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 5.dp)
                                .yumiPanel(16.dp, solid = c.background.copy(alpha = 0.45f))
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                        ) {
                            Text(moment.time, style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                            Spacer(Modifier.height(4.dp))
                            Text(moment.text, style = MaterialTheme.typography.bodyMedium, color = c.text)
                            if (moment.song.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(c.accent.copy(alpha = 0.12f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(c.accent),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "♪ ${moment.song}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 搜索结果/MIYO 在线列表里的站内用户：私信弹窗，消息落在本机并可继续对话。 */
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
                    text.contains("?") || text.contains("？") ->
                        "这个问题有意思，我想想……你最近在听哪首歌？"
                    else -> "收到啦，晚点继续聊，我先把现在这首听完。"
                }
                val answer = MiyoSocialStore.Msg(user.id, reply, System.currentTimeMillis())
                MiyoSocialStore.appendMessage(context, uidKey, user.id, answer)
                messages = MiyoSocialStore.messages(context, uidKey, user.id)
            }
        }
    }

    YumiDialog(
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
                    MiyoAvatar(user, 40)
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
