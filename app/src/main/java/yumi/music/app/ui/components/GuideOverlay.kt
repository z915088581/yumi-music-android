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

private data class GuideStep(
    val action: String,
    val title: String,
    val body: String,
    val hint: String,
)

private val guideSteps = listOf(
    GuideStep(
        "locate",
        "点一下悬浮定位键",
        "在聆听 / 我的 / 歌单详情页右下角点一下定位按钮，它会跳到当前播放歌曲。",
        "完成后自动解锁下一步 · 搜索页、播放页和歌词页不显示它",
    ),
    GuideStep(
        "dock",
        "长按定位键换底栏",
        "长按定位按钮 1.5 秒，弹出底栏样式预览，点选任意一个样式即可完成。",
        "选中后按钮左上角会显示「已选」",
    ),
    GuideStep(
        "mini",
        "试试悬浮播放条",
        "在底部悬浮播放条上点播放 / 暂停，或左右滑动切歌；进度已经改到播放按钮外圈圆环。",
        "左滑下一曲 · 右滑上一曲（不再显示文字提示）",
    ),
    GuideStep(
        "player_swipe",
        "播放页左右滑切歌",
        "打开播放页，在唱片上向左滑切下一曲，向右滑切上一曲，切换会带横向过渡动画。",
        "点上一曲 / 下一曲按钮也会算完成",
    ),
    GuideStep(
        "miyo",
        "从「我的」进入 MIYO",
        "切到「我的」页，点账户卡片里的 MIYO 按钮进入 MIYO 广场：设置在线 / 在听 / 隐私 / 离线，查看好友、动态和私信。",
        "在听歌曲可以直接点歌名播放",
    ),
    GuideStep(
        "accent",
        "换一个主题色",
        "进入「设置」→「主题色」，点选任意一个颜色，界面按钮、进度环和高亮会同步换色。",
        "主题色会保存在本机，下次打开仍然生效",
    ),
)

/**
 * 2.10.40 操作驱动引导：上方悬浮一张玻璃提示卡，不遮挡操作；
 * 只有用户真的完成当前步骤对应的功能操作后才能点「下一步」，右上角可「跳过全部」。
 */
@Composable
fun GuideOverlay(actions: Set<String>, onFinish: () -> Unit) {
    val c = yumiColors
    var index by remember { mutableIntStateOf(0) }
    val step = guideSteps[index.coerceIn(0, guideSteps.size - 1)]
    val last = index >= guideSteps.size - 1
    val done = step.action in actions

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
                    if (done) "✓ 已完成，可进入下一步" else step.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (done) c.accent else c.textDim,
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
                            .background(if (done) c.accent else c.hairline)
                            .liquidClickable(
                                onClick = { if (done) { if (last) onFinish() else index++ } },
                                pressedScale = 0.94f,
                                glow = if (done) 0.10f else 0.02f,
                                radius = 50.dp,
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            when {
                                !done -> "完成后继续"
                                last -> "完成，开始用"
                                else -> "下一步"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (done) c.accentInk else c.textFaint,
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
