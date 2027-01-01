package yumi.music.app.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import yumi.music.ShareUtil
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.model.Song

sealed interface ShareContent {
    data class SongItem(val song: Song) : ShareContent
    data class PlaylistItem(val name: String, val songs: List<Song>) : ShareContent
}

/**
 * 分享方式选择：短链接 / 海报。
 * 链接会先在后台请求 TinyURL，失败则回退到分享页原链接；海报则包含 YUMI 推荐信息与下载二维码。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareChoiceSheet(
    target: ShareContent,
    onDismiss: () -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    val glass = LocalGlassEnabled.current
    var busy by remember { mutableIntStateOf(0) }

    val title = when (target) {
        is ShareContent.SongItem -> target.song.name
        is ShareContent.PlaylistItem -> target.name
    }
    val subtitle = when (target) {
        is ShareContent.SongItem -> target.song.artist
        is ShareContent.PlaylistItem -> "${target.songs.size} 首 · YUMI 歌单"
    }
    val coverUrl = when (target) {
        is ShareContent.SongItem -> target.song.picUrl
        is ShareContent.PlaylistItem -> target.songs.firstOrNull()?.picUrl
    }
    val seed = when (target) {
        is ShareContent.SongItem -> target.song.name + target.song.artist
        is ShareContent.PlaylistItem -> target.name
    }

    fun handleResult(ok: Boolean, message: String) {
        busy = 0
        if (ok) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            onDismiss()
        } else {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = if (glass) Color.Transparent else c.surface,
        contentColor = c.text,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (glass) {
                        Modifier
                            .liquidGlass(c.isDark, 28.dp, 1f)
                            .background(
                                if (c.isDark) c.surface.copy(alpha = 0.44f)
                                else Color.White.copy(alpha = 0.56f),
                            )
                            .padding(top = 8.dp)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Row(Modifier.revealOnEnter(index = 0, initialScale = 0.98f), verticalAlignment = Alignment.CenterVertically) {
                CoverArt(
                    url = coverUrl,
                    seed = seed,
                    modifier = Modifier.size(58.dp),
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "分享",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textFaint,
                )
            }

            Spacer(Modifier.height(20.dp))
            Text("分享方式", style = MaterialTheme.typography.labelLarge, color = c.textDim)
            Spacer(Modifier.height(10.dp))

            ShareOption(
                modifier = Modifier.revealOnEnter(index = 1, offsetY = 12.dp, initialScale = 0.97f),
                icon = Icons.Rounded.Link,
                title = "分享链接",
                description = "生成可播放的分享页，打开系统分享发送给好友",
                busy = busy == 1,
                enabled = busy == 0,
                onClick = {
                    busy = 1
                    val callback = object : ShareUtil.ShareCallback {
                        override fun onResult(ok: Boolean, message: String) = handleResult(ok, message)
                    }
                    when (val t = target) {
                        is ShareContent.SongItem -> ShareUtil.shareSongLink(context, t.song, callback)
                        is ShareContent.PlaylistItem -> ShareUtil.sharePlaylistLink(context, t.name, t.songs, callback)
                    }
                },
            )

            Spacer(Modifier.height(10.dp))

            ShareOption(
                modifier = Modifier.revealOnEnter(index = 2, offsetY = 12.dp, initialScale = 0.97f),
                icon = Icons.Rounded.Image,
                title = "生成海报",
                description = "1080×1620，含封面、歌名和 YUMI MUSIC 推荐信息",
                busy = busy == 2,
                enabled = busy == 0,
                onClick = {
                    busy = 2
                    val callback = object : ShareUtil.ShareCallback {
                        override fun onResult(ok: Boolean, message: String) = handleResult(ok, message)
                    }
                    when (val t = target) {
                        is ShareContent.SongItem -> ShareUtil.shareSongPoster(context, t.song, callback)
                        is ShareContent.PlaylistItem -> ShareUtil.sharePlaylistPoster(context, t.name, t.songs, callback)
                    }
                },
            )

            Spacer(Modifier.height(14.dp))
            Text(
                "链接打开后可直接在线试听单曲或歌单曲目；海报右下角带下载二维码，扫码即可打开 YUMI MUSIC 最新版。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textFaint,
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun ShareOption(
    icon: ImageVector,
    title: String,
    description: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Row(
        modifier
            .fillMaxWidth()
            .yumiPanel(18.dp)
            .liquidClickable(
                onClick = onClick,
                enabled = enabled,
                pressedScale = 0.97f,
                glow = 0.06f,
                radius = 18.dp,
            )
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(c.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(2.dp))
            Text(
                if (busy) "处理中…" else description,
                style = MaterialTheme.typography.bodySmall,
                color = if (busy) c.accent else c.textDim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedContent(
            targetState = busy,
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(140)) + scaleIn(tween(170), initialScale = 0.6f),
                    initialContentExit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.65f),
                    sizeTransform = null,
                )
            },
            label = "shareBusy",
        ) { loading ->
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = c.accent,
                )
            } else {
                Icon(
                    Icons.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = c.textFaint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
