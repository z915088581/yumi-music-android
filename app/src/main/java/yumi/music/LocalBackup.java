package yumi.music;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import yumi.music.store.LibraryScope;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Map;

/**
 * 本地账号 / 收藏 / 歌单的外部兜底备份（v229）
 *
 * 账号与收藏原本只存在 SharedPreferences（应用私有目录），一旦「清除应用数据」或卸载重装
 * 就全部丢失。这里每次数据变更都镜像一份到公共存储 /sdcard/YUMI/yumi_local_backup.dat，
 * 应用启动时如果内部数据是空的（刚清过数据/刚重装），自动从这份文件恢复，
 * 做到「不用联网同步，清数据后账号与收藏还在」。
 *
 * 只存明文可读的账号表（密码本身是 SHA-256，不含原文）与收藏 JSON，不涉及隐私内容。
 */
public final class LocalBackup {

    private static final String DIR = "YUMI";
    private static final String FILE = "yumi_local_backup.dat";
    private static final String MARK = "#YUMI-LOCAL-BACKUP-v1";

    /** 需要镜像的固定 SharedPreferences 文件名 */
    private static final String[] BASE = {"yumi_account", "yumi_favs", "yumi_playlists"};

    private LocalBackup() {
    }

    private static File backupFile(Context c) {
        try {
            File sd = Environment.getExternalStorageDirectory();
            if (sd == null) return null;
            File dir = new File(sd, DIR);
            if (!dir.exists() && !dir.mkdirs()) return null;
            return new File(dir, FILE);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 把当前账号/收藏/歌单镜像到外部文件（每次变更后调用，代价极小） */
    public static void save(Context c) {
        // The v1 shared backup has no owners. Never export a scoped session or recovery data.
        if (c == null || LibraryScope.isScoped(c)) return;
        File f = backupFile(c);
        if (f == null) return;
        StringBuilder sb = new StringBuilder(4096);
        sb.append(MARK).append('\n');
        sb.append("t ").append(System.currentTimeMillis()).append('\n');
        for (String name : BASE) dumpPrefs(c, name, sb);
        // 每个本地账号各自的收藏/歌单快照
        String accounts = c.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
                .getString("accounts", "");
        if (accounts != null && accounts.length() > 0) {
            for (String item : accounts.split("\u0003")) {
                int k = item.indexOf('\u0002');
                String u = k > 0 ? item.substring(0, k) : item;
                if (u.length() == 0) continue;
                dumpPrefs(c, "yumi_acct_" + u, sb);
            }
        }
        FileOutputStream os = null;
        try {
            // 先写临时文件再改名，避免写一半断电留下坏文件
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            os = new FileOutputStream(tmp);
            os.write(sb.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            os = null;
            if (f.exists()) f.delete();
            if (!tmp.renameTo(f)) {
                // 某些车机 rename 受限，退化为直接覆盖
                FileOutputStream os2 = new FileOutputStream(f);
                os2.write(sb.toString().getBytes("UTF-8"));
                os2.close();
                tmp.delete();
            }
        } catch (Throwable t) {
            YLog.log("LocalBackup.save: " + t);
        } finally {
            if (os != null) try { os.close(); } catch (Throwable t) { }
        }
    }

    private static void dumpPrefs(Context c, String name, StringBuilder sb) {
        try {
            SharedPreferences sp = c.getSharedPreferences(name, Context.MODE_PRIVATE);
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                if (e.getKey().startsWith("recovery_")) continue;
                Object v = e.getValue();
                if (v == null) continue;
                String s = String.valueOf(v);
                if (s.length() == 0) continue;
                sb.append(name).append('\t').append(e.getKey()).append('\t')
                        .append(android.util.Base64.encodeToString(
                                s.getBytes("UTF-8"), android.util.Base64.NO_WRAP))
                        .append('\n');
            }
        } catch (Throwable t) {
            YLog.log("LocalBackup.dump " + name + ": " + t);
        }
    }

    /**
     * 应用启动时调用：内部数据为空（刚清数据/刚重装）则从外部备份恢复。
     * 返回是否发生了恢复。
     */
    public static boolean restoreIfNeeded(Context c) {
        // Never let an old unscoped backup change a pinned owner or an existing session.
        if (c == null || LibraryScope.isScoped(c) || !LibraryScope.active(c).isEmpty()) return false;
        String cur = c.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
                .getString("accounts", "");
        if (cur != null && cur.length() > 0) {
            // 内部还有数据，说明没被清过：只更新备份，不反向覆盖
            save(c);
            return false;
        }
        if (!c.getSharedPreferences("yumi_favs", Context.MODE_PRIVATE).getAll().isEmpty()
                || !c.getSharedPreferences("yumi_playlists", Context.MODE_PRIVATE).getAll().isEmpty()) {
            return false;
        }
        File f = backupFile(c);
        if (f == null || !f.exists() || f.length() == 0) return false;
        // Pin restored files to guest even if the next action is a login.
        LibraryScope.open(c, "yumi_favs");
        int restored = 0;
        FileInputStream is = null;
        try {
            is = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int len = is.read(buf);
            if (len <= 0) return false;
            String text = new String(buf, 0, len, "UTF-8");
            String[] lines = text.split("\n");
            if (lines.length < 2 || !lines[0].startsWith("#YUMI-LOCAL-BACKUP")) return false;
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i];
                if (line.length() == 0 || line.startsWith("t ")) continue;
                String[] p = line.split("\t");
                if (p.length != 3) continue;
                String prefsName = p[0];
                String key = p[1];
                // Only restore legacy guest media. Do not infer session ownership from a file
                // that lacks authenticated account metadata, or import per-account preferences.
                if (!"yumi_favs".equals(prefsName) && !"yumi_playlists".equals(prefsName)) continue;
                String val;
                try {
                    val = new String(android.util.Base64.decode(p[2], android.util.Base64.NO_WRAP), "UTF-8");
                } catch (Throwable t) {
                    continue;
                }
                SharedPreferences sp = c.getSharedPreferences(prefsName, Context.MODE_PRIVATE);
                SharedPreferences.Editor ed = sp.edit();
                if ("logged_in".equals(key)) {
                    ed.putBoolean(key, "true".equals(val));
                } else if (key.startsWith("int_")) {
                    try {
                        ed.putInt(key, Integer.parseInt(val));
                    } catch (Throwable t) {
                        ed.putString(key, val);
                    }
                } else {
                    ed.putString(key, val);
                }
                ed.commit();
                restored++;
            }
        } catch (Throwable t) {
            YLog.log("LocalBackup.restore: " + t);
        } finally {
            if (is != null) try { is.close(); } catch (Throwable t) { }
        }
        if (restored > 0) YLog.log("LocalBackup 恢复 " + restored + " 项（旧版访客音乐库已找回）");
        return restored > 0;
    }

    /** 备份文件路径（设置页展示用，可能为 null） */
    public static String path(Context c) {
        File f = backupFile(c);
        return f == null ? "" : f.getAbsolutePath();
    }
}
