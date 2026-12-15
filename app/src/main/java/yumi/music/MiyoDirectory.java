package yumi.music;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

import yumi.music.model.MiyoUser;

/**
 * v435：主界面站内用户搜索/关注/加好友/私信的轻量客户端。
 * 直接复用 MIYO 的 bootstrap 与 /friend、/message 接口，不复制业务。
 */
public class MiyoDirectory {

    private static final String API = Api.BASE + "/api/yumi/miyo";

    public static List<MiyoUser> search(Context c, String uid, String kw) {
        String q = kw == null ? "" : kw.trim().toLowerCase();
        List<MiyoUser> out = new ArrayList<MiyoUser>();
        if (q.length() == 0) return out;
        List<JSONObject> raw = new ArrayList<JSONObject>();
        // 当前登录账号就是 MIYO 账号：先把自己放进搜索结果，断网也能找到。
        JSONObject me = selfProfile(c, uid);
        if (me != null) raw.add(me);
        // 云端账号目录：所有注册过的云账号都有公开昵称，和 MIYO 用同一个 id。
        raw.addAll(CloudAccount.publicProfiles(q, 40));
        try {
            JSONObject boot = new JSONObject(Http.getString(API + "/bootstrap?uid="
                    + URLEncoder.encode(uid == null ? "" : uid, "UTF-8")
                    + "&t=" + System.currentTimeMillis()));
            JSONArray a = boot.optJSONArray("profiles");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) raw.add(o);
            }
        } catch (Throwable ignored) {
        }
        // 本地同好不依赖服务器，未登录/断网也能搜到；与云端 profile 按 ID 去重。
        List<JSONObject> bots = MiyoActivity.localBots();
        for (int i = 0; i < bots.size(); i++) raw.add(bots.get(i));

        List<String> seen = new ArrayList<String>();
        for (int i = 0; i < raw.size(); i++) {
            JSONObject o = raw.get(i);
            String id = o.optString("id", "");
            if (id.length() == 0 || seen.contains(id)) continue;
            String nick = o.optString("nick", "");
            String bio = o.optString("bio", "");
            if (!id.toLowerCase().contains(q) && !nick.toLowerCase().contains(q)
                    && !bio.toLowerCase().contains(q)) continue;
            seen.add(id);
            String prefs = "";
            JSONArray pa = o.optJSONArray("prefs");
            if (pa != null) {
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < pa.length(); j++) {
                    if (j > 0) sb.append(" · ");
                    sb.append(pa.optString(j, ""));
                }
                prefs = sb.toString();
            }
            boolean isSelf = o.optBoolean("self", false)
                    || (uid != null && id.equals(uid.trim()));
            out.add(new MiyoUser(id, nick, bio, prefs,
                    o.optBoolean("seed", false), isSelf));
            if (out.size() >= 40) break;
        }
        return out;
    }

    /** MIYO 在线列表：当前用户 + 已加好友 + 本地同好，按 ID 去重。 */
    public static List<MiyoUser> onlineUsers(Context c, String uid) {
        List<MiyoUser> out = new ArrayList<MiyoUser>();
        List<String> seen = new ArrayList<String>();
        JSONObject me = selfProfile(c, uid);
        if (me != null) {
            MiyoUser u = fromJson(me, true);
            if (u != null) { seen.add(u.id); out.add(u); }
        }
        List<MiyoUser> saved = MiyoSocialStore.friends(c, uid);
        for (int i = 0; i < saved.size(); i++) {
            MiyoUser u = saved.get(i);
            if (u != null && !seen.contains(u.id)) { seen.add(u.id); out.add(u); }
        }
        List<JSONObject> bots = MiyoActivity.localBots();
        for (int i = 0; i < bots.size(); i++) {
            MiyoUser u = fromJson(bots.get(i), false);
            if (u != null && !seen.contains(u.id)) { seen.add(u.id); out.add(u); }
        }
        return out;
    }

    private static MiyoUser fromJson(JSONObject o, boolean self) {
        if (o == null) return null;
        String id = o.optString("id", "");
        if (id.length() == 0) return null;
        String prefs = "";
        JSONArray pa = o.optJSONArray("prefs");
        if (pa != null) {
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < pa.length(); j++) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(pa.optString(j, ""));
            }
            prefs = sb.toString();
        } else {
            prefs = o.optString("prefs", "");
        }
        return new MiyoUser(
                id,
                o.optString("nick", "音乐好友"),
                o.optString("bio", ""),
                prefs,
                o.optBoolean("seed", false) || o.optBoolean("bot", false),
                self || o.optBoolean("self", false));
    }

    private static JSONObject selfProfile(Context c, String uid) {
        try {
            String id = uid == null ? "" : uid.trim();
            if (id.length() == 0) return null;
            SharedPreferences sp = c.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
            SharedPreferences acct = c.getSharedPreferences("yumi_acct_" + id, Context.MODE_PRIVATE);
            String nick = sp.getString("nick_" + id,
                    sp.getString("nick", acct.getString("nick", "")));
            String bio = acct.getString("bio", sp.getString("bio", ""));
            if (nick == null || nick.length() == 0) return null;
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("nick", nick);
            o.put("bio", bio == null ? "" : bio);
            o.put("seed", false);
            o.put("self", true);
            return o;
        } catch (Throwable t) {
            return null;
        }
    }

    public static void friend(final String uid, final String myNick, final String peer,
                              final boolean accept, final Callback cb) {
        new Thread(new Runnable() {
            public void run() {
                String err = "";
                try {
                    JSONObject b = new JSONObject();
                    b.put("action", accept ? "accept" : "request");
                    b.put("uid", uid);
                    b.put("peer", peer);
                    b.put("nick", myNick == null ? "" : myNick);
                    b.put("avatar", "");
                    Http.postJson(API + "/friend", b.toString());
                } catch (Throwable t) {
                    err = t.getClass().getSimpleName();
                }
                if (cb != null) cb.done(err.length() == 0, err);
            }
        }).start();
    }

    public static void message(final String uid, final String myNick, final String peer,
                               final String text, final Callback cb) {
        new Thread(new Runnable() {
            public void run() {
                String err = "";
                try {
                    JSONObject b = new JSONObject();
                    b.put("from", uid);
                    b.put("to", peer);
                    b.put("text", text == null ? "" : text);
                    b.put("emoji", "");
                    b.put("nick", myNick == null ? "" : myNick);
                    b.put("avatar", "");
                    Http.postJson(API + "/message", b.toString());
                } catch (Throwable t) {
                    err = t.getClass().getSimpleName();
                }
                if (cb != null) cb.done(err.length() == 0, err);
            }
        }).start();
    }

    public interface Callback {
        void done(boolean ok, String error);
    }
}
