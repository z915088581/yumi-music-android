package yumi.music.app.input

import android.content.Context
import android.view.KeyEvent
import yumi.music.MusicService

/** 方向盘按键可绑定的动作。 */
enum class SwcAction(val label: String, val hint: String) {
    PLAY_PAUSE("播放 / 暂停", "按一下切换播放状态"),
    PLAY("播放", "继续播放，不切换到暂停"),
    PAUSE("暂停", "暂停播放或正在缓冲的歌曲"),
    STOP("停止", "停止加载和播放，保留进度"),
    NEXT("下一首", "切到队列下一首"),
    PREVIOUS("上一首", "切到队列上一首"),
    VOLUME_UP("音量 +", "调高媒体音量"),
    VOLUME_DOWN("音量 -", "调低媒体音量"),
    FAVORITE("收藏当前", "收藏正在播放的歌曲"),
    OPEN_PLAYER("打开播放页", "直接进入全屏播放页"),
    CYCLE_MODE("切换播放模式", "列表 / 单曲 / 随机"),
    SEEK_FORWARD("快进 15 秒", "从当前位置向前跳 15 秒"),
    SEEK_BACKWARD("快退 15 秒", "从当前位置向后跳 15 秒"),
}

data class SwcProtocol(
    val id: String,
    val label: String,
    val desc: String,
)

object SwcProtocols {
    const val SYSTEM = "system"
    const val APP_MEDIA = "app_media"
    const val AFTERMARKET = "aftermarket"
    const val CUSTOM = "custom"

    val all = listOf(
        SwcProtocol(
            SYSTEM,
            "标准媒体键",
            "交给系统 MediaSession，绝大多数原车方控选这个。",
        ),
        SwcProtocol(
            APP_MEDIA,
            "应用接管媒体键",
            "应用内直接处理播放/暂停、上下曲，适合 MediaSession 不生效的车机。",
        ),
        SwcProtocol(
            AFTERMARKET,
            "车机 F1–F8",
            "老车机、加装方控常见的 F1–F8 键值。",
        ),
        SwcProtocol(
            CUSTOM,
            "自定义学习",
            "用「记录按键」逐个绑定，支持任意厂商私有键值。",
        ),
    )

    fun byId(id: String): SwcProtocol = all.firstOrNull { it.id == id } ?: all.first()
}

private val mediaKeyMap = mapOf(
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to SwcAction.PLAY_PAUSE,
    KeyEvent.KEYCODE_MEDIA_PLAY to SwcAction.PLAY,
    KeyEvent.KEYCODE_MEDIA_PAUSE to SwcAction.PAUSE,
    KeyEvent.KEYCODE_MEDIA_NEXT to SwcAction.NEXT,
    KeyEvent.KEYCODE_MEDIA_PREVIOUS to SwcAction.PREVIOUS,
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to SwcAction.SEEK_FORWARD,
    KeyEvent.KEYCODE_MEDIA_REWIND to SwcAction.SEEK_BACKWARD,
    KeyEvent.KEYCODE_MEDIA_STOP to SwcAction.STOP,
)

private val aftermarketKeyMap = mapOf(
    KeyEvent.KEYCODE_F1 to SwcAction.PREVIOUS,
    KeyEvent.KEYCODE_F2 to SwcAction.PLAY_PAUSE,
    KeyEvent.KEYCODE_F3 to SwcAction.NEXT,
    KeyEvent.KEYCODE_F4 to SwcAction.VOLUME_UP,
    KeyEvent.KEYCODE_F5 to SwcAction.VOLUME_DOWN,
    KeyEvent.KEYCODE_F6 to SwcAction.FAVORITE,
    KeyEvent.KEYCODE_F7 to SwcAction.CYCLE_MODE,
    KeyEvent.KEYCODE_F8 to SwcAction.OPEN_PLAYER,
    KeyEvent.KEYCODE_F9 to SwcAction.SEEK_BACKWARD,
    KeyEvent.KEYCODE_F10 to SwcAction.SEEK_FORWARD,
)

/** 方控协议与按键映射的本地存储。 */
class SteeringStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("yumi_swc", Context.MODE_PRIVATE)

    var protocolId: String
        get() = prefs.getString("protocol", SwcProtocols.SYSTEM) ?: SwcProtocols.SYSTEM
        set(value) {
            prefs.edit().putString("protocol", value).apply()
        }

    fun protocol(): SwcProtocol = SwcProtocols.byId(protocolId)

    fun mappings(): Map<Int, SwcAction> {
        val raw = prefs.getStringSet("map", emptySet()).orEmpty()
        return raw.mapNotNull { entry ->
            val code = entry.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
            val action = runCatching {
                SwcAction.valueOf(entry.substringAfter(':'))
            }.getOrNull() ?: return@mapNotNull null
            code to action
        }.toMap()
    }

    fun record(keyCode: Int, action: SwcAction) {
        val next = mappings().toMutableMap()
        // 同一个动作只保留一个按键，避免两个键同时触发
        next.entries.removeAll { it.value == action && it.key != keyCode }
        next[keyCode] = action
        prefs.edit().putStringSet("map", next.map { "${it.key}:${it.value.name}" }.toSet()).apply()
    }

    fun remove(keyCode: Int) {
        val next = mappings().toMutableMap()
        next.remove(keyCode)
        prefs.edit().putStringSet("map", next.map { "${it.key}:${it.value.name}" }.toSet()).apply()
    }

    fun clear() {
        prefs.edit().remove("map").apply()
    }

    fun resolve(keyCode: Int): SwcAction? {
        val custom = mappings()
        return when (protocolId) {
            SwcProtocols.SYSTEM -> null
            SwcProtocols.APP_MEDIA -> custom[keyCode] ?: mediaKeyMap[keyCode]
            SwcProtocols.AFTERMARKET -> custom[keyCode] ?: aftermarketKeyMap[keyCode]
            SwcProtocols.CUSTOM -> custom[keyCode]
            else -> null
        }
    }

    fun presetFor(keyCode: Int): SwcAction? = when (protocolId) {
        SwcProtocols.APP_MEDIA -> mediaKeyMap[keyCode]
        SwcProtocols.AFTERMARKET -> aftermarketKeyMap[keyCode]
        else -> null
    }
}

/**
 * 全局按键总线：Activity 在 dispatchKeyEvent 里先交给它。
 * 录音模式会吞掉所有可记录的按键；平时只拦截当前协议映射过的键。
 */
object SwcRuntime {

    private var storeRef: SteeringStore? = null

    /** 记录按键时的回调；null 表示不在记录。 */
    var capture: ((keyCode: Int, label: String) -> Unit)? = null

    /** 映射命中后的动作执行器，由 Activity 注入。 */
    var dispatch: ((SwcAction) -> Unit)? = null

    fun init(context: Context) {
        if (storeRef == null) {
            storeRef = SteeringStore(context.applicationContext)
        }
    }

    fun store(context: Context): SteeringStore {
        init(context)
        return storeRef!!
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        val cap = capture
        if (cap != null) {
            // 返回键留给界面，别把“退出”录成方控键
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                cap(event.keyCode, keyLabel(event.keyCode))
            }
            return true
        }
        val action = storeRef?.resolve(event.keyCode) ?: return false
        val run = dispatch ?: return false
        // 音量允许长按连调；其他动作一次按下只执行一次，同时吞掉对应的抬起事件。
        if (event.action != KeyEvent.ACTION_DOWN) return true
        if (action != SwcAction.VOLUME_UP && action != SwcAction.VOLUME_DOWN &&
            !MusicService.claimMediaKey(event)) return true
        run(action)
        return true
    }

    fun keyLabel(keyCode: Int): String {
        val raw = KeyEvent.keyCodeToString(keyCode)
        val cleaned = raw.removePrefix("KEYCODE_").replace('_', ' ')
        return if (cleaned == "UNKNOWN") "未知键" else cleaned
    }
}
