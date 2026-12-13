package yumi.music.store;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** 皮肤主题：背景渐变 + 面板色 + 浅色标记；自定义背景与强调色 */
public class SkinStore {

    public static class Skin {
        public String name;
        public int bgStart;
        public int bgEnd;
        public int panel;
        public boolean light; // true=浅色皮肤（深色文字）

        public Skin(String n, int s, int e, int p, boolean light) {
            name = n;
            bgStart = s;
            bgEnd = e;
            panel = p;
            this.light = light;
        }
    }

    public static final Skin[] SKINS = {
            new Skin("经典深灰", 0xFF262728, 0xFF1A1B1C, 0xFF212223, false),
            new Skin("暗夜黑", 0xFF18191A, 0xFF0D0E0F, 0xFF131415, false),
            new Skin("深海蓝", 0xFF1C2733, 0xFF10151C, 0xFF182028, false),
            new Skin("墨绿黑", 0xFF1E2620, 0xFF111611, 0xFF1A211C, false),
            new Skin("皓月白", 0xFFF3F4F6, 0xFFE2E4E8, 0xFFFBFBFC, true)
    };

    private static final String PREFS = "yumi_skin";
    private static final String KEY = "skin_id";
    private static final String KEY_ACCENT = "accent";
    private static final String KEY_BG_CUSTOM = "bg_custom";
    private static final String KEY_BG_ID = "bg_id";
    private static final String KEY_GLASS_BG = "glass_bg";     // 0=关闭 1=毛玻璃模式
    private static final String KEY_GLASS_ID = "glass_id";     // 云端毛玻璃预设 ID
    private static final String KEY_BG_MASK = "bg_mask";
    private static final String KEY_BG_ALPHA = "bg_alpha";     // 背景图遮罩不透明度 %
    private static final String KEY_TEXT_TONE = "text_tone";   // 文字深浅 0=最深 100=最亮
    private static final String KEY_TEXT_ALPHA = "text_alpha"; // 文字透明度 %（默认100）
    private static final String KEY_FIXED_BG = "fixed_bg";       // 固定背景 0跟随 1深空黑 2青绿 3墨蓝 4暮紫
    private static final String KEY_COVER_STYLE = "cover_style"; // 封面样式 0旋转唱片 1正方形 2圆角正方 3静态圆唱片
    private static final String KEY_COVER_CONFIG = "cover_config"; // v425：云端唱片主题参数 JSON
    private static final String KEY_COVER_SPIN_MIGRATED = "cover_spin_v390";
    private static final String KEY_PLAY_STYLE = "play_style";   // 大播放页风格 0三栏 / 1全屏 / 2封面按钮 / 3巨幕 / 4沉浸 / 5极简 / 6磁带本体 / 7胶片
    private static final String KEY_PLAY_CONFIG = "play_config"; // 胶片播放页：{"film":"static|dynamic"}
    private static final String KEY_QUALITY = "quality";       // 默认音质 0超清 1高品 2中品 3低品
    private static final String KEY_EFFECT = "effect";         // 音效：0..15 bwaudiofx 预设
    private static final String KEY_SRC_PREF = "src_pref";     // 音源 0自动 1仅主站 2仅备用
    private static final String KEY_CTRL = "ctrl_on";          // 方向盘控制
    private static final String KEY_LAYOUT = "layout_mode";    // 0下方播放栏 1左侧播放页
    private static final String KEY_SAVE_ON_PLAY = "save_on_play";
    private static final String KEY_BOOT_START = "boot_start";    // 开机自启
    private static final String KEY_AUTO_PLAY = "auto_play";      // 启动后自动播放
    private static final String KEY_FLOAT_WIN = "float_window";   // 回桌面悬浮窗
    private static final String KEY_PIP_WIN = "pip_window";       // 回桌面画中画小窗（独立开关）
    private static final String KEY_FLOAT_WIDTH = "float_width";   // 旧版悬浮窗宽度（保留兼容）
    private static final String KEY_FLOAT_ALPHA = "float_alpha";   // 悬浮窗不透明度 10–100%
    private static final String KEY_FLOAT_SCALE = "float_scale";   // 悬浮窗尺寸 50–100%
    private static final String KEY_STATUS_BAR = "status_bar_plugin"; // 手机状态栏插件
    private static final String KEY_NOTIF_STYLE = "notif_style";       // 通知栏样式 0玻璃 1黑胶 2极简 3系统原生
    private static final String KEY_PRECACHE = "precache";
    private static final String KEY_AUTO_CACHE_ON = "auto_cache_on";
    private static final String KEY_AUTO_CACHE_MIN = "auto_cache_min";
    private static final String KEY_AUTO_CACHE_COUNT = "auto_cache_count";
    private static final String KEY_CACHE_KEEP_MIN = "cache_keep_min";
    private static final String KEY_TAB_CACHE = "tab_cache";
    private static final String KEY_RECOMMEND_REFRESH_MIN = "recommend_refresh_min"; // 0=关闭

    public static final int DEFAULT_ACCENT = 0xFF2FC6C6;
    public static final String CUSTOM_BG_FILE = "custom_bg.jpg";

    private final SharedPreferences sp;
    private final Context ctx;

    public SkinStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        sp = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        migrateCoverSpinV390();
    }

    /**
     * v390 一次性迁移：旧版把“静态/动态”当成全局开关，用户为了把静态圆盘停住
     * 关掉之后，再换到「旋转唱片/CD」也不会重新开，表现就是所有该转的主题都不转。
     * 升级后按当前封面样式重置一次默认值：旋转类开、静态类关。之后用户手动切换仍会持久保存。
     */
    private void migrateCoverSpinV390() {
        if (sp.getBoolean(KEY_COVER_SPIN_MIGRATED, false)) return;
        int style = getCoverStyle();
        boolean def = style == 0 || style == 4 || style == 5 || style == 6 || style == 7;
        sp.edit().putBoolean("cover_spin", def)
                .putBoolean(KEY_COVER_SPIN_MIGRATED, true).apply();
    }

    public int getSkinId() {
        int id = sp.getInt(KEY, 0);
        if (id < 0 || id >= SKINS.length) id = 0;
        return id;
    }

    public void setSkinId(int id) {
        if (id < 0 || id >= SKINS.length) id = 0;
        sp.edit().putInt(KEY, id).apply();
    }

    public Skin getSkin() {
        return SKINS[getSkinId()];
    }

    /** 固定背景：0跟随界面模式 1深空黑 2青绿渐变 3墨蓝渐变 4暮紫渐变 */
    public int getFixedBg() {
        int v = sp.getInt(KEY_FIXED_BG, 0);
        if (v < 0 || v > 7) v = 0;
        return v;
    }

    public void setFixedBg(int n) {
        if (n < 0 || n > 4) n = 0;
        sp.edit().putInt(KEY_FIXED_BG, n).apply();
    }

    /** 大播放页风格：0 三栏，1 全屏封面 + 队列，2 封面按钮，3 巨幕双栏，4 沉浸歌词，
     *  5 极简双栏，6 磁带本体，7 胶片，8 MAC 音乐，9 iPhone，10 唱机暖光，11 深夜电台，12 霓虹幕布 */
    public int getPlayStyle() {
        int v = sp.getInt(KEY_PLAY_STYLE, 0);
        if (v < 0 || v > 12) v = 0;
        return v;
    }

    public void setPlayStyle(int n) {
        if (n < 0 || n > 12) n = 0;
        sp.edit().putInt(KEY_PLAY_STYLE, n).remove(KEY_PLAY_CONFIG).apply();
    }

    public void setPlayStyle(int n, String config) {
        if (n < 0 || n > 12) n = 0;
        android.content.SharedPreferences.Editor e = sp.edit().putInt(KEY_PLAY_STYLE, n);
        if (config == null || config.trim().length() == 0) e.remove(KEY_PLAY_CONFIG);
        else e.putString(KEY_PLAY_CONFIG, config);
        e.apply();
    }

    /** 胶片播放页的静态/动态配置；为空按静态。 */
    public String getPlayConfig() {
        return sp.getString(KEY_PLAY_CONFIG, "");
    }

    /** 封面样式 0转盘旋转 1方形 2圆角卡片 3静态圆盘 4 CD 5银环 6金环
     *  7圆形 8方框 9MAC 10iPhone 11蓝光 12磨砂玻璃 13双环 14宝丽来 */
    public int getCoverStyle() {
        int v = sp.getInt(KEY_COVER_STYLE, 0);
        if (v < 0 || v > 14) v = 0;
        return v;
    }

    public void setCoverStyle(int n) {
        if (n < 0 || n > 14) n = 0;
        sp.edit().putInt(KEY_COVER_STYLE, n).remove(KEY_COVER_CONFIG).apply();
    }

    /** v425：云端唱片主题：base index + theme.json 参数。 */
    public void setCoverStyle(int n, String config) {
        if (n < 0 || n > 14) n = 0;
        android.content.SharedPreferences.Editor e = sp.edit().putInt(KEY_COVER_STYLE, n);
        if (config == null || config.trim().length() == 0) e.remove(KEY_COVER_CONFIG);
        else e.putString(KEY_COVER_CONFIG, config);
        e.apply();
    }

    /** v425：当前云端唱片主题配置；空表示走内置 index 分支。 */
    public String getCoverConfig() {
        return sp.getString(KEY_COVER_CONFIG, "");
    }

    /** v354：同一唱片样式内直接切换静态/动态（不再拆两张卡） */
    public boolean getCoverSpin() {
        return sp.getBoolean("cover_spin", true);
    }

    public void setCoverSpin(boolean on) {
        sp.edit().putBoolean("cover_spin", on).apply();
    }

    /** 用户自定义强调色（默认酷我橙） */
    public int getAccent() {
        return sp.getInt(KEY_ACCENT, DEFAULT_ACCENT);
    }

    public void setAccent(int color) {
        sp.edit().putInt(KEY_ACCENT, color).apply();
    }

    /** 自定义背景：启用开关 + 图片文件 */
    public boolean isCustomBg() {
        return sp.getBoolean(KEY_BG_CUSTOM, false) && getCustomBgFile().exists();
    }

    public void setCustomBg(boolean on) {
        android.content.SharedPreferences.Editor e = sp.edit().putBoolean(KEY_BG_CUSTOM, on);
        if (!on) e.remove(KEY_BG_ID);
        e.apply();
    }

    /** 商店背景包 ID；和自定义背景文件一起判断当前背景。 */
    public String getCustomBgId() {
        return sp.getString(KEY_BG_ID, "");
    }

    public void setCustomBgId(String id) {
        if (id == null || id.length() == 0) sp.edit().remove(KEY_BG_ID).apply();
        else sp.edit().putString(KEY_BG_ID, id).apply();
    }

    public void clearCustomBgId() {
        sp.edit().remove(KEY_BG_ID).apply();
    }

    public File getCustomBgFile() {
        return new File(ctx.getFilesDir(), CUSTOM_BG_FILE);
    }

    /** 毛玻璃模式：0=关闭，1=开启（预设图已移到主题中心云端）。 */
    public int getGlassBg() {
        return sp.getInt(KEY_GLASS_BG, 0) > 0 ? 1 : 0;
    }

    public void setGlassBg(int n) {
        sp.edit().putInt(KEY_GLASS_BG, n > 0 ? 1 : 0).apply();
    }

    public String getGlassBgId() {
        return sp.getString(KEY_GLASS_ID, "");
    }

    public void setGlassBgId(String id) {
        if (id == null || id.length() == 0) sp.edit().remove(KEY_GLASS_ID).apply();
        else sp.edit().putString(KEY_GLASS_ID, id).apply();
    }

    public void clearGlassBgId() {
        sp.edit().remove(KEY_GLASS_ID).apply();
    }

    /** 已下载的云端毛玻璃底图；不存在时用当前背景自动模糊。 */
    public File getGlassBgFile() {
        return new File(ctx.getFilesDir(), "glass_bg.jpg");
    }

    /** 自定义背景上的对比度遮罩色（用户可选） */
    public int getBgMask() {
        return sp.getInt(KEY_BG_MASK, 0x66000000);
    }

    public void setBgMask(int color) {
        sp.edit().putInt(KEY_BG_MASK, color).apply();
    }

    /** 背景遮罩不透明度（30-100，%），配合遮罩色使用 */
    public int getBgAlpha() {
        int v = sp.getInt(KEY_BG_ALPHA, 100);
        if (v < 30) v = 30;
        if (v > 100) v = 100;
        return v;
    }

    public void setBgAlpha(int v) {
        if (v < 30) v = 30;
        if (v > 100) v = 100;
        sp.edit().putInt(KEY_BG_ALPHA, v).apply();
    }

    /** 文字深浅（0=最深 100=最亮），叠加在自动黑白判断上 */
    public int getTextTone() {
        int v = sp.getInt(KEY_TEXT_TONE, 50);
        if (v < 0) v = 0;
        if (v > 100) v = 100;
        return v;
    }

    public void setTextTone(int v) {
        if (v < 0) v = 0;
        if (v > 100) v = 100;
        sp.edit().putInt(KEY_TEXT_TONE, v).apply();
    }

    /** 文字透明度（30-150，%） */
    public int getTextAlpha() {
        int v = sp.getInt(KEY_TEXT_ALPHA, 100);
        if (v < 30) v = 30;
        if (v > 150) v = 150;
        return v;
    }

    public void setTextAlpha(int v) {
        if (v < 30) v = 30;
        if (v > 150) v = 150;
        sp.edit().putInt(KEY_TEXT_ALPHA, v).apply();
    }

    /** 默认音质 0超清 1高品 2中品 3低品 */
    public int getQuality() {
        int v = sp.getInt(KEY_QUALITY, 0);
        if (v < 0 || v > 3) v = 0;
        return v;
    }

    public void setQuality(int v) {
        if (v < 0 || v > 3) v = 0;
        sp.edit().putInt(KEY_QUALITY, v).apply();
    }

    /** 音效模式：0..15，对应 bwaudiofx 的 16 组内置预设 */
    public int getEffect() {
        int v = sp.getInt(KEY_EFFECT, 0);
        if (v < 0 || v >= yumi.music.EffectPresets.COUNT) v = 0;
        return v;
    }

    public void setEffect(int v) {
        if (v < 0 || v >= yumi.music.EffectPresets.COUNT) v = 0;
        sp.edit().putInt(KEY_EFFECT, v).apply();
    }

    /** 自填接口地址（与 Web / Windows 同一套 /api 协议），空表示不启用 */
    public String getCustomBase() {
        return sp.getString("custom_base", "");
    }

    public void setCustomBase(String u) {
        if (u == null) u = "";
        u = u.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.length() > 0 && !u.startsWith("http")) u = "http://" + u;
        sp.edit().putString("custom_base", u).apply();
    }

    /** 音源偏好 0自动 1网易 2酷狗 3酷我 4QQ 5汽水 6自填接口 */
    public int getSrcPref() {
        // 旧版线路偏好语义已变，升级后一次性回到自动
        if (!sp.getBoolean("src_migrated_v500", false)) {
            sp.edit().putBoolean("src_migrated_v500", true).putInt(KEY_SRC_PREF, 0).apply();
        }
        int v = sp.getInt(KEY_SRC_PREF, 0);
        if (v < 0 || v > 6) v = 0;
        return v;
    }

    public void setSrcPref(int v) {
        if (v < 0 || v > 6) v = 0;
        sp.edit().putInt(KEY_SRC_PREF, v).apply();
    }

    public boolean isCtrlOn() {
        // v254：方控默认开启。老版本若存过「关」，升级后一次性置回「开」，之后尊重用户选择
        if (!sp.getBoolean("ctrl_migrated_v254", false)) {
            sp.edit().putBoolean("ctrl_migrated_v254", true).putBoolean(KEY_CTRL, true).apply();
        }
        return sp.getBoolean(KEY_CTRL, true);
    }

    public void setCtrlOn(boolean on) {
        sp.edit().putBoolean(KEY_CTRL, on).apply();
    }

    /** 播放器布局 0下方播放栏 1左侧播放页 */
    public int getLayoutMode() {
        return sp.getInt(KEY_LAYOUT, 0);
    }

    public void setLayoutMode(int v) {
        sp.edit().putInt(KEY_LAYOUT, v).apply();
    }

    public boolean isSaveOnPlay() {
        return sp.getBoolean(KEY_SAVE_ON_PLAY, false);
    }

    public void setSaveOnPlay(boolean on) {
        sp.edit().putBoolean(KEY_SAVE_ON_PLAY, on).apply();
    }

    /** 开机自启 */
    public boolean isBootStart() {
        return sp.getBoolean(KEY_BOOT_START, false);
    }

    public void setBootStart(boolean on) {
        sp.edit().putBoolean(KEY_BOOT_START, on).apply();
    }

    /** 启动后自动播放 */
    public boolean isAutoPlay() {
        return sp.getBoolean(KEY_AUTO_PLAY, false);
    }

    public void setAutoPlay(boolean on) {
        sp.edit().putBoolean(KEY_AUTO_PLAY, on).apply();
    }

    /** 回桌面时是否显示悬浮窗（默认开启，用户可关掉） */
    public boolean isFloatWindow() {
        return sp.getBoolean(KEY_FLOAT_WIN, true);
    }

    public void setFloatWindow(boolean on) {
        sp.edit().putBoolean(KEY_FLOAT_WIN, on).apply();
    }

    /** 桌面悬浮窗（迷你播放条，独立开关，默认开启） */
    public boolean isFloatingWindow() {
        return sp.getBoolean("floating_window_mode", false);
    }

    public void setFloatingWindow(boolean on) {
        sp.edit().putBoolean("floating_window_mode", on).apply();
    }

    /** 回桌面是否进入系统画中画（独立开关，默认关闭） */
    public boolean isPipWindow() {
        return sp.getBoolean(KEY_PIP_WIN, false);
    }

    public void setPipWindow(boolean on) {
        sp.edit().putBoolean(KEY_PIP_WIN, on).apply();
    }

    /** 悬浮窗宽度（dp），限制在 220–420，避免缩到点不到或超出屏幕 */
    public int getFloatWidth() {
        int v = sp.getInt(KEY_FLOAT_WIDTH, 300);
        if (v < 220) v = 220;
        if (v > 420) v = 420;
        return v;
    }

    public void setFloatWidth(int dp) {
        if (dp < 220) dp = 220;
        if (dp > 420) dp = 420;
        sp.edit().putInt(KEY_FLOAT_WIDTH, dp).apply();
    }

    /** 悬浮窗不透明度，10–100，100 为完全不透明 */
    public int getFloatAlpha() {
        int v = sp.getInt(KEY_FLOAT_ALPHA, 100);
        if (v < 10) v = 10;
        if (v > 100) v = 100;
        return v;
    }

    public void setFloatAlpha(int percent) {
        if (percent < 10) percent = 10;
        if (percent > 100) percent = 100;
        sp.edit().putInt(KEY_FLOAT_ALPHA, percent).apply();
    }

    /** 悬浮窗尺寸，50–100%，相对 300dp 设计稿整体缩放 */
    public int getFloatScale() {
        int v = sp.getInt(KEY_FLOAT_SCALE, 100);
        if (v < 50) v = 50;
        if (v > 100) v = 100;
        return v;
    }

    public void setFloatScale(int percent) {
        if (percent < 50) percent = 50;
        if (percent > 100) percent = 100;
        sp.edit().putInt(KEY_FLOAT_SCALE, percent).apply();
    }

    /** 手机状态栏插件：通知栏显示封面/歌名/歌词/上一曲/播放/下一曲，默认开 */
    public boolean isStatusBarPlugin() {
        return sp.getBoolean(KEY_STATUS_BAR, true);
    }

    /** 通知栏样式：0 通透玻璃，1 黑胶夜场，2 极简胶囊，3 系统原生 */
    public int getNotifStyle() {
        int v = sp.getInt(KEY_NOTIF_STYLE, 0);
        if (v < 0 || v > 3) v = 0;
        return v;
    }

    public void setNotifStyle(int n) {
        if (n < 0 || n > 3) n = 0;
        sp.edit().putInt(KEY_NOTIF_STYLE, n).apply();
    }

    public void setStatusBarPlugin(boolean on) {
        sp.edit().putBoolean(KEY_STATUS_BAR, on).apply();
    }

    public boolean isPrecache() {
        return sp.getBoolean(KEY_PRECACHE, true);
    }

    public void setPrecache(boolean on) {
        sp.edit().putBoolean(KEY_PRECACHE, on).apply();
    }

    /** v403：自动缓存开关。开启后由播放服务按间隔缓存当前歌单后面的若干首。 */
    public boolean isAutoCacheOn() {
        return sp.getBoolean(KEY_AUTO_CACHE_ON, false);
    }

    public void setAutoCacheOn(boolean on) {
        sp.edit().putBoolean(KEY_AUTO_CACHE_ON, on).apply();
    }

    /** 自动缓存间隔（分钟），默认 30，范围 5–720。 */
    public int getAutoCacheMin() {
        return Math.max(5, Math.min(720, sp.getInt(KEY_AUTO_CACHE_MIN, 30)));
    }

    public void setAutoCacheMin(int min) {
        sp.edit().putInt(KEY_AUTO_CACHE_MIN, Math.max(5, Math.min(720, min))).apply();
    }

    /** 每次自动缓存几首，默认 5，范围 1–20。 */
    public int getAutoCacheCount() {
        return Math.max(1, Math.min(20, sp.getInt(KEY_AUTO_CACHE_COUNT, 5)));
    }

    public void setAutoCacheCount(int count) {
        sp.edit().putInt(KEY_AUTO_CACHE_COUNT, Math.max(1, Math.min(20, count))).apply();
    }

    /** 音乐完整缓存保留时间（分钟）；0=关闭自动清理，默认 30 天。 */
    public int getCacheKeepMin() {
        int v = sp.getInt(KEY_CACHE_KEEP_MIN, 43200);
        if (v <= 0) return 0;
        return Math.min(43200, v);
    }

    public void setCacheKeepMin(int min) {
        sp.edit().putInt(KEY_CACHE_KEEP_MIN, Math.max(0, Math.min(43200, min))).apply();
    }

    public boolean isTabCache() {
        return sp.getBoolean(KEY_TAB_CACHE, true);
    }

    public void setTabCache(boolean on) {
        sp.edit().putBoolean(KEY_TAB_CACHE, on).apply();
    }

    /** 非手机版推荐刷新间隔（分钟）；0=关闭，默认 5 分钟。 */
    public int getRecommendRefreshMin() {
        int v = sp.getInt(KEY_RECOMMEND_REFRESH_MIN, 5);
        if (v != 0 && (v < 1 || v > 60)) v = 5;
        return v;
    }

    public void setRecommendRefreshMin(int minutes) {
        if (minutes != 0 && (minutes < 1 || minutes > 60)) minutes = 5;
        sp.edit().putInt(KEY_RECOMMEND_REFRESH_MIN, minutes).apply();
    }
}
