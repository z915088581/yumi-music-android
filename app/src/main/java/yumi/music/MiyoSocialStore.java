package yumi.music;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import yumi.music.model.MiyoUser;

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
    /** 本地社交数据变化广播：YumiViewModel 收到后会安排云同步推送。 */
    public static final String ACTION_SOCIAL_CHANGED = "yumi.music.action.SOCIAL_CHANGED";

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

    private static String friendsKey(String uid) {
        return "friends:" + safe(uid);
    }

    private static String privacyKey(String uid) {
        return "privacy:" + safe(uid);
    }

    public static boolean isFriend(Context c, String uid, String peer) {
        if (c == null || safe(uid).length() == 0 || safe(peer).length() == 0) return false;
        return sp(c).getBoolean(friendKey(uid, peer), false);
    }

    public static void setFriend(Context c, String uid, String peer) {
        if (c == null || safe(uid).length() == 0 || safe(peer).length() == 0) return;
        sp(c).edit().putBoolean(friendKey(uid, peer), true).apply();
        JSONObject o = new JSONObject();
        try {
            o.put("id", safe(peer));
            o.put("nick", "音乐好友");
            o.put("bio", "");
            o.put("prefs", "");
            o.put("bot", false);
            o.put("self", false);
            rememberFriend(c, uid, o);
        } catch (Throwable ignored) { }
        notifyChanged(c);
    }

    /** 加好友时把名片快照一起存下来，离线也能在在线好友列表里展示。 */
    public static void setFriend(Context c, String uid, MiyoUser user) {
        if (c == null || user == null || safe(uid).length() == 0
                || safe(user.id).length() == 0) return;
        sp(c).edit().putBoolean(friendKey(uid, user.id), true).apply();
        JSONObject o = new JSONObject();
        try {
            o.put("id", safe(user.id));
            o.put("nick", safe(user.nick));
            o.put("bio", safe(user.bio));
            o.put("prefs", safe(user.prefs));
            o.put("bot", user.bot);
            o.put("self", user.self);
            rememberFriend(c, uid, o);
        } catch (Throwable ignored) { }
        notifyChanged(c);
    }

    private static void rememberFriend(Context c, String uid, JSONObject o) {
        try {
            JSONArray old = new JSONArray(sp(c).getString(friendsKey(uid), "[]"));
            JSONArray next = new JSONArray();
            String id = o.optString("id", "");
            for (int i = 0; i < old.length(); i++) {
                JSONObject x = old.optJSONObject(i);
                if (x == null || id.equals(x.optString("id", ""))) continue;
                next.put(x);
            }
            next.put(o);
            sp(c).edit().putString(friendsKey(uid), next.toString()).apply();
        } catch (Throwable ignored) { }
    }

    public static List<MiyoUser> friends(Context c, String uid) {
        List<MiyoUser> out = new ArrayList<MiyoUser>();
        if (c == null || safe(uid).length() == 0) return out;
        try {
            JSONArray a = new JSONArray(sp(c).getString(friendsKey(uid), "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || safe(o.optString("id", "")).length() == 0) continue;
                out.add(new MiyoUser(
                        o.optString("id", ""),
                        o.optString("nick", "音乐好友"),
                        o.optString("bio", ""),
                        o.optString("prefs", ""),
                        o.optBoolean("bot", false),
                        o.optBoolean("self", false)));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** 隐私状态：online（在线）/ listening（在听，显示歌曲名）/ private（隐私）/ offline（离线）。 */
    public static String getPrivacy(Context c, String uid) {
        if (c == null || safe(uid).length() == 0) return "online";
        String mode = sp(c).getString(privacyKey(uid), "online");
        if ("listening".equals(mode) || "offline".equals(mode) || "private".equals(mode)) return mode;
        return "online";
    }

    public static void setPrivacy(Context c, String uid, String mode) {
        if (c == null || safe(uid).length() == 0) return;
        String value = "listening".equals(mode) || "offline".equals(mode)
                || "private".equals(mode) ? mode : "online";
        sp(c).edit()
                .putString(privacyKey(uid), value)
                .putLong("privacy_ts:" + safe(uid), System.currentTimeMillis())
                .apply();
        notifyChanged(c);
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
        notifyChanged(c);
    }

    /** 本地社交数据有改动时通知同进程内的 YumiViewModel 触发云同步。 */
    private static void notifyChanged(Context c) {
        if (c == null) return;
        try {
            Intent i = new Intent(ACTION_SOCIAL_CHANGED);
            i.setPackage(c.getPackageName());
            c.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    // ================= 云同步快照：隐私状态 / 好友名片 / 与所有好友的私信 =================

    public static JSONObject exportSnapshot(Context c, String uid) {
        JSONObject out = new JSONObject();
        if (c == null || safe(uid).length() == 0) return out;
        try {
            String id = safe(uid);
            out.put("privacy", getPrivacy(c, uid));
            out.put("privacyTs", sp(c).getLong("privacy_ts:" + id, 0L));
            out.put("friends", new JSONArray(sp(c).getString(friendsKey(uid), "[]")));
            JSONObject chats = new JSONObject();
            String prefix = "msgs:" + id + ":";
            for (java.util.Map.Entry<String, ?> e : sp(c).getAll().entrySet()) {
                String k = e.getKey();
                if (k == null || !k.startsWith(prefix) || !(e.getValue() instanceof String)) continue;
                String peer = k.substring(prefix.length());
                if (peer.length() == 0) continue;
                try { chats.put(peer, new JSONArray((String) e.getValue())); } catch (Throwable ignored) { }
            }
            out.put("chats", chats);
        } catch (Throwable ignored) { }
        return out;
    }

    public static String mergeSnapshots(String localRaw, String remoteRaw) {
        JSONObject local = parse(localRaw);
        JSONObject remote = parse(remoteRaw);
        JSONObject out = new JSONObject();
        try {
            long lts = local.optLong("privacyTs", 0L);
            long rts = remote.optLong("privacyTs", 0L);
            JSONObject newer = rts > lts ? remote : local;
            JSONObject older = rts > lts ? local : remote;
            String privacy = newer.optString("privacy", "");
            if (privacy.length() == 0) privacy = older.optString("privacy", "online");
            out.put("privacy", privacy);
            out.put("privacyTs", Math.max(lts, rts));

            JSONObject friends = new JSONObject();
            mergeFriendsInto(friends, local.optJSONArray("friends"));
            mergeFriendsInto(friends, remote.optJSONArray("friends"));
            JSONArray fa = new JSONArray();
            java.util.Iterator<String> fit = friends.keys();
            while (fit.hasNext()) {
                JSONObject f = friends.optJSONObject(fit.next());
                if (f != null) fa.put(f);
            }
            out.put("friends", fa);

            JSONObject chats = new JSONObject();
            JSONObject lc = local.optJSONObject("chats");
            JSONObject rc = remote.optJSONObject("chats");
            java.util.LinkedHashSet<String> peers = new java.util.LinkedHashSet<String>();
            if (lc != null) {
                java.util.Iterator<String> it = lc.keys();
                while (it.hasNext()) peers.add(it.next());
            }
            if (rc != null) {
                java.util.Iterator<String> it = rc.keys();
                while (it.hasNext()) peers.add(it.next());
            }
            for (String peer : peers) {
                JSONArray merged = mergeMessages(
                        lc == null ? null : lc.optJSONArray(peer),
                        rc == null ? null : rc.optJSONArray(peer));
                if (merged.length() > 0) chats.put(peer, merged);
            }
            out.put("chats", chats);
        } catch (Throwable ignored) { }
        return out.toString();
    }

    public static void importSnapshot(Context c, String uid, JSONObject snap) {
        if (c == null || safe(uid).length() == 0 || snap == null) return;
        try {
            String id = safe(uid);
            long remoteTs = snap.optLong("privacyTs", 0L);
            long localTs = sp(c).getLong("privacy_ts:" + id, 0L);
            if (remoteTs > localTs) {
                String p = snap.optString("privacy", "online");
                if (!"listening".equals(p) && !"offline".equals(p) && !"private".equals(p)) p = "online";
                sp(c).edit().putString(privacyKey(uid), p)
                        .putLong("privacy_ts:" + id, remoteTs).apply();
            }
            JSONObject mergedFriends = new JSONObject();
            JSONArray localFriends = null;
            try { localFriends = new JSONArray(sp(c).getString(friendsKey(uid), "[]")); } catch (Throwable ignored) { }
            mergeFriendsInto(mergedFriends, localFriends);
            mergeFriendsInto(mergedFriends, snap.optJSONArray("friends"));
            SharedPreferences.Editor ed = sp(c).edit();
            JSONArray fa = new JSONArray();
            java.util.Iterator<String> fit = mergedFriends.keys();
            while (fit.hasNext()) {
                String fid = fit.next();
                JSONObject f = mergedFriends.optJSONObject(fid);
                if (f == null) continue;
                fa.put(f);
                if (fid.length() > 0) ed.putBoolean(friendKey(uid, fid), true);
            }
            ed.putString(friendsKey(uid), fa.toString());

            JSONObject chats = snap.optJSONObject("chats");
            if (chats != null) {
                java.util.Iterator<String> it = chats.keys();
                while (it.hasNext()) {
                    String peer = it.next();
                    JSONArray remoteArr = chats.optJSONArray(peer);
                    JSONArray localArr = null;
                    try { localArr = new JSONArray(sp(c).getString(msgKey(uid, peer), "")); } catch (Throwable ignored) { }
                    JSONArray merged = mergeMessages(localArr, remoteArr);
                    if (merged.length() > 0) ed.putString(msgKey(uid, peer), merged.toString());
                }
            }
            ed.apply();
        } catch (Throwable ignored) { }
    }

    private static JSONObject parse(String raw) {
        if (raw == null || raw.trim().length() == 0) return new JSONObject();
        try { return new JSONObject(raw); } catch (Throwable t) { return new JSONObject(); }
    }

    private static void mergeFriendsInto(JSONObject dest, JSONArray src) {
        if (dest == null || src == null) return;
        for (int i = 0; i < src.length(); i++) {
            JSONObject f = src.optJSONObject(i);
            if (f == null) continue;
            String fid = safe(f.optString("id", ""));
            if (fid.length() == 0) continue;
            try {
                if (!dest.has(fid)) dest.put(fid, f);
            } catch (Throwable ignored) { }
        }
    }

    private static JSONArray mergeMessages(JSONArray a, JSONArray b) {
        final java.util.LinkedHashMap<String, JSONObject> map = new java.util.LinkedHashMap<String, JSONObject>();
        addMessages(map, a);
        addMessages(map, b);
        java.util.List<JSONObject> list = new java.util.ArrayList<JSONObject>(map.values());
        java.util.Collections.sort(list, new java.util.Comparator<JSONObject>() {
            public int compare(JSONObject x, JSONObject y) {
                return Long.compare(x.optLong("ts", 0L), y.optLong("ts", 0L));
            }
        });
        if (list.size() > 1200) list = list.subList(list.size() - 1200, list.size());
        JSONArray out = new JSONArray();
        for (int i = 0; i < list.size(); i++) out.put(list.get(i));
        return out;
    }

    private static void addMessages(java.util.Map<String, JSONObject> map, JSONArray arr) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String key = o.optString("from", "") + "\001" + o.optLong("ts", 0L)
                    + "\001" + o.optString("text", "");
            if (!map.containsKey(key)) map.put(key, o);
        }
    }
}
