package yumi.music.model;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * 跨音源歌曲去重键。
 * 同一首歌在网易云 / 酷我 / QQ / 酷狗往往有不同的 id，只按 id 去重会留下重复项；
 * 这里统一用「规范化歌名 + 规范化歌手」判断，并保留同 id/同本地路径的快速命中。
 */
public final class SongKey {

    private SongKey() {
    }

    public static String norm(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        // 去掉空白、标点与常见分隔符，但保留括号里的 Live/伴奏/Remix 等版本说明文字。
        t = t.replace("&nbsp;", " ");
        t = t.replaceAll("[\\s\\p{Punct}，。、·（）【】《》“”‘’！？：；…—－～]", "");
        return t;
    }

    public static String identity(Song s) {
        if (s == null) return "";
        String n = norm(s.name);
        String a = norm(s.artist);
        if (n.length() == 0) {
            return s.id != 0 ? "id|" + s.source + "|" + s.id : "";
        }
        return n + "|" + a;
    }

    public static boolean same(Song a, Song b) {
        if (a == null || b == null) return false;
        if (a == b) return true;
        if (a.localPath != null && a.localPath.length() > 0
                && a.localPath.equals(b.localPath)) return true;
        String sa = a.source == null ? "" : a.source;
        String sb = b.source == null ? "" : b.source;
        if (a.id != 0 && a.id == b.id && sa.equals(sb)) return true;
        String ia = identity(a);
        return ia.length() > 0 && ia.equals(identity(b));
    }

    public static List<Song> dedupe(List<Song> list) {
        List<Song> out = new ArrayList<Song>();
        if (list == null) return out;
        HashSet<String> seen = new HashSet<String>();
        for (int i = 0; i < list.size(); i++) {
            Song s = list.get(i);
            if (s == null) continue;
            String k = identity(s);
            if (k.length() == 0) {
                out.add(s);
                continue;
            }
            if (seen.add(k)) out.add(s);
        }
        return out;
    }
}
