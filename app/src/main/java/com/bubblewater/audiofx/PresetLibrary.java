package com.bubblewater.audiofx;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 内置 16 组预设，曲线按气泡水 Pro 的听感文案重建（非字节级复制，
 * 原包曲线数值在 Dart AOT 常量里，静态取不到）。
 */
public final class PresetLibrary {

    private static final float[] FREQ = {60f, 230f, 910f, 3600f, 14000f};
    private static final float[] Q = {0.70f, 0.70f, 0.90f, 0.80f, 0.60f};

    private static final Map<String, Preset> ALL = new LinkedHashMap<>();

    static {
        // v0.0.15：把各档增益幅度整体拉大 1.5–2 倍，并拉开 Q / 激励器 / 声场差异，
        // 解决「切了跟没切一样」的问题。每档保留一个明确性格：
        add(p("flat", "原声直出", 0f, new float[]{0, 0, 0, 0, 0}, 0f, 0f, 1f));
        add(p("studio", "录音室母带", 2.0f, new float[]{2.5f, 1.0f, 0.5f, 1.5f, 2.0f}, 6f, 0.05f, 1.05f));
        add(p("apple", "苹果耳机调音", 1.5f, new float[]{2.5f, 1.0f, 0.5f, 2.0f, -0.5f}, 5f, 0f, 1f));
        add(p("harman", "哈曼调音", 3.0f, new float[]{5.5f, 2.5f, -1.0f, 2.5f, 1.5f}, 7f, 0f, 1.05f));
        add(p("bose", "Bose 调音", 2.5f, new float[]{7.0f, 3.5f, 1.5f, 3.0f, 2.0f}, 8f, 0f, 1.10f));
        add(p("dynaudio", "丹拿特调", 2.0f, new float[]{3.0f, 0.5f, 0f, 1.5f, 0f}, 5f, 0f, 1.15f));
        add(p("tube", "胆机味", 1.5f, new float[]{2.0f, 2.5f, 3.5f, -1.5f, -4.0f}, 6f, 0.28f, 1.05f));
        add(p("vinyl", "黑胶", 1.5f, new float[]{3.5f, 2.0f, 0f, -3.0f, -7.0f}, 5f, 0.32f, 0.95f));
        add(p("rock", "摇滚现场", 2.5f, new float[]{6.0f, 1.5f, -3.0f, 4.0f, 2.0f}, 9f, 0.10f, 1.35f));
        add(p("bass", "澎湃低音", 2.0f, new float[]{11.0f, 6.0f, -2.0f, -2.0f, -3.0f}, 12f, 0f, 1.05f));
        add(p("vocal", "纯享人声", 1.0f, new float[]{-4.0f, -1.0f, 6.0f, 3.5f, -2.5f}, 6f, 0.02f, 1f));
        add(p("clear", "通透人声", 1.5f, new float[]{-5.0f, -2.0f, 5.5f, 4.5f, 3.0f}, 6f, 0.05f, 1.15f));
        add(p("hifi", "HiFi 现场", 2.0f, new float[]{3.0f, 0.5f, 1.0f, 2.5f, 3.5f}, 6f, 0.06f, 1.45f));
        add(p("cinema", "电影原声", 3.0f, new float[]{8.0f, 3.0f, -3.0f, 1.5f, 0f}, 10f, 0f, 1.30f));
        add(p("wide", "声场扩宽", 1.0f, new float[]{1.5f, 0f, -1.0f, 1.0f, 1.5f}, 4f, 0.02f, 2.00f));
        add(p("sibilance", "齿音抑制", 1.0f, new float[]{-3.0f, -1.5f, 2.0f, 3.5f, -9.0f}, 4f, 0f, 1f));
    }

    private PresetLibrary() {
    }

    private static Preset p(String id, String name, float pre, float[] gains,
                            float maxBoost, float exc, float width) {
        return new Preset(id, name, pre, FREQ, gains, Q,
                -22f, maxBoost, 0.6f, 20f, 250f,
                exc, 2.0f, 2500f, width, -0.3f);
    }

    private static void add(Preset p) {
        ALL.put(p.id, p);
    }

    public static Preset get(String id) {
        Preset p = ALL.get(id);
        if (p == null) throw new IllegalArgumentException("unknown preset: " + id);
        return p;
    }

    public static Preset getOrDefault(String id) {
        Preset p = ALL.get(id);
        return p != null ? p : ALL.get("flat");
    }

    public static List<Preset> all() {
        return new ArrayList<>(ALL.values());
    }

    /** 导出为跨语言可读的 presets.json。 */
    public static String toJson() {
        StringBuilder b = new StringBuilder("[\n");
        List<Preset> list = all();
        for (int n = 0; n < list.size(); n++) {
            Preset p = list.get(n);
            b.append("  {\n");
            b.append(String.format(Locale.US, "    \"id\": \"%s\",\n", p.id));
            b.append(String.format(Locale.US, "    \"name\": \"%s\",\n", p.name));
            b.append(String.format(Locale.US, "    \"preGainDb\": %.2f,\n", p.preGainDb));
            b.append("    \"bands\": [\n");
            for (int k = 0; k < 5; k++) {
                b.append(String.format(Locale.US,
                        "      {\"freq\": %.0f, \"gainDb\": %.2f, \"q\": %.2f}%s\n",
                        p.bandFreqs[k], p.bandGainsDb[k], p.bandQ[k], k < 4 ? "," : ""));
            }
            b.append("    ],\n");
            b.append(String.format(Locale.US,
                    "    \"compressor\": {\"thresholdDb\": %.1f, \"maxBoostDb\": %.1f, "
                            + "\"strength\": %.2f, \"attackMs\": %.0f, \"releaseMs\": %.0f},\n",
                    p.compThresholdDb, p.compMaxBoostDb, p.compStrength, p.compAttackMs, p.compReleaseMs));
            b.append(String.format(Locale.US,
                    "    \"exciter\": {\"amount\": %.2f, \"drive\": %.2f, \"hpHz\": %.0f},\n",
                    p.exciterAmount, p.exciterDrive, p.exciterHpHz));
            b.append(String.format(Locale.US, "    \"stereoWidth\": %.2f,\n", p.stereoWidth));
            b.append(String.format(Locale.US, "    \"ceilingDb\": %.2f\n", p.ceilingDb));
            b.append(n < list.size() - 1 ? "  },\n" : "  }\n");
        }
        b.append("]\n");
        return b.toString();
    }

    /** 读取外部 presets.json；格式错误直接抛异常，不静默降级。 */
    @SuppressWarnings("unchecked")
    public static List<Preset> fromJson(String json) {
        Object root = Json.parse(json);
        if (!(root instanceof List)) throw new IllegalArgumentException("presets.json must be an array");
        List<Preset> out = new ArrayList<>();
        for (Object o : (List<Object>) root) {
            Map<String, Object> m = (Map<String, Object>) o;
            float[] freqs = new float[5];
            float[] gains = new float[5];
            float[] qs = new float[5];
            List<Object> bands = (List<Object>) m.get("bands");
            for (int k = 0; k < 5; k++) {
                Map<String, Object> bd = (Map<String, Object>) bands.get(k);
                freqs[k] = f(bd.get("freq"));
                gains[k] = f(bd.get("gainDb"));
                qs[k] = f(bd.get("q"));
            }
            Map<String, Object> comp = (Map<String, Object>) m.get("compressor");
            Map<String, Object> exc = (Map<String, Object>) m.get("exciter");
            out.add(new Preset(
                    (String) m.get("id"), (String) m.get("name"),
                    f(m.get("preGainDb")), freqs, gains, qs,
                    f(comp.get("thresholdDb")), f(comp.get("maxBoostDb")), f(comp.get("strength")),
                    f(comp.get("attackMs")), f(comp.get("releaseMs")),
                    f(exc.get("amount")), f(exc.get("drive")), f(exc.get("hpHz")),
                    f(m.get("stereoWidth")), f(m.get("ceilingDb"))));
        }
        return out;
    }

    private static float f(Object o) {
        return ((Number) o).floatValue();
    }
}
