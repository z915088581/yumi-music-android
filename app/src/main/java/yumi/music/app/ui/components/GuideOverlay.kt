package yumi.music.app.ui.components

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel

private data class GuideStep(val title: String, val body: String, val hint: String)

private val guideSteps = listOf(
    GuideStep(
        "先试试悬浮定位键",
        "在聆听 / 我的 / 歌单详情页右下角点一下定位按钮，看它跳到当前歌曲；长按 1.5 秒可以重新选择底栏样式。",
        "可操作 · 搜索、播放页和歌词页不会显示它",
    ),
    GuideStep(
        "播放页左右滑切歌",
        "打开播放页，在唱片上向左滑切下一曲，向右滑切上一曲，切歌会带横向过渡动画；轻点唱片打开完整歌词。",
        "可操作 · 顶部迷你播放条也能左右滑切歌",
    ),
    GuideStep(
        "去 MIYO 广场看看",
        "搜索页顶部点「MIYO 广场」直接进入，不用先搜用户：设置在线 / 在听 / 隐私 / 离线，查看在线好友、发私信和动态。",
        "可操作 · 好友、隐私状态和对话会跟随云账号同步",
    ),
    GuideStep(
        "底栏与通知栏的新手感",
        "除带播放键的 J / T 外，其他底栏上方的悬浮播放条只保留播放暂停键，左右滑动切歌；通知栏只留上一曲 / 播放暂停 / 下一曲 / 收藏。",
        "可操作 · 现在就能在底部试一下",
    ),
    GuideStep(
        "回收站、云同步和更新",
        "「我的」右上角是回收站，删除的歌单和歌曲都能找回或彻底删除；登录云账号后多端自动同步；设置页可检查在线更新。",
        "可操作 · 引导不会挡住页面，随时可以自己体验",
    ),
)

/**
 * 2.10.39 体验式引导：不再用全屏遮罩 Dialog 挡住操作，只在上方悬浮一张玻璃提示卡，
 * 用户可以一边看提示一边直接操作页面；右上角「跳过全部」一步结束。
 */
@Composable
fun GuideOverlay(onFinish: () -> Unit) {
    val c = yumiColors
    var index by remember { mutableIntStateOf(0) }
    val step = guideSteps[index.coerceIn(0, guideSteps.size - 1)]
    val last = index >= guideSteps.size - 1

    Box(Modifier.fillMaxSize()) {
        // 空白区域不消费触摸事件，底下的页面、底栏、定位按钮都可以直接操作。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth()
                .yumiPanel(24.dp, strength = 1.12f)
                .border(1.dp, c.hairline, RoundedCornerShape(24.dp)),
        ) {
            LiquidSheen(Modifier.matchParentSize(), 24.dp)
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.sizeDot(),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "上手体验 · ${index + 1}/${guideSteps.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accent,
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, c.hairline, RoundedCornerShape(50))
                            .liquidClickable(onClick = onFinish, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Text("跳过全部", style = MaterialTheme.typography.labelMedium, color = c.textDim)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    step.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = c.text,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    step.body,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = c.textDim,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    step.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = c.accent,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        guideSteps.indices.forEach { i ->
                            Box(
                                Modifier
                                    .height(5.dp)
                                    .width(if (i == index) 18.dp else 6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (i == index) c.accent else c.hairline),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (index > 0) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .liquidClickable(onClick = { index-- }, pressedScale = 0.93f, glow = 0.04f, radius = 50.dp)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text("上一步", style = MaterialTheme.typography.labelMedium, color = c.textDim)
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.accent)
                            .liquidClickable(
                                onClick = { if (last) onFinish() else index++ },
                                pressedScale = 0.94f,
                                glow = 0.10f,
                                radius = 50.dp,
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            if (last) "完成，开始用" else "下一步",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.accentInk,
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.sizeDot(): Modifier =
    this.then(Modifier.padding(0.dp)).then(
        Modifier
            .width(8.dp)
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF35B98A)),
    )
