package yumi.music;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Base64;

import java.security.MessageDigest;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 云端会话密码落地：与旧版 MainActivity 的 pwd_enc / pwd_enc2 方案完全兼容，
 * 让新版 Compose 入口在重启后也能继续把收藏、歌单、回收站推送到云端。
 */
public final class CloudSession {
    private static final String PREFS = "yumi_account";
    private static final String KEY1 = "pwd_enc";
    private static final String KEY2 = "pwd_enc2";

    private CloudSession() { }

    public static void save(Context ctx, String pwd) {
        if (ctx == null || pwd == null || pwd.length() == 0) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit()
                    .putString(KEY1, encrypt(pwd, material1(ctx)))
                    .putString(KEY2, encrypt(pwd, material2(ctx)))
                    .commit();
        } catch (Throwable ignored) { }
    }

    public static String load(Context ctx) {
        if (ctx == null) return "";
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String pwd = decrypt(sp.getString(KEY1, ""), material1(ctx));
            if (pwd.length() == 0) pwd = decrypt(sp.getString(KEY2, ""), material2(ctx));
            return pwd == null ? "" : pwd;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String material1(Context ctx) {
        String id = "";
        try {
            id = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Throwable ignored) { }
        if (id == null || id.length() == 0) id = android.os.Build.FINGERPRINT;
        return "yumi-sync|" + ctx.getPackageName() + "|" + id;
    }

    private static String material2(Context ctx) {
        return "yumi-sync2|" + ctx.getPackageName() + "|" + android.os.Build.FINGERPRINT
                + "|" + android.os.Build.MANUFACTURER + "|" + android.os.Build.MODEL;
    }

    private static String encrypt(String pwd, String material) {
        try {
            SecretKeySpec ks = key(material);
            Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE, ks);
            return Base64.encodeToString(c.doFinal(pwd.getBytes("UTF-8")), Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String decrypt(String enc, String material) {
        try {
            if (enc == null || enc.length() == 0) return "";
            SecretKeySpec ks = key(material);
            Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE, ks);
            return new String(c.doFinal(Base64.decode(enc, Base64.NO_WRAP)), "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static SecretKeySpec key(String material) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return new SecretKeySpec(md.digest(material.getBytes("UTF-8")), "AES");
    }
}