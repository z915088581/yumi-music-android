package yumi.music.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ContextWrapper
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import yumi.music.MiyoBots
import yumi.music.MiyoDirectory
import yumi.music.MiyoSocialStore
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.GlassStyle
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.YumiTheme
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.seedTint
import yumi.music.app.design.themeAccentById
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.MiyoAvatar
import yumi.music.app.ui.components.MiyoMyStatusCard
import yumi.music.app.ui.components.MiyoOnlineUserRow
import yumi.music.app.ui.components.MiyoUserChatDialog
import yumi.music.app.ui.components.MiyoUserProfileDialog
import yumi.music.app.ui.components.miyoOtherStatus
import yumi.music.app.ui.components.miyoSampleSong
import yumi.music.app.ui.components.miyoSelfStatus
import yumi.music.model.MiyoUser
import yumi.music.store.LibraryScope
import yumi.music.store.PlaybackStateStore
import kotlin.math.abs

/**
 * YUMI 2.0 的 MIYO 广场：独立 Compose 页面，沿用全屏氛围景 + 液态玻璃面板。
 * 不再复用 1.0 的原生深色卡片界面。
 */
class MiyoSquareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val ctx = LocalContext.current
            val uid = remember { LibraryScope.active(ctx).ifBlank { "guest" } }
            val nick = remember(uid) { readNick(ctx, uid) }
            var songTitle by remember { mutableStateOf(readingSong(ctx)) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val obs = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) songTitle = readingSong(ctx)
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }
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
                SquareSystemBars()
                AmbientBackdrop(
                    modifier = Modifier.fillMaxSize(),
                    coverSeed = "miyo-${songTitle.ifBlank { "afterglow" }}",
                    coverUrl = null,
                ) {
                    MiyoSquareScreen(
                        uid = uid,
                        nick = nick,
                        songTitle = songTitle,
                        onBack = { finish() },
                        onPlaySong = { song -> playSongAndOpenYumi(song) },
                    )
                }
            }
        }
    }

    private fun playSongAndOpenYumi(song: String) {
        val intent = Intent(this, YumiActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(YumiActivity.EXTRA_PLAY_QUERY, song)
        }
        startActivity(intent)
        finish()
    }
}

private fun readNick(ctx: Context, uid: String): String {
    return runCatching {
        val sp = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
        val acct = ctx.getSharedPreferences("yumi_acct_$uid", Context.MODE_PRIVATE)
        val n = sp.getString("nick_$uid", sp.getString("nick", acct.getString("nick", ""))).orEmpty()
        n.ifBlank { "我" }
    }.getOrDefault("我")
}

private fun readingSong(ctx: Context): String {
    return runCatching {
        val st = PlaybackStateStore(ctx).load()
        if (st != null && st.index in st.songs.indices) st.songs[st.index].name.orEmpty() else ""
    }.getOrDefault("")
}

@Composable
private fun SquareSystemBars() {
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
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private data class FeedPost(
    val key: String,
    val user: MiyoUser,
    val time: String,
    val text: String,
    val song: String,
    val likes: Int,
    val comments: Int,
)

private val feedTexts = listOf(
    "凌晨的耳机里只剩这一首，城市一下子安静了。",
    "把今天的心情调成了这个频率，前奏一响就松弛下来。",
    "循环到第三遍还是舍不得切歌，分享给同样晚睡的人。",
    "在窗边听完了整首，风刚好把副歌推到耳边。",
    "歌单里翻出的一首老歌，像把某段路又走了一遍。",
    "通勤路上随机到这首，红灯突然也没那么长了。",
    "今天想听点轻的，于是把这首放进了循环。",
    "如果有风，这首歌大概就是它的形状。",
)

private fun buildFeed(uid: String, nick: String, myPosts: List<FeedPost>): List<FeedPost> {
    val bots = runCatching { MiyoBots.localBots() }.getOrDefault(emptyList())
    val out = ArrayList<FeedPost>()
    out.addAll(myPosts)
    for (i in bots.indices) {
        if (out.size >= 16) break
        if (i % 3 != 0 && bots.size > 24) continue
        val o = bots[i]
        val id = o.optString("id", "bot-$i")
        val n = o.optString("nick", "音乐同好")
        val bio = o.optString("bio", "")
        val prefs = o.optString("prefs", "")
        val prefsText = runCatching {
            val a = o.optJSONArray("prefs")
            if (a != null) (0 until a.length()).joinToString(" · ") { a.optString(it) } else prefs
        }.getOrDefault(prefs)
        val u = MiyoUser(id, n, bio, prefsText, true, false)
        val song = miyoSampleSong(u)
        val text = feedTexts[((id + "feed").hashCode() and 0x7fffffff) % feedTexts.size]
        val time = when (i % 4) { 0 -> "刚刚"; 1 -> "12 分钟前"; 2 -> "1 小时前"; else -> "今天" }
        out.add(FeedPost("bot-$id", u, time, text, song,
            6 + (id.hashCode() and 0x7fffffff) % 38,
            (n.hashCode() and 0x7fffffff) % 9))
    }
    return out
}

private fun chatPreview(rows: List<MiyoSocialStore.Msg>): String {
    val last = rows.lastOrNull() ?: return "还没有对话，打个招呼吧"
    return last.text.replace("\n", " ").ifBlank { "· · ·" }
}

@Composable
private fun MiyoSquareScreen(
    uid: String,
    nick: String,
    songTitle: String,
    onBack: () -> Unit,
    onPlaySong: (String) -> Unit = {},
) {
    val c = yumiColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var tab by remember { mutableIntStateOf(0) } // 0 广场 1 好友 2 消息
    var privacyMode by remember(uid) { mutableStateOf(MiyoSocialStore.getPrivacy(context, uid)) }
    var revision by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<MiyoUser>>(emptyList()) }
    var profileUser by remember { mutableStateOf<MiyoUser?>(null) }
    var chatUser by remember { mutableStateOf<MiyoUser?>(null) }
    var showComposer by remember { mutableStateOf(false) }
    var myPosts by remember { mutableStateOf<List<FeedPost>>(emptyList()) }
    var likedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var commentPost by remember { mutableStateOf<FeedPost?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                privacyMode = MiyoSocialStore.getPrivacy(context, uid)
                revision++
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val onlineUsers = remember(uid, revision) { MiyoDirectory.onlineUsers(context, uid) }
    val selfUser = remember(onlineUsers, uid, nick, privacyMode) {
        onlineUsers.firstOrNull { it.id == uid }
            ?: MiyoUser(uid, nick.ifBlank { "我" }, "", "", false, true)
    }
    val otherOnline = remember(onlineUsers, uid, revision) {
        onlineUsers.filter { it.id != uid }.sortedWith(
            compareByDescending<MiyoUser> { MiyoSocialStore.isFriend(context, uid, it.id) }
                .thenBy { it.nick },
        )
    }
    val friends = remember(uid, revision) { MiyoSocialStore.friends(context, uid) }
    val feed = remember(uid, nick, myPosts) { buildFeed(uid, nick, myPosts) }

    BackHandler(enabled = searching || query.isNotBlank()) {
        query = ""
        searching = false
    }

    LaunchedEffect(query, revision) {
        val q = query.trim()
        if (q.isBlank()) {
            searchResults = emptyList()
            searchLoading = false
            return@LaunchedEffect
        }
        searchLoading = true
        val res = withContext(Dispatchers.IO) {
            runCatching { MiyoDirectory.search(context, uid, q) }.getOrDefault(emptyList())
        }
        if (query.trim() == q) {
            searchResults = res
            searchLoading = false
        }
    }

    fun setPrivacy(mode: String) {
        privacyMode = mode
        MiyoSocialStore.setPrivacy(context, uid, mode)
        revision++
    }

    fun addFriend(user: MiyoUser) {
        if (user.self || user.id == uid) return
        if (!MiyoSocialStore.isFriend(context, uid, user.id)) {
            MiyoSocialStore.setFriend(context, uid, user)
            revision++
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            // 顶部：返回 + 标题 + 搜索入口
            Row(
                Modifier.fillMaxWidth().padding(
                    start = 18.dp, end = 18.dp,
                    top = statusTop + 10.dp, bottom = 10.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundGlassButton(Icons.Rounded.ArrowBack, "返回", onBack)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("MIYO 广场", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = c.text)
                    Text("同一个频率里的人，都在这里", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                }
                RoundGlassButton(Icons.Rounded.Search, "搜索用户", {
                    searching = true
                })
            }

            if (searching || query.isNotBlank()) {
                SearchUserPanel(
                    query = query,
                    onQueryChange = { query = it },
                    loading = searchLoading,
                    results = searchResults,
                    uid = uid,
                    revision = revision,
                    online = otherOnline,
                    onProfile = { profileUser = it },
                    onChat = { chatUser = it },
                    onAddFriend = { addFriend(it) },
                    onPlaySong = onPlaySong,
                    onClose = { query = ""; searching = false },
                    modifier = Modifier.weight(1f).revealOnEnter(index = 0, offsetY = 10.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "hero") {
                        Box(Modifier.revealOnEnter(index = 0, initialScale = 0.98f)) {
                        MiyoHeroCard(
                            nick = nick,
                            uid = uid,
                            privacyMode = privacyMode,
                            songTitle = songTitle,
                            onPrivacyChange = { setPrivacy(it) },
                            onProfile = { profileUser = selfUser },
                            onPlaySong = onPlaySong,
                        )
                        }
                    }
                    item(key = "tabs") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SquareTab("广场", tab == 0) { tab = 0 }
                            SquareTab("好友 ${friends.size}", tab == 1) { tab = 1 }
                            SquareTab("消息 ${friends.size}", tab == 2) { tab = 2 }
                            Spacer(Modifier.weight(1f))
                            AnimatedVisibility(
                                visible = tab == 0,
                                enter = fadeIn(tween(160)) + scaleIn(tween(180), initialScale = 0.86f),
                                exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.88f),
                            ) {
                                Box(
                                    Modifier.clip(RoundedCornerShape(50))
                                        .yumiPanel(50.dp)
                                        .liquidClickable(onClick = { showComposer = true }, pressedScale = 0.92f, glow = 0.06f, radius = 50.dp)
                                        .padding(horizontal = 13.dp, vertical = 7.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Add, null, tint = c.accent, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("发布", style = MaterialTheme.typography.labelMedium, color = c.accent)
                                    }
                                }
                            }
                        }
                    }
                    when (tab) {
                        0 -> {
                            itemsIndexed(feed, key = { _, it -> it.key }) { index, post ->
                                FeedCard(
                                    post = post,
                                    modifier = Modifier.revealOnEnter(index = index.coerceAtMost(8), offsetY = 12.dp, initialScale = 0.98f),
                                    liked = post.key in likedKeys,
                                    onAuthor = { profileUser = post.user },
                                    onLike = {
                                        likedKeys = if (post.key in likedKeys) likedKeys - post.key else likedKeys + post.key
                                    },
                                    onComment = { commentPost = post },
                                )
                            }
                        }
                        1 -> {
                            item(key = "friends-status") {
                                MiyoMyStatusCard(
                                    privacyMode = privacyMode,
                                    songTitle = songTitle,
                                    onPrivacyChange = { setPrivacy(it) },
                                    onOpenProfile = { profileUser = selfUser },
                                )
                            }
                            if (otherOnline.isEmpty()) {
                                item(key = "friends-empty") {
                                    GlassEmpty(
                                        "还没有在线好友",
                                        "去搜索里找找同频的人，或者等待同好上线",
                                        modifier = Modifier.revealOnEnter(index = 0, offsetY = 10.dp),
                                    )
                                }
                            } else {
                                itemsIndexed(otherOnline, key = { _, it -> "friend-${it.id}" }) { index, user ->
                                    val isFriend = remember(user.id, revision, uid) {
                                        MiyoSocialStore.isFriend(context, uid, user.id)
                                    }
                                    Box(Modifier.revealOnEnter(index = index.coerceAtMost(8), offsetY = 10.dp)) {
                                        MiyoOnlineUserRow(
                                            user = user,
                                            statusText = miyoOtherStatus(user),
                                            isFriend = isFriend,
                                            onOpenProfile = { profileUser = user },
                                            onChat = { chatUser = user },
                                            onAddFriend = { addFriend(user) },
                                            onPlaySong = onPlaySong,
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            if (friends.isEmpty()) {
                                item(key = "msg-empty") {
                                    GlassEmpty(
                                        "消息列表还是空的",
                                        "添加好友或点用户「私信」后，对话会出现在这里并跟随账号云同步",
                                        modifier = Modifier.revealOnEnter(index = 0, offsetY = 10.dp),
                                    )
                                }
                            } else {
                                itemsIndexed(friends, key = { _, it -> "msg-${it.id}" }) { index, user ->
                                    val msgs = remember(user.id, revision, uid) {
                                        MiyoSocialStore.messages(context, uid, user.id)
                                    }
                                    Box(Modifier.revealOnEnter(index = index.coerceAtMost(8), offsetY = 10.dp)) {
                                        MessageRow(
                                            user = user,
                                            preview = chatPreview(msgs),
                                            unread = msgs.size,
                                            onClick = { chatUser = user },
                                            onProfile = { profileUser = user },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        profileUser?.let { user ->
            val isSelf = user.self || user.id == uid
            val isFriend = !isSelf && MiyoSocialStore.isFriend(context, uid, user.id)
            val status = if (isSelf) miyoSelfStatus(privacyMode, songTitle) else miyoOtherStatus(user)
            MiyoUserProfileDialog(
                user = user,
                myUid = uid,
                myNick = nick,
                statusText = status,
                statusOnline = status != "离线" && status != "隐私",
                onDismiss = { profileUser = null },
                onChat = {
                    profileUser = null
                    chatUser = user
                },
                onMessage = {},
                onFriendChanged = { revision++ },
                onOpenSquare = { profileUser = null },
                onPlaySong = onPlaySong,
            )
        }
        chatUser?.let { user ->
            MiyoUserChatDialog(
                user = user,
                myUid = uid,
                myNick = nick,
                onDismiss = { revision++; chatUser = null },
            )
        }
        if (showComposer) {
            ComposePostDialog(
                nick = nick,
                uid = uid,
                onDismiss = { showComposer = false },
                onPublish = { text ->
                    val post = FeedPost(
                        key = "me-${System.currentTimeMillis()}",
                        user = selfUser,
                        time = "刚刚",
                        text = text.trim(),
                        song = songTitle.ifBlank { miyoSampleSong(selfUser) },
                        likes = 0,
                        comments = 0,
                    )
                    myPosts = listOf(post) + myPosts
                    showComposer = false
                },
            )
        }
        commentPost?.let { post ->
            CommentDialog(
                post = post,
                onDismiss = { commentPost = null },
            )
        }
    }
}

@Composable
private fun RoundGlassButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier.size(40.dp).yumiPanel(50.dp)
            .border(1.dp, c.hairline, CircleShape)
            .liquidClickable(onClick = onClick, pressedScale = 0.92f, glow = 0.06f, radius = 50.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = c.text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SquareTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    val border by animateColorAsState(if (selected) c.accent else c.hairline, tween(200), label = "miyoTabBorder")
    val tint by animateColorAsState(if (selected) c.accent else c.textDim, tween(200), label = "miyoTabTint")
    val scale by animateFloatAsState(
        if (selected) 1.03f else 1f,
        tween(120),
        label = "miyoTabScale",
    )
    Box(
        Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .yumiPanel(50.dp)
            .border(1.dp, border, RoundedCornerShape(50))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
    }
}

@Composable
private fun MiyoHeroCard(
    nick: String,
    uid: String,
    privacyMode: String,
    songTitle: String,
    onPrivacyChange: (String) -> Unit,
    onProfile: () -> Unit,
    onPlaySong: (String) -> Unit = {},
) {
    val c = yumiColors
    val user = MiyoUser(uid, nick, "", "", false, true)
    Box(
        Modifier.fillMaxWidth().yumiPanel(26.dp, strength = 1.15f)
            .border(1.dp, c.hairline, RoundedCornerShape(26.dp)),
    ) {
        LiquidSheen(Modifier.matchParentSize(), 26.dp)
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MiyoAvatar(user, 58)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(nick, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = c.text)
                    Text("MIYO ID · $uid", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                    val selfPlayable = privacyMode == "listening" && songTitle.isNotBlank()
                    Text(
                        text = miyoSelfStatus(privacyMode, songTitle.ifBlank { "暂未播放" }) + if (selfPlayable) "  ▷" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (selfPlayable) {
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .liquidClickable(
                                    onClick = { onPlaySong(songTitle) },
                                    pressedScale = 0.95f,
                                    glow = 0.05f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        } else Modifier,
                    )
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(c.accent.copy(alpha = 0.16f))
                        .liquidClickable(onClick = onProfile, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text("我的主页", style = MaterialTheme.typography.labelMedium, color = c.accent)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("隐私状态", style = MaterialTheme.typography.labelSmall, color = c.textDim)
            Spacer(Modifier.height(7.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("online" to "在线", "listening" to "在听", "private" to "隐私", "offline" to "离线").forEach { (mode, label) ->
                    val on = privacyMode == mode
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) c.accent else Color.Transparent)
                            .border(1.dp, if (on) c.accent else c.hairline, RoundedCornerShape(50))
                            .liquidClickable(onClick = { onPrivacyChange(mode) }, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) c.accentInk else c.textDim)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when (privacyMode) {
                    "listening" -> "好友能看到你正在听：${songTitle.ifBlank { "暂未播放" }}（点击上方歌名可直接播放）"
                    "private" -> "隐私：隐藏在线状态与听歌动态，仅自己可见"
                    "offline" -> "离线：不出现在在线好友列表"
                    else -> "在线：好友能看到你在线，不公开正在听的歌"
                },
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
        }
    }
}

@Composable
private fun FeedCard(
    post: FeedPost,
    liked: Boolean,
    modifier: Modifier = Modifier,
    onAuthor: () -> Unit,
    onLike: () -> Unit,
    onComment: () -> Unit,
) {
    val c = yumiColors
    val likeSize by animateDpAsState(
        if (liked) 19.dp else 17.dp,
        tween(100),
        label = "miyoLikeSize",
    )
    val likeTint by animateColorAsState(if (liked) c.ember else c.textDim, tween(160), label = "miyoLikeTint")
    Column(
        modifier.fillMaxWidth().yumiPanel(22.dp)
            .border(1.dp, c.hairline, RoundedCornerShape(22.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(CircleShape)
                    .liquidClickable(onClick = onAuthor, pressedScale = 0.95f, glow = 0.04f, radius = 50.dp),
            ) {
                MiyoAvatar(post.user, 42)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(post.user.nick, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (post.user.prefs.isNotBlank()) post.user.prefs else "音乐同好",
                    style = MaterialTheme.typography.bodySmall, color = c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(post.time, style = MaterialTheme.typography.labelSmall, color = c.textFaint)
        }
        Spacer(Modifier.height(10.dp))
        Text(post.text, style = MaterialTheme.typography.bodyMedium, color = c.text)
        if (post.song.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().yumiPanel(16.dp)
                    .border(1.dp, c.hairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(seedTint(post.song, c.isDark).copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("♪", style = MaterialTheme.typography.titleMedium, color = c.text)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("正在听", style = MaterialTheme.typography.labelSmall, color = c.accent)
                    Text(post.song, style = MaterialTheme.typography.bodySmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(RoundedCornerShape(50))
                    .liquidClickable(onClick = onLike, pressedScale = 0.92f, glow = 0.05f, radius = 50.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    null,
                    tint = likeTint,
                    modifier = Modifier.size(likeSize),
                )
                Spacer(Modifier.width(5.dp))
                Text("${post.likes + if (liked) 1 else 0}", style = MaterialTheme.typography.labelMedium, color = likeTint)
            }
            Spacer(Modifier.width(14.dp))
            Text(
                "评论 ${post.comments}",
                style = MaterialTheme.typography.labelMedium,
                color = c.textDim,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .liquidClickable(onClick = onComment, pressedScale = 0.92f, glow = 0.04f, radius = 50.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(c.accent.copy(alpha = 0.16f))
                    .liquidClickable(onClick = onComment, pressedScale = 0.92f, glow = 0.05f, radius = 50.dp)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("共鸣", style = MaterialTheme.typography.labelSmall, color = c.accent)
            }
        }
    }
}

@Composable
private fun MessageRow(
    user: MiyoUser,
    preview: String,
    unread: Int,
    onClick: () -> Unit,
    onProfile: () -> Unit,
) {
    val c = yumiColors
    Row(
        Modifier.fillMaxWidth().yumiPanel(20.dp)
            .border(1.dp, c.hairline, RoundedCornerShape(20.dp))
            .liquidClickable(onClick = onClick, pressedScale = 0.985f, glow = 0.04f, radius = 20.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.clip(CircleShape).liquidClickable(onClick = onProfile, pressedScale = 0.94f, glow = 0.04f, radius = 50.dp)) {
            MiyoAvatar(user, 46)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(user.nick, style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${unread} 条", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
            }
            Spacer(Modifier.height(2.dp))
            Text(preview, style = MaterialTheme.typography.bodySmall, color = c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun GlassEmpty(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val c = yumiColors
    Column(
        modifier.fillMaxWidth().padding(top = 40.dp, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("♪", style = MaterialTheme.typography.displaySmall, color = c.accent.copy(alpha = 0.7f))
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textDim)
    }
}

@Composable
private fun SearchUserPanel(
    query: String,
    onQueryChange: (String) -> Unit,
    loading: Boolean,
    results: List<MiyoUser>,
    uid: String,
    revision: Int,
    online: List<MiyoUser>,
    onProfile: (MiyoUser) -> Unit,
    onChat: (MiyoUser) -> Unit,
    onAddFriend: (MiyoUser) -> Unit,
    onPlaySong: (String) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    val context = LocalContext.current
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().yumiPanel(18.dp)
                .border(1.dp, c.hairline, RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = c.textFaint, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("搜昵称、ID 或音乐偏好", style = MaterialTheme.typography.bodyMedium, color = c.textFaint)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {}),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            IconButton(onClick = { onQueryChange(""); onClose() }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Close, "关闭搜索", tint = c.textDim, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val data = if (query.isBlank()) online else results
            if (query.isNotBlank()) {
                item(key = "search-title") {
                    Text(
                        if (loading) "搜索中…" else "搜索结果 · ${results.size}",
                        style = MaterialTheme.typography.labelLarge, color = c.text,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
            if (data.isEmpty() && !loading) {
                item(key = "search-empty") {
                    GlassEmpty(
                        "没有匹配的用户",
                        if (query.isBlank()) "输入昵称试试看" else "换个关键词，或者试试 ID 数字",
                        modifier = Modifier.revealOnEnter(index = 0, offsetY = 10.dp),
                    )
                }
            }
            items(data, key = { "su-${it.id}" }) { user ->
                val isFriend = remember(user.id, revision, uid) { MiyoSocialStore.isFriend(context, uid, user.id) }
                MiyoOnlineUserRow(
                    user = user,
                    statusText = miyoOtherStatus(user),
                    isFriend = isFriend,
                    onOpenProfile = { onProfile(user) },
                    onChat = { onChat(user) },
                    onAddFriend = { onAddFriend(user) },
                    onPlaySong = onPlaySong,
                )
            }
        }
    }
}

@Composable
private fun ComposePostDialog(
    nick: String,
    uid: String,
    onDismiss: () -> Unit,
    onPublish: (String) -> Unit,
) {
    val c = yumiColors
    var text by remember { mutableStateOf("") }
    yumi.music.app.design.YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().yumiPanel(26.dp, strength = 1.1f)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .padding(18.dp),
        ) {
            Text("发布动态", style = MaterialTheme.typography.titleLarge, color = c.text)
            Spacer(Modifier.height(4.dp))
            Text("以 $nick 的身份分享此刻在听什么", style = MaterialTheme.typography.bodySmall, color = c.textDim)
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(120.dp).yumiPanel(16.dp)
                    .border(1.dp, c.hairline, RoundedCornerShape(16.dp))
                    .padding(12.dp),
            ) {
                if (text.isEmpty()) Text("说点什么…", style = MaterialTheme.typography.bodyMedium, color = c.textFaint)
                BasicTextField(
                    value = text,
                    onValueChange = { if (it.length <= 300) text = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .liquidClickable(onClick = onDismiss, pressedScale = 0.94f, glow = 0.04f, radius = 50.dp)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (text.isBlank()) c.textFaint.copy(alpha = 0.3f) else c.accent)
                        .liquidClickable(onClick = { if (text.isNotBlank()) onPublish(text) }, enabled = text.isNotBlank(), pressedScale = 0.94f, glow = 0.08f, radius = 50.dp)
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                ) {
                    Text("发布", style = MaterialTheme.typography.labelLarge, color = c.accentInk)
                }
            }
        }
    }
}

@Composable
private fun CommentDialog(post: FeedPost, onDismiss: () -> Unit) {
    val c = yumiColors
    val samples = listOf(
        "同频了，这首我也在循环。",
        "前奏一响就知道是它。",
        "收藏了，今晚就听这个。",
    )
    yumi.music.app.design.YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().yumiPanel(24.dp, strength = 1.1f)
                .border(1.dp, c.hairline, RoundedCornerShape(24.dp))
                .padding(18.dp),
        ) {
            Text("共鸣 · ${post.comments}", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(10.dp))
            samples.forEach { s ->
                Text("· $s", style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(vertical = 4.dp))
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(c.accent)
                    .liquidClickable(onClick = onDismiss, pressedScale = 0.94f, glow = 0.08f, radius = 50.dp)
                    .padding(horizontal = 18.dp, vertical = 8.dp)
                    .align(Alignment.End),
            ) {
                Text("知道了", style = MaterialTheme.typography.labelLarge, color = c.accentInk)
            }
        }
    }
}
