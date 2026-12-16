package yumi.music;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** MIYO 本地同好种子数据（原 MiyoActivity 静态数据，随旧界面移除后独立保留）。 */
public final class MiyoBots {
    private static final int BOT_COUNT = 160;
    private static final String[] BOT_PREFIX = {
            "晚风", "海边", "旧磁", "电音", "民谣", "爵士", "星野", "小满", "白噪", "午后",
            "雨巷", "北岛", "南音", "雾灯", "银河", "潮汐", "纸飞机"
    };
    private static final String[] BOT_SUFFIX = {
            "电台", "唱片", "耳机", "手记", "散步", "汽水", "邮局", "花园", "旅人", "夜航"
    };
    private static final String[][] BOT_PREFS = {
            {"流行", "华语"}, {"摇滚", "现场"}, {"民谣", "吉他"}, {"电子", "氛围"},
            {"爵士", "钢琴"}, {"纯音乐", "雨声"}, {"日系", "动画"}, {"说唱", "节奏"},
            {"古典", "弦乐"}, {"R&B", "治愈"}
    };

    private MiyoBots() { }

    /** v435：给主界面搜索用户复用；本地同好与服务器真实用户一起参与搜索。 */
    public static List<JSONObject> localBots() {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; i < BOT_COUNT; i++) out.add(localBotProfile(i));
        return out;
    }

    private static String localBotNick(int index) {
        int p = (index * 37 + 7) % BOT_COUNT;
        if (p < 0) p += BOT_COUNT;
        return BOT_PREFIX[p / 10] + BOT_SUFFIX[p % 10];
    }

    private static String localBotId(int index) {
        int n = 66000000 + (int) (((long) index * 7919L + 104729L) % 1000000L);
        return String.valueOf(n);
    }

    private static JSONObject localBotProfile(int index) {
        String id = localBotId(index);
        JSONObject p = new JSONObject();
        try {
            p.put("id", id);
            p.put("nick", localBotNick(index));
            String[] prefs = BOT_PREFS[index % BOT_PREFS.length];
            JSONArray pa = new JSONArray();
            for (int i = 0; i < prefs.length; i++) pa.put(prefs[i]);
            p.put("prefs", pa);
            p.put("artists", new JSONArray());
            p.put("song", JSONObject.NULL);
            p.put("avatar", "");
            p.put("bio", prefs[0] + "和" + prefs[1] + "，慢慢听，也慢慢认识同好。");
            p.put("ts", 0);
            p.put("seed", true);
        } catch (Throwable ignored) { }
        return p;
    }
}
