package yumi.music.model;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 跨音源歌曲去重键。
 * 同一首歌在网易云 / 酷我 / QQ / 酷狗往往有不同的 id，歌名带「Live版 / 现场版 / 官方版」等后缀，
 * 歌手栏还会出现「周杰伦 / 费玉清」与「费玉清、周杰伦」这类顺序/分隔符差异。
 * 这里统一成「规范化歌名（保留 Live/伴奏/Remix 版本差异）+ 排序后的歌手集合」，
 * 歌手集合存在包含关系（例如一边只写了主唱）也视为同一首。
 */
public final class SongKey {

    private SongKey() {
    }

    /** 只保留字母、数字与汉字，去掉空白、标点、符号和全半角差异。 */
    public static String norm(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        t = t.replace("&nbsp;", " ");
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) b.appendCodePoint(cp);
        }
        return b.toString();
    }

    /** 歌名键：去掉宣传性后缀，并把同义版本词归一，但保留 Live / 伴奏 / Remix 之间的区别。 */
    public static String titleKey(Song s) {
        if (s == null) return "";
        String t = norm(s.name);
        if (t.length() == 0) return "";
        String[] noise = {
                "官方版", "完整版", "高清版", "高音质版", "高品版", "无损版", "正式版",
                "原版", "专辑版", "原唱版", "标准版", "mv版"
        };
        for (String n : noise) t = t.replace(n, "");
        t = t.replace("live版", "live")
                .replace("现场版", "live")
                .replace("演唱会版", "live")
                .replace("现场live", "live")
                .replace("现场", "live")
                .replace("伴奏版", "伴奏")
                .replace("纯音乐版", "伴奏")
                .replace("纯音乐", "伴奏")
                .replace("instrumental", "伴奏")
                .replace("remix版", "remix")
                .replace("混音版", "remix")
                .replace("混音", "remix")
                .replace("dj版", "dj");
        return t;
    }

    /** 歌手键：拆成歌手集合，去掉 feat/ft 标记，排序去重后用逗号连接。 */
    public static String artistKey(Song s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.artist == null ? "" : s.artist, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        t = t.replaceAll("\\s*(?:feat\\.?|ft\\.?|featuring)\\s*", " / ");
        String[] parts = t.split("[/、,，&＆;；+＋×|｜\\\\]");
        Set<String> tokens = new LinkedHashSet<String>();
        for (String p : parts) {
            String k = norm(p);
            if (k.length() == 0 || "feat".equals(k) || "ft".equals(k) || "featuring".equals(k)) continue;
            tokens.add(k);
        }
        if (tokens.isEmpty()) return "";
        List<String> sorted = new ArrayList<String>(tokens);
        Collections.sort(sorted);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) b.append(',');
            b.append(sorted.get(i));
        }
        return b.toString();
    }

    public static String identity(Song s) {
        if (s == null) return "";
        String t = titleKey(s);
        if (t.length() == 0) {
            return s.id != 0 ? "id|" + s.source + "|" + s.id : "";
        }
        return t + "|" + artistKey(s);
    }

    /**
     * 歌手集合兼容：完全相同，或一方只写了主唱、另一方多列了合唱/Feat 歌手。
     * 两个完全不同歌手的同名曲（翻唱）不会被合并。
     */
    public static boolean artistsCompatible(String a, String b) {
        if (a.equals(b)) return true;
        if (a.length() == 0 || b.length() == 0) return false;
        String[] as = a.split(",");
        String[] bs = b.split(",");
        String[] small = as.length <= bs.length ? as : bs;
        String[] big = as.length <= bs.length ? bs : as;
        for (String x : small) {
            boolean found = false;
            for (String y : big) {
                if (x.equals(y)) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    public static boolean same(Song a, Song b) {
        if (a == null || b == null) return false;
        if (a == b) return true;
        if (a.localPath != null && a.localPath.length() > 0
                && a.localPath.equals(b.localPath)) return true;
        String sa = a.source == null ? "" : a.source;
        String sb = b.source == null ? "" : b.source;
        if (a.id != 0 && a.id == b.id && sa.equals(sb)) return true;
        String ta = titleKey(a);
        String tb = titleKey(b);
        if (ta.length() == 0 || !ta.equals(tb)) return false;
        return artistsCompatible(artistKey(a), artistKey(b));
    }

    public static List<Song> dedupe(List<Song> list) {
        List<Song> out = new ArrayList<Song>();
        if (list == null) return out;
        for (int i = 0; i < list.size(); i++) {
            Song s = list.get(i);
            if (s == null) continue;
            boolean dup = false;
            for (int j = 0; j < out.size(); j++) {
                if (same(out.get(j), s)) { dup = true; break; }
            }
            if (!dup) out.add(s);
        }
        return out;
    }

    /** 去重后，原下标对应的歌曲在新列表里的位置；找不到时取原下标并收敛到合法范围。 */
    public static int indexAfterDedupe(List<Song> unique, Song current, int fallback) {
        if (unique == null || unique.isEmpty()) return -1;
        if (current != null) {
            for (int i = 0; i < unique.size(); i++) {
                if (same(unique.get(i), current)) return i;
            }
        }
        if (fallback < 0) fallback = 0;
        return Math.min(fallback, unique.size() - 1);
    }
}
