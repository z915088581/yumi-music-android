package yumi.music;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 主界面搜索用户的本机社交存储：好友关系与私信记录。
 * 即使没有配置云端 MIYO 服务，也能在本机完成查看主页、加好友和收发私信；
 * 好友与私信的界面状态会持久化，杀掉重进不丢失。
 */
public final class MiyoSocialStore {

    public static class Msg {
        public String from;
        public String text;
        public long ts;

        public Msg(String from, String text, long ts) {
            this.from = from == null ? "" : from;
            this.text = text == null ? "" : text;
            this.ts = ts;
        }
    }

    private static final String PREFS = "yumi_miyo_social";

    private MiyoSocialStore() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    private static String friendKey(String uid, String peer) {
        return "friend:" + safe(uid) + ":" + safe(peer);
    }

    private static String msgKey(String uid, String peer) {
        return "msgs:" + safe(uid) + ":" + safe(peer);
    }

    public static boolean isFriend(Context c, String uid, String peer) {
        if (c == null || safe(uid).length() == 0 || safe(peer).length() == 0) return false;
        return sp(c).getBoolean(friendKey(uid, peer), false);
    }

    public static void setFriend(Context c, String uid, String peer) {
        if (c == null || safe(uid).length() == 0 || safe(peer).length() == 0) return;
        sp(c).edit().putBoolean(friendKey(uid, peer), true).apply();
    }

    public static List<Msg> messages(Context c, String uid, String peer) {
        List<Msg> out = new ArrayList<Msg>();
        if (c == null || safe(uid).length() == 0 || safe(peer).length() == 0) return out;
        String raw = sp(c).getString(msgKey(uid, peer), "");
        if (raw.length() == 0) return out;
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                out.add(new Msg(o.optString("from", ""), o.optString("text", ""),
                        o.optLong("ts", 0L)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void appendMessage(Context c, String uid, String peer, Msg m) {
        if (c == null || m == null || safe(uid).length() == 0 || safe(peer).length() == 0) return;
        List<Msg> list = messages(c, uid, peer);
        list.add(m);
        JSONArray a = new JSONArray();
        try {
            for (int i = 0; i < list.size(); i++) {
                Msg x = list.get(i);
                JSONObject o = new JSONObject();
                o.put("from", x.from);
                o.put("text", x.text);
                o.put("ts", x.ts);
                a.put(o);
            }
        } catch (Throwable ignored) {
        }
        sp(c).edit().putString(msgKey(uid, peer), a.toString()).apply();
    }
}
