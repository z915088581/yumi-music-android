package yumi.music.store;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Only a verified pre-upgrade session may keep the unqualified legacy library.
 * Pin that decision before the first account change; otherwise legacy files are guest-only.
 * Library stores capture an immutable owner rather than following the next login mid-write.
 */
public final class LibraryScope {
    private static final String LEGACY_OWNER = "library_legacy_owner_v1";
    private LibraryScope() {}

    public static String active(Context ctx) {
        SharedPreferences session = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
        if (!session.getBoolean("logged_in", false)) return "";
        String user = session.getString("user", "");
        String cloud = session.getString("cloud_user", "");
        if (user.isEmpty()) user = cloud;
        if (!cloud.isEmpty() && !cloud.equals(user)) return "";
        return user.matches("[0-9]{8}") ? user : "";
    }

    public static boolean isScoped(Context ctx) {
        return ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).contains(LEGACY_OWNER);
    }

    /**
     * Reassert ownership in the same atomic file write as login/logout. Even if the first
     * background apply is interrupted, a new session cannot persist without its old owner.
     */
    public static synchronized SharedPreferences.Editor editSession(Context ctx) {
        SharedPreferences session = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
        String legacy = session.getString(LEGACY_OWNER, null);
        return session.edit().putString(LEGACY_OWNER, legacy == null ? active(ctx) : legacy);
    }

    /** Profile updates must not apply the library from a stale server response. */
    public static void saveProfile(Context ctx, String id, String nick, String avatar,
                                   String bio, String phone) {
        if (id.isEmpty() || !id.equals(active(ctx))) return;
        SharedPreferences acct = ctx.getSharedPreferences("yumi_acct_" + id, Context.MODE_PRIVATE);
        SharedPreferences session = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long oldUpdated = acct.getLong("profile_updated", 0L);
        org.json.JSONObject times = new org.json.JSONObject();
        try {
            String raw = acct.getString("profile_times", "");
            if (raw != null && raw.length() > 0) times = new org.json.JSONObject(raw);
        } catch (Throwable ignored) { }
        java.util.Map<String, String> old = new java.util.HashMap<>();
        old.put("nick", acct.getString("nick", session.getString("nick_" + id, "")));
        old.put("avatar", acct.getString("avatar", session.getString("avatar_" + id, "")));
        old.put("bio", acct.getString("bio", ""));
        old.put("phone", acct.getString("phone", ""));
        java.util.Map<String, String> nowValues = new java.util.HashMap<>();
        nowValues.put("nick", nick == null ? "" : nick);
        nowValues.put("avatar", avatar == null ? "" : avatar);
        nowValues.put("bio", bio == null ? "" : bio);
        nowValues.put("phone", phone == null ? "" : phone);
        try {
            for (String key : new String[]{"nick", "avatar", "phone", "bio", "region", "prefs"}) {
                if (!times.has(key)) times.put(key, oldUpdated);
                if (nowValues.containsKey(key) && !nowValues.get(key).equals(old.get(key))) {
                    times.put(key, now);
                }
            }
        } catch (Throwable ignored) { }
        acct.edit()
                .putString("nick", nick).putString("avatar", avatar)
                .putString("bio", bio).putString("phone", phone)
                .putLong("profile_updated", now)
                .putString("profile_times", times.toString()).apply();
        editSession(ctx).putString("nick", nick).putString("nick_" + id, nick)
                .putString("avatar_" + id, avatar)
                .putLong("profile_updated_" + id, now)
                .remove("bio").remove("phone").apply();
    }

    public static void logout(Context ctx) {
        editSession(ctx).remove("user").remove("cloud_user").remove("logged_in")
                .remove("nick").remove("phone").remove("bio").remove("pwd")
                .remove("pwd_enc").remove("pwd_enc2").apply();
    }

    public static SharedPreferences open(Context ctx, String name) {
        return open(ctx, name, active(ctx));
    }

    public static synchronized SharedPreferences open(Context ctx, String name, String id) {
        if (id == null || !(id.isEmpty() || id.matches("[0-9]{8}"))) {
            throw new IllegalArgumentException("Invalid library owner");
        }
        SharedPreferences session = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
        String legacy = session.getString(LEGACY_OWNER, null);
        if (legacy == null) {
            legacy = active(ctx);
            session.edit().putString(LEGACY_OWNER, legacy).apply();
        }
        String file = legacy.equals(id) ? name : name + "_v2_" + (id.isEmpty() ? "guest" : id);
        return ctx.getSharedPreferences(file, Context.MODE_PRIVATE);
    }
}
