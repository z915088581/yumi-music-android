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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel

private data class GuideStep(val title: String, val body: String)

private val guideSteps = listOf(
    GuideStep(
        "新增 · 全局歌曲定位按钮",
        "聆听 / 我的 / 歌单详情 / 设置页右下角固定显示定位按钮（搜索、播放页和歌词页不显示）：点一下定位当前播放歌曲；长按满 1.5 秒弹出底栏样式选择。按钮只显示纯图标，不再显示边角文字。",
    ),
    GuideStep(
        "重新做过的底栏样式",
        "保留 7 个选项：原版胶囊、J 双胶囊、T 全圆按钮组、25 唱片盘、33 轮播切换条、43 悬浮球展开，以及「无底栏」。弹窗里被选中的方案左上角会显示「已选」，选中结果只在弹窗里展示。",
    ),
    GuideStep(
        "新增 · 回收站",
        "「我的」右上角进入回收站：删除的歌单会连同曲目一起保留，从歌单移除的歌曲也会先放进来；支持找回和彻底删除，并跟随云账号多端同步。",
    ),
    GuideStep(
        "导入歌单 · 不限曲目 · 多端同步",
        "已取消导入歌单 60 首上限及提示；导入的歌单、删除歌单、移除歌曲现在和收藏共用同一套云同步逻辑，换设备登录会自动合并。",
    ),
    GuideStep(
        "通知栏按钮精简",
        "状态栏媒体插件只保留上一曲、播放暂停、下一曲、收藏四个按钮；图标尺寸与中心已统一，四个按钮排齐。",
    ),
    GuideStep(
        "新增 · 搜索结果里找同好",
        "搜索「用户」标签会显示 MIYO 在线好友列表：可以设置隐私状态为在线 / 在听（显示当前歌曲名）/ 离线；支持主页、私信、加好友。点击用户展开个人主页，可看头像、封面、简介和动态。",
    ),
    GuideStep(
        "全软件沉浸状态栏",
        "聆听、搜索、我的、设置、歌单详情、回收站和播放页都采用透明状态栏：背景铺到顶，列表滚动时内容会滑到状态栏后面。",
    ),
    GuideStep(
        "播放页唱片手势",
        "播放页在唱片上向左滑切下一曲，向右滑切上一曲；搜索页、播放页和歌词页不再显示悬浮定位键，定位按钮长按改为 1.5 秒。",
    ),
    GuideStep(
        "歌曲优先解灰",
        "官方直链不可用的 VIP / 灰度歌曲会优先走解灰源拿完整原曲，再考虑跨源回退，减少灰歌变翻唱或无法播放。",
    ),
)

@Composable
fun GuideOverlay(onFinish: () -> Unit) {
    val c = yumiColors
    var index by remember { mutableIntStateOf(0) }
    val step = guideSteps[index.coerceIn(0, guideSteps.size - 1)]
    val last = index >= guideSteps.size - 1
    Dialog(
        onDismissRequest = onFinish,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .yumiPanel(28.dp, solid = c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(28.dp))
                    .padding(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "新功能引导",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accent,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${index + 1} / ${guideSteps.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textDim,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    step.title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.text,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    step.body,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = c.textDim,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    guideSteps.indices.forEach { i ->
                        Box(
                            Modifier
                                .height(5.dp)
                                .width(if (i == index) 20.dp else 6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (i == index) c.accent else c.hairline),
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                            .liquidClickable(onClick = onFinish, pressedScale = 0.95f, glow = 0.05f, radius = 14.dp)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        Text("跳过", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.accent)
                            .liquidClickable(
                                onClick = { if (last) onFinish() else index++ },
                                pressedScale = 0.95f,
                                glow = 0.12f,
                                radius = 14.dp,
                            )
                            .padding(horizontal = 22.dp, vertical = 11.dp),
                    ) {
                        Text(
                            if (last) "开始使用" else "下一步",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.accentInk,
                        )
                    }
                }
            }
        }
    }
}