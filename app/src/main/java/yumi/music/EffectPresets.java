package yumi.music;

/**
 * 音效档位表：直接对应 bwaudiofx 的 16 组内置预设。
 * 0 = 原声直出（flat），其余为品牌/风格曲线。
 */
public final class EffectPresets {

    public static final String[] IDS = {
            "flat",
            "studio",
            "apple",
            "harman",
            "bose",
            "dynaudio",
            "tube",
            "vinyl",
            "rock",
            "bass",
            "vocal",
            "clear",
            "hifi",
            "cinema",
            "wide",
            "sibilance"
    };

    public static final String[] NAMES = {
            "原声直出",
            "录音室母带",
            "苹果耳机调音",
            "哈曼调音",
            "Bose 调音",
            "丹拿特调",
            "胆机味",
            "黑胶",
            "摇滚现场",
            "澎湃低音",
            "纯享人声",
            "通透人声",
            "HiFi 现场",
            "电影原声",
            "声场扩宽",
            "齿音抑制"
    };

    public static final int COUNT = IDS.length;

    private EffectPresets() {
    }

    public static int clamp(int index) {
        return index >= 0 && index < COUNT ? index : 0;
    }

    public static String id(int index) {
        return IDS[clamp(index)];
    }

    public static String name(int index) {
        return NAMES[clamp(index)];
    }
}
