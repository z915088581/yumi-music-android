package yumi.music;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.HashMap;

/**
 * 矢量图标工厂。
 *
 * 全部图标以 24×24 网格的 SVG path 数据定义（M/L/H/V/C/Q/A/Z 全支持），
 * 运行时解析成 android Path 再按目标像素尺寸栅格化。
 * 安卓 4.2(API17) 没有 VectorDrawable，这是等价的“真矢量”做法：
 * 同一份路径数据在 22px 或 132px 上都由硬件抗锯齿绘制，边缘始终锐利。
 *
 * 全组共用统一规格：24 网格、可视区 3~21、线宽 1.8、圆头圆角连接，
 * 不同图标并排时视觉大小与笔画重量完全一致。
 */
public final class IconFactory {

    public static final int PLAY = 0;
    public static final int PAUSE = 1;
    public static final int PREV = 2;
    public static final int NEXT = 3;
    public static final int MENU = 4;
    public static final int REPEAT = 5;
    public static final int SHUFFLE = 6;
    public static final int COLLAPSE = 7;
    public static final int HOME = 8;
    public static final int CLOSE = 9;
    public static final int DISCOVER = 10;   // 推荐：指南针
    public static final int PLAYLIST = 11;   // 歌单：三线 + 播放
    public static final int RADIO = 12;      // 电台：信号塔
    public static final int ARTIST = 13;     // 歌手：人形
    public static final int MINE = 14;       // 我的：人形卡片
    public static final int SETTINGS = 15;   // 设置：滑杆
    public static final int LIST = 16;       // 播放列表：带点三线
    public static final int CLOCK = 17;      // 定时
    public static final int WARN = 18;       // 警告 / 日志
    public static final int ORDER = 19;      // 顺序播放
    public static final int REPEAT_ONE = 20; // 单曲循环
    public static final int NOTE = 21;       // 音符
    // 以下三个由专用方法绘制（不走 PATHS 表，需 filled 参数）
    public static final int SEARCH = 22;         // 放大镜
    public static final int HEART = 23;          // 实心心形
    public static final int HEART_OUTLINE = 24;  // 空心心形
    public static final int GEAR = 25;           // 齿轮（实心，中心镂空：even-odd 填充）
    public static final int PLUS = 26;           // 加号（添加到歌单）
    public static final int MV = 27;             // MV：屏幕 + 播放三角
    public static final int SHARE = 28;          // 分享：三个节点 + 连线
    public static final int BACK = 29;           // 返回：左箭头（v387 大播放页返回钮）
    public static final int IMPORT = 30;         // 导入歌单：下载箭头 + 托盘（v388）
    public static final int LOCATE = 31;         // 定位当前播放：瞄准环 + 中心点（v391）
    public static final int CHEVRON = 32;        // 右侧小箭头（歌手名胶囊 v391）
    public static final int STAR = 33;           // 五角星（歌单收藏 v391）

    /** 线宽（24 网格单位） */
    private static final float STROKE = 1.8f;

    // ---------------- 图标路径（24 网格） ----------------

    private static final String[] P_PLAY = {"M7.2 5 L19.2 12 L7.2 19 Z"};
    private static final String[] P_PAUSE = {"M7.6 5 H10.2 V19 H7.6 Z", "M13.8 5 H16.4 V19 H13.8 Z"};
    private static final String[] P_PREV = {"M19 5.4 L9.8 12 L19 18.6 Z", "M5.4 5.4 H7.4 V18.6 H5.4 Z"};
    private static final String[] P_NEXT = {"M5 5.4 L14.2 12 L5 18.6 Z", "M16.6 5.4 H18.6 V18.6 H16.6 Z"};
    // v387：大播放页返回键专用。线宽足够，24 网格里从左边缘起笔，缩小到 18dp 仍清楚。
    private static final String[] P_BACK = {"M19.4 12 H5.2", "M10.8 6.5 L5.2 12 L10.8 17.5"};
    // v388：导入歌单。下载箭头落入托盘，24 网格内重心居中，16~22dp 都能看清。
    private static final String[] P_IMPORT = {
            "M12 3.7 V13.6",
            "M6.9 8.9 L12 14.0 L17.1 8.9",
            "M4.8 15.5 V19.4 H19.2 V15.5"
    };
    private static final String[] P_MENU = {"M4 7.5 H20", "M4 12 H20", "M4 16.5 H20"};
    private static final String[] P_LIST = {
            "M7 7.5 H20", "M7 12 H20", "M7 16.5 H20",
            "#M4 7.5 A1.3 1.3 0 1 0 4.02 7.5",
            "#M4 12 A1.3 1.3 0 1 0 4.02 12",
            "#M4 16.5 A1.3 1.3 0 1 0 4.02 16.5"
    };
    private static final String[] P_REPEAT = {
            "M16.5 3.2 L20.6 7.3 L16.5 11.4",
            "M3.4 11.6 V10.4 A3.6 3.6 0 0 1 7 6.8 H20.4",
            "M7.5 20.8 L3.4 16.7 L7.5 12.6",
            "M20.6 12.4 V13.6 A3.6 3.6 0 0 1 17 17.2 H3.6"
    };
    private static final String[] P_REPEAT_ONE = {
            "M16.5 3.2 L20.6 7.3 L16.5 11.4",
            "M3.4 11.6 V10.4 A3.6 3.6 0 0 1 7 6.8 H20.4",
            "M7.5 20.8 L3.4 16.7 L7.5 12.6",
            "M20.6 12.4 V13.6 A3.6 3.6 0 0 1 17 17.2 H3.6",
            "M10.2 11 L11.4 10.2 V13.4"
    };
    private static final String[] P_SHUFFLE = {
            "M3 18.2 H4.2 C5.6 18.2 6.9 17.5 7.7 16.3 L13.6 7.9 C14.3 6.8 15.6 6.2 16.9 6.2 H20.6",
            "M17.6 3.2 L20.8 6.4 L17.6 9.6",
            "M3 6.2 H4.3 C5.7 6.2 7 6.9 7.7 8.1",
            "M20.6 18.2 H15.2 C13.9 18.2 12.7 17.5 12 16.4 L11.4 15.6",
            "M17.6 15 L20.8 18.2 L17.6 21.4"
    };
    private static final String[] P_COLLAPSE = {"M6.6 9.4 L12 14.8 L17.4 9.4"};
    private static final String[] P_HOME = {
            "M3.2 10.6 L12 3.5 L20.8 10.6",
            "M5.7 9.9 V20.5 H18.3 V9.9",
            "M9.7 20.5 V14.3 H14.3 V20.5",
            "M15.1 11.9 H17.4 V14.2 H15.1 Z"
    };
    private static final String[] P_CLOSE = {"M17.4 6.6 L6.6 17.4", "M6.6 6.6 L17.4 17.4"};
    /** v268 加号：添加到歌单 */
    private static final String[] P_MV = {
            "M4 5.5 H20 V18.5 H4 Z",
            "#M10 9 L16 12 L10 15 Z"
    };
    private static final String[] P_PLUS = {
            "M10.6 4.6 H13.4 V10.6 H19.4 V13.4 H13.4 V19.4 H10.6 V13.4 H4.6 V10.6 H10.6 Z"
    };
    private static final String[] P_SHARE = {
            "#M5.7 12 A1.7 1.7 0 1 0 5.72 12",
            "#M18 6 A1.7 1.7 0 1 0 18.02 6",
            "#M18 18 A1.7 1.7 0 1 0 18.02 18",
            "M7.2 11.2 L16.6 6.9", "M7.2 12.8 L16.6 17.1"
    };
    private static final String[] P_DISCOVER = {
            "M12 3.4 A8.6 8.6 0 1 0 12 20.6 A8.6 8.6 0 1 0 12 3.4",
            "M16 8 L13.6 13.6 L8 16 L10.4 10.4 Z"
    };
    private static final String[] P_PLAYLIST = {
            "M4 6.5 H16.5", "M4 11.5 H16.5", "M4 16.5 H10",
            "M15.6 14.8 L20.4 17.6 L15.6 20.4 Z"
    };
    private static final String[] P_RADIO = {
            "M12 5 V19.6", "M5.4 19.6 H18.6",
            "#M12 4 A1.3 1.3 0 1 0 12.02 4",
            "M7.8 7.8 A5.6 5.6 0 0 0 7.8 15.4",
            "M16.2 7.8 A5.6 5.6 0 0 1 16.2 15.4"
    };
    private static final String[] P_ARTIST = {
            "M12 11.6 A3.9 3.9 0 1 1 12 3.8 A3.9 3.9 0 0 1 12 11.6",
            "M4.6 20.4 C4.6 16.3 7.9 13.4 12 13.4 C16.1 13.4 19.4 16.3 19.4 20.4"
    };
    private static final String[] P_MINE = {
            "M12 20.6 A8.6 8.6 0 1 1 12 3.4 A8.6 8.6 0 1 1 12 20.6",
            "M12 12.3 A2.9 2.9 0 1 1 12 6.5 A2.9 2.9 0 1 1 12 12.3",
            "M6.2 18.6 C6.9 15.4 9.2 13.6 12 13.6 C14.8 13.6 17.1 15.4 17.8 18.6"
    };
    private static final String[] P_SETTINGS = {
            "M4 7.6 H6.4", "M9.4 7.6 H20",
            "M4 16.4 H14.2", "M17.2 16.4 H20",
            "#M7.9 7.6 A2.2 2.2 0 1 0 7.92 7.6",
            "#M15.7 16.4 A2.2 2.2 0 1 0 15.72 16.4"
    };
    /** 齿轮：8 齿实心剪影 + 中心 3.3r 镂空（! 前缀 = even-odd 填充） */
    private static final String[] P_GEAR = {
            "!M9.68 4.4 L10.56 1.75 L13.44 1.75 L14.32 4.4 L15.73 4.98 L18.23 3.73 L20.27 5.77 "
                    + "L19.02 8.27 L19.6 9.68 L22.25 10.56 L22.25 13.44 L19.6 14.32 L19.02 15.73 "
                    + "L20.27 18.23 L18.23 20.27 L15.73 19.02 L14.32 19.6 L13.44 22.25 L10.56 22.25 "
                    + "L9.68 19.6 L8.27 19.02 L5.77 20.27 L3.73 18.23 L4.98 15.73 L4.4 14.32 "
                    + "L1.75 13.44 L1.75 10.56 L4.4 9.68 L4.98 8.27 L3.73 5.77 L5.77 3.73 L8.27 4.98 Z "
                    + "M15.3 12 A3.3 3.3 0 1 0 8.7 12 A3.3 3.3 0 1 0 15.3 12"
    };
    private static final String[] P_CLOCK = {
            "M12 3.4 A8.6 8.6 0 1 0 12 20.6 A8.6 8.6 0 1 0 12 3.4",
            "M12 7.4 V12.2 L15.5 14.5"
    };
    private static final String[] P_WARN = {
            "M12 3.8 L21.2 19.4 H2.8 Z", "M12 9.4 V14",
            "#M12 16.5 A1 1 0 1 0 12.02 16.5"
    };
    private static final String[] P_ORDER = {
            "M4 7 H16", "M4 12 H16", "M4 17 H9.5",
            "M18.5 9.6 V18.4", "M15.8 15.8 L18.5 18.5 L21.2 15.8"
    };
    private static final String[] P_NOTE = {
            "M9.4 18.6 V5.4 L19.6 3.8 V16.8",
            "M6.6 18.6 A2.8 2.8 0 1 0 11.2 18.6 A2.8 2.8 0 0 0 6.6 18.6",
            "M16.8 16.8 A2.8 2.8 0 1 0 21.4 16.8 A2.8 2.8 0 0 0 16.8 16.8"
    };
    private static final String[] P_SEARCH = {
            "M4.2 11.2 A7 7 0 1 0 18.2 11.2 A7 7 0 1 0 4.2 11.2",
            "M16 16 L20.4 20.4"
    };
    private static final String[] P_HEART = {
            "M12 20.4 C12 20.4 3.6 15.4 3.6 9.5 C3.6 6.5 6 4.4 8.7 4.4 "
                    + "C10.4 4.4 11.4 5.4 12 6.5 C12.6 5.4 13.6 4.4 15.3 4.4 "
                    + "C18 4.4 20.4 6.5 20.4 9.5 C20.4 15.4 12 20.4 12 20.4 Z"
    };
    /** 五角星：勺形顶点与内侧凹点均手工对齐，缩到 18px 仍不糊。 */
    private static final String[] P_STAR = {
            "M12 3.2 L14.7 9.0 L21 9.7 L16.2 14.1 L17.6 20.4 "
                    + "L12 17.0 L6.4 20.4 L7.8 14.1 L3 9.7 L9.3 9.0 Z"
    };
    /** 定位当前播放：双层瞄准环 + 实心中心点 + 四向刻度。 */
    private static final String[] P_LOCATE = {
            "M3.2 12 A8.8 8.8 0 1 0 20.8 12 A8.8 8.8 0 1 0 3.2 12",
            "M8.4 12 A3.6 3.6 0 1 0 15.6 12 A3.6 3.6 0 1 0 8.4 12",
            "#M10.9 12 A1.1 1.1 0 1 0 13.1 12 A1.1 1.1 0 1 0 10.9 12",
            "M12 1.2 V4.2", "M12 19.8 V22.8", "M1.2 12 H4.2", "M19.8 12 H22.8"
    };

    /** 按类型索引，顺序必须与上面的常量一致 */
    private static final String[][] PATHS = {
            P_PLAY, P_PAUSE, P_PREV, P_NEXT, P_MENU, P_REPEAT, P_SHUFFLE, P_COLLAPSE,
            P_HOME, P_CLOSE, P_DISCOVER, P_PLAYLIST, P_RADIO, P_ARTIST, P_MINE,
            P_SETTINGS, P_LIST, P_CLOCK, P_WARN, P_ORDER, P_REPEAT_ONE, P_NOTE, P_GEAR,
            P_PLUS, P_MV, P_BACK, P_IMPORT
    };

    /** 实心填充的图标（播放控制需要有分量感），其余为描边 */
    private static final boolean[] FILLED = {
            true, true, true, true, false, false, false, false,
            false, false, false, false, false, false, false,
            false, false, false, false, false, false, false, true,
            true, false, false, false
    };

    private static final HashMap<Long, Bitmap> CACHE = new HashMap<Long, Bitmap>();
    private static final int CACHE_MAX = 128;

    private IconFactory() {
    }

    // v231：统一缓存键。kind 用 60+ 区分心形/搜索/圆钮等非主图标族，
    // 与 icon() 的 (type<<40 | size<<24 | color) 不在同一段，不会互相覆盖。
    private static long keyOf(int kind, int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        return ((long) (kind & 0xFF) << 48) | ((long) (sizePx & 0xFFFF) << 32)
                | (color & 0xFFFFFFL);
    }

    private static Bitmap cachedOrNull(long key) {
        return CACHE.get(Long.valueOf(key));
    }

    private static void remember(long key, Bitmap bmp) {
        if (bmp == null) return;
        if (CACHE.size() > CACHE_MAX) CACHE.clear();
        CACHE.put(Long.valueOf(key), bmp);
    }

    // ---------------- 对外接口 ----------------

    /** 生成图标位图（按需尺寸栅格化，带缓存） */
    public static synchronized Bitmap icon(int type, int color, int sizePx) {
        // v265：SEARCH / HEART / GEAR 之前被"越界就画汉堡"的兜底逻辑吃掉——
        // PATHS 只到 22（P_GEAR），而常量 SEARCH=22、GEAR=25，
        // 结果搜索钮画成齿轮、齿轮画成汉堡。这里按常量正确分派。
        if (type == SEARCH) return search(color, sizePx);
        if (type == HEART) return heart(color, sizePx, true);
        if (type == HEART_OUTLINE) return heart(color, sizePx, false);
        if (type == LOCATE) return locate(color, sizePx);
        if (type == CHEVRON) return chevron(color, sizePx);
        if (type == STAR) return star(color, sizePx, true);
        if (type == SHARE) return share(color, sizePx);
        if (type == GEAR) type = 22;                // P_GEAR 在 PATHS 里的实际下标
        if (type == PLUS) type = 23;                // P_PLUS 在 PATHS 里的实际下标
        if (type == MV) type = 24;                  // P_MV 在 PATHS 里的实际下标
        if (type == BACK) type = 25;                // P_BACK 在 PATHS 里的实际下标
        if (type == IMPORT) type = 26;              // P_IMPORT 在 PATHS 里的实际下标
        if (type < 0 || type >= PATHS.length) type = MENU;
        if (sizePx < 1) sizePx = 1;
        long key = ((long) type << 40) | ((long) sizePx << 24) | (color & 0xFFFFFFL);
        Bitmap cached = CACHE.get(Long.valueOf(key));
        if (cached != null) return cached;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawIcon(c, type, color, 0f, 0f, sizePx);
        if (CACHE.size() > CACHE_MAX) CACHE.clear();
        CACHE.put(Long.valueOf(key), bmp);
        return bmp;
    }

    // v224 主页图标 6 款线描小屋：无前缀=2.0dp 轮廓，~=0.95dp 细节，#=实心块
    /** 0 经典坡顶 */
    private static final String[] P_HOME_A = {
            "M3 10.8 L12 3.4 L21 10.8 L19.4 12.4 L12 6.6 L4.6 12.4 Z",
            "M5 12.4 V20.6 H19 V12.4",
            "~M9.6 20.6 V14.6 H14.4 V20.6",
            "#M15.4 12.6 H17.6 V14.8 H15.4 Z"
    };
    /** 1 烟囱小屋 */
    private static final String[] P_HOME_B = {
            "M2.4 11.4 L12 3.8 L21.6 11.4 L20 13 L12 7 L4 13 Z",
            "M4.6 13 V20.6 H19.4 V13",
            "~M15.4 5.2 H18 V8.4",
            "~M9.6 20.6 V14.8 Q9.6 13.2 12 13.2 Q14.4 13.2 14.4 14.8 V20.6",
            "#M6 14 H8.4 V16.2 H6 Z",
            "#M15.6 14 H18 V16.2 H15.6 Z"
    };
    /** 2 现代公寓 */
    private static final String[] P_HOME_C = {
            "M4.4 6.2 H19.6 V4.4 H4.4 Z",
            "M5.8 6.2 V20.6 H18.2 V6.2",
            "#M8 8.2 H9.8 V10.2 H8 Z",
            "#M11.8 8.2 H13.6 V10.2 H11.8 Z",
            "#M8 11.8 H9.8 V13.8 H8 Z",
            "#M11.8 11.8 H13.6 V13.8 H11.8 Z",
            "~M10.2 20.6 V16.6 H13.8 V20.6"
    };
    /** 3 圆弧屋顶 */
    private static final String[] P_HOME_D = {
            "M3.4 20.6 V11.4 Q3.4 4.4 12 4.4 Q20.6 4.4 20.6 11.4 V20.6 Z",
            "~M3.7 13 H9.4",
            "~M14.6 13 H20.3",
            "~M9.6 20.6 V15.4 Q9.6 13.8 12 13.8 Q14.4 13.8 14.4 15.4 V20.6",
            "#M15.6 13.8 H17.6 V15.8 H15.6 Z"
    };
    /** 4 双层别墅 */
    private static final String[] P_HOME_E = {
            "M2.8 6.4 H21.2 V4.2 H2.8 Z",
            "M4.8 6.4 V20.6 H19.2 V6.4",
            "~M4.8 13.4 H19.2",
            "~M10 20.6 V16.2 H14 V20.6",
            "#M7 8.2 H9.2 V10.6 H7 Z",
            "#M14.8 8.2 H17 V10.6 H14.8 Z"
    };
    /** 5 尖顶圆窗 */
    private static final String[] P_HOME_F = {
            "M12 2.6 L21 11.6 L19.2 13 L12 6.4 L4.8 13 L3 11.6 Z",
            "M5.6 13 V20.6 H18.4 V13",
            "~M12 7.4 Q14.1 7.4 14.1 9.5 Q14.1 11.6 12 11.6 Q9.9 11.6 9.9 9.5 Q9.9 7.4 12 7.4 Z",
            "~M10.2 20.6 V16.2 H13.8 V20.6"
    };
    private static final String[][] P_HOME_SET = {
            P_HOME_A, P_HOME_B, P_HOME_C, P_HOME_D, P_HOME_E, P_HOME_F
    };

    /** 两级线宽描边：无前缀 2.0、~ 细线 0.95、# 实心、! 实心镂空 */
    private static void drawHomePaths(Canvas c, String[] ds, int color, int box) {
        float k = box / 24f;
        Paint thick = new Paint(Paint.ANTI_ALIAS_FLAG);
        thick.setColor(color);
        thick.setStyle(Paint.Style.STROKE);
        thick.setStrokeWidth(Math.max(1.2f, 2.0f * k));
        thick.setStrokeCap(Paint.Cap.ROUND);
        thick.setStrokeJoin(Paint.Join.ROUND);
        Paint thin = new Paint(Paint.ANTI_ALIAS_FLAG);
        thin.setColor(color);
        thin.setStyle(Paint.Style.STROKE);
        thin.setStrokeWidth(Math.max(1f, 0.95f * k));
        thin.setStrokeCap(Paint.Cap.ROUND);
        thin.setStrokeJoin(Paint.Join.ROUND);
        Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
        solid.setColor(color);
        solid.setStyle(Paint.Style.FILL);
        Matrix m = new Matrix();
        m.setScale(k, k);
        for (int i = 0; i < ds.length; i++) {
            String d = ds[i];
            if (d == null || d.length() < 2) continue;
            char tag = d.charAt(0);
            String body = (tag == '~' || tag == '#' || tag == '!') ? d.substring(1) : d;
            Path path = new Path();
            parse(body, path);
            path.transform(m);
            if (tag == '#' || tag == '!') {
                if (tag == '!') path.setFillType(Path.FillType.EVEN_ODD);
                c.drawPath(path, solid);
            } else {
                c.drawPath(path, tag == '~' ? thin : thick);
            }
        }
    }

    /** 主页图标：优先读 assets/icons/home/p{pack}_{variant}.svg，缺失时回退内置路径 */
    public static synchronized Bitmap iconHome(android.content.Context c, int pack, int variant,
                                               int color, int sizePx) {
        int p = (pack < 0 || pack > 2) ? 0 : pack;
        int v = (variant < 0 || variant > 7) ? 0 : variant;
        if (c != null) {
            Bitmap svg = SvgIcon.render(c, "icons/home/p" + p + "_" + v + ".svg", color, sizePx);
            if (svg != null) return svg;
        }
        return iconHomeBuiltin(p == 0 ? v : 0, color, sizePx);
    }

    /** 内置回退（A 套 6 款） */
    private static synchronized Bitmap iconHomeBuiltin(int variant, int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        int v = (variant < 0 || variant > 5) ? 0 : variant;
        long key = ((long) (900 + v) << 40) | ((long) sizePx << 24) | (color & 0xFFFFFFL);
        Bitmap cached = CACHE.get(Long.valueOf(key));
        if (cached != null) return cached;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        try {
            drawHomePaths(c, P_HOME_SET[v], color, sizePx);
        } catch (Throwable t) {
            bmp.eraseColor(0);
            drawHomePaths(c, new String[]{"M5 10 L12 4 L19 10 V20 H5 Z"}, color, sizePx);
        }
        if (CACHE.size() > CACHE_MAX) CACHE.clear();
        CACHE.put(Long.valueOf(key), bmp);
        return bmp;
    }

    /**
     * 通知栏媒体动作专用图标：把上一曲/播放暂停/下一曲/收藏统一到同一视觉尺寸，
     * 几何中心都对齐到 24dp 画布中心。系统 MediaStyle 按等宽槽位排按钮，
     * 之前心形比播放键大一圈、三角形重心偏右，四个按钮看起来就没对齐。
     */
    public static synchronized Bitmap notificationIcon(int type, int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        String[] ds;
        boolean filled;
        if (type == PLAY) { ds = P_PLAY; filled = true; }
        else if (type == PAUSE) { ds = P_PAUSE; filled = true; }
        else if (type == PREV) { ds = P_PREV; filled = true; }
        else if (type == NEXT) { ds = P_NEXT; filled = true; }
        else if (type == HEART) { ds = P_HEART; filled = true; }
        else if (type == HEART_OUTLINE) { ds = P_HEART; filled = false; }
        else return icon(type, color, sizePx);

        long key = keyOf(90 + type, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;

        Path[] paths = new Path[ds.length];
        Path union = new Path();
        for (int i = 0; i < ds.length; i++) {
            Path path = new Path();
            parse(ds[i], path);
            paths[i] = path;
            union.addPath(path);
        }
        RectF bounds = new RectF();
        union.computeBounds(bounds, true);
        float strokeUnits = filled ? 0f : STROKE;
        float rawW = Math.max(0.01f, bounds.width() + strokeUnits);
        float rawH = Math.max(0.01f, bounds.height() + strokeUnits);
        float target = sizePx * 0.62f;
        float k = target / Math.max(rawW, rawH);
        float centerRawX = bounds.left + bounds.width() / 2f;
        float centerRawY = bounds.top + bounds.height() / 2f;

        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        if (filled) {
            p.setStyle(Paint.Style.FILL);
            p.setStrokeJoin(Paint.Join.ROUND);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(STROKE * k);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate(sizePx / 2f - centerRawX * k, sizePx / 2f - centerRawY * k);
        for (int i = 0; i < paths.length; i++) {
            paths[i].transform(m);
            c.drawPath(paths[i], p);
        }
        remember(key, bmp);
        return bmp;
    }

    /** 心形：filled=true 实心，false 空心描边 */
    /** v363：四角括号全屏图标，品景预览中央与全屏入口共用。 */
    public static Bitmap fullscreen(int color, int sizePx) {
        Bitmap b = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, sizePx / 11f));
        float pad = sizePx * 0.18f;
        float len = sizePx * 0.25f;
        // 左上、右上、左下、右下四组角
        c.drawLine(pad, pad, pad + len, pad, p);
        c.drawLine(pad, pad, pad, pad + len, p);
        c.drawLine(sizePx - pad, pad, sizePx - pad - len, pad, p);
        c.drawLine(sizePx - pad, pad, sizePx - pad, pad + len, p);
        c.drawLine(pad, sizePx - pad, pad + len, sizePx - pad, p);
        c.drawLine(pad, sizePx - pad, pad, sizePx - pad - len, p);
        c.drawLine(sizePx - pad, sizePx - pad, sizePx - pad - len, sizePx - pad, p);
        c.drawLine(sizePx - pad, sizePx - pad, sizePx - pad, sizePx - pad - len, p);
        return b;
    }

    public static Bitmap heart(int color, int sizePx, boolean filled) {
        if (sizePx < 1) sizePx = 1;
        // v231：原来每次都新建位图。updateFavHeart / 播放键每 500ms 调一次，
        // 实车几分钟就把 256MB 堆吃满，最后在主线程 VSync 里 OOM（用户截图那条崩溃）。
        long key = keyOf(filled ? 60 : 61, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawPaths(c, P_HEART, color, 0f, 0f, sizePx, filled);
        remember(key, bmp);
        return bmp;
    }

    /** 悬浮窗爱心：半透明圆底 + 心形 */
    public static Bitmap heartRound(int color, int sizePx, boolean filled) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(filled ? 62 : 63, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = sizePx;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x2EFFFFFF);
        c.drawCircle(s / 2f, s / 2f, 0.47f * s, p);
        float box = 0.52f * s;
        drawPaths(c, P_HEART, color, (s - box) / 2f, (s - box) / 2f, box, filled);
        remember(key, bmp);
        return bmp;
    }

    /** 五角星：歌单收藏实心/空心。 */
    public static Bitmap star(int color, int sizePx, boolean filled) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(filled ? 68 : 69, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawPaths(c, P_STAR, color, 0f, 0f, sizePx, filled);
        remember(key, bmp);
        return bmp;
    }

    /** 五角星圆钮：半透明圆底 + 星形，用在歌单收藏入口。 */
    public static Bitmap starRound(int color, int sizePx, boolean filled) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(filled ? 160 : 161, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = sizePx;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x2EFFFFFF);
        c.drawCircle(s / 2f, s / 2f, 0.47f * s, p);
        float box = 0.54f * s;
        drawPaths(c, P_STAR, color, (s - box) / 2f, (s - box) / 2f, box, filled);
        remember(key, bmp);
        return bmp;
    }

    /** 定位当前播放：瞄准环。 */
    public static Bitmap locate(int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(66, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawPaths(c, P_LOCATE, color, 0f, 0f, sizePx, false);
        remember(key, bmp);
        return bmp;
    }

    /** 小箭头：歌手名胶囊的“可进歌手页”提示。 */
    public static Bitmap chevron(int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(67, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float k = sizePx / 24f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f * k);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path path = new Path();
        path.moveTo(7.5f * k, 4.5f * k);
        path.lineTo(15.5f * k, 12f * k);
        path.lineTo(7.5f * k, 19.5f * k);
        c.drawPath(path, p);
        remember(key, bmp);
        return bmp;
    }

    /** 放大镜 */
    public static Bitmap search(int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(64, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawPaths(c, P_SEARCH, color, 0f, 0f, sizePx, false);
        remember(key, bmp);
        return bmp;
    }

    /** 分享：三个节点 + 连线，供歌曲行/播放栏使用。 */
    public static Bitmap share(int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(65, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawPaths(c, P_SHARE, color, 0f, 0f, sizePx, false);
        remember(key, bmp);
        return bmp;
    }

    /** 圆形渐变底 + 白色符号（主播放按钮等） */
    public static Bitmap iconRound(int type, int color, int sizePx) {
        if (type < 0 || type >= PATHS.length) type = PLAY;
        long key = keyOf(70 + type, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = sizePx;
        float cx = s / 2f, cy = s / 2f;
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setShader(new RadialGradient(cx, cy, 0.5f * s, color, darken(color, 0.70f),
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, 0.47f * s, bp);
        float box = 0.56f * s;
        drawIcon(c, type, 0xFFFFFFFF, cx - box / 2f, cy - box / 2f, box);
        remember(key, bmp);
        return bmp;
    }

    /** 悬浮窗图标：半透明圆底 + 主题色符号 */
    public static Bitmap iconGhost(int type, int color, int sizePx) {
        // 心形不是 PATHS 里的索引，先单独分派；否则 24 会落到 MV（方框）图标。
        if (type == HEART) return heartRound(color, sizePx, true);
        if (type == HEART_OUTLINE) return heartRound(color, sizePx, false);
        if (type == LOCATE) return locate(color, sizePx);
        if (type == SEARCH) return search(color, sizePx);
        if (type == STAR) return starRound(color, sizePx, true);
        if (type < 0 || type >= PATHS.length) type = PLAY;
        long key = keyOf(90 + type, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = sizePx;
        float cx = s / 2f, cy = s / 2f;
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setColor(0x2EFFFFFF);
        c.drawCircle(cx, cy, 0.47f * s, bp);
        float box = 0.50f * s;
        drawIcon(c, type, color, cx - box / 2f, cy - box / 2f, box);
        remember(key, bmp);
        return bmp;
    }

    /** 播放按钮：橙色渐变实底 */
    public static android.graphics.drawable.GradientDrawable playCircle(float density) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFFE08A, 0xFFFFB800});
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setStroke((int) (1 * density), 0x66FFFFFF);
        return g;
    }

    /** 半透明灰圆底（辅助按钮） */
    public static android.graphics.drawable.GradientDrawable ghostCircle(float density) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0x1EFFFFFF, 0x12FFFFFF});
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setStroke((int) (1 * density), 0x1AFFFFFF);
        return g;
    }

    /** 默认专辑封面：主题色渐变圆底 + 唱片环 + 双音符 */
    public static Bitmap defaultCover(int color, int sizePx) {
        if (sizePx < 1) sizePx = 1;
        long key = keyOf(120, color, sizePx);
        Bitmap hit = cachedOrNull(key);
        if (hit != null) return hit;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = sizePx;
        float cx = s / 2f, cy = s / 2f;
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new RadialGradient(cx, cy, s * 0.72f,
                new int[]{brighten(color, 1.5f), color, darken(color, 0.55f)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, s * 0.5f, g);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0x33FFFFFF);
        ring.setStrokeWidth(0.02f * s);
        c.drawCircle(cx, cy, s * 0.40f, ring);
        c.drawCircle(cx, cy, s * 0.18f, ring);
        Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
        hole.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, s * 0.05f, hole);
        float box = 0.62f * s;
        drawPaths(c, P_NOTE, 0xFFFFFFFF, cx - box / 2f, cy - box / 2f, box, false);
        remember(key, bmp);
        return bmp;
    }

    /** HSV 提亮 */
    public static int brighten(int color, float f) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[2] = Math.min(1f, hsv[2] * f);
        return Color.HSVToColor(hsv);
    }

    /** HSV 变暗 */
    public static int darken(int color, float f) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[2] = Math.min(1f, hsv[2] * f);
        return Color.HSVToColor(hsv);
    }

    // ---------------- 绘制引擎 ----------------

    private static void drawIcon(Canvas c, int type, int color, float left, float top, float box) {
        drawPaths(c, PATHS[type], color, left, top, box, FILLED[type]);
    }

    /**
     * 把 24 网格的路径绘制到画布指定方框内。
     * 路径整体按 box/24 缩放并平移到 left/top。
     */
    private static void drawPaths(Canvas c, String[] ds, int color,
                                  float left, float top, float box, boolean filled) {
        float k = box / 24f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        if (filled) {
            p.setStyle(Paint.Style.FILL);
            p.setStrokeJoin(Paint.Join.ROUND);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(STROKE * k);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate(left, top);
        Paint solid = null;
        for (int i = 0; i < ds.length; i++) {
            String d = ds[i];
            // 以 # 开头：该子路径用实心填充（小圆点在线宽变大时描边会糊成一团）
            // 以 ! 开头：实心 + even-odd 填充规则（可挖出镂空，如齿轮中心孔）
            boolean isSolid = d.charAt(0) == '#';
            boolean evenOdd = d.charAt(0) == '!';
            if (isSolid || evenOdd) d = d.substring(1);
            Path path = new Path();
            parse(d, path);
            if (evenOdd) path.setFillType(Path.FillType.EVEN_ODD);
            path.transform(m);
            if (isSolid || evenOdd) {
                if (solid == null) {
                    solid = new Paint(Paint.ANTI_ALIAS_FLAG);
                    solid.setColor(color);
                    solid.setStyle(Paint.Style.FILL);
                }
                c.drawPath(path, solid);
            } else {
                c.drawPath(path, p);
            }
        }
    }

    /** 解析 SVG path 数据（支持 M L H V C Q A Z，含相对命令） */
    static void parse(String d, Path path) {
        int i = 0;
        int len = d.length();
        char cmd = 0;
        float cx = 0, cy = 0;      // 当前点
        float sx = 0, sy = 0;      // 子路径起点
        float pcx = 0, pcy = 0;    // 上一段曲线的末尾控制点（S/T 反射用）
        float[] a = new float[7];
        while (i < len) {
            char ch = d.charAt(i);
            if (ch == ' ' || ch == ',') {
                i++;
                continue;
            }
            if (Character.isLetter(ch)) {
                cmd = ch;
                i++;
                if (cmd == 'Z' || cmd == 'z') {
                    path.close();
                    cx = sx;
                    cy = sy;
                    pcx = cx;
                    pcy = cy;
                }
                continue;
            }
            if (cmd == 0) {
                i++;
                continue;
            }
            int need = argsOf(cmd);
            if (need == 0) {
                i++;
                continue;
            }
            int ni = readNums(d, i, a, need);
            if (ni == i) {          // 参数读不出，防死循环
                i++;
                continue;
            }
            i = ni;
            boolean rel = cmd >= 'a' && cmd <= 'z';
            char C = Character.toUpperCase(cmd);
            if (C == 'M') {
                cx = rel ? cx + a[0] : a[0];
                cy = rel ? cy + a[1] : a[1];
                path.moveTo(cx, cy);
                sx = cx;
                sy = cy;
                cmd = rel ? 'l' : 'L';   // 后续隐式坐标按直线
                pcx = cx;
                pcy = cy;
            } else if (C == 'L') {
                cx = rel ? cx + a[0] : a[0];
                cy = rel ? cy + a[1] : a[1];
                path.lineTo(cx, cy);
                pcx = cx;
                pcy = cy;
            } else if (C == 'H') {
                cx = rel ? cx + a[0] : a[0];
                path.lineTo(cx, cy);
                pcx = cx;
                pcy = cy;
            } else if (C == 'V') {
                cy = rel ? cy + a[0] : a[0];
                path.lineTo(cx, cy);
                pcx = cx;
                pcy = cy;
            } else if (C == 'C') {
                float x1 = rel ? cx + a[0] : a[0], y1 = rel ? cy + a[1] : a[1];
                float x2 = rel ? cx + a[2] : a[2], y2 = rel ? cy + a[3] : a[3];
                float x3 = rel ? cx + a[4] : a[4], y3 = rel ? cy + a[5] : a[5];
                path.cubicTo(x1, y1, x2, y2, x3, y3);
                cx = x3;
                cy = y3;
                pcx = x2;
                pcy = y2;
            } else if (C == 'S') {
                float x2 = rel ? cx + a[0] : a[0], y2 = rel ? cy + a[1] : a[1];
                float x3 = rel ? cx + a[2] : a[2], y3 = rel ? cy + a[3] : a[3];
                float x1 = 2 * cx - pcx, y1 = 2 * cy - pcy;
                path.cubicTo(x1, y1, x2, y2, x3, y3);
                cx = x3;
                cy = y3;
                pcx = x2;
                pcy = y2;
            } else if (C == 'Q') {
                float x1 = rel ? cx + a[0] : a[0], y1 = rel ? cy + a[1] : a[1];
                float x2 = rel ? cx + a[2] : a[2], y2 = rel ? cy + a[3] : a[3];
                path.quadTo(x1, y1, x2, y2);
                cx = x2;
                cy = y2;
                pcx = x1;
                pcy = y1;
            } else if (C == 'T') {
                float x2 = rel ? cx + a[0] : a[0], y2 = rel ? cy + a[1] : a[1];
                float x1 = 2 * cx - pcx, y1 = 2 * cy - pcy;
                path.quadTo(x1, y1, x2, y2);
                cx = x2;
                cy = y2;
                pcx = x1;
                pcy = y1;
            } else if (C == 'A') {
                float x2 = rel ? cx + a[5] : a[5], y2 = rel ? cy + a[6] : a[6];
                arcTo(path, cx, cy, a[0], a[1], a[2], a[3] != 0, a[4] != 0, x2, y2);
                cx = x2;
                cy = y2;
                pcx = cx;
                pcy = cy;
            }
        }
    }

    private static int argsOf(char cmd) {
        switch (Character.toUpperCase(cmd)) {
            case 'M':
            case 'L':
            case 'T':
                return 2;
            case 'H':
            case 'V':
                return 1;
            case 'C':
                return 6;
            case 'S':
            case 'Q':
                return 4;
            case 'A':
                return 7;
            default:
                return 0;
        }
    }

    /** 从 i 位置连续读 need 个数字，返回读完后的下标 */
    private static int readNums(String d, int i, float[] out, int need) {
        int len = d.length();
        int n = 0;
        while (n < need && i < len) {
            char ch = d.charAt(i);
            if (ch == ' ' || ch == ',') {
                i++;
                continue;
            }
            if (Character.isLetter(ch)) break;
            int start = i;
            if (ch == '-' || ch == '+') i++;
            boolean dot = false;
            while (i < len) {
                char c2 = d.charAt(i);
                if (c2 >= '0' && c2 <= '9') {
                    i++;
                } else if (c2 == '.') {
                    // SVG 允许 11.182.008 这种省略分隔符的写法；遇到第二个小数点就结束当前数字
                    if (dot) break;
                    dot = true;
                    i++;
                } else {
                    break;
                }
            }
            if (i <= start) break;
            try {
                out[n++] = Float.parseFloat(d.substring(start, i));
            } catch (NumberFormatException e) {
                break;
            }
        }
        return i;
    }

    /** SVG 椭圆弧转贝塞尔：A rx ry rot largeArc sweep x y */
    private static void arcTo(Path p, float x0, float y0, float rx, float ry,
                              float rotDeg, boolean large, boolean sweep, float x1, float y1) {
        if (rx == 0f || ry == 0f) {
            p.lineTo(x1, y1);
            return;
        }
        rx = Math.abs(rx);
        ry = Math.abs(ry);
        double cosr = Math.cos(Math.toRadians(rotDeg));
        double sinr = Math.sin(Math.toRadians(rotDeg));
        double dx2 = (x0 - x1) / 2.0;
        double dy2 = (y0 - y1) / 2.0;
        double x1p = cosr * dx2 + sinr * dy2;
        double y1p = -sinr * dx2 + cosr * dy2;
        double lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
        if (lambda > 1.0) {
            double sq = Math.sqrt(lambda);
            rx *= (float) sq;
            ry *= (float) sq;
        }
        double rx2 = rx * rx, ry2 = ry * ry;
        double num = rx2 * ry2 - rx2 * y1p * y1p - ry2 * x1p * x1p;
        double den = rx2 * y1p * y1p + ry2 * x1p * x1p;
        double coef = den == 0 ? 0 : Math.sqrt(Math.max(0.0, num / den));
        if (large == sweep) coef = -coef;
        double cxp = coef * rx * y1p / ry;
        double cyp = -coef * ry * x1p / rx;
        double ccx = cosr * cxp - sinr * cyp + (x0 + x1) / 2.0;
        double ccy = sinr * cxp + cosr * cyp + (y0 + y1) / 2.0;
        double ux = (x1p - cxp) / rx, uy = (y1p - cyp) / ry;
        double vx = (-x1p - cxp) / rx, vy = (-y1p - cyp) / ry;
        double a1 = Math.atan2(uy, ux);
        double da = Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
        if (!sweep && da > 0) da -= 2 * Math.PI;
        if (sweep && da < 0) da += 2 * Math.PI;
        int segs = (int) Math.ceil(Math.abs(da) / (Math.PI / 2.0));
        if (segs < 1) segs = 1;
        double step = da / segs;
        double t = 4.0 / 3.0 * Math.tan(step / 4.0);
        double ang = a1;
        for (int i = 0; i < segs; i++) {
            double a2 = ang + step;
            double cos1 = Math.cos(ang), sin1 = Math.sin(ang);
            double cos2 = Math.cos(a2), sin2 = Math.sin(a2);
            double ex = ccx + cosr * rx * cos2 - sinr * ry * sin2;
            double ey = ccy + sinr * rx * cos2 + cosr * ry * sin2;
            double c1x = ccx + cosr * rx * (cos1 - t * sin1) - sinr * ry * (sin1 + t * cos1);
            double c1y = ccy + sinr * rx * (cos1 - t * sin1) + cosr * ry * (sin1 + t * cos1);
            double c2x = ccx + cosr * rx * (cos2 + t * sin2) - sinr * ry * (sin2 - t * cos2);
            double c2y = ccy + sinr * rx * (cos2 + t * sin2) + cosr * ry * (sin2 - t * cos2);
            p.cubicTo((float) c1x, (float) c1y, (float) c2x, (float) c2y, (float) ex, (float) ey);
            ang = a2;
        }
    }
}
